package com.sidecandle.app.exnessapi

import android.content.Context
import com.example.BuildConfig
import com.sidecandle.app.auth.AuthSessionManager
import com.sidecandle.app.auth.BackendHealth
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
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Coordinates Side Candle <-> Python FastAPI Exness Gateway (zero broker keys on Android).
 * Only reports `isConnected = true` after the backend confirms real Exness authentication.
 */
class ExnessApiCoordinator(
    private val appContext: Context,
    private val settingsStore: ExnessSettingsStore,
    private val authSessionManager: AuthSessionManager? = null,
    private val backendClient: ExnessBackendClient = ExnessBackendClient(authSessionManager = authSessionManager)
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val executionMutex = Mutex()
    private val processedSignalIds = LinkedHashSet<String>()
    private var periodicSyncJob: Job? = null
    private var openPositionQuoteJob: Job? = null

    @Volatile
    private var trackedLocalOpenSymbols: Set<String> = emptySet()

    @Volatile
    private var activeChartSymbol: String = ""

    private val quotePollInFlight = AtomicBoolean(false)

    @Volatile
    private var lastUiQuotesSyncMs: Long = 0L

    private val _uiState = MutableStateFlow(ExnessApiUiState())
    val uiState: StateFlow<ExnessApiUiState> = _uiState.asStateFlow()

    private val _liveQuotes = MutableStateFlow<Map<String, ExnessQuote>>(emptyMap())
    val liveQuotes: StateFlow<Map<String, ExnessQuote>> = _liveQuotes.asStateFlow()

    private val quoteWsClient = ExnessQuoteWebSocketClient(
        authSessionManager = authSessionManager,
        onQuotesReceived = { quotes -> mergeStreamedQuotes(quotes) },
        onConnectionStateChanged = { /* REST poller checks isStreaming dynamically */ }
    )

    val isQuoteStreaming: StateFlow<Boolean>
        get() = quoteWsClient.isStreaming

    init {
        val (rawLoadedSettings, secretClearedOnLoad) = settingsStore.loadSettingsWithSanitization()
        var loadedSettings = rawLoadedSettings
        if (loadedSettings.backendBaseUrl.isBlank()) {
            val authUrl = authSessionManager?.currentBackendUrl().orEmpty().trim()
            val envUrl = BuildConfig.EXNESS_BACKEND_URL.trim()
            val candidate = authUrl.ifBlank { envUrl }
            if (candidate.isNotBlank() &&
                !candidate.contains("YOUR_CLOUD_RUN_BACKEND", ignoreCase = true) &&
                !ExnessSecretScrubber.looksLikeExnessCredential(candidate)
            ) {
                loadedSettings = loadedSettings.copy(backendBaseUrl = candidate)
                settingsStore.saveSettings(loadedSettings)
            }
        }
        processedSignalIds.addAll(settingsStore.loadProcessedSignalIds())
        val (dailyTrades, dailyLoss) = settingsStore.loadDailyCounters()
        val history = settingsStore.loadHistory()
        val isSignedIn = authSessionManager?.isFastApiAuthenticated() == true
        val userEmail = if (isSignedIn) authSessionManager.currentUserOrNull()?.email.orEmpty() else ""

        _uiState.value = ExnessApiUiState(
            settings = loadedSettings,
            signedInEmail = userEmail,
            isBackendSignedIn = isSignedIn,
            dailyTrades = dailyTrades,
            dailyLossUsd = dailyLoss,
            history = history,
            statusBanner = when {
                secretClearedOnLoad ->
                    "A pasted Exness API key was removed from this phone for your safety. Rotate it in Exness Key Management, deploy the FastAPI backend, and paste its https://... URL here."
                !isSignedIn -> "Sign in with your Side Candle FastAPI account so Exness requests are authenticated via JWT."
                loadedSettings.backendBaseUrl.isBlank() ->
                    "Deploy the FastAPI backend, then paste its https://... URL here and tap Connect."
                else -> "Ready to verify connection with Exness via ${loadedSettings.backendBaseUrl}."
            },
            statusIsError = secretClearedOnLoad
        )
    }

    fun refreshAuthState() {
        val isSignedIn = authSessionManager?.isFastApiAuthenticated() == true
        val userEmail = if (isSignedIn) authSessionManager.currentUserOrNull()?.email.orEmpty() else ""
        val authUrl = authSessionManager?.currentBackendUrl().orEmpty().trim()
        _uiState.update { curr ->
            val updatedSettings = if (curr.settings.backendBaseUrl.isBlank() && authUrl.isNotBlank()) {
                val s = curr.settings.copy(backendBaseUrl = authUrl)
                settingsStore.saveSettings(s)
                s
            } else {
                curr.settings
            }
            curr.copy(
                settings = updatedSettings,
                signedInEmail = userEmail,
                isBackendSignedIn = isSignedIn,
                isConnected = if (!isSignedIn) false else curr.isConnected,
                exnessAuthenticated = if (!isSignedIn) false else curr.exnessAuthenticated
            )
        }
        if (!isSignedIn) {
            stopOpenPositionQuotePoller()
        } else {
            ensureOpenPositionQuotePoller()
        }
    }

    suspend fun checkBackendHealth(urlOverride: String? = null): Result<BackendHealth> {
        val baseUrl = (urlOverride ?: _uiState.value.settings.backendBaseUrl).trim()
        val res = backendClient.checkHealth(baseUrl)
        res.onSuccess { health ->
            _uiState.update {
                it.copy(
                    isBackendHealthy = health.isHealthy,
                    backendHealthMessage = health.message,
                    latencyMs = health.latencyMs,
                    statusBanner = health.message,
                    statusIsError = !health.isHealthy
                )
            }
        }.onFailure { err ->
            val msg = ExnessSecretScrubber.scrub(err.message ?: "Health check failed.")
            _uiState.update {
                it.copy(
                    isBackendHealthy = false,
                    backendHealthMessage = msg,
                    statusBanner = msg,
                    statusIsError = true
                )
            }
        }
        return res
    }

    fun updateSettings(updated: ExnessApiSettings) {
        val current = _uiState.value.settings
        val candidateUrl = updated.backendBaseUrl.trim().trimEnd('/')
        val looksLikeSecret = ExnessSecretScrubber.looksLikeExnessCredential(candidateUrl)
        val safeUrl = if (looksLikeSecret) "" else candidateUrl
        val urlChanged = current.backendBaseUrl.trim() != safeUrl
        val normalized = updated.copy(
            backendBaseUrl = safeUrl,
            defaultLotSize = updated.defaultLotSize.coerceIn(0.01, 100.0),
            stopLossPoints = updated.stopLossPoints.coerceAtLeast(0.0),
            takeProfitPoints = updated.takeProfitPoints.coerceAtLeast(0.0),
            maxTradesPerDay = updated.maxTradesPerDay.coerceIn(1, 500),
            maxLossPerDayUsd = updated.maxLossPerDayUsd.coerceAtLeast(0.0)
        )
        settingsStore.saveSettings(normalized)
        _uiState.update {
            it.copy(
                settings = normalized,
                isConnected = if (urlChanged || looksLikeSecret) false else it.isConnected,
                exnessAuthenticated = if (urlChanged || looksLikeSecret) false else it.exnessAuthenticated,
                statusBanner = if (looksLikeSecret) {
                    "That looks like an Exness API key or secret, not a server URL. It was NOT saved on this phone—store keys strictly on your Cloud Run backend."
                } else {
                    it.statusBanner
                },
                statusIsError = if (looksLikeSecret) true else it.statusIsError
            )
        }
    }

    fun autoConnectIfConfigured() {
        refreshAuthState()
        val st = _uiState.value
        if (!st.isBackendSignedIn || st.settings.backendBaseUrl.isBlank()) return
        if (st.isConnected || st.isConnecting) return
        scope.launch { connectAccount() }
    }

    /** Calls POST /api/v1/exness/connect; sets connected=true ONLY if Exness confirms auth. */
    suspend fun connectAccount(urlOverride: String? = null): Result<ExnessConnectionResult> {
        refreshAuthState()
        val baseUrl = (urlOverride ?: _uiState.value.settings.backendBaseUrl).trim()
        val validationError = runCatching { ExnessBackendClient.validateBackendHttpsUrl(baseUrl) }
            .exceptionOrNull()
        if (validationError != null) {
            val msg = validationError.message ?: "Enter your deployed FastAPI HTTPS URL first."
            setErrorBanner(msg)
            return Result.failure(validationError)
        }
        _uiState.update {
            it.copy(
                isConnecting = true,
                statusBanner = "Verifying connection with FastAPI & Exness…",
                statusIsError = false
            )
        }

        val res = backendClient.connectAccount(baseUrl)
        res.onSuccess { conn ->
            val verified = conn.connected && conn.exnessAuthenticated
            _uiState.update {
                it.copy(
                    isConnecting = false,
                    isConnected = verified,
                    exnessAuthenticated = conn.exnessAuthenticated,
                    accountId = conn.accountId,
                    gatewayHost = conn.gatewayHost,
                    accessPointHost = conn.accessPointHost,
                    accountInfo = conn.accountInfo,
                    accountState = conn.accountState,
                    openPositions = conn.openPositions,
                    activeOrders = conn.activeOrders,
                    availableInstruments = conn.availableInstruments.ifEmpty { it.availableInstruments },
                    latencyMs = conn.latencyMs,
                    lastSyncMs = conn.lastVerifiedAtMs.takeIf { ts -> ts > 0L } ?: System.currentTimeMillis(),
                    statusBanner = conn.message.ifBlank {
                        if (verified) "Verified connected to Exness #${conn.accountId}." else "Exness rejected connection."
                    },
                    statusIsError = !verified
                )
            }
            appendHistory(
                strategy = "CONNECT",
                symbol = if (conn.accountId.isNotBlank()) "#${conn.accountId}" else "--",
                side = "INFO",
                lot = 0.0,
                status = if (verified) "CONFIRMED" else "ERROR",
                errorCode = conn.errorCode,
                reason = conn.message
            )
        }.onFailure { err ->
            val msg = ExnessSecretScrubber.scrub(err.message ?: "Connection failed.")
            _uiState.update {
                it.copy(
                    isConnecting = false,
                    isConnected = false,
                    exnessAuthenticated = false,
                    statusBanner = msg,
                    statusIsError = true
                )
            }
            appendHistory("CONNECT", "--", "INFO", 0.0, "ERROR", errorCode = (err as? ExnessBackendException)?.errorCode.orEmpty(), reason = msg)
            stopOpenPositionQuotePoller()
        }
        if (_uiState.value.isConnected && _uiState.value.exnessAuthenticated) {
            ensureOpenPositionQuotePoller()
        }
        return res
    }

    suspend fun refreshBalance(): Result<Unit> {
        val baseUrl = _uiState.value.settings.backendBaseUrl.trim()
        val res = backendClient.getBalance(baseUrl)
        return res.map { (state, positions, orders) ->
            _uiState.update {
                it.copy(
                    accountState = state,
                    openPositions = positions,
                    activeOrders = orders,
                    isConnected = true,
                    exnessAuthenticated = true,
                    lastSyncMs = System.currentTimeMillis()
                )
            }
        }.onFailure { err ->
            val msg = ExnessSecretScrubber.scrub(err.message ?: "Balance refresh failed.")
            setErrorBanner(msg)
        }
    }

    suspend fun refreshDealsHistory(): Result<List<ExnessDealItem>> {
        val baseUrl = _uiState.value.settings.backendBaseUrl.trim()
        if (baseUrl.isBlank() || !_uiState.value.isBackendSignedIn) {
            return Result.failure(IllegalStateException("Sign in and configure Exness backend URL first."))
        }
        _uiState.update { it.copy(isLoadingHistory = true) }
        val res = backendClient.getDeals(baseUrl, limit = 50)
        _uiState.update { st ->
            st.copy(
                isLoadingHistory = false,
                dealsHistory = res.getOrDefault(st.dealsHistory)
            )
        }
        res.onFailure { err -> setErrorBanner(ExnessSecretScrubber.scrub(err.message ?: "Failed to load deals.")) }
        return res
    }

    suspend fun refreshQuotes(symbols: List<String> = DEFAULT_QUOTE_SYMBOLS): Result<List<ExnessQuote>> {
        val state = _uiState.value
        val baseUrl = state.settings.backendBaseUrl.trim()
        if (baseUrl.isBlank() || !state.isBackendSignedIn) {
            return Result.failure(IllegalStateException("Sign in and configure Exness backend URL first."))
        }
        val mapped = symbols
            .plus(state.openPositions.map { it.instrument })
            .map { ExnessSymbolMapper.toExnessInstrument(it, state.availableInstruments) }
            .filter { it.isNotBlank() }
            .distinct()
            .take(20)
        if (mapped.isEmpty()) return Result.success(emptyList())
        val res = backendClient.getQuotes(baseUrl, mapped)
        res.onSuccess { quotes ->
            mergeStreamedQuotes(quotes)
        }
        return res
    }

    private fun mergeStreamedQuotes(quotes: List<ExnessQuote>) {
        if (quotes.isEmpty()) return
        val currentMap = _liveQuotes.value
        var nextMap: MutableMap<String, ExnessQuote>? = null
        for (q in quotes) {
            val upper = q.instrument.uppercase(Locale.US)
            val base = ExnessSymbolMapper.normalizeUiBase(q.instrument)
            val prev = currentMap[upper]
            if (prev == null || prev.bid != q.bid || prev.ask != q.ask) {
                val m = nextMap ?: currentMap.toMutableMap().also { nextMap = it }
                m[upper] = q
                m[base] = q
            }
        }
        val updated = nextMap ?: return
        // Hot path: ONLY publish to _liveQuotes so root app UI does NOT recompose on every tick!
        _liveQuotes.value = updated
        // Sync quotesBySymbol inside _uiState at most once every 2.5s for non-hot legacy consumers (e.g. Settings).
        val now = System.currentTimeMillis()
        if (now - lastUiQuotesSyncMs >= UI_QUOTES_SYNC_THROTTLE_MS) {
            lastUiQuotesSyncMs = now
            _uiState.update { curr -> curr.copy(quotesBySymbol = updated) }
        }
    }

    suspend fun refreshAll(symbols: List<String> = DEFAULT_QUOTE_SYMBOLS): Result<Unit> {
        refreshAuthState()
        val state = _uiState.value
        if (!state.isBackendSignedIn || state.settings.backendBaseUrl.isBlank()) {
            val msg = "Configure your FastAPI backend and sign in under Settings → Exness Connection."
            setErrorBanner(msg)
            return Result.failure(IllegalStateException(msg))
        }
        val balanceRes = refreshBalance()
        if (balanceRes.isFailure) return balanceRes
        refreshQuotes(symbols)
        refreshDealsHistory()
        return Result.success(Unit)
    }

    suspend fun runDiagnostics(urlOverride: String? = null): Result<ExnessDiagnostics> {
        refreshAuthState()
        val baseUrl = (urlOverride ?: _uiState.value.settings.backendBaseUrl).trim()
        val validationError = runCatching { ExnessBackendClient.validateBackendHttpsUrl(baseUrl) }
            .exceptionOrNull()
        if (validationError != null) {
            val msg = validationError.message ?: "Enter your deployed FastAPI HTTPS URL first."
            setErrorBanner(msg)
            return Result.failure(validationError)
        }
        _uiState.update {
            it.copy(
                isRunningDiagnostics = true,
                statusBanner = "Checking backend /health…",
                statusIsError = false
            )
        }

        // Stage 1: Always run public, unauthenticated GET /health first.
        val healthRes = backendClient.checkHealth(baseUrl)
        val health = healthRes.getOrElse { err ->
            val msg = ExnessSecretScrubber.scrub(err.message ?: "Backend /health check failed.")
            _uiState.update {
                it.copy(
                    isRunningDiagnostics = false,
                    isBackendHealthy = false,
                    backendHealthMessage = msg,
                    isConnected = false,
                    exnessAuthenticated = false,
                    statusBanner = msg,
                    statusIsError = true
                )
            }
            appendHistory("HEALTH", "--", "INFO", 0.0, "ERROR", reason = msg)
            return Result.failure(err)
        }

        if (!health.isHealthy) {
            val degradedMsg = health.message.ifBlank { "Backend degraded · DB: ${health.databaseStatus.ifBlank { "disconnected" }}" }
            _uiState.update {
                it.copy(
                    isRunningDiagnostics = false,
                    isBackendHealthy = false,
                    backendHealthMessage = degradedMsg,
                    latencyMs = health.latencyMs,
                    isConnected = false,
                    exnessAuthenticated = false,
                    statusBanner = degradedMsg,
                    statusIsError = true
                )
            }
            appendHistory("HEALTH", "--", "INFO", 0.0, "ERROR", reason = degradedMsg)
            return Result.failure(IllegalStateException(degradedMsg))
        }

        _uiState.update {
            it.copy(
                isBackendHealthy = true,
                backendHealthMessage = health.message,
                latencyMs = health.latencyMs
            )
        }
        appendHistory("HEALTH", "--", "INFO", 0.0, "CONFIRMED", reason = health.message)

        // Stage 2: Only run authenticated Exness diagnostics when a FastAPI JWT session is active.
        if (!_uiState.value.isBackendSignedIn) {
            val infoMsg = "${health.message} · Sign in with your Side Candle account to run Exness diagnostics."
            _uiState.update {
                it.copy(
                    isRunningDiagnostics = false,
                    statusBanner = infoMsg,
                    statusIsError = false
                )
            }
            return Result.failure(IllegalStateException(infoMsg))
        }

        val res = backendClient.runDiagnostics(baseUrl)
        res.onSuccess { diag ->
            _uiState.update {
                it.copy(
                    isRunningDiagnostics = false,
                    diagnostics = diag,
                    isConnected = diag.ok,
                    exnessAuthenticated = diag.exnessAuthOk,
                    statusBanner = diag.message.ifBlank { if (diag.ok) "Diagnostics passed." else "Diagnostics reported errors." },
                    statusIsError = !diag.ok
                )
            }
        }.onFailure { err ->
            val msg = ExnessSecretScrubber.scrub(err.message ?: "Diagnostics failed.")
            _uiState.update {
                it.copy(isRunningDiagnostics = false, statusBanner = msg, statusIsError = true)
            }
        }
        return res
    }

    suspend fun startAutoTrading(): Result<Unit> {
        if (!_uiState.value.isConnected || !_uiState.value.exnessAuthenticated) {
            val conn = connectAccount()
            if (conn.isFailure || conn.getOrNull()?.connected != true) {
                val msg = conn.getOrNull()?.message ?: conn.exceptionOrNull()?.message ?: "Exness connection not verified."
                return Result.failure(IllegalStateException(msg))
            }
        }
        val info = _uiState.value.accountInfo
        if (info != null && !info.canTrade) {
            val msg = "Account trading disabled (${info.accountStatus}/${info.tradeMode})."
            setErrorBanner(msg)
            return Result.failure(IllegalStateException(msg))
        }
        _uiState.update {
            it.copy(
                autoTradingRunning = true,
                statusBanner = "Auto-trading ACTIVE via FastAPI · #${it.accountId}",
                statusIsError = false
            )
        }
        ExnessApiService.startSafely(appContext)
        startPeriodicSync()
        appendHistory("ENGINE", "--", "INFO", 0.0, "INFO", reason = "Auto-trading started via FastAPI backend.")
        return Result.success(Unit)
    }

    fun stopAutoTrading(reason: String, notifyAlert: Boolean) {
        val wasRunning = _uiState.value.autoTradingRunning
        _uiState.update {
            it.copy(
                autoTradingRunning = false,
                statusBanner = ExnessSecretScrubber.scrub(reason),
                statusIsError = notifyAlert
            )
        }
        periodicSyncJob?.cancel()
        periodicSyncJob = null
        ExnessApiService.stopSafely(appContext)
        if (wasRunning || notifyAlert) {
            appendHistory("ENGINE", "--", "INFO", 0.0, if (notifyAlert) "ERROR" else "INFO", reason = reason)
        }
        if (notifyAlert) {
            ExnessApiService.postAlertNotification(appContext, "Exness Auto-Trading Paused", reason)
        }
    }

    fun enqueueSignal(signal: ExnessApiSignal, bypassAutoRunningCheck: Boolean = false) {
        scope.launch { processSignalInternal(signal, bypassAutoRunningCheck) }
    }

    suspend fun placeMarketOrder(
        side: String,
        symbol: String,
        lotSize: Double,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        comment: String = "SideCandle"
    ): Result<ExnessOrderResult> = executionMutex.withLock {
        val state = _uiState.value
        val baseUrl = state.settings.backendBaseUrl.trim()
        if (!state.isBackendSignedIn || baseUrl.isBlank() || !state.isConnected || !state.exnessAuthenticated) {
            val msg = "Exness API is disconnected. Open Settings → Exness Connection before placing orders."
            setErrorBanner(msg)
            return@withLock Result.failure(IllegalStateException(msg))
        }
        val sideUpper = side.trim().uppercase(Locale.US)
        if (sideUpper != "BUY" && sideUpper != "SELL") {
            return@withLock Result.failure(IllegalArgumentException("Invalid order side: $side"))
        }
        if (lotSize <= 0.0) {
            return@withLock Result.failure(IllegalArgumentException("Lot size must be greater than 0."))
        }
        val mappedInstrument = ExnessSymbolMapper.toExnessInstrument(symbol, state.availableInstruments)
        if (mappedInstrument.isBlank()) {
            return@withLock Result.failure(IllegalArgumentException("Invalid instrument symbol: $symbol"))
        }
        val idempKey = ExnessIdempotencyKey.generate("ord")
        _uiState.update { it.copy(isSubmittingOrder = true) }
        val res = backendClient.placeOrder(
            baseUrl = baseUrl,
            side = sideUpper.lowercase(Locale.US),
            instrument = mappedInstrument,
            volume = lotSize,
            stopLossPrice = stopLossPrice?.takeIf { it > 0.0 },
            takeProfitPrice = takeProfitPrice?.takeIf { it > 0.0 },
            comment = comment,
            idempotencyKey = idempKey
        )
        res.onSuccess { out ->
            val confirmed = out.ok && out.status.equals("confirmed", ignoreCase = true)
            val newTrades = if (confirmed) _uiState.value.dailyTrades + 1 else _uiState.value.dailyTrades
            if (confirmed) settingsStore.saveDailyCounters(newTrades, _uiState.value.dailyLossUsd)
            _uiState.update { st ->
                st.copy(
                    isSubmittingOrder = false,
                    dailyTrades = newTrades,
                    accountState = out.accountState ?: st.accountState,
                    openPositions = out.openPositions ?: st.openPositions,
                    activeOrders = out.activeOrders ?: st.activeOrders,
                    statusBanner = out.message,
                    statusIsError = !out.ok
                )
            }
            appendHistory(
                strategy = comment.ifBlank { "MANUAL" },
                symbol = out.instrument.ifBlank { mappedInstrument },
                side = sideUpper,
                lot = lotSize,
                status = out.status.uppercase(Locale.US),
                operationId = out.positionId.ifBlank { out.operationId },
                errorCode = out.errorCode,
                reason = out.message
            )
            if (out.ok) {
                refreshQuotes(listOf(mappedInstrument))
                ensureOpenPositionQuotePoller()
                refreshDealsHistory()
            }
        }.onFailure { err ->
            val msg = ExnessSecretScrubber.scrub(err.message ?: "Order failed.")
            _uiState.update { it.copy(isSubmittingOrder = false, statusBanner = msg, statusIsError = true) }
            appendHistory(
                strategy = comment.ifBlank { "MANUAL" },
                symbol = mappedInstrument,
                side = sideUpper,
                lot = lotSize,
                status = "ERROR",
                errorCode = (err as? ExnessBackendException)?.errorCode.orEmpty(),
                reason = msg
            )
        }
        if (res.isSuccess && res.getOrNull()?.ok == false) {
            val out = res.getOrThrow()
            Result.failure(ExnessBackendException(400, out.errorCode, out.message.ifBlank { "Order rejected by Exness." }))
        } else {
            res
        }
    }

    suspend fun closePositionSuspend(
        positionId: String,
        volume: Double? = null,
        instrumentLabel: String = ""
    ): Result<ExnessOrderResult> = executionMutex.withLock {
        val state = _uiState.value
        val baseUrl = state.settings.backendBaseUrl.trim()
        if (!state.isBackendSignedIn || baseUrl.isBlank() || !state.isConnected || !state.exnessAuthenticated) {
            val msg = "Exness API is disconnected. Cannot close position #$positionId."
            setErrorBanner(msg)
            return@withLock Result.failure(IllegalStateException(msg))
        }
        _uiState.update { it.copy(isSubmittingOrder = true) }
        val idempKey = ExnessIdempotencyKey.generate("cls")
        val res = backendClient.closePosition(baseUrl, positionId, volume = volume, idempotencyKey = idempKey)
        res.onSuccess { out ->
            _uiState.update { st ->
                st.copy(
                    isSubmittingOrder = false,
                    accountState = out.accountState ?: st.accountState,
                    openPositions = out.openPositions ?: st.openPositions,
                    activeOrders = out.activeOrders ?: st.activeOrders,
                    statusBanner = out.message,
                    statusIsError = !out.ok
                )
            }
            appendHistory(
                strategy = if (volume != null) "PARTIAL_CLOSE" else "CLOSE",
                symbol = instrumentLabel.ifBlank { out.instrument },
                side = "CLOSE",
                lot = volume ?: 0.0,
                status = out.status.uppercase(Locale.US),
                operationId = out.operationId.ifBlank { positionId },
                errorCode = out.errorCode,
                reason = out.message
            )
            if (out.ok) {
                refreshDealsHistory()
            }
        }.onFailure { err ->
            val msg = ExnessSecretScrubber.scrub(err.message ?: "Close position failed.")
            _uiState.update { it.copy(isSubmittingOrder = false, statusBanner = msg, statusIsError = true) }
            appendHistory("CLOSE", instrumentLabel, "CLOSE", volume ?: 0.0, "ERROR", operationId = positionId, reason = msg)
        }
        if (res.isSuccess && res.getOrNull()?.ok == false) {
            val out = res.getOrThrow()
            Result.failure(ExnessBackendException(400, out.errorCode, out.message.ifBlank { "Close rejected by Exness." }))
        } else {
            res
        }
    }

    suspend fun modifyPositionSlTp(
        positionId: String,
        stopLossPrice: Double?,
        takeProfitPrice: Double?,
        instrumentLabel: String = ""
    ): Result<ExnessOrderResult> = executionMutex.withLock {
        val state = _uiState.value
        val baseUrl = state.settings.backendBaseUrl.trim()
        if (!state.isBackendSignedIn || baseUrl.isBlank() || !state.isConnected || !state.exnessAuthenticated) {
            val msg = "Exness API is disconnected. Cannot modify SL/TP for #$positionId."
            setErrorBanner(msg)
            return@withLock Result.failure(IllegalStateException(msg))
        }
        _uiState.update { it.copy(isSubmittingOrder = true) }
        val idempKey = ExnessIdempotencyKey.generate("mod")
        val res = backendClient.modifyPositionSlTp(
            baseUrl = baseUrl,
            positionId = positionId,
            stopLossPrice = stopLossPrice,
            takeProfitPrice = takeProfitPrice,
            idempotencyKey = idempKey
        )
        res.onSuccess { out ->
            _uiState.update { st ->
                st.copy(
                    isSubmittingOrder = false,
                    accountState = out.accountState ?: st.accountState,
                    openPositions = out.openPositions ?: st.openPositions,
                    activeOrders = out.activeOrders ?: st.activeOrders,
                    statusBanner = out.message,
                    statusIsError = !out.ok
                )
            }
            appendHistory(
                strategy = "MODIFY_SLTP",
                symbol = instrumentLabel.ifBlank { out.instrument },
                side = "MODIFY",
                lot = 0.0,
                status = out.status.uppercase(Locale.US),
                operationId = out.operationId.ifBlank { positionId },
                errorCode = out.errorCode,
                reason = out.message
            )
        }.onFailure { err ->
            val msg = ExnessSecretScrubber.scrub(err.message ?: "Modify SL/TP failed.")
            _uiState.update { it.copy(isSubmittingOrder = false, statusBanner = msg, statusIsError = true) }
            appendHistory("MODIFY_SLTP", instrumentLabel, "MODIFY", 0.0, "ERROR", operationId = positionId, reason = msg)
        }
        if (res.isSuccess && res.getOrNull()?.ok == false) {
            val out = res.getOrThrow()
            Result.failure(ExnessBackendException(400, out.errorCode, out.message.ifBlank { "Modify SL/TP rejected by Exness." }))
        } else {
            res
        }
    }

    fun closePosition(position: ExnessPosition, volume: Double? = null) {
        scope.launch {
            closePositionSuspend(
                positionId = position.positionId,
                volume = volume,
                instrumentLabel = position.instrument
            )
        }
    }

    fun clearHistory() {
        settingsStore.clearHistory()
        _uiState.update { it.copy(history = emptyList()) }
    }

    private suspend fun processSignalInternal(signal: ExnessApiSignal, bypassAutoRunningCheck: Boolean) {
        executionMutex.withLock {
            val state = _uiState.value
            val settings = state.settings
            val sideUpper = signal.side.trim().uppercase(Locale.US)
            if (sideUpper != "BUY" && sideUpper != "SELL") return@withLock
            if (!bypassAutoRunningCheck && !state.autoTradingRunning) return@withLock

            if (!state.isConnected || !state.exnessAuthenticated) {
                appendHistory(signal.strategyName, signal.symbol, sideUpper, signal.lotSize, "REJECTED", signalId = signal.signalId, reason = "Not verified connected to Exness.")
                return@withLock
            }
            if (processedSignalIds.contains(signal.signalId)) {
                appendHistory(signal.strategyName, signal.symbol, sideUpper, signal.lotSize, "REJECTED", signalId = signal.signalId, reason = "Duplicate signal skipped.")
                return@withLock
            }
            val allowed = settings.allowedSymbolsSet()
            val reqSym = signal.symbol.trim().uppercase(Locale.US)
            if (allowed.isNotEmpty() && allowed.none { it == reqSym || reqSym.startsWith(it) }) {
                appendHistory(signal.strategyName, reqSym, sideUpper, signal.lotSize, "REJECTED", signalId = signal.signalId, reason = "Symbol not in allowed list.")
                return@withLock
            }
            if (state.dailyTrades >= settings.maxTradesPerDay) {
                stopAutoTrading("Max trades/day reached (${state.dailyTrades}/${settings.maxTradesPerDay}).", notifyAlert = true)
                return@withLock
            }
            if (settings.maxLossPerDayUsd > 0.0 && state.dailyLossUsd >= settings.maxLossPerDayUsd) {
                stopAutoTrading("Max daily loss reached.", notifyAlert = true)
                return@withLock
            }
            if (settings.oneOpenPerSymbol && state.openPositions.any {
                    normalizeBaseSymbol(it.instrument) == normalizeBaseSymbol(reqSym)
                }
            ) {
                appendHistory(signal.strategyName, reqSym, sideUpper, signal.lotSize, "REJECTED", signalId = signal.signalId, reason = "Open position already exists on $reqSym.")
                return@withLock
            }

            processedSignalIds.add(signal.signalId)
            settingsStore.saveProcessedSignalIds(processedSignalIds)
            val idempKey = ExnessIdempotencyKey.generate("ord")

            _uiState.update { it.copy(isSubmittingOrder = true) }
            val res = backendClient.placeOrder(
                baseUrl = settings.backendBaseUrl,
                side = sideUpper.lowercase(Locale.US),
                instrument = reqSym,
                volume = signal.lotSize,
                stopLossPrice = signal.stopLossPrice,
                takeProfitPrice = signal.takeProfitPrice,
                comment = "SC:${signal.strategyName.take(20)}",
                idempotencyKey = idempKey
            )
            res.onSuccess { out ->
                val confirmed = out.ok && out.status.equals("confirmed", ignoreCase = true)
                val newTrades = if (confirmed) _uiState.value.dailyTrades + 1 else _uiState.value.dailyTrades
                if (confirmed) settingsStore.saveDailyCounters(newTrades, _uiState.value.dailyLossUsd)
                _uiState.update { st ->
                    st.copy(
                        isSubmittingOrder = false,
                        dailyTrades = newTrades,
                        accountState = out.accountState ?: st.accountState,
                        openPositions = out.openPositions ?: st.openPositions,
                        activeOrders = out.activeOrders ?: st.activeOrders,
                        statusBanner = out.message,
                        statusIsError = !out.ok
                    )
                }
                appendHistory(
                    strategy = signal.strategyName,
                    symbol = out.instrument.ifBlank { reqSym },
                    side = sideUpper,
                    lot = signal.lotSize,
                    status = out.status.uppercase(Locale.US),
                    operationId = out.operationId,
                    errorCode = out.errorCode,
                    signalId = signal.signalId,
                    reason = out.message
                )
            }.onFailure { err ->
                val msg = ExnessSecretScrubber.scrub(err.message ?: "Order failed.")
                _uiState.update { it.copy(isSubmittingOrder = false, statusBanner = msg, statusIsError = true) }
                appendHistory(
                    strategy = signal.strategyName,
                    symbol = reqSym,
                    side = sideUpper,
                    lot = signal.lotSize,
                    status = "ERROR",
                    errorCode = (err as? ExnessBackendException)?.errorCode.orEmpty(),
                    signalId = signal.signalId,
                    reason = msg
                )
                ExnessApiService.postAlertNotification(appContext, "Exness Order Error", msg)
            }
        }
    }

    fun updateActiveChartSymbol(symbol: String) {
        val cleaned = symbol.trim().uppercase(Locale.US)
        if (cleaned == activeChartSymbol) return
        activeChartSymbol = cleaned
        ensureOpenPositionQuotePoller()
    }

    fun updateTrackedOpenSymbols(symbols: Set<String>) {
        trackedLocalOpenSymbols = symbols
            .map { it.trim().uppercase(Locale.US) }
            .filter { it.isNotBlank() }
            .toSet()
        ensureOpenPositionQuotePoller()
    }

    private fun activeOpenQuoteSymbols(): List<String> {
        val state = _uiState.value
        val remote = state.openPositions.map { it.instrument.trim().uppercase(Locale.US) }
        val activeList = if (activeChartSymbol.isNotBlank()) listOf(activeChartSymbol) else emptyList()
        return (activeList + remote + trackedLocalOpenSymbols)
            .filter { it.isNotBlank() }
            .distinct()
    }

    private fun ensureOpenPositionQuotePoller() {
        val st = _uiState.value
        val symbols = activeOpenQuoteSymbols()
        val canStream = st.isBackendSignedIn &&
            st.isConnected &&
            st.exnessAuthenticated &&
            st.settings.backendBaseUrl.isNotBlank() &&
            symbols.isNotEmpty()
        if (!canStream) {
            stopOpenPositionQuotePoller()
            return
        }
        val mapped = symbols
            .map { ExnessSymbolMapper.toExnessInstrument(it, st.availableInstruments) }
            .filter { it.isNotBlank() }
            .toSet()
        quoteWsClient.updateSubscription(st.settings.backendBaseUrl, mapped)

        if (openPositionQuoteJob?.isActive == true) return
        openPositionQuoteJob = scope.launch {
            while (true) {
                val curr = _uiState.value
                val currentSyms = activeOpenQuoteSymbols()
                if (!curr.isBackendSignedIn || !curr.isConnected || !curr.exnessAuthenticated || currentSyms.isEmpty()) {
                    break
                }
                val startMs = System.currentTimeMillis()
                // Fallback to non-overlapping fast REST quote fetch only while the WS stream is inactive.
                if (!quoteWsClient.isStreaming.value && quotePollInFlight.compareAndSet(false, true)) {
                    try {
                        refreshQuotes(currentSyms)
                    } finally {
                        quotePollInFlight.set(false)
                    }
                }
                val elapsed = System.currentTimeMillis() - startMs
                delay((OPEN_POSITION_QUOTE_POLL_MS - elapsed).coerceAtLeast(80L))
            }
        }
    }

    private fun stopOpenPositionQuotePoller() {
        quoteWsClient.disconnect()
        openPositionQuoteJob?.cancel()
        openPositionQuoteJob = null
    }

    private fun startPeriodicSync() {
        periodicSyncJob?.cancel()
        periodicSyncJob = scope.launch {
            while (_uiState.value.autoTradingRunning) {
                delay(20_000L)
                if (_uiState.value.isConnected) {
                    refreshBalance()
                    refreshQuotes()
                }
            }
        }
    }

    private fun setErrorBanner(message: String) {
        _uiState.update {
            it.copy(statusBanner = ExnessSecretScrubber.scrub(message), statusIsError = true)
        }
    }

    private fun appendHistory(
        strategy: String,
        symbol: String,
        side: String,
        lot: Double,
        status: String,
        operationId: String = "",
        errorCode: String = "",
        signalId: String = "",
        reason: String
    ) {
        val entry = ExnessApiHistoryEntry(
            id = UUID.randomUUID().toString(),
            timestampEpochMs = System.currentTimeMillis(),
            signalId = signalId.ifBlank { "sys_${System.currentTimeMillis()}" },
            operationId = operationId,
            strategyName = strategy,
            symbol = symbol,
            side = side,
            lotSize = lot,
            status = status,
            errorCode = errorCode,
            reason = ExnessSecretScrubber.scrub(reason)
        )
        val updated = (listOf(entry) + _uiState.value.history).take(250)
        settingsStore.saveHistory(updated)
        _uiState.update { it.copy(history = updated) }
    }

    companion object {
        const val OPEN_POSITION_QUOTE_POLL_MS = 350L
        private const val UI_QUOTES_SYNC_THROTTLE_MS = 2_500L
        val DEFAULT_QUOTE_SYMBOLS = listOf("XAUUSD", "BTCUSD", "ETHUSD", "EURUSD", "GBPUSD", "USDJPY")

        fun normalizeBaseSymbol(raw: String): String =
            raw.trim().uppercase(Locale.US).replace(Regex("[MCZ]$"), "")
    }
}
