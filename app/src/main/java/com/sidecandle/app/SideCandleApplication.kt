package com.sidecandle.app

import android.app.Application
import android.content.Context
import com.sidecandle.app.alerts.AlertRuntimeCoordinator
import com.sidecandle.app.auth.AuthApiClient
import com.sidecandle.app.auth.AuthSessionManager
import com.sidecandle.app.auth.AuthTokenStore
import com.sidecandle.app.autobotrun.AutoBotRunController
import com.sidecandle.app.bridge.BotSignalIdGenerator
import com.sidecandle.app.bridge.ExnessDemoBridgePrefs
import com.sidecandle.app.bridge.LiveSignalDispatcher
import com.sidecandle.app.broker.AutoTradingOrchestrator
import com.sidecandle.app.broker.InstrumentSymbolResolver
import com.sidecandle.app.customstrategy.CustomStrategyRuntimeCoordinator
import com.sidecandle.app.customstrategy.IsolatedSandboxClient
import com.sidecandle.app.customstrategy.StrategyDefaults
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.data.prefs.SideCandlePreferencesRepository
import com.sidecandle.app.db.SideCandleDatabase
import com.sidecandle.app.domain.LogLevel
import com.sidecandle.app.ematrendline.EmaTrendlineCoordinator
import com.sidecandle.app.ematrendline.EmaTrendlinePersistence
import com.sidecandle.app.execution.SideCandleBrokerController
import com.sidecandle.app.exnessapi.ExnessApiCoordinator
import com.sidecandle.app.exnessapi.ExnessApiSignal
import com.sidecandle.app.exnessapi.ExnessSettingsStore
import com.sidecandle.app.exnessapi.ExnessTradingRepository
import com.sidecandle.app.hedgebot.BrokerAccountMarginMode
import com.sidecandle.app.hedgebot.HedgeBotCoordinator
import com.sidecandle.app.hedgebot.HedgeBotPreferencesStore
import com.sidecandle.app.marketdata.BotMultiStreamResolver
import com.sidecandle.app.marketdata.ChartMarketMonitorService
import com.sidecandle.app.marketdata.ChartTimeframe
import com.sidecandle.app.marketdata.InAppChartStrategyEngine
import com.sidecandle.app.marketdata.LiveQuoteTick
import com.sidecandle.app.marketdata.MarketDataEngine
import com.sidecandle.app.analytics.TradeSnapshotRecorder
import com.sidecandle.app.reliability.BrokerHeartbeatMonitor
import com.sidecandle.app.reliability.WebhookAlertDispatcher
import com.sidecandle.app.risk.RiskManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class SideCandleContainer(application: Application) {
    private val containerScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val appScope: CoroutineScope get() = containerScope

    // Latest live ticks cache populated directly by the existing MarketDataEngine
    private val latestTicksBySymbol = ConcurrentHashMap<String, LiveQuoteTick>()

    val database: SideCandleDatabase = SideCandleDatabase.getInstance(application)
    val repository: SideCandleRepository = SideCandleRepository(
        chartConfigDao = database.chartConfigDao(),
        strategyDao = database.strategyDao(),
        tradeHistoryDao = database.tradeHistoryDao(),
        automationLogDao = database.automationLogDao(),
        liveActivityLogDao = database.liveActivityLogDao(),
        tradingAlertDao = database.tradingAlertDao(),
        customStrategyDao = database.customStrategyDao(),
        recordedCandleDao = database.recordedCandleDao(),
        backtestReportDao = database.backtestReportDao(),
        paperTradeDao = database.paperTradeDao(),
        customStrategyLogDao = database.customStrategyLogDao(),
        brokerSignalDao = database.brokerSignalDao(),
        brokerPositionDao = database.brokerPositionDao(),
        marketInstrumentDao = database.marketInstrumentDao(),
        cachedCandleDao = database.cachedCandleDao(),
        chartDrawingDao = database.chartDrawingDao(),
        diagnosticLogDao = database.monitoringDiagnosticLogDao(),
        botVersionDao = database.botVersionDao(),
        tradeSnapshotDao = database.tradeSnapshotDao(),
        hedgeBasketDao = database.hedgeBasketDao()
    )
    val preferences: SideCandlePreferencesRepository = SideCandlePreferencesRepository(application)
    val riskManager: RiskManager = RiskManager()
    val brokerController: SideCandleBrokerController = SideCandleBrokerController()

    val marketDataEngine: MarketDataEngine = MarketDataEngine(
        repository = repository,
        preferences = preferences
    )

    val alertCoordinator: AlertRuntimeCoordinator = AlertRuntimeCoordinator(
        context = application.applicationContext,
        repository = repository,
        preferences = preferences
    )

    val sandboxClient: IsolatedSandboxClient = IsolatedSandboxClient(application.applicationContext)
    val tradeSnapshotRecorder: TradeSnapshotRecorder = TradeSnapshotRecorder(
        repository = repository,
        candlesProvider = { symbol ->
            val snap = marketDataEngine.snapshot.value
            val bars = if (InstrumentSymbolResolver.isSameInstrument(snap.symbol, symbol)) {
                snap.candles
            } else {
                emptyList()
            }
            snap.timeframe.code to bars
        }
    )
    val webhookDispatcher: WebhookAlertDispatcher = WebhookAlertDispatcher(
        prefsProvider = { preferences.getWebhookPreferencesSnapshot() }
    )
    val heartbeatMonitor: BrokerHeartbeatMonitor = BrokerHeartbeatMonitor(
        scope = containerScope,
        backendUrlProvider = { cachedBackendUrl },
        onBridgeDisconnected = { reason, failures ->
            val title = "MT5 Bridge Disconnected — Auto-trading paused"
            val detail = "Failed $failures consecutive pings ($reason). Auto-trading paused safely."
            preferences.updateAutoTradingConfig { it.copy(autoTradingEnabled = false) }
            alertCoordinator.onBridgeWarning(title = title, reason = detail)
            repository.appendDiagnosticLog(
                category = "BROKER",
                severity = "ERROR",
                symbol = "EXNESS",
                timeframe = "--",
                providerId = "HEARTBEAT",
                message = "$title — $detail"
            )
            webhookDispatcher.dispatchErrorAlert(title, detail)
        },
        onBridgeRecovered = { latencyMs ->
            repository.appendDiagnosticLog(
                category = "BROKER",
                severity = "INFO",
                symbol = "EXNESS",
                timeframe = "--",
                providerId = "HEARTBEAT",
                message = "Broker bridge reconnected cleanly (${latencyMs}ms)."
            )
        }
    )

    @Volatile
    private var cachedBackendUrl: String = ""

    @Volatile
    private var cachedPrefsRealConfirmed: Boolean = false

    @Volatile
    private var cachedBridgePrefs: ExnessDemoBridgePrefs = ExnessDemoBridgePrefs()

    val authTokenStore: AuthTokenStore = AuthTokenStore(application.applicationContext)
    val authApiClient: AuthApiClient = AuthApiClient()
    val authSessionManager: AuthSessionManager = AuthSessionManager(
        tokenStore = authTokenStore,
        apiClient = authApiClient
    )

    val exnessSettingsStore: ExnessSettingsStore = ExnessSettingsStore(application.applicationContext)
    val exnessApiCoordinator: ExnessApiCoordinator = ExnessApiCoordinator(
        appContext = application.applicationContext,
        settingsStore = exnessSettingsStore,
        authSessionManager = authSessionManager,
        embeddedBackendDao = database.embeddedBackendDao()
    )
    val exnessTradingRepository: ExnessTradingRepository = ExnessTradingRepository(exnessApiCoordinator)

    val liveSignalDispatcher: LiveSignalDispatcher by lazy {
        LiveSignalDispatcher(
            prefsProvider = { cachedBridgePrefs },
            userIdProvider = { authSessionManager.currentUserOrNull()?.userId }
        )
    }

    val customStrategyCoordinator: CustomStrategyRuntimeCoordinator = CustomStrategyRuntimeCoordinator(
        repository = repository,
        preferences = preferences,
        riskManager = riskManager,
        alertCoordinator = alertCoordinator,
        sandboxClient = sandboxClient
    )

    val emaTrendlinePersistence: EmaTrendlinePersistence = EmaTrendlinePersistence(application.applicationContext)
    val emaTrendlineCoordinator: EmaTrendlineCoordinator = EmaTrendlineCoordinator(
        persistence = emaTrendlinePersistence,
        scope = containerScope,
        accountEquityProvider = {
            exnessTradingRepository.state.value.accountState.equityDouble.takeIf { it > 0.0 }
                ?: exnessTradingRepository.state.value.accountState.balanceDouble
        },
        onPaperTradeRealized = { /* Paper wallet removed — Exness tracks realized P&L natively. */ }
    )

    val hedgeBotStore: HedgeBotPreferencesStore = HedgeBotPreferencesStore(application.applicationContext)
    val hedgeBotCoordinator: HedgeBotCoordinator by lazy {
        HedgeBotCoordinator(
            scope = containerScope,
            store = hedgeBotStore,
            repository = repository,
            orchestrator = autoTradingOrchestrator,
            alertCoordinator = alertCoordinator,
            isLiveModeProvider = {
                autoTradingOrchestrator.accountSnapshot.value.accountMode == com.sidecandle.app.domain.AccountMode.REAL &&
                    cachedPrefsRealConfirmed
            },
            marginModeProvider = { BrokerAccountMarginMode.HEDGING },
            otherBotMagicProvider = { setOf(20260501) }
        )
    }

    val autoBotRunController: AutoBotRunController by lazy {
        AutoBotRunController(
            scope = containerScope,
            repository = repository,
            preferences = preferences,
            marketDataEngine = marketDataEngine,
            customStrategyCoordinator = customStrategyCoordinator,
            emaTrendlineCoordinator = emaTrendlineCoordinator,
            alertCoordinator = alertCoordinator,
            hedgeBotCoordinator = hedgeBotCoordinator,
            onEnsureMonitoringRunning = {
                strategyMonitorEngine.startMonitoring()
                ChartMarketMonitorService.startSafely(
                    context = application.applicationContext,
                    fromBoot = false,
                    activeBotsCount = 1
                )
            }
        )
    }

    val autoTradingOrchestrator: AutoTradingOrchestrator = AutoTradingOrchestrator(
        context = application.applicationContext,
        repository = repository,
        preferences = preferences,
        riskManager = riskManager,
        liveQuoteLookup = { requestedSymbol ->
            val snap = marketDataEngine.snapshot.value
            val latest = snap.latestQuote
            if (latest != null && InstrumentSymbolResolver.isSameInstrument(snap.symbol, requestedSymbol)) {
                latest
            } else {
                latestTicksBySymbol[InstrumentSymbolResolver.toCanonicalChartSymbol(requestedSymbol)]
            }
        },
        marketSnapshotProvider = { marketDataEngine.snapshot.value },
        isMarketFeedHealthy = { marketDataEngine.snapshot.value.feedHealth.isHealthy() }
    ).also { orchestrator ->
        orchestrator.attachExnessRepository(exnessTradingRepository)
        alertCoordinator.onTradingSignalPersisted = { alert ->
            orchestrator.onTradingAlertPersistedSuspend(alert)
        }
        customStrategyCoordinator.accountBalanceProvider = {
            exnessTradingRepository.state.value.accountState.balanceDouble
        }
        customStrategyCoordinator.openPositionsProvider = { symbolFilter ->
            exnessTradingRepository.state.value.openPositions
                .filter { pos ->
                    symbolFilter.isNullOrBlank() ||
                        InstrumentSymbolResolver.isSameInstrument(pos.instrument, symbolFilter)
                }
                .map { pos ->
                    com.sidecandle.app.customstrategy.BotPositionSnapshot(
                        id = pos.positionId,
                        symbol = pos.instrument,
                        direction = pos.direction.trim().uppercase(Locale.US),
                        lotSize = (pos.volume.toDoubleOrNull() ?: 0.01).coerceAtLeast(0.01),
                        entryPrice = pos.openPrice.toDoubleOrNull() ?: 0.0,
                        stopLoss = pos.stopLossPrice.toDoubleOrNull()?.takeIf { it > 0.0 },
                        takeProfit = pos.takeProfitPrice.toDoubleOrNull()?.takeIf { it > 0.0 },
                        floatingPnl = pos.profit.toDoubleOrNull() ?: 0.0
                    )
                }
        }
        customStrategyCoordinator.onCloseBotPosition = { positionId, symbol ->
            exnessTradingRepository.closePosition(
                positionId = positionId,
                volume = null,
                instrumentLabel = exnessTradingRepository.resolveSymbol(symbol)
            ).map { res -> res.message.ifBlank { "Closed #$positionId ($symbol)" } }
        }
        // Forward live bot BUY/SELL signals directly to the unified ExnessTradingRepository
        val forwardBotSignal: (String, String, String, Long, Double?, Double?, Double?) -> Unit =
            { strategyName, symbol, side, candleTsMs, requestedLot, sl, tp ->
                val settings = exnessTradingRepository.state.value.settings
                val resolvedLot = requestedLot?.takeIf { it.isFinite() && it >= 0.01 }
                    ?: settings.defaultLotSize.coerceAtLeast(0.01)
                val signalId = BotSignalIdGenerator.computeSignalId(
                    strategyName = strategyName,
                    symbol = symbol,
                    side = side,
                    candleTimestampMs = candleTsMs
                )
                exnessTradingRepository.enqueueBotSignal(
                    ExnessApiSignal(
                        signalId = signalId,
                        strategyName = strategyName,
                        symbol = exnessTradingRepository.resolveSymbol(symbol),
                        side = side.trim().uppercase(Locale.US),
                        candleTimestampMs = candleTsMs,
                        lotSize = resolvedLot,
                        stopLossPrice = sl,
                        takeProfitPrice = tp
                    )
                )
            }
        orchestrator.onLiveSignalEmitted = { strategyName, symbol, side, candleTsMs, sl, tp ->
            forwardBotSignal(strategyName, symbol, side, candleTsMs, null, sl, tp)
        }
        customStrategyCoordinator.onLiveBotSignal = forwardBotSignal
        emaTrendlineCoordinator.onLiveSignalEmitted = forwardBotSignal
        // Verify RiskManager monitoring lock once live candles arrive (never overrides Emergency Stop or Test Mode)
        containerScope.launch {
            marketDataEngine.snapshot
                .map { it.candles.isNotEmpty() && it.symbol.isNotBlank() }
                .distinctUntilChanged()
                .collect { hasLiveCandles ->
                    val lock = riskManager.lockState.value
                    if (hasLiveCandles && !lock.monitoringVerified && !lock.monitoringTestModeActive && !lock.emergencyStopActive) {
                        val snap = marketDataEngine.snapshot.value
                        riskManager.exitMonitoringTestMode(
                            allChecksPassed = true,
                            summary = "Live market feed active on ${snap.symbol} (${snap.timeframe.label})."
                        )
                        val autoCfg = preferences.getAutoTradingConfigSnapshot()
                        if (autoCfg.autoTradingEnabled) {
                            riskManager.setUserAutomationEnabled(true)
                        }
                    }
                }
        }
        // Keep RiskManager userAutomationEnabled and ExnessApiCoordinator.autoTradingRunning synced with persisted Auto-Trade setting
        containerScope.launch {
            combine(
                preferences.autoTradingConfigFlow.map { it.autoTradingEnabled }.distinctUntilChanged(),
                exnessTradingRepository.state.map { it.isConnected && it.exnessAuthenticated }.distinctUntilChanged(),
                riskManager.lockState.map { it.emergencyStopActive }.distinctUntilChanged()
            ) { autoEnabled, exnessConnected, emergencyActive ->
                Triple(autoEnabled, exnessConnected, emergencyActive)
            }.distinctUntilChanged().collect { (autoEnabled, exnessConnected, emergencyActive) ->
                if (emergencyActive || !autoEnabled) {
                    riskManager.setUserAutomationEnabled(false)
                    if (exnessTradingRepository.state.value.autoTradingRunning) {
                        exnessTradingRepository.stopAutoTrading(
                            reason = if (emergencyActive) "Emergency Stop active." else "Auto-trading paused.",
                            notifyAlert = false
                        )
                    }
                } else {
                    if (riskManager.lockState.value.monitoringVerified) {
                        riskManager.setUserAutomationEnabled(true)
                    }
                    if (exnessConnected && !exnessTradingRepository.state.value.autoTradingRunning) {
                        exnessTradingRepository.startAutoTrading()
                    }
                }
            }
        }
        containerScope.launch {
            preferences.exnessDemoBridgePrefsFlow.collect { bridgePrefs ->
                cachedBridgePrefs = bridgePrefs
            }
        }
        // Connect existing chart/market-price feed directly to Side Candle Broker Engine & MT5 Bots on CPU-fast dispatcher
        containerScope.launch(Dispatchers.Default) {
            marketDataEngine.liveTickEvents.collect { evt ->
                latestTicksBySymbol[InstrumentSymbolResolver.toCanonicalChartSymbol(evt.symbol)] = evt.tick
                orchestrator.onMarketPriceTick(evt.symbol, evt.tick)
                val primarySnap = marketDataEngine.snapshot.value
                val botTickSnap = if (primarySnap.symbol.equals(evt.symbol, ignoreCase = true) &&
                    primarySnap.timeframe == evt.timeframe
                ) {
                    primarySnap
                } else {
                    primarySnap.copy(
                        symbol = evt.symbol,
                        timeframe = evt.timeframe,
                        candles = evt.allCandles,
                        latestQuote = evt.tick
                    )
                }
                customStrategyCoordinator.onLivePriceTick(evt.symbol, evt.tick, botTickSnap)
                emaTrendlineCoordinator.onLivePriceTick(evt.symbol, evt.tick)
                hedgeBotCoordinator.onLivePriceTick(evt.symbol, evt.tick)
            }
        }
        // Direct always-on candle-close subscription so started bots run independently of manual chart alerts
        containerScope.launch {
            marketDataEngine.candleClosedEvents.collect { evt ->
                val closedOnly = evt.allCandles.filter { it.isClosed }.ifEmpty { evt.allCandles }
                if (closedOnly.isNotEmpty()) {
                    customStrategyCoordinator.onLiveMarketCandles(
                        symbol = evt.symbol,
                        timeframe = evt.timeframe,
                        marketCandles = closedOnly,
                        latestPrice = evt.closedCandle.close
                    )
                    emaTrendlineCoordinator.onCandlesUpdated(
                        symbol = evt.symbol,
                        timeframe = evt.timeframe,
                        marketCandles = closedOnly,
                        isClosedEvent = true
                    )
                }
            }
        }
        // Feed initial 15m/1m history snapshot into 200 EMA Trendline Breakout bot for immediate overlays & monitor telemetry
        containerScope.launch {
            marketDataEngine.snapshot.collect { snap ->
                if (snap.candles.isNotEmpty() && (snap.timeframe == ChartTimeframe.M15 || snap.timeframe == ChartTimeframe.M1)) {
                    emaTrendlineCoordinator.onCandlesUpdated(
                        symbol = snap.symbol,
                        timeframe = snap.timeframe,
                        marketCandles = snap.candles,
                        isClosedEvent = false
                    )
                }
            }
        }
        // Multi-symbol concurrent bot runner: automatically polls extra (symbol, timeframe) feeds for all started bots
        containerScope.launch {
            combine(
                repository.customStrategiesFlow,
                marketDataEngine.snapshot.map { it.symbol to it.timeframe }.distinctUntilChanged(),
                emaTrendlineCoordinator.state.map {
                    Triple(it.isEnabled && !it.isPaused && !it.emergencyStopped, it.config.symbol, it.config.use1mConfirmation to it.config.showChartOverlay)
                }.distinctUntilChanged()
            ) { strategies, (primarySym, primaryTf), _ ->
                val baseTargets = BotMultiStreamResolver.resolveExtraTargets(
                    strategies = strategies,
                    primaryChartSymbol = primarySym,
                    primaryChartTimeframe = primaryTf
                )
                val etbTargets = emaTrendlineCoordinator.requiredStreamTargets(primarySym, primaryTf)
                (baseTargets + etbTargets).distinctBy { it.key }
            }.distinctUntilChanged().collect { extraTargets ->
                marketDataEngine.syncBackgroundBotStreams(extraTargets)
            }
        }
        // Keep cached broker URL synced to the embedded Exness host for the 7s heartbeat monitor
        containerScope.launch {
            preferences.autoTradingConfigFlow
                .map { it.brokerServerBaseUrl }
                .distinctUntilChanged()
                .collect { _ ->
                    cachedBackendUrl = exnessApiCoordinator.embeddedServer.baseUrl
                }
        }
        // Keep cached Live Mode double-confirmation synced for HedgeBot live guards
        containerScope.launch {
            preferences.preferencesFlow
                .map { it.accountMode == com.sidecandle.app.domain.AccountMode.REAL && it.realModeDoubleConfirmed }
                .distinctUntilChanged()
                .collect { confirmed ->
                    cachedPrefsRealConfirmed = confirmed
                }
        }
        // Auto-capture OHLC Entry/Exit trade snapshots & broadcast Telegram/Custom Webhooks on fills
        var knownOpenKeys: Set<String>? = null
        var knownClosedKeys: Set<String>? = null
        containerScope.launch {
            repository.openBrokerPositionsFlow.collect { openList ->
                val currentKeys = openList.map { it.brokerOrderId.ifBlank { "pos_${it.id}" } }.toSet()
                val prev = knownOpenKeys
                knownOpenKeys = currentKeys
                if (openList.isNotEmpty()) {
                    runCatching { tradeSnapshotRecorder.syncPositions(openList, emptyList()) }
                }
                if (prev != null) {
                    val newlyOpened = openList.filter { it.brokerOrderId.ifBlank { "pos_${it.id}" } !in prev }
                    newlyOpened.forEach { pos ->
                        runCatching { webhookDispatcher.dispatchTradeOpened(pos) }
                    }
                }
            }
        }
        containerScope.launch {
            repository.closedBrokerPositionsFlow.collect { closedList ->
                val currentKeys = closedList.map { it.brokerOrderId.ifBlank { "pos_${it.id}" } }.toSet()
                val prev = knownClosedKeys
                knownClosedKeys = currentKeys
                if (closedList.isNotEmpty()) {
                    runCatching { tradeSnapshotRecorder.syncPositions(emptyList(), closedList) }
                }
                if (prev != null) {
                    val newlyClosed = closedList.filter { it.brokerOrderId.ifBlank { "pos_${it.id}" } !in prev }
                    newlyClosed.forEach { pos ->
                        runCatching { webhookDispatcher.dispatchTradeClosed(pos) }
                    }
                }
            }
        }
    }

    val strategyMonitorEngine: InAppChartStrategyEngine = InAppChartStrategyEngine(
        marketDataEngine = marketDataEngine,
        repository = repository,
        preferences = preferences,
        alertCoordinator = alertCoordinator,
        customStrategyCoordinator = customStrategyCoordinator
    ).also { engine ->
        engine.onBotActivityEvent = { stage, symbol, message, severity, currentActivity, nextAction ->
            autoTradingOrchestrator.recordBotActivity(
                stage = stage,
                symbol = symbol,
                message = message,
                severity = severity,
                currentActivity = currentActivity,
                nextAction = nextAction
            )
        }
    }

    /**
     * Resumes only manually started, non-paused bots (`isEnabled && !isPaused`) on app start
     * or after device reboot. Aligns the live market feed to the active bot's symbol/timeframe,
     * ensures the sticky foreground service is active, and runs an immediate closed-bar check.
     */
    suspend fun resumeActiveBotsInBackground(context: Context, fromBoot: Boolean = false) {
        runCatching {
            val activeBots = repository.getCustomStrategiesSnapshot().filter { it.isEnabled && !it.isPaused }
            emaTrendlineCoordinator.initializeIfNeeded()
            val emaState = emaTrendlineCoordinator.state.value
            val emaActive = emaState.isEnabled && !emaState.isPaused && !emaState.emergencyStopped
            val hedgeState = hedgeBotCoordinator.state.value
            val hedgeActive = hedgeState.config.isEnabled && hedgeState.status != com.sidecandle.app.hedgebot.HedgeBotStatus.PAUSED
            val totalActive = activeBots.size + (if (emaActive) 1 else 0) + (if (hedgeActive) 1 else 0)
            if (totalActive == 0) return

            val primaryBot = activeBots.firstOrNull()
            val primarySym = when {
                primaryBot != null -> StrategyDefaults.parseInstruments(primaryBot.instrumentsCsv)
                    .firstOrNull()
                    ?.uppercase(Locale.US)
                    ?: "XAUUSD"
                emaActive -> emaState.config.symbol.ifBlank { "XAUUSD" }.uppercase(Locale.US)
                else -> hedgeState.config.symbol.ifBlank { "XAUUSD" }.uppercase(Locale.US)
            }
            val primaryTf = when {
                primaryBot != null -> ChartTimeframe.fromCode(primaryBot.timeframe)
                emaActive -> ChartTimeframe.M15
                else -> ChartTimeframe.fromCode(hedgeState.config.timeframe)
            }

            marketDataEngine.selectSymbolAndTimeframe(primarySym, primaryTf)
            strategyMonitorEngine.startMonitoring()
            ChartMarketMonitorService.startSafely(
                context = context,
                fromBoot = fromBoot,
                activeBotsCount = totalActive
            )

            repository.appendLog(
                LogLevel.INFO,
                "BOT_RUNNER",
                "Auto-resumed $totalActive active bot(s) in 24/7 background mode on $primarySym (${primaryTf.label})${if (fromBoot) " after device reboot" else ""}."
            )

            if (activeBots.isEmpty()) return

            // Wait briefly for candles matching the aligned symbol/timeframe, then run immediate check
            containerScope.launch {
                val snap = waitForCandlesReady(primarySym, primaryTf, timeoutMs = 8_000L)
                if (snap != null && snap.candles.isNotEmpty()) {
                    val price = snap.currentPrice ?: snap.candles.last().close
                    for (bot in activeBots) {
                        if (StrategyDefaults.matchesChart(bot, snap.symbol, snap.timeframe.code)) {
                            customStrategyCoordinator.evaluateBotNow(
                                strategyId = bot.id,
                                symbol = snap.symbol,
                                timeframe = snap.timeframe,
                                marketCandles = snap.candles,
                                latestPrice = price
                            )
                        }
                    }
                }
            }
        }
    }

    suspend fun waitForCandlesReady(
        symbol: String,
        timeframe: ChartTimeframe,
        timeoutMs: Long = 8_000L
    ): com.sidecandle.app.marketdata.MarketDataSnapshot? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val snap = marketDataEngine.snapshot.value
            if (snap.symbol.equals(symbol, ignoreCase = true) &&
                snap.timeframe == timeframe &&
                snap.candles.size >= 3 &&
                !snap.isLoadingHistory
            ) {
                return snap
            }
            delay(250L)
        }
        val finalSnap = marketDataEngine.snapshot.value
        return if (finalSnap.symbol.equals(symbol, ignoreCase = true) &&
            finalSnap.timeframe == timeframe &&
            finalSnap.candles.isNotEmpty()
        ) {
            finalSnap
        } else {
            null
        }
    }
}

class SideCandleApplication : Application() {
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    lateinit var container: SideCandleContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = SideCandleContainer(this)
        appScope.launch {
            container.preferences.ensureAutoTradeAndVoiceDefaultsV1()
            container.repository.seedInitialTemplatesIfEmpty()
            container.emaTrendlineCoordinator.initializeIfNeeded()
            container.exnessApiCoordinator.startEmbeddedServer()
            container.exnessApiCoordinator.autoConnectIfConfigured()
            container.hedgeBotCoordinator.start()
            container.autoBotRunController.start()
            container.marketDataEngine.ensureStarted()
            container.heartbeatMonitor.start()
            container.resumeActiveBotsInBackground(this@SideCandleApplication, fromBoot = false)
        }
    }
}
