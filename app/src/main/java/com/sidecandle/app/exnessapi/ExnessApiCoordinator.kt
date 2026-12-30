package com.sidecandle.app.exnessapi

import android.content.Context
import com.sidecandle.app.auth.AuthSessionManager
import com.sidecandle.app.auth.BackendHealth
import com.sidecandle.app.db.BrokerAccountEntity
import com.sidecandle.app.db.CredentialsMetadataEntity
import com.sidecandle.app.db.EmbeddedBackendDao
import com.sidecandle.app.db.ErrorLogEntity
import com.sidecandle.app.db.OpenPositionCacheEntity
import com.sidecandle.app.db.PendingOrderCacheEntity
import com.sidecandle.app.db.ServerStatusEntity
import com.sidecandle.app.db.ServiceEventEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import java.util.UUID

/**
 * Coordinates Side Candle's embedded on-device Exness API host & server.
 *
 * - Stores Exness API Key, 128-hex Ed25519 Secret Key, Account ID, and DNS hostnames
 *   strictly in [ExnessCredentialVault] (Android Keystore AES-256-GCM, excluded from backups).
 * - Signs all Exness REST & WebSocket requests on-device via [ExnessEd25519Signer].
 * - Hosts a loopback-only Ktor CIO HTTP + WebSocket server ([EmbeddedExnessServer]) on
 *   `127.0.0.1:8765` protected by a per-install token.
 * - Persists non-secret state, caches, idempotency ledger, and event logs to [EmbeddedBackendDao].
 */
class ExnessApiCoordinator(
    private val appContext: Context,
    private val settingsStore: ExnessSettingsStore,
    @Suppress("UNUSED_PARAMETER") private val authSessionManager: AuthSessionManager? = null,
    private val embeddedBackendDao: EmbeddedBackendDao? = null,
    val credentialVault: ExnessCredentialVault = ExnessCredentialVault(appContext)
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val executionMutex = Mutex()
    private val syncMutex = Mutex()
    private val processedSignalIds = LinkedHashSet<String>()
    private val inFlightSignalIds = mutableSetOf<String>()
    private var periodicSyncJob: Job? = null

    @Volatile
    private var lastOrderLogSignature: String = ""

    @Volatile
    private var trackedOpenSymbols: Set<String> = emptySet()

    @Volatile
    private var activeChartSymbol: String = ""

    private val _liveQuotes = MutableStateFlow<Map<String, ExnessQuote>>(emptyMap())
    val liveQuotes: StateFlow<Map<String, ExnessQuote>> = _liveQuotes.asStateFlow()

    val directClient: ExnessDirectClient = ExnessDirectClient(
        credentialsProvider = { credentialVault.loadCredentials() }
    )

    private val wsClient = ExnessDirectWebSocketClient(
        credentialsProvider = { credentialVault.loadCredentials() },
        onTick = { quote -> mergeTick(quote) },
        onSnapshot = { snap -> applySnapshotUpdate(snap) },
        onAccountState = { state ->
            _uiState.update { it.copy(accountState = state, lastSyncMs = System.currentTimeMillis()) }
        },
        onTransactionEvent = {
            runCatching { android.util.Log.i("ExnessOrderSync", "WS transaction_event -> refreshing snapshot") }
            scope.launch { refreshBalance() }
        }
    )

    val isQuoteStreaming: StateFlow<Boolean>
        get() = wsClient.isStreaming

    val embeddedServer: EmbeddedExnessServer = EmbeddedExnessServer(
        host = EmbeddedExnessServer.DEFAULT_HOST,
        port = EmbeddedExnessServer.DEFAULT_PORT,
        authTokenProvider = { credentialVault.getOrCreateLocalServerToken() },
        directClient = directClient,
        uiStateProvider = { _uiState.value },
        liveQuotesFlow = _liveQuotes,
        onStateRefresh = { result -> applyConnectionResult(result) },
        onOrderExecuted = { result -> applyOrderResult(result) },
        onEventLog = { source, type, msg -> logServiceEvent(source, type, msg) }
    )

    private val _uiState = MutableStateFlow(buildInitialState())
    val uiState: StateFlow<ExnessApiUiState> = _uiState.asStateFlow()

    private fun buildInitialState(): ExnessApiUiState {
        val loadedSettings = settingsStore.loadSettingsWithSanitization().first
            .copy(backendBaseUrl = embeddedServer.baseUrl)
        val creds = runCatching { credentialVault.loadCredentials() }.getOrDefault(ExnessCredentials())
        processedSignalIds.addAll(settingsStore.loadProcessedSignalIds())
        val (dailyTrades, dailyLoss) = settingsStore.loadDailyCounters()
        val history = settingsStore.loadHistory()
        return ExnessApiUiState(
            settings = loadedSettings,
            isBackendSignedIn = true,
            isBackendHealthy = false,
            backendHealthMessage = "Embedded server ready at ${embeddedServer.baseUrl}",
            accountId = creds.accountId,
            gatewayHost = ExnessDirectClient.extractHost(creds.primaryGatewayHost),
            dailyTrades = dailyTrades,
            dailyLossUsd = dailyLoss,
            history = history,
            embeddedServerRunning = false,
            embeddedServerUrl = embeddedServer.baseUrl,
            credentialsConfigured = creds.isConfigured,
            maskedApiKey = creds.maskedApiKey(),
            primaryGatewayHost = creds.primaryGatewayHost,
            fallbackGatewayHost = creds.fallbackGatewayHost,
            statusBanner = if (creds.isConfigured) {
                "Credentials saved (${creds.maskedApiKey()}). Connecting to Exness..."
            } else {
                "Open Settings → Hosted Exness Server to enter your API key, secret key, and account ID."
            },
            statusIsError = false
        )
    }

    fun startEmbeddedServer(): Result<String> {
        val result = embeddedServer.start()
        val running = result.isSuccess
        _uiState.update {
            it.copy(
                embeddedServerRunning = running,
                embeddedServerUrl = embeddedServer.baseUrl,
                isBackendHealthy = running,
                backendHealthMessage = if (running) {
                    "Hosting Exness API server on ${embeddedServer.baseUrl}"
                } else {
                    "Failed to start embedded server: ${result.exceptionOrNull()?.message.orEmpty()}"
                }
            )
        }
        persistServerStatus()
        return result
    }

    fun stopEmbeddedServer() {
        wsClient.stop()
        periodicSyncJob?.cancel()
        periodicSyncJob = null
        embeddedServer.stop()
        _uiState.update {
            it.copy(
                embeddedServerRunning = false,
                isBackendHealthy = false,
                backendHealthMessage = "Embedded server stopped."
            )
        }
        persistServerStatus()
    }

    fun localServerToken(): String = credentialVault.getOrCreateLocalServerToken()

    fun loadCredentials(): ExnessCredentials = credentialVault.loadCredentials()

    suspend fun saveCredentialsAndConnect(credentials: ExnessCredentials): Result<ExnessConnectionResult> {
        val cleaned = credentials.copy(
            apiKey = credentials.apiKey.trim(),
            secretHex = credentials.secretHex.trim(),
            accountId = credentials.accountId.trim(),
            primaryGatewayHost = credentials.primaryGatewayHost.trim()
                .ifBlank { ExnessEd25519Signer.DEFAULT_PRIMARY_GATEWAY },
            fallbackGatewayHost = credentials.fallbackGatewayHost.trim()
                .ifBlank { ExnessEd25519Signer.DEFAULT_FALLBACK_GATEWAY }
        )

        if (!ExnessEd25519Signer.isValidAccountId(cleaned.accountId)) {
            return Result.failure(IllegalArgumentException("Account ID must be 1–20 decimal digits."))
        }
        val keyCheck = ExnessEd25519Signer.validateSecretKeyHex128(cleaned.secretHex)
        if (!keyCheck.valid) {
            return Result.failure(IllegalArgumentException(keyCheck.message))
        }
        runCatching {
            ExnessEd25519Signer.validateRemoteHttpsUrl(cleaned.primaryGatewayHost)
            ExnessEd25519Signer.validateRemoteHttpsUrl(cleaned.fallbackGatewayHost)
        }.onFailure { err ->
            return Result.failure(IllegalArgumentException(err.message ?: "Invalid Exness DNS hostname."))
        }

        credentialVault.saveCredentials(cleaned)
        directClient.clearCache()
        _uiState.update {
            it.copy(
                credentialsConfigured = true,
                maskedApiKey = cleaned.maskedApiKey(),
                accountId = cleaned.accountId,
                primaryGatewayHost = cleaned.primaryGatewayHost,
                fallbackGatewayHost = cleaned.fallbackGatewayHost,
                gatewayHost = ExnessDirectClient.extractHost(cleaned.primaryGatewayHost)
            )
        }
        persistCredentialsMetadata(cleaned, valid = true, status = "CONFIGURED", lastError = "")

        if (!embeddedServer.isRunning.value) {
            startEmbeddedServer()
        }
        return connectAccount()
    }

    fun clearCredentials() {
        stopAutoTrading("Exness credentials cleared.", notifyAlert = false)
        wsClient.stop()
        periodicSyncJob?.cancel()
        periodicSyncJob = null
        directClient.clearCache()
        credentialVault.clearCredentials()
        _liveQuotes.value = emptyMap()
        _uiState.update {
            it.copy(
                credentialsConfigured = false,
                maskedApiKey = "",
                isConnected = false,
                exnessAuthenticated = false,
                accountId = "",
                accessPointHost = "",
                accountInfo = null,
                accountState = ExnessAccountState(),
                openPositions = emptyList(),
                activeOrders = emptyList(),
                dealsHistory = emptyList(),
                availableInstruments = emptyList(),
                quotesBySymbol = emptyMap(),
                lastOrderSyncMs = 0L,
                lastOrderSyncError = null,
                statusBanner = "Exness credentials cleared from encrypted vault.",
                statusIsError = false
            )
        }
        scope.launch {
            runCatching {
                embeddedBackendDao?.deleteCredentialsMetadata()
                embeddedBackendDao?.clearBrokerAccounts()
                embeddedBackendDao?.clearOpenPositionsCache()
            }
        }
        persistServerStatus()
        logServiceEvent("BROKER", "CREDENTIALS_CLEARED", "Exness API credentials removed from encrypted vault.")
    }

    fun refreshAuthState() {
        val creds = runCatching { credentialVault.loadCredentials() }.getOrDefault(ExnessCredentials())
        _uiState.update {
            it.copy(
                isBackendSignedIn = true,
                embeddedServerRunning = embeddedServer.isRunning.value,
                embeddedServerUrl = embeddedServer.baseUrl,
                credentialsConfigured = creds.isConfigured,
                maskedApiKey = creds.maskedApiKey(),
                primaryGatewayHost = creds.primaryGatewayHost,
                fallbackGatewayHost = creds.fallbackGatewayHost
            )
        }
    }

    suspend fun autoConnectIfConfigured() {
        if (!embeddedServer.isRunning.value) {
            startEmbeddedServer()
        }
        val creds = runCatching { credentialVault.loadCredentials() }.getOrDefault(ExnessCredentials())
        if (!creds.isConfigured) return
        if (_uiState.value.isConnected && _uiState.value.exnessAuthenticated) return
        connectAccount()
    }

    fun updateSettings(updated: ExnessApiSettings) {
        val cleaned = updated.copy(backendBaseUrl = embeddedServer.baseUrl)
        settingsStore.saveSettings(cleaned)
        _uiState.update { it.copy(settings = cleaned) }
    }

    fun updateTrackedOpenSymbols(symbols: Collection<String>) {
        trackedOpenSymbols = symbols.map { normalizeBaseSymbol(it) }.filter { it.isNotEmpty() }.toSet()
        syncWebSocketSubscriptions()
    }

    fun updateActiveChartSymbol(symbol: String) {
        activeChartSymbol = normalizeBaseSymbol(symbol)
        syncWebSocketSubscriptions()
    }

    suspend fun checkBackendHealth(urlOverride: String? = null): Result<BackendHealth> {
        val running = embeddedServer.isRunning.value
        val url = urlOverride?.takeIf { it.isNotBlank() } ?: embeddedServer.baseUrl
        val st = _uiState.value
        return Result.success(
            BackendHealth(
                reachable = running,
                status = if (running) "ok" else "stopped",
                service = "sidecandle-embedded-exness",
                databaseStatus = "room_local",
                databaseOk = true,
                authMode = "embedded_local_token",
                exnessConfigured = st.credentialsConfigured,
                accountIdMasked = st.accountId.takeIf { it.length > 4 }?.let { "****${it.takeLast(4)}" }.orEmpty(),
                message = if (running) {
                    "Embedded Exness server running at $url (${if (st.isConnected) "connected" else "awaiting connect"})"
                } else {
                    "Embedded server is stopped."
                }
            )
        )
    }

    suspend fun connectAccount(urlOverride: String? = null): Result<ExnessConnectionResult> {
        if (!embeddedServer.isRunning.value) {
            startEmbeddedServer()
        }
        _uiState.update {
            it.copy(isConnecting = true, statusBanner = "Discovering Access Point & authenticating with Exness...", statusIsError = false)
        }
        val result = directClient.connect(forceRediscover = true)
        applyConnectionResult(result)
        return if (result.connected) {
            Result.success(result)
        } else {
            Result.failure(IllegalStateException(result.message.ifBlank { "Unable to connect to Exness." }))
        }
    }

    suspend fun refreshBalance(): Result<Unit> = syncMutex.withLock {
        val ts = System.currentTimeMillis()
        val result = runCatching {
            val snap = directClient.getBalanceSnapshot()
            applySnapshotUpdate(snap)
        }
        result.onFailure { err ->
            val code = (err as? ExnessUpstreamException)?.errorCode.orEmpty()
            val rawMsg = err.message ?: err::class.java.simpleName
            val scrubbed = ExnessSecretScrubber.scrub(if (code.isNotBlank()) "[$code] $rawMsg" else rawMsg)
            runCatching {
                android.util.Log.e(
                    "ExnessOrderSync",
                    "SYNC_ERR acct=${_uiState.value.accountId} ts=$ts code=${code.ifBlank { "SYNC_FAILED" }} msg=$scrubbed"
                )
            }
            _uiState.update {
                it.copy(
                    lastOrderSyncError = scrubbed,
                    statusIsError = true
                )
            }
            recordError("BROKER", code.ifBlank { "SYNC_FAILED" }, scrubbed)
        }
        result
    }

    suspend fun refreshDealsHistory(): Result<List<ExnessDealItem>> = runCatching {
        _uiState.update { it.copy(isLoadingHistory = true) }
        val deals = directClient.getDealsHistory(limit = 100)
        _uiState.update { it.copy(dealsHistory = deals, isLoadingHistory = false) }
        deals
    }.onFailure { err ->
        _uiState.update { it.copy(isLoadingHistory = false) }
        recordError("BROKER", (err as? ExnessUpstreamException)?.errorCode.orEmpty(), err.message.orEmpty())
    }

    suspend fun refreshQuotes(symbols: List<String> = DEFAULT_QUOTE_SYMBOLS): Result<List<ExnessQuote>> {
        val wanted = symbols.map { normalizeBaseSymbol(it) }.filter { it.isNotEmpty() }.toSet()
        if (wanted.isNotEmpty()) {
            val mapped = wanted.map { ExnessSymbolMapper.toExnessInstrument(it, directClient.currentInstruments()) }
            val ap = directClient.currentAccessPointUrl()
            if (ap.isNotBlank()) {
                wsClient.start(ap, (currentSubscribedInstruments() + mapped).take(25))
            }
        }
        return Result.success(_liveQuotes.value.values.toList())
    }

    suspend fun refreshAll(symbols: List<String> = DEFAULT_QUOTE_SYMBOLS): Result<Unit> = runCatching {
        if (!_uiState.value.credentialsConfigured) return@runCatching
        if (!_uiState.value.isConnected) {
            connectAccount().getOrThrow()
        } else {
            refreshBalance().getOrThrow()
        }
        runCatching { refreshDealsHistory() }
        runCatching { refreshQuotes(symbols) }
    }

    suspend fun getCandles(
        instrument: String,
        timeframe: String,
        fromIso: String,
        toIso: String? = null,
        count: Int? = 200,
        priceType: String = "bid"
    ): Result<List<ExnessCandleBar>> = runCatching {
        directClient.getCandles(instrument, timeframe, fromIso, toIso, count, priceType)
    }

    suspend fun runDiagnostics(urlOverride: String? = null): Result<ExnessDiagnostics> {
        _uiState.update { it.copy(isRunningDiagnostics = true) }
        val diag = directClient.runDiagnostics()
        _uiState.update {
            it.copy(
                isRunningDiagnostics = false,
                diagnostics = diag,
                statusBanner = diag.message,
                statusIsError = !diag.ok
            )
        }
        logServiceEvent("BROKER", if (diag.ok) "DIAGNOSTICS_OK" else "DIAGNOSTICS_FAIL", diag.message)
        return Result.success(diag)
    }

    suspend fun startAutoTrading(): Result<Unit> {
        val st = _uiState.value
        if (!st.isConnected || !st.exnessAuthenticated) {
            val connected = connectAccount()
            if (connected.isFailure) return Result.failure(connected.exceptionOrNull() ?: IllegalStateException("Not connected."))
        }
        if (_uiState.value.accountInfo?.canTrade == false) {
            return Result.failure(IllegalStateException("Account trading is disabled or close-only on Exness."))
        }
        if (_uiState.value.autoTradingRunning) {
            return Result.success(Unit)
        }
        _uiState.update {
            it.copy(
                autoTradingRunning = true,
                statusBanner = "Auto-trading active on Exness #${it.accountId}.",
                statusIsError = false
            )
        }
        persistServerStatus()
        logServiceEvent("ENGINE", "AUTO_TRADING_STARTED", "Auto-trading started for Exness #${_uiState.value.accountId}.")
        return Result.success(Unit)
    }

    fun stopAutoTrading(reason: String, notifyAlert: Boolean = false) {
        if (!_uiState.value.autoTradingRunning && reason.isBlank()) return
        val wasRunning = _uiState.value.autoTradingRunning
        _uiState.update {
            it.copy(
                autoTradingRunning = false,
                statusBanner = if (wasRunning) reason.ifBlank { "Auto-trading stopped." } else it.statusBanner
            )
        }
        persistServerStatus()
        if (wasRunning) {
            logServiceEvent("ENGINE", "AUTO_TRADING_STOPPED", reason.ifBlank { "Auto-trading stopped." })
        }
    }

    suspend fun placeMarketOrder(
        side: String,
        symbol: String,
        lotSize: Double,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        comment: String = "SideCandle",
        idempotencyKey: String? = null
    ): Result<ExnessOrderResult> = executionMutex.withLock {
        val st = _uiState.value
        if (!st.isConnected || !st.exnessAuthenticated) {
            return@withLock Result.failure(IllegalStateException("Connect your Exness account first in Settings."))
        }
        val settings = st.settings
        if (st.dailyTrades >= settings.maxTradesPerDay) {
            return@withLock Result.failure(IllegalStateException("Daily max trades limit reached (${settings.maxTradesPerDay})."))
        }
        if (settings.maxLossPerDayUsd > 0.0 && st.dailyLossUsd >= settings.maxLossPerDayUsd) {
            return@withLock Result.failure(IllegalStateException("Daily max loss limit reached ($${settings.maxLossPerDayUsd})."))
        }

        val idemKey = idempotencyKey?.trim()?.takeIf { it.isNotBlank() } ?: ExnessIdempotencyKey.generate("ord")
        val resolved = ExnessSymbolMapper.toExnessInstrument(symbol, st.availableInstruments)
        _uiState.update { it.copy(isSubmittingOrder = true) }

        recordOrderIntent(idemKey, resolved, side, lotSize, stopLossPrice, takeProfitPrice, comment)
        val outcome = runCatching {
            directClient.placeMarketOrder(
                side = side,
                instrument = resolved,
                volume = lotSize,
                stopLossPrice = stopLossPrice,
                takeProfitPrice = takeProfitPrice,
                comment = comment,
                idempotencyKey = idemKey
            )
        }
        _uiState.update { it.copy(isSubmittingOrder = false) }

        outcome.onSuccess { result ->
            applyOrderResult(result)
            updateOrderIntent(idemKey, result)
            if (result.ok) {
                val newTrades = _uiState.value.dailyTrades + 1
                settingsStore.saveDailyCounters(newTrades, _uiState.value.dailyLossUsd)
                _uiState.update { it.copy(dailyTrades = newTrades) }
            }
            appendHistory(
                signalId = idemKey,
                operationId = result.operationId,
                strategyName = comment,
                symbol = result.instrument,
                side = result.side,
                lotSize = lotSize,
                status = result.status.uppercase(Locale.US),
                errorCode = result.errorCode,
                reason = result.message
            )
        }.onFailure { err ->
            val msg = ExnessSecretScrubber.scrub(err.message ?: "Order failed.")
            recordError("ENGINE", (err as? ExnessUpstreamException)?.errorCode.orEmpty(), msg)
            scope.launch {
                runCatching {
                    embeddedBackendDao?.updateOrderIntentStatus(
                        key = idemKey,
                        status = "FAILED",
                        errorCode = (err as? ExnessUpstreamException)?.errorCode.orEmpty(),
                        detailMessage = msg
                    )
                }
            }
            appendHistory(
                signalId = idemKey,
                operationId = "",
                strategyName = comment,
                symbol = resolved,
                side = side.uppercase(Locale.US),
                lotSize = lotSize,
                status = "ERROR",
                errorCode = (err as? ExnessUpstreamException)?.errorCode.orEmpty(),
                reason = msg
            )
        }
        outcome
    }

    fun enqueueSignal(signal: ExnessApiSignal, bypassAutoRunningCheck: Boolean = false) {
        scope.launch {
            val st = _uiState.value
            if (!bypassAutoRunningCheck && !st.autoTradingRunning) {
                logServiceEvent(
                    "ENGINE",
                    "SIGNAL_SKIPPED",
                    "Skipped ${signal.side} ${signal.symbol} (${signal.strategyName}): auto-trading engine is OFF."
                )
                return@launch
            }
            if (!st.isConnected || !st.exnessAuthenticated) {
                logServiceEvent(
                    "ENGINE",
                    "SIGNAL_SKIPPED",
                    "Skipped ${signal.side} ${signal.symbol} (${signal.strategyName}): Exness API is disconnected."
                )
                return@launch
            }
            val allowed = st.settings.allowedSymbolsSet()
            val base = normalizeBaseSymbol(signal.symbol)
            if (allowed.isNotEmpty() && base !in allowed && signal.symbol.uppercase(Locale.US) !in allowed) return@launch
            if (st.settings.oneOpenPerSymbol) {
                val alreadyOpen = st.openPositions.any { normalizeBaseSymbol(it.instrument) == base }
                if (alreadyOpen) return@launch
            }
            synchronized(processedSignalIds) {
                if (signal.signalId in processedSignalIds || signal.signalId in inFlightSignalIds) return@launch
                inFlightSignalIds.add(signal.signalId)
            }
            try {
                val result = placeMarketOrder(
                    side = signal.side,
                    symbol = signal.symbol,
                    lotSize = signal.lotSize.coerceAtLeast(0.01),
                    stopLossPrice = signal.stopLossPrice,
                    takeProfitPrice = signal.takeProfitPrice,
                    comment = signal.strategyName.take(31),
                    idempotencyKey = signal.signalId
                )
                result.onSuccess { orderRes ->
                    if (shouldPersistSignalAsProcessed(orderRes.ok, orderRes.status)) {
                        synchronized(processedSignalIds) {
                            processedSignalIds.add(signal.signalId)
                            settingsStore.saveProcessedSignalIds(processedSignalIds)
                        }
                    }
                }
            } finally {
                synchronized(processedSignalIds) {
                    inFlightSignalIds.remove(signal.signalId)
                }
            }
        }
    }

    suspend fun closePositionSuspend(
        positionId: String,
        volume: Double? = null,
        instrumentLabel: String = ""
    ): Result<ExnessOrderResult> = executionMutex.withLock {
        val idemKey = ExnessIdempotencyKey.generate("cls")
        _uiState.update { it.copy(isSubmittingOrder = true) }
        val outcome = runCatching {
            directClient.closePosition(
                positionId = positionId,
                volume = volume,
                instrumentLabel = instrumentLabel,
                idempotencyKey = idemKey
            )
        }
        _uiState.update { it.copy(isSubmittingOrder = false) }
        outcome.onSuccess { result ->
            applyOrderResult(result)
            appendHistory(
                signalId = idemKey,
                operationId = result.operationId,
                strategyName = "Close",
                symbol = instrumentLabel,
                side = "CLOSE",
                lotSize = volume ?: 0.0,
                status = result.status.uppercase(Locale.US),
                errorCode = result.errorCode,
                reason = result.message
            )
        }.onFailure { err ->
            recordError("ENGINE", (err as? ExnessUpstreamException)?.errorCode.orEmpty(), err.message.orEmpty())
        }
        outcome
    }

    suspend fun modifyPositionSlTp(
        positionId: String,
        stopLossPrice: Double?,
        takeProfitPrice: Double?,
        instrumentLabel: String = ""
    ): Result<ExnessOrderResult> = executionMutex.withLock {
        val existingSltp = _uiState.value.activeOrders.firstOrNull {
            it.orderType.equals("sltp", ignoreCase = true) && it.positionId == positionId.trim()
        }?.orderId
        val outcome = runCatching {
            directClient.setOrModifyPositionSlTp(
                positionId = positionId,
                stopLossPrice = stopLossPrice,
                takeProfitPrice = takeProfitPrice,
                instrumentLabel = instrumentLabel,
                existingSltpOrderId = existingSltp
            )
        }
        outcome.onSuccess { result -> applyOrderResult(result) }
            .onFailure { err ->
                recordError("ENGINE", (err as? ExnessUpstreamException)?.errorCode.orEmpty(), err.message.orEmpty())
            }
        outcome
    }

    suspend fun cancelOrder(
        orderId: String,
        idempotencyKey: String? = null
    ): Result<ExnessOrderResult> = executionMutex.withLock {
        val idemKey = idempotencyKey?.trim()?.takeIf { it.isNotBlank() } ?: ExnessIdempotencyKey.generate("cxl")
        _uiState.update { it.copy(isSubmittingOrder = true) }
        val outcome = runCatching {
            directClient.cancelOrder(orderId = orderId, idempotencyKey = idemKey)
        }
        _uiState.update { it.copy(isSubmittingOrder = false) }
        outcome.onSuccess { result ->
            applyOrderResult(result)
            appendHistory(
                signalId = idemKey,
                operationId = result.operationId,
                strategyName = "CancelOrder",
                symbol = result.instrument,
                side = "CANCEL_ORDER",
                lotSize = 0.0,
                status = result.status.uppercase(Locale.US),
                errorCode = result.errorCode,
                reason = result.message
            )
        }.onFailure { err ->
            recordError("ENGINE", (err as? ExnessUpstreamException)?.errorCode.orEmpty(), err.message.orEmpty())
        }
        outcome
    }

    fun clearHistory() {
        settingsStore.saveHistory(emptyList())
        _uiState.update { it.copy(history = emptyList()) }
    }

    private fun applyConnectionResult(result: ExnessConnectionResult) {
        val cleanPositions = if (result.connected) {
            ExnessOrderMapper.filterActiveOpenPositions(result.openPositions)
        } else {
            emptyList()
        }
        val scrubbedMessage = ExnessSecretScrubber.scrub(result.message)
        _uiState.update {
            it.copy(
                isConnecting = false,
                isConnected = result.connected,
                exnessAuthenticated = result.exnessAuthenticated,
                accountId = result.accountId.ifBlank { it.accountId },
                gatewayHost = result.gatewayHost.ifBlank { it.gatewayHost },
                accessPointHost = result.accessPointHost,
                accountInfo = result.accountInfo ?: it.accountInfo,
                accountState = if (result.connected) result.accountState else it.accountState,
                openPositions = if (result.connected) cleanPositions else it.openPositions,
                activeOrders = if (result.connected) result.activeOrders else it.activeOrders,
                availableInstruments = result.availableInstruments.ifEmpty { it.availableInstruments },
                latencyMs = result.latencyMs,
                lastSyncMs = result.lastVerifiedAtMs,
                lastOrderSyncMs = if (result.connected) result.lastVerifiedAtMs else it.lastOrderSyncMs,
                lastOrderSyncError = if (result.connected) null else scrubbedMessage,
                statusBanner = scrubbedMessage,
                statusIsError = !result.connected
            )
        }
        if (result.connected) {
            logOrderSyncSummary("CONNECT", result.accountId, cleanPositions, result.activeOrders, result.lastVerifiedAtMs)
            val ap = directClient.currentAccessPointUrl()
            if (ap.isNotBlank()) {
                wsClient.start(ap, currentSubscribedInstruments())
            }
            startPeriodicSync()
            persistBrokerAccount(result)
            persistOpenPositions(result.accountId, cleanPositions)
            persistCredentialsMetadata(
                credentialVault.loadCredentials(),
                valid = true,
                status = "CONNECTED",
                lastError = ""
            )
            logServiceEvent("BROKER", "CONNECTED", result.message)
        } else {
            persistCredentialsMetadata(
                credentialVault.loadCredentials(),
                valid = result.errorCode != "AUTH_INVALID_SIGNATURE" && result.errorCode != "AUTH_INVALID_API_KEY",
                status = "ERROR",
                lastError = result.message
            )
            recordError("BROKER", result.errorCode, result.message)
        }
        persistServerStatus()
    }

    private fun applySnapshotUpdate(snap: ExnessSnapshotBundle) {
        val cleanPositions = ExnessOrderMapper.filterActiveOpenPositions(snap.openPositions)
        _uiState.update {
            it.copy(
                accountState = snap.accountState,
                openPositions = cleanPositions,
                activeOrders = snap.activeOrders,
                lastSyncMs = snap.syncedAtMs,
                lastOrderSyncMs = snap.syncedAtMs,
                lastOrderSyncError = null,
                isConnected = true,
                exnessAuthenticated = true
            )
        }
        logOrderSyncSummary("SNAPSHOT", _uiState.value.accountId, cleanPositions, snap.activeOrders, snap.syncedAtMs)
        persistOpenPositions(_uiState.value.accountId, cleanPositions)
        persistServerStatus()
    }

    private fun applyOrderResult(result: ExnessOrderResult) {
        val cleanPositions = result.openPositions?.let { ExnessOrderMapper.filterActiveOpenPositions(it) }
        val nowMs = System.currentTimeMillis()
        val hasFreshSnapshot = cleanPositions != null || result.activeOrders != null
        _uiState.update {
            it.copy(
                accountState = result.accountState ?: it.accountState,
                openPositions = cleanPositions ?: it.openPositions,
                activeOrders = result.activeOrders ?: it.activeOrders,
                statusBanner = ExnessSecretScrubber.scrub(result.message),
                statusIsError = !result.ok,
                lastSyncMs = nowMs,
                lastOrderSyncMs = if (hasFreshSnapshot) nowMs else it.lastOrderSyncMs,
                lastOrderSyncError = if (hasFreshSnapshot) null else it.lastOrderSyncError
            )
        }
        if (cleanPositions != null) {
            logOrderSyncSummary(
                "ORDER_${result.side.uppercase(Locale.US)}",
                _uiState.value.accountId,
                cleanPositions,
                result.activeOrders ?: _uiState.value.activeOrders,
                nowMs
            )
            persistOpenPositions(_uiState.value.accountId, cleanPositions)
        }
    }

    private fun logOrderSyncSummary(
        source: String,
        accountId: String,
        openPositions: List<ExnessPosition>,
        activeOrders: List<ExnessOrder>,
        tsMs: Long
    ) {
        val pendingCount = ExnessOrderMapper.filterActivePendingOrders(activeOrders).size
        val sltpCount = ExnessOrderMapper.filterActiveSltpOrders(activeOrders).size
        val sig = "$accountId|${openPositions.map { it.positionId }.sorted().joinToString(",")}|${activeOrders.map { it.orderId }.sorted().joinToString(",")}"
        val changed = sig != lastOrderLogSignature
        lastOrderLogSignature = sig
        runCatching {
            android.util.Log.i(
                "ExnessOrderSync",
                "$source acct=$accountId openPos=${openPositions.size} pending=$pendingCount sltp=$sltpCount rawOrders=${activeOrders.size} ts=$tsMs"
            )
        }
        if (changed) {
            logServiceEvent(
                "BROKER",
                "ORDER_SYNC",
                "$source acct=$accountId open=${openPositions.size} pending=$pendingCount sltp=$sltpCount"
            )
        }
    }

    private fun mergeTick(quote: ExnessQuote) {
        val key = quote.instrument.uppercase(Locale.US)
        val updated = _liveQuotes.value.toMutableMap().apply { put(key, quote) }
        _liveQuotes.value = updated
        _uiState.update { it.copy(quotesBySymbol = updated) }
    }

    private fun currentSubscribedInstruments(): List<String> {
        val available = directClient.currentInstruments()
        val bases = buildSet {
            addAll(DEFAULT_QUOTE_SYMBOLS)
            addAll(trackedOpenSymbols)
            if (activeChartSymbol.isNotBlank()) add(activeChartSymbol)
        }
        return bases.map { ExnessSymbolMapper.toExnessInstrument(it, available) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(25)
    }

    private fun syncWebSocketSubscriptions() {
        val ap = directClient.currentAccessPointUrl()
        if (ap.isNotBlank() && _uiState.value.isConnected) {
            wsClient.updateInstruments(currentSubscribedInstruments())
        }
    }

    private fun startPeriodicSync() {
        periodicSyncJob?.cancel()
        periodicSyncJob = scope.launch {
            while (_uiState.value.isConnected && _uiState.value.credentialsConfigured) {
                delay(PERIODIC_SYNC_MS)
                runCatching { refreshBalance() }
            }
        }
    }

    private fun appendHistory(
        signalId: String,
        operationId: String,
        strategyName: String,
        symbol: String,
        side: String,
        lotSize: Double,
        status: String,
        errorCode: String,
        reason: String
    ) {
        val entry = ExnessApiHistoryEntry(
            id = UUID.randomUUID().toString(),
            timestampEpochMs = System.currentTimeMillis(),
            signalId = signalId,
            operationId = operationId,
            strategyName = strategyName,
            symbol = symbol,
            side = side,
            lotSize = lotSize,
            status = status,
            errorCode = errorCode,
            reason = ExnessSecretScrubber.scrub(reason)
        )
        val next = (listOf(entry) + _uiState.value.history).take(200)
        settingsStore.saveHistory(next)
        _uiState.update { it.copy(history = next) }
    }

    private fun persistBrokerAccount(result: ExnessConnectionResult) {
        val dao = embeddedBackendDao ?: return
        val info = result.accountInfo ?: return
        scope.launch {
            runCatching {
                dao.upsertBrokerAccount(
                    BrokerAccountEntity(
                        accountId = info.accountId,
                        accountName = info.accountName,
                        currency = info.currency,
                        leverage = info.leverage,
                        tradeMode = info.tradeMode,
                        accountStatus = info.accountStatus,
                        executionMode = info.executionMode,
                        canTrade = info.canTrade,
                        gatewayHost = result.gatewayHost,
                        accessPointUrl = directClient.currentAccessPointUrl(),
                        balance = result.accountState.balance,
                        equity = result.accountState.equity,
                        usedMargin = result.accountState.usedMargin,
                        freeMargin = result.accountState.freeMargin,
                        unrealizedPnl = result.accountState.unrealizedPnl,
                        lastVerifiedAtMs = result.lastVerifiedAtMs
                    )
                )
            }
        }
    }

    private fun persistOpenPositions(accountId: String, positions: List<ExnessPosition>) {
        val dao = embeddedBackendDao ?: return
        scope.launch {
            runCatching {
                val entities = positions.map { p ->
                    OpenPositionCacheEntity(
                        positionId = p.positionId,
                        accountId = accountId,
                        instrument = p.instrument,
                        direction = p.direction,
                        volume = p.volume,
                        openPrice = p.openPrice,
                        currentPrice = p.currentPrice,
                        stopLossPrice = p.stopLossPrice,
                        takeProfitPrice = p.takeProfitPrice,
                        profit = p.profit,
                        state = p.state,
                        createTime = p.createTime,
                        comment = p.comment
                    )
                }
                dao.replaceOpenPositionsCache(entities)
            }
        }
    }

    private fun persistCredentialsMetadata(
        creds: ExnessCredentials,
        valid: Boolean,
        status: String,
        lastError: String
    ) {
        val dao = embeddedBackendDao ?: return
        scope.launch {
            runCatching {
                dao.upsertCredentialsMetadata(
                    CredentialsMetadataEntity(
                        credentialId = "exness_primary",
                        provider = "Exness",
                        label = "Primary Exness API Key",
                        accountId = creds.accountId,
                        maskedApiKeySuffix = creds.maskedApiKey(),
                        keyPairValid = valid,
                        status = status,
                        lastUsedAtEpochMs = System.currentTimeMillis(),
                        lastErrorMessage = ExnessSecretScrubber.scrub(lastError)
                    )
                )
            }
        }
    }

    private fun persistServerStatus() {
        val dao = embeddedBackendDao ?: return
        val st = _uiState.value
        scope.launch {
            runCatching {
                dao.upsertServerStatus(
                    ServerStatusEntity(
                        id = 1,
                        serverState = if (embeddedServer.isRunning.value) "RUNNING" else "STOPPED",
                        brokerState = when {
                            st.isConnected && st.exnessAuthenticated -> "CONNECTED"
                            st.isConnecting -> "RECONNECTING"
                            st.statusIsError -> "AUTH_ERROR"
                            else -> "DISCONNECTED"
                        },
                        engineState = if (st.autoTradingRunning) "RUNNING" else "STOPPED",
                        localAddress = EmbeddedExnessServer.DEFAULT_HOST,
                        port = EmbeddedExnessServer.DEFAULT_PORT,
                        lastHeartbeatEpochMs = System.currentTimeMillis(),
                        lastSuccessfulApiEpochMs = st.lastSyncMs,
                        lastError = if (st.statusIsError) ExnessSecretScrubber.scrub(st.statusBanner) else "",
                        openPositionsCount = st.openPositions.size
                    )
                )
            }
        }
    }

    private fun recordOrderIntent(
        key: String,
        instrument: String,
        side: String,
        volume: Double,
        sl: Double?,
        tp: Double?,
        comment: String
    ) {
        val dao = embeddedBackendDao ?: return
        scope.launch {
            runCatching {
                dao.upsertOrderIntent(
                    PendingOrderCacheEntity(
                        idempotencyKey = key,
                        accountId = _uiState.value.accountId,
                        instrument = instrument,
                        orderType = "market",
                        side = side.lowercase(Locale.US),
                        volume = ExnessDirectClient.formatDecimal(volume),
                        stopLossPrice = sl?.let { ExnessDirectClient.formatDecimal(it) }.orEmpty(),
                        takeProfitPrice = tp?.let { ExnessDirectClient.formatDecimal(it) }.orEmpty(),
                        status = "SUBMITTING",
                        comment = comment.take(31)
                    )
                )
            }
        }
    }

    private fun updateOrderIntent(key: String, result: ExnessOrderResult) {
        val dao = embeddedBackendDao ?: return
        scope.launch {
            runCatching {
                dao.updateOrderIntentStatus(
                    key = key,
                    status = result.status.uppercase(Locale.US),
                    brokerOrderId = result.positionId,
                    operationId = result.operationId,
                    errorCode = result.errorCode,
                    detailMessage = ExnessSecretScrubber.scrub(result.message)
                )
            }
        }
    }

    private fun logServiceEvent(source: String, eventType: String, message: String) {
        val dao = embeddedBackendDao ?: return
        scope.launch {
            runCatching {
                dao.insertServiceEvent(
                    ServiceEventEntity(
                        source = source,
                        eventType = eventType,
                        severity = if (eventType.contains("ERROR") || eventType.contains("FAIL")) "ERROR" else "INFO",
                        message = ExnessSecretScrubber.scrub(message)
                    )
                )
                dao.pruneServiceEvents()
            }
        }
    }

    private fun recordError(component: String, code: String, message: String) {
        val dao = embeddedBackendDao ?: return
        scope.launch {
            runCatching {
                dao.insertErrorLog(
                    ErrorLogEntity(
                        component = component,
                        errorCode = code,
                        message = ExnessSecretScrubber.scrub(message)
                    )
                )
                dao.pruneErrorLogs()
            }
        }
    }

    companion object {
        private const val PERIODIC_SYNC_MS = 3_000L
        val DEFAULT_QUOTE_SYMBOLS = listOf("XAUUSD", "BTCUSD", "ETHUSD", "EURUSD", "GBPUSD", "USDJPY")

        fun normalizeBaseSymbol(raw: String): String =
            raw.trim().uppercase(Locale.US).replace(Regex("[MCZ]$"), "")

        /**
         * Persists a signal ID as processed only when accepted by Exness or definitively rejected
         * by broker rules, so transient network/disconnect errors can be retried cleanly.
         */
        internal fun shouldPersistSignalAsProcessed(ok: Boolean, status: String): Boolean {
            if (ok) return true
            return status.trim().lowercase(Locale.US) in setOf("rejected", "accepted", "executed", "filled", "pending")
        }
    }
}
