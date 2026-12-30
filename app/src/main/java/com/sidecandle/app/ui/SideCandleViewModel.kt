package com.sidecandle.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sidecandle.app.SideCandleApplication
import com.sidecandle.app.alerts.AlertAckStatus
import com.sidecandle.app.alerts.AlertPreferences
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.alerts.TradingAlertType
import com.sidecandle.app.autobotrun.AutoBotPauseDuration
import com.sidecandle.app.autobotrun.AutoBotRunItem
import com.sidecandle.app.autobotrun.BotPauseRecord
import com.sidecandle.app.automation.EngineStateMachine
import com.sidecandle.app.broker.AutoTradingConfig
import com.sidecandle.app.broker.AutoTradingExecutionMode
import com.sidecandle.app.broker.BotActivityEvent
import com.sidecandle.app.broker.BrokerAccountSnapshot
import com.sidecandle.app.broker.BrokerBackendStatus
import com.sidecandle.app.broker.BrokerInstrumentQuote
import com.sidecandle.app.broker.BrokerPendingOrder
import com.sidecandle.app.broker.LiveEquityOverlay
import com.sidecandle.app.broker.LivePositionMark
import com.sidecandle.app.exnessapi.ExnessQuote
import com.sidecandle.app.marketdata.LiveQuoteTick
import com.sidecandle.app.broker.NewsFilterEngine
import com.sidecandle.app.broker.NewsFilterState
import com.sidecandle.app.broker.OrderExecutionFeedback
import com.sidecandle.app.broker.OrderExecutionType
import com.sidecandle.app.broker.TradeEstimate
import com.sidecandle.app.customstrategy.BacktestResult
import com.sidecandle.app.customstrategy.CustomStrategyRuntimeStatus
import com.sidecandle.app.customstrategy.CustomStrategyTemplate
import com.sidecandle.app.customstrategy.DatasetSummary
import com.sidecandle.app.customstrategy.OhlcvCandle
import com.sidecandle.app.customstrategy.OhlcvCsvParser
import com.sidecandle.app.customstrategy.SandboxedScriptEngine
import com.sidecandle.app.customstrategy.StrategyDefaults
import com.sidecandle.app.customstrategy.StrategyExecutionMode
import com.sidecandle.app.customstrategy.StrategyLanguage
import com.sidecandle.app.customstrategy.toOhlcv
import com.sidecandle.app.ematrendline.BacktestParams
import com.sidecandle.app.ematrendline.EmaTrendlineConfig
import com.sidecandle.app.ematrendline.EmaTrendlineRuntimeState
import com.sidecandle.app.data.TradeCsvExporter
import com.sidecandle.app.data.prefs.ChartWorkspacePreferences
import com.sidecandle.app.data.prefs.SecurityPreferences
import com.sidecandle.app.data.prefs.WebhookPreferences
import com.sidecandle.app.db.AutomationLogEntity
import com.sidecandle.app.db.BacktestReportEntity
import com.sidecandle.app.db.BotVersionEntity
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.BrokerSignalEntity
import com.sidecandle.app.db.ChartConfigEntity
import com.sidecandle.app.db.ChartDrawingEntity
import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.CustomStrategyLogEntity
import com.sidecandle.app.db.LiveActivityLogEntity
import com.sidecandle.app.db.MarketInstrumentEntity
import com.sidecandle.app.db.MonitoringDiagnosticLogEntity
import com.sidecandle.app.db.PaperTradeEntity
import com.sidecandle.app.db.RecordedCandleEntity
import com.sidecandle.app.db.StrategyEntity
import com.sidecandle.app.db.TradeHistoryEntity
import com.sidecandle.app.db.TradeSnapshotEntity
import com.sidecandle.app.db.TradingAlertEntity
import com.sidecandle.app.db.HedgeBasketEntity
import com.sidecandle.app.hedgebot.HedgeBotConfig
import com.sidecandle.app.hedgebot.HedgeBotEngine
import com.sidecandle.app.hedgebot.HedgeBotPreset
import com.sidecandle.app.hedgebot.HedgeBotRuntimeState
import com.sidecandle.app.hedgebot.HedgeEditValidation
import com.sidecandle.app.reliability.BrokerHeartbeatState
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.domain.EnginePreferences
import com.sidecandle.app.domain.EngineStatus
import com.sidecandle.app.domain.LogLevel
import com.sidecandle.app.domain.RiskSettings
import com.sidecandle.app.domain.TradingTerminal
import com.sidecandle.app.feasibility.accessibility.DeviceDiagnostics
import com.sidecandle.app.feasibility.accessibility.DeviceEnvironmentInfo
import com.sidecandle.app.marketdata.ChartDrawingType
import com.sidecandle.app.marketdata.ChartMarketMonitorService
import com.sidecandle.app.marketdata.ChartMonitorState
import com.sidecandle.app.marketdata.ChartSignalMarker
import com.sidecandle.app.marketdata.ChartStyle
import com.sidecandle.app.marketdata.ChartTimeframe
import com.sidecandle.app.marketdata.MarketDataSnapshot
import com.sidecandle.app.risk.TradingLockState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

data class SideCandleUiState(
    val preferences: EnginePreferences = EnginePreferences(),
    val alertPreferences: AlertPreferences = AlertPreferences(),
    val chartWorkspacePrefs: ChartWorkspacePreferences = ChartWorkspacePreferences(),
    val marketSnapshot: MarketDataSnapshot = MarketDataSnapshot(),
    val monitorState: ChartMonitorState = ChartMonitorState(),
    val marketInstruments: List<MarketInstrumentEntity> = emptyList(),
    val chartDrawings: List<ChartDrawingEntity> = emptyList(),
    val diagnosticLogs: List<MonitoringDiagnosticLogEntity> = emptyList(),
    val deviceInfo: DeviceEnvironmentInfo = DeviceEnvironmentInfo(),
    val notificationPermissionGranted: Boolean = true,
    val fullScreenIntentAllowed: Boolean = true,
    val batteryOptimizationIgnored: Boolean = false,
    val tradingLock: TradingLockState = TradingLockState(),
    val charts: List<ChartConfigEntity> = emptyList(),
    val strategies: List<StrategyEntity> = emptyList(),
    val customStrategies: List<CustomStrategyEntity> = emptyList(),
    val botVersions: List<BotVersionEntity> = emptyList(),
    val recordedCandles: List<RecordedCandleEntity> = emptyList(),
    val backtestReports: List<BacktestReportEntity> = emptyList(),
    val paperTrades: List<PaperTradeEntity> = emptyList(),
    val customStrategyLogs: List<CustomStrategyLogEntity> = emptyList(),
    val isBacktesting: Boolean = false,
    val latestBacktestResult: BacktestResult? = null,
    val trades: List<TradeHistoryEntity> = emptyList(),
    val alerts: List<TradingAlertEntity> = emptyList(),
    val pendingDetailAlertId: Long? = null,
    val pendingOpenChartSymbol: String? = null,
    val logs: List<AutomationLogEntity> = emptyList(),
    val liveActivityLogs: List<LiveActivityLogEntity> = emptyList(),
    // Side Candle Native Paper Broker Engine state
    val autoTradingConfig: AutoTradingConfig = AutoTradingConfig(),
    val brokerAccount: BrokerAccountSnapshot = BrokerAccountSnapshot(),
    val brokerBackendStatus: BrokerBackendStatus = BrokerBackendStatus(),
    val lastOrderFeedback: OrderExecutionFeedback? = null,
    val isSyncingBroker: Boolean = false,
    val brokerSignals: List<BrokerSignalEntity> = emptyList(),
    val openBrokerPositions: List<BrokerPositionEntity> = emptyList(),
    val closedBrokerPositions: List<BrokerPositionEntity> = emptyList(),
    val pendingBrokerOrders: List<BrokerPendingOrder> = emptyList(),
    val brokerTradeMarkers: List<ChartSignalMarker> = emptyList(),
    val botActivityFeed: List<BotActivityEvent> = emptyList(),
    val currentBotActivity: String = "Idle — start chart monitoring to evaluate live strategies",
    val nextBotAction: String = "Connect Exness API in Settings to trade",
    val isSubmittingManualOrder: Boolean = false,
    val lastOrderLifecycleState: String = "IDLE",
    val emergencyStopOpenPositionsPromptCount: Int? = null,
    val activeBackgroundStreams: Set<String> = emptySet(),
    val emaTrendlineState: EmaTrendlineRuntimeState = EmaTrendlineRuntimeState(),
    val datasetSummaries: List<DatasetSummary> = emptyList(),
    val todayAlertsCount: Int = 0,
    val todayBuyAlertsCount: Int = 0,
    val todaySellAlertsCount: Int = 0,
    val webhookPreferences: WebhookPreferences = WebhookPreferences(),
    val securityPreferences: SecurityPreferences = SecurityPreferences(),
    val heartbeatState: BrokerHeartbeatState = BrokerHeartbeatState(),
    val tradeSnapshotsByKey: Map<String, TradeSnapshotEntity> = emptyMap(),
    val botPauseTimers: Map<String, BotPauseRecord> = emptyMap(),
    val hedgeBotState: HedgeBotRuntimeState = HedgeBotRuntimeState(),
    val closedHedgeBaskets: List<HedgeBasketEntity> = emptyList(),
    val useDarkTheme: Boolean = false,
    val newsFilterEnabled: Boolean = true,
    val newsFilterBufferMinutes: Int = 15,
    val newsFilterState: NewsFilterState = NewsFilterEngine.evaluate(System.currentTimeMillis(), true, 15)
) {
    val totalFloatingPnlUsd: Double
        get() = brokerAccount.floatingPnlUsd
}

class SideCandleViewModel(application: Application) : AndroidViewModel(application) {

    private val container = (application as SideCandleApplication).container
    private val repository = container.repository
    private val preferencesRepo = container.preferences
    private val riskManager = container.riskManager
    private val marketDataEngine = container.marketDataEngine
    private val strategyMonitorEngine = container.strategyMonitorEngine
    private val alertCoordinator = container.alertCoordinator
    private val customStrategyCoordinator = container.customStrategyCoordinator
    private val autoTradingOrchestrator = container.autoTradingOrchestrator
    private val emaTrendlineCoordinator = container.emaTrendlineCoordinator
    private val heartbeatMonitor = container.heartbeatMonitor
    private val webhookDispatcher = container.webhookDispatcher
    private val autoBotRunController = container.autoBotRunController
    private val hedgeBotCoordinator = container.hedgeBotCoordinator

    private val _uiState = MutableStateFlow(SideCandleUiState())
    val uiState: StateFlow<SideCandleUiState> = _uiState.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages: SharedFlow<String> = _messages.asSharedFlow()

    // Scoped narrow flows for lag-free 120ms conflated UI updates and optimistic order actions
    val liveMarksFlow: StateFlow<Map<Long, LivePositionMark>> = autoTradingOrchestrator.liveMarksById
    val liveEquityFlow: StateFlow<LiveEquityOverlay?> = autoTradingOrchestrator.liveEquityOverlay
    val pendingClosingIdsFlow: StateFlow<Set<Long>> = autoTradingOrchestrator.pendingClosingIds
    val pendingOrderSideFlow: StateFlow<String?> = autoTradingOrchestrator.pendingOrderSide
    val isQuoteStreamingFlow: StateFlow<Boolean> = container.exnessTradingRepository.coordinator.isQuoteStreaming
    val exnessLiveQuotesFlow: StateFlow<Map<String, ExnessQuote>> = container.exnessTradingRepository.coordinator.liveQuotes
    val liveChartQuotesFlow: StateFlow<Map<String, LiveQuoteTick>> = marketDataEngine.liveTickQuotes

    private var lastStreamedChartSymbol: String = ""

    init {
        marketDataEngine.ensureStarted()
        refreshEnvironment()
        collectFlows()
    }

    private fun collectFlows() {
        viewModelScope.launch {
            preferencesRepo.preferencesFlow.collect { prefs ->
                _uiState.update { it.copy(preferences = prefs) }
            }
        }
        viewModelScope.launch {
            preferencesRepo.alertPreferencesFlow.collect { alertPrefs ->
                _uiState.update { it.copy(alertPreferences = alertPrefs) }
            }
        }
        viewModelScope.launch {
            preferencesRepo.chartWorkspacePrefsFlow.collect { chartPrefs ->
                _uiState.update { it.copy(chartWorkspacePrefs = chartPrefs) }
            }
        }
        viewModelScope.launch {
            preferencesRepo.autoTradingConfigFlow.collect { atCfg ->
                _uiState.update { it.copy(autoTradingConfig = atCfg) }
            }
        }
        viewModelScope.launch {
            preferencesRepo.webhookPreferencesFlow.collect { wh ->
                _uiState.update { it.copy(webhookPreferences = wh) }
            }
        }
        viewModelScope.launch {
            preferencesRepo.securityPreferencesFlow.collect { sec ->
                _uiState.update { it.copy(securityPreferences = sec) }
            }
        }
        viewModelScope.launch {
            preferencesRepo.useDarkThemeFlow.collect { dark ->
                _uiState.update { it.copy(useDarkTheme = dark) }
            }
        }
        viewModelScope.launch {
            preferencesRepo.newsFilterEnabledFlow.collect { enabled ->
                _uiState.update { current ->
                    current.copy(
                        newsFilterEnabled = enabled,
                        newsFilterState = NewsFilterEngine.evaluate(
                            nowEpochMs = System.currentTimeMillis(),
                            enabled = enabled,
                            bufferMinutes = current.newsFilterBufferMinutes
                        )
                    )
                }
            }
        }
        viewModelScope.launch {
            preferencesRepo.newsFilterBufferMinFlow.collect { bufferMin ->
                _uiState.update { current ->
                    current.copy(
                        newsFilterBufferMinutes = bufferMin,
                        newsFilterState = NewsFilterEngine.evaluate(
                            nowEpochMs = System.currentTimeMillis(),
                            enabled = current.newsFilterEnabled,
                            bufferMinutes = bufferMin
                        )
                    )
                }
            }
        }
        viewModelScope.launch {
            heartbeatMonitor.state.collect { hb ->
                _uiState.update { it.copy(heartbeatState = hb) }
            }
        }
        viewModelScope.launch {
            repository.tradeSnapshotsFlow.collect { snaps ->
                _uiState.update { it.copy(tradeSnapshotsByKey = snaps.associateBy { s -> s.tradeKey }) }
            }
        }
        viewModelScope.launch {
            preferencesRepo.botPauseTimersFlow.collect { timers ->
                _uiState.update { it.copy(botPauseTimers = timers) }
            }
        }
        viewModelScope.launch {
            autoBotRunController.toasts.collect { msg ->
                _messages.emit(msg)
            }
        }
        viewModelScope.launch {
            marketDataEngine.snapshot.collect { snap ->
                if (snap.symbol.isNotBlank() && !snap.symbol.equals(lastStreamedChartSymbol, ignoreCase = true)) {
                    lastStreamedChartSymbol = snap.symbol
                    autoTradingOrchestrator.updateActiveChartSymbol(snap.symbol)
                }
                _uiState.update { it.copy(marketSnapshot = snap) }
            }
        }
        viewModelScope.launch {
            marketDataEngine.activeBackgroundStreams.collect { streams ->
                _uiState.update { it.copy(activeBackgroundStreams = streams) }
            }
        }
        viewModelScope.launch {
            emaTrendlineCoordinator.state.collect { etb ->
                _uiState.update { it.copy(emaTrendlineState = etb) }
            }
        }
        viewModelScope.launch {
            hedgeBotCoordinator.state.collect { hbState ->
                _uiState.update { it.copy(hedgeBotState = hbState) }
            }
        }
        viewModelScope.launch {
            repository.closedHedgeBasketsFlow.collect { baskets ->
                _uiState.update { it.copy(closedHedgeBaskets = baskets) }
            }
        }
        viewModelScope.launch {
            strategyMonitorEngine.state.collect { monitor ->
                _uiState.update { it.copy(monitorState = monitor) }
            }
        }
        viewModelScope.launch {
            riskManager.lockState.collect { lock ->
                _uiState.update { it.copy(tradingLock = lock) }
            }
        }
        viewModelScope.launch {
            repository.marketInstrumentsFlow.collect { instruments ->
                _uiState.update { it.copy(marketInstruments = instruments) }
            }
        }
        viewModelScope.launch {
            repository.chartDrawingsFlow.collect { drawings ->
                _uiState.update { it.copy(chartDrawings = drawings) }
            }
        }
        viewModelScope.launch {
            repository.diagnosticLogsFlow.collect { logs ->
                _uiState.update { it.copy(diagnosticLogs = logs) }
            }
        }
        viewModelScope.launch {
            repository.chartsFlow.collect { charts ->
                _uiState.update { it.copy(charts = charts) }
            }
        }
        viewModelScope.launch {
            repository.strategiesFlow.collect { strategies ->
                _uiState.update { it.copy(strategies = strategies) }
            }
        }
        viewModelScope.launch {
            repository.customStrategiesFlow.collect { list ->
                _uiState.update { it.copy(customStrategies = list) }
            }
        }
        viewModelScope.launch {
            repository.botVersionsFlow.collect { versions ->
                _uiState.update { it.copy(botVersions = versions) }
            }
        }
        viewModelScope.launch {
            repository.recordedCandlesFlow.collect { candles ->
                val summaries = withContext(Dispatchers.Default) {
                    candles
                        .groupBy { it.datasetLabel }
                        .map { (label, rows) ->
                            val sorted = rows.sortedBy { it.openTimeEpochMs }
                            val first = sorted.first()
                            DatasetSummary(
                                datasetLabel = label,
                                symbol = first.symbol,
                                timeframe = first.timeframe,
                                source = first.source,
                                candleCount = sorted.size,
                                firstTimestampMs = first.openTimeEpochMs,
                                lastTimestampMs = sorted.last().openTimeEpochMs
                            )
                        }
                        .sortedByDescending { it.lastTimestampMs }
                }
                _uiState.update { it.copy(recordedCandles = candles, datasetSummaries = summaries) }
            }
        }
        viewModelScope.launch {
            repository.backtestReportsFlow.collect { reports ->
                _uiState.update { it.copy(backtestReports = reports) }
            }
        }
        viewModelScope.launch {
            repository.paperTradesFlow.collect { paper ->
                _uiState.update { it.copy(paperTrades = paper) }
            }
        }
        viewModelScope.launch {
            repository.customStrategyLogsFlow.collect { logs ->
                _uiState.update { it.copy(customStrategyLogs = logs) }
            }
        }
        viewModelScope.launch {
            repository.tradeHistoryFlow.collect { trades ->
                _uiState.update { it.copy(trades = trades) }
            }
        }
        viewModelScope.launch {
            repository.tradingAlertsFlow.collect { alerts ->
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                var total = 0
                var buys = 0
                var sells = 0
                for (alert in alerts) {
                    if (Instant.ofEpochMilli(alert.triggeredAtEpochMs).atZone(zone).toLocalDate() == today) {
                        total++
                        when (TradingAlertType.fromRaw(alert.alertType)) {
                            TradingAlertType.BUY -> buys++
                            TradingAlertType.SELL -> sells++
                            else -> Unit
                        }
                    }
                }
                _uiState.update {
                    it.copy(
                        alerts = alerts,
                        todayAlertsCount = total,
                        todayBuyAlertsCount = buys,
                        todaySellAlertsCount = sells
                    )
                }
            }
        }
        viewModelScope.launch {
            repository.recentLogsFlow.collect { logs ->
                _uiState.update { it.copy(logs = logs) }
            }
        }
        viewModelScope.launch {
            repository.liveActivityLogsFlow.collect { logs ->
                _uiState.update { it.copy(liveActivityLogs = logs) }
            }
        }
        viewModelScope.launch {
            repository.brokerSignalsFlow.collect { signals ->
                _uiState.update { it.copy(brokerSignals = signals) }
            }
        }
        viewModelScope.launch {
            autoTradingOrchestrator.positionMetadataList.collect { openPos ->
                val deduped = openPos.distinctBy { it.brokerOrderId.trim().ifBlank { "id:${it.id}" } }
                _uiState.update { it.copy(openBrokerPositions = deduped) }
            }
        }
        viewModelScope.launch {
            repository.closedBrokerPositionsFlow.collect { closedPos ->
                _uiState.update { it.copy(closedBrokerPositions = closedPos) }
            }
        }
        viewModelScope.launch {
            autoTradingOrchestrator.liveBaseAccountSnapshot.collect { acc ->
                _uiState.update { it.copy(brokerAccount = acc) }
            }
        }
        viewModelScope.launch {
            autoTradingOrchestrator.backendStatus.collect { status ->
                _uiState.update { it.copy(brokerBackendStatus = status) }
            }
        }
        viewModelScope.launch {
            autoTradingOrchestrator.lastOrderFeedback.collect { feedback ->
                _uiState.update { it.copy(lastOrderFeedback = feedback) }
            }
        }
        viewModelScope.launch {
            autoTradingOrchestrator.isSyncingBroker.collect { syncing ->
                _uiState.update { it.copy(isSyncingBroker = syncing) }
            }
        }
        viewModelScope.launch {
            autoTradingOrchestrator.lastOrderLifecycleState.collect { lifecycle ->
                _uiState.update { it.copy(lastOrderLifecycleState = lifecycle) }
            }
        }
        viewModelScope.launch {
            autoTradingOrchestrator.pendingOrders.collect { pending ->
                val deduped = pending.distinctBy { it.orderId.trim() }
                _uiState.update { it.copy(pendingBrokerOrders = deduped) }
            }
        }
        viewModelScope.launch {
            autoTradingOrchestrator.tradeMarkers.collect { markers ->
                _uiState.update { it.copy(brokerTradeMarkers = markers) }
            }
        }
        viewModelScope.launch {
            autoTradingOrchestrator.botActivityFeed.collect { feed ->
                _uiState.update { it.copy(botActivityFeed = feed) }
            }
        }
        viewModelScope.launch {
            autoTradingOrchestrator.currentBotActivity.collect { activity ->
                _uiState.update { it.copy(currentBotActivity = activity) }
            }
        }
        viewModelScope.launch {
            autoTradingOrchestrator.nextBotAction.collect { next ->
                _uiState.update { it.copy(nextBotAction = next) }
            }
        }
        viewModelScope.launch {
            alertCoordinator.pendingDetailAlertId.collect { id ->
                if (id != null) {
                    _uiState.update { it.copy(pendingDetailAlertId = id) }
                }
            }
        }
        viewModelScope.launch {
            alertCoordinator.pendingOpenChartSymbol.collect { sym ->
                if (!sym.isNullOrBlank()) {
                    _uiState.update { it.copy(pendingOpenChartSymbol = sym) }
                }
            }
        }
    }

    fun refreshEnvironment() {
        val app = getApplication<Application>()
        viewModelScope.launch {
            val snapshot = withContext(Dispatchers.IO) {
                Triple(
                    DeviceDiagnostics.captureEnvironment(app),
                    DeviceDiagnostics.hasNotificationPermission(app),
                    Pair(
                        DeviceDiagnostics.canUseFullScreenIntent(app),
                        DeviceDiagnostics.isBatteryOptimizationIgnored(app)
                    )
                )
            }
            _uiState.update {
                it.copy(
                    deviceInfo = snapshot.first,
                    notificationPermissionGranted = snapshot.second,
                    fullScreenIntentAllowed = snapshot.third.first,
                    batteryOptimizationIgnored = snapshot.third.second
                )
            }
            autoTradingOrchestrator.refreshAccountSnapshot()
        }
    }

    fun onNotificationPermissionResult(granted: Boolean) {
        _uiState.update { it.copy(notificationPermissionGranted = granted) }
        viewModelScope.launch {
            _messages.emit(
                if (granted) "Notification permission granted for trading alerts."
                else "Notification permission denied. Enable notifications to receive live alerts."
            )
        }
    }

    // --- Native Chart Workstation Controls (Preserved Unchanged) ---

    fun selectChartSymbol(symbol: String) {
        marketDataEngine.selectSymbol(symbol)
    }

    fun selectChartTimeframe(timeframe: ChartTimeframe) {
        marketDataEngine.selectTimeframe(timeframe)
    }

    fun selectChartStyle(style: ChartStyle) {
        viewModelScope.launch {
            preferencesRepo.updateChartWorkspacePrefs { it.copy(chartStyle = style.name) }
        }
    }

    fun toggleInstrumentFavorite(symbol: String, isFavorite: Boolean) {
        marketDataEngine.toggleFavorite(symbol, isFavorite)
    }

    fun applySyncedFavoriteSymbols(favoriteSymbols: List<String>) {
        val targetSet = favoriteSymbols.map { it.trim().uppercase(Locale.US) }.toSet()
        val instruments = _uiState.value.marketInstruments
        instruments.forEach { inst ->
            val shouldFav = inst.symbol.uppercase(Locale.US) in targetSet
            if (inst.isFavorite != shouldFav) {
                marketDataEngine.toggleFavorite(inst.symbol, shouldFav)
            }
        }
    }

    fun updateChartWorkspacePrefs(transform: (ChartWorkspacePreferences) -> ChartWorkspacePreferences) {
        viewModelScope.launch {
            preferencesRepo.updateChartWorkspacePrefs(transform)
        }
    }

    fun addChartDrawing(
        type: ChartDrawingType,
        startPrice: Double,
        endPrice: Double?,
        label: String,
        colorHex: String
    ) {
        val snap = _uiState.value.marketSnapshot
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            repository.saveChartDrawing(
                ChartDrawingEntity(
                    symbol = snap.symbol,
                    timeframe = snap.timeframe.code,
                    drawingType = type.name,
                    startPrice = startPrice,
                    endPrice = endPrice,
                    startTimeEpochSec = snap.candles.firstOrNull()?.openTimeEpochSec ?: (now / 1000L),
                    endTimeEpochSec = snap.candles.lastOrNull()?.openTimeEpochSec ?: (now / 1000L),
                    label = label,
                    colorHex = colorHex,
                    isVisible = true,
                    createdAtEpochMs = now
                )
            )
            _messages.emit("Added ${type.label} on ${snap.symbol}.")
        }
    }

    fun deleteChartDrawing(id: Long) {
        viewModelScope.launch {
            repository.deleteChartDrawing(id)
        }
    }

    fun clearChartDrawingsForActiveSymbol() {
        val symbol = _uiState.value.marketSnapshot.symbol
        viewModelScope.launch {
            repository.clearDrawingsForSymbol(symbol)
            _messages.emit("Cleared drawings on $symbol.")
        }
    }

    fun forceReconnectMarketFeed() {
        marketDataEngine.forceReconnect()
        viewModelScope.launch {
            _messages.emit("Reconnecting live market feed...")
        }
    }

    fun clearDiagnosticLogs() {
        viewModelScope.launch {
            repository.clearDiagnosticLogs()
            _messages.emit("Diagnostic logs cleared.")
        }
    }

    // --- In-App Chart Strategy Monitoring & Auto Trading ---

    fun startChartMonitoring() {
        val state = _uiState.value
        val enabledCount = state.strategies.count { it.isEnabled } + state.customStrategies.count { it.isEnabled }
        val transition = EngineStateMachine.requestStartChartMonitoring(
            isMarketFeedHealthy = state.marketSnapshot.feedHealth.isHealthy(),
            hasLoadedCandles = state.marketSnapshot.candles.isNotEmpty(),
            enabledStrategiesCount = enabledCount
        )
        if (!transition.accepted) {
            viewModelScope.launch { _messages.emit(transition.message) }
            return
        }
        val app = getApplication<Application>()
        ChartMarketMonitorService.start(app)
        strategyMonitorEngine.startMonitoring()
        viewModelScope.launch {
            preferencesRepo.setEngineStatus(transition.newStatus)
            repository.appendLog(LogLevel.INFO, "ENGINE", "Started in-app chart monitoring on ${state.marketSnapshot.symbol} ${state.marketSnapshot.timeframe.label}.")
            _messages.emit("Chart monitoring started.")
        }
    }

    fun pauseChartMonitoring() {
        strategyMonitorEngine.pauseMonitoring()
        viewModelScope.launch {
            preferencesRepo.setEngineStatus(EngineStatus.PAUSED)
            repository.appendLog(LogLevel.INFO, "ENGINE", "Chart strategy monitoring paused.")
            _messages.emit("Chart monitoring paused.")
        }
    }

    fun resumeChartMonitoring() {
        strategyMonitorEngine.resumeMonitoring()
        viewModelScope.launch {
            preferencesRepo.setEngineStatus(EngineStatus.MONITORING)
            repository.appendLog(LogLevel.INFO, "ENGINE", "Chart strategy monitoring resumed.")
            _messages.emit("Chart monitoring resumed.")
        }
    }

    fun stopChartMonitoring() {
        val app = getApplication<Application>()
        strategyMonitorEngine.stopMonitoring()
        viewModelScope.launch {
            val activeBots = repository.getCustomStrategiesSnapshot().count { it.isEnabled && !it.isPaused }
            if (activeBots == 0) {
                ChartMarketMonitorService.stop(app)
                preferencesRepo.setEngineStatus(EngineStatus.STOPPED)
                repository.appendLog(LogLevel.INFO, "ENGINE", "Chart monitoring stopped by user.")
                _messages.emit("Chart monitoring stopped.")
            } else {
                repository.appendLog(
                    LogLevel.INFO,
                    "ENGINE",
                    "Manual chart alerts paused, keeping 24/7 background service active for $activeBots running bot(s)."
                )
                _messages.emit("Chart alerts stopped. 24/7 background runner remains active for $activeBots running bot(s).")
            }
        }
    }

    fun setEvaluateOnTick(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepo.updateChartWorkspacePrefs { it.copy(evaluateOnTick = enabled) }
            _messages.emit(
                if (enabled) "Switched to Intrabar Provisional evaluation."
                else "Switched to Candle-Close Anti-Repainting mode."
            )
        }
    }

    fun toggleAutoTrading(enabled: Boolean) {
        viewModelScope.launch {
            val state = _uiState.value
            if (enabled) {
                if (state.tradingLock.emergencyStopActive) {
                    _messages.emit("Emergency Stop is active. Reset Emergency Stop before enabling auto trading.")
                    return@launch
                }
                if (!state.monitorState.isMonitoringRequested) {
                    startChartMonitoring()
                }
            }
            val currentCfg = preferencesRepo.getAutoTradingConfigSnapshot()
            val nextMode = if (enabled) {
                AutoTradingExecutionMode.AUTOMATIC_EXECUTION
            } else {
                AutoTradingExecutionMode.MANUAL_APPROVAL
            }
            preferencesRepo.updateAutoTradingConfig(
                currentCfg.copy(
                    autoTradingEnabled = enabled,
                    executionMode = nextMode
                )
            )
            if (enabled) {
                val snap = uiState.value.marketSnapshot
                if (!riskManager.lockState.value.monitoringVerified &&
                    !riskManager.lockState.value.monitoringTestModeActive &&
                    snap.candles.isNotEmpty()
                ) {
                    riskManager.exitMonitoringTestMode(
                        allChecksPassed = true,
                        summary = "Live market feed active on ${snap.symbol} (${snap.timeframe.label})."
                    )
                }
                riskManager.setUserAutomationEnabled(true)
                val exnessRepo = container.exnessTradingRepository
                if (exnessRepo.state.value.credentialsConfigured) {
                    val startRes = exnessRepo.startAutoTrading()
                    if (startRes.isFailure) {
                        val reason = startRes.exceptionOrNull()?.message ?: "Unable to connect to Exness."
                        _messages.emit("Auto-Trade ON — Exness engine waiting: $reason")
                    }
                }
            } else {
                riskManager.setUserAutomationEnabled(false)
                container.exnessTradingRepository.stopAutoTrading(
                    reason = "Auto-trading paused by user.",
                    notifyAlert = false
                )
            }
            repository.appendLog(
                if (enabled) LogLevel.WARN else LogLevel.INFO,
                "AUTO_TRADE",
                if (enabled) "Automated Exness execution ENABLED (${nextMode.label})."
                else "Automated execution PAUSED — switched to Manual Approval."
            )
            _messages.emit(
                if (enabled) "Auto-Trade ON — BUY & SELL alerts execute automatically."
                else "Auto-Trade OFF — tap Approve Trade on alerts to execute manually."
            )
        }
    }

    // --- Smart Alerts ---

    fun updateAlertPreferences(prefs: AlertPreferences) {
        viewModelScope.launch {
            if (!prefs.voiceEnabled) {
                alertCoordinator.stopActiveFeedback()
            }
            preferencesRepo.updateAlertPreferences(prefs)
            _messages.emit("Alert settings saved.")
        }
    }

    fun toggleVoiceAlerts(enabled: Boolean) {
        viewModelScope.launch {
            if (!enabled) {
                alertCoordinator.stopActiveFeedback()
            }
            preferencesRepo.setVoiceAlertsEnabled(enabled)
            _messages.emit(
                if (enabled) "Voice message alerts ON."
                else "Voice message alerts OFF."
            )
        }
    }

    fun playAlertAudioCheck() {
        viewModelScope.launch {
            val prefs = preferencesRepo.getAlertPreferencesSnapshot()
            alertCoordinator.playHardwareFeedbackCheck(prefs)
            _messages.emit("Playing voice/sound/vibration check.")
        }
    }

    fun stopActiveAlertFeedback() {
        alertCoordinator.stopActiveFeedback()
    }

    fun consumePendingDetailAlertId() {
        _uiState.update { it.copy(pendingDetailAlertId = null) }
        alertCoordinator.consumePendingDetailAlertId()
    }

    fun consumePendingOpenChartSymbol() {
        _uiState.update { it.copy(pendingOpenChartSymbol = null) }
        alertCoordinator.consumePendingOpenChartSymbol()
    }

    fun acknowledgeAlert(alertId: Long) {
        viewModelScope.launch {
            repository.updateTradingAlertStatus(alertId, AlertAckStatus.ACKNOWLEDGED.name)
        }
    }

    fun dismissAlert(alertId: Long) {
        viewModelScope.launch {
            repository.updateTradingAlertStatus(alertId, AlertAckStatus.DISMISSED.name)
        }
    }

    fun deleteAlert(alertId: Long) {
        viewModelScope.launch {
            repository.deleteTradingAlert(alertId)
        }
    }

    fun clearAllAlerts() {
        viewModelScope.launch {
            repository.clearAllTradingAlerts()
            _messages.emit("Cleared all alert history.")
        }
    }

    // --- Visual Strategies CRUD ---

    fun saveStrategy(strategy: StrategyEntity) {
        viewModelScope.launch {
            repository.saveStrategy(strategy)
            repository.appendLog(
                LogLevel.INFO,
                "ENGINE",
                "Saved strategy '${strategy.name}' (${strategy.symbol} ${strategy.timeframe}, ${strategy.logicOperator})."
            )
            _messages.emit("Saved strategy '${strategy.name}'.")
        }
    }

    fun duplicateStrategy(strategy: StrategyEntity) {
        viewModelScope.launch {
            repository.duplicateStrategy(strategy)
            repository.appendLog(LogLevel.INFO, "ENGINE", "Duplicated strategy '${strategy.name}'.")
            _messages.emit("Duplicated '${strategy.name}'.")
        }
    }

    fun toggleStrategyEnabled(strategy: StrategyEntity, enabled: Boolean) {
        viewModelScope.launch {
            repository.setStrategyEnabled(strategy.id, enabled)
            repository.appendLog(
                LogLevel.INFO,
                "ENGINE",
                "${if (enabled) "Enabled" else "Disabled"} strategy '${strategy.name}'."
            )
        }
    }

    fun deleteStrategy(strategy: StrategyEntity) {
        viewModelScope.launch {
            repository.deleteStrategy(strategy.id)
            repository.appendLog(LogLevel.INFO, "ENGINE", "Deleted strategy '${strategy.name}'.")
            _messages.emit("Deleted strategy '${strategy.name}'.")
        }
    }

    // --- Custom Coded Strategies Studio, Backtesting & Paper Trading ---

    fun saveCustomStrategy(
        strategy: CustomStrategyEntity,
        changeNote: String = "Saved in Bot Editor",
        onSaved: (Long) -> Unit = {},
        onSynced: (CustomStrategyEntity, BotVersionEntity) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val lang = StrategyLanguage.fromRaw(strategy.language)
            val validation = SandboxedScriptEngine.validate(strategy.code, lang)
            val firstErrLine = validation.diagnostics.firstOrNull { it.severity == com.sidecandle.app.customstrategy.DiagnosticSeverity.ERROR }?.line
            val safeEnabled = strategy.isEnabled && validation.isValid
            val safeStatus = when {
                !validation.isValid -> CustomStrategyRuntimeStatus.ERROR.name
                safeEnabled && strategy.isPaused -> CustomStrategyRuntimeStatus.PAUSED.name
                safeEnabled -> CustomStrategyRuntimeStatus.RUNNING.name
                else -> CustomStrategyRuntimeStatus.IDLE.name
            }
            val nextVersionNum = if (strategy.id > 0L) strategy.versionNumber + 1 else 1
            val saved = strategy.copy(
                name = strategy.name.trim().ifBlank { "Untitled Bot" },
                instrumentsCsv = StrategyDefaults.parseInstruments(strategy.instrumentsCsv)
                    .ifEmpty { listOf("XAUUSD") }
                    .joinToString(","),
                timeframe = StrategyDefaults.normalizeTimeframe(strategy.timeframe),
                isEnabled = safeEnabled,
                versionNumber = nextVersionNum,
                lastValidationPassed = validation.isValid,
                lastValidationSummary = validation.summary,
                runtimeStatus = safeStatus,
                lastErrorLine = if (validation.isValid) null else firstErrLine,
                lastErrorReport = if (validation.isValid) null else validation.summary,
                updatedAtEpochMs = System.currentTimeMillis()
            )
            val id = repository.saveCustomStrategy(saved)
            val persisted = saved.copy(id = id)
            val snapshot = repository.recordBotVersionSnapshot(
                strategyId = id,
                botName = persisted.name,
                language = persisted.language,
                code = persisted.code,
                changeNote = changeNote
            )
            onSynced(persisted, snapshot)
            repository.appendLog(
                if (validation.isValid) LogLevel.INFO else LogLevel.WARN,
                "CUSTOM_STRATEGY",
                "Saved bot '${persisted.name}' v${snapshot.versionNumber} (${persisted.timeframe}, ${persisted.executionMode}): ${validation.summary}"
            )
            _messages.emit(
                if (validation.isValid) "Saved '${persisted.name}' v${snapshot.versionNumber} (${lang.shortBadge})."
                else "Saved '${persisted.name}' with issues: ${validation.summary}"
            )
            onSaved(id)
        }
    }

    fun cloneTemplateToMyStrategies(
        template: CustomStrategyTemplate,
        onCloned: (Long) -> Unit = {},
        onSynced: (CustomStrategyEntity, BotVersionEntity) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val validation = SandboxedScriptEngine.validate(template.code, template.language)
            val now = System.currentTimeMillis()
            val defaultMode = StrategyExecutionMode.ALERT_ONLY.name
            val entity = CustomStrategyEntity(
                name = template.name,
                description = template.description,
                language = template.language.name,
                instrumentsCsv = template.recommendedInstruments.joinToString(","),
                timeframe = template.recommendedTimeframe,
                code = template.code,
                executionMode = defaultMode,
                isEnabled = false,
                isPaused = false,
                liveModeConfirmed = false,
                versionNumber = 1,
                lastValidationPassed = validation.isValid,
                lastValidationSummary = validation.summary,
                runtimeStatus = CustomStrategyRuntimeStatus.IDLE.name,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            val id = repository.saveCustomStrategy(entity)
            val persisted = entity.copy(id = id)
            val snapshot = repository.recordBotVersionSnapshot(
                strategyId = id,
                botName = persisted.name,
                language = persisted.language,
                code = persisted.code,
                changeNote = "Created from template: ${template.name}"
            )
            onSynced(persisted, snapshot)
            repository.appendLog(LogLevel.INFO, "CUSTOM_STRATEGY", "Created bot from template '${template.name}' (Alert-Only default).")
            _messages.emit("Added '${template.name}' in Alert-Only mode.")
            onCloned(id)
        }
    }

    fun duplicateCustomStrategy(
        strategy: CustomStrategyEntity,
        onSynced: (CustomStrategyEntity, BotVersionEntity) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val id = repository.duplicateCustomStrategy(strategy)
            val dup = repository.getCustomStrategyById(id)
            if (dup != null) {
                val snap = repository.recordBotVersionSnapshot(
                    strategyId = id,
                    botName = dup.name,
                    language = dup.language,
                    code = dup.code,
                    changeNote = "Duplicated from ${strategy.name}"
                )
                onSynced(dup, snap)
            }
            repository.appendLog(LogLevel.INFO, "CUSTOM_STRATEGY", "Duplicated bot '${strategy.name}' (Alert-Only default).")
            _messages.emit("Duplicated '${strategy.name}' in Alert-Only mode.")
        }
    }

    fun renameCustomStrategy(
        strategy: CustomStrategyEntity,
        newName: String,
        onSynced: (CustomStrategyEntity) -> Unit = {}
    ) {
        val cleaned = newName.trim().take(100)
        if (cleaned.isEmpty()) return
        viewModelScope.launch {
            repository.renameCustomStrategy(strategy.id, cleaned)
            val updated = strategy.copy(name = cleaned, updatedAtEpochMs = System.currentTimeMillis())
            onSynced(updated)
            _messages.emit("Renamed bot to '$cleaned'.")
        }
    }

    fun restoreBotVersion(
        strategy: CustomStrategyEntity,
        version: BotVersionEntity,
        onRestored: (CustomStrategyEntity) -> Unit = {},
        onSynced: (CustomStrategyEntity, BotVersionEntity) -> Unit = { _, _ -> }
    ) {
        saveCustomStrategy(
            strategy = strategy.copy(
                code = version.code,
                language = version.language,
                isEnabled = false,
                isPaused = false
            ),
            changeNote = "Restored from v${version.versionNumber}",
            onSynced = { persisted, snap ->
                onSynced(persisted, snap)
                onRestored(persisted)
            }
        )
    }

    fun startBot(strategy: CustomStrategyEntity) {
        viewModelScope.launch {
            val primarySym = StrategyDefaults.parseInstruments(strategy.instrumentsCsv)
                .firstOrNull()
                ?.uppercase(Locale.US)
                ?: "XAUUSD"
            val botTf = ChartTimeframe.fromCode(strategy.timeframe)
            val currentSnap = uiState.value.marketSnapshot
            val needsAlign = !currentSnap.symbol.equals(primarySym, ignoreCase = true) ||
                currentSnap.timeframe != botTf

            if (needsAlign) {
                marketDataEngine.selectSymbolAndTimeframe(primarySym, botTf)
            } else {
                marketDataEngine.ensureStarted()
            }

            val initialCandles = if (!needsAlign) {
                currentSnap.candles.map {
                    com.sidecandle.app.customstrategy.OhlcvCandle(it.openTimeEpochMs, it.open, it.high, it.low, it.close, it.volume)
                }
            } else {
                emptyList()
            }

            val res = customStrategyCoordinator.startBot(strategy, initialCandles)
            res.fold(
                onSuccess = {
                    val app = getApplication<Application>()
                    val activeCount = repository.getCustomStrategiesSnapshot().count { it.isEnabled && !it.isPaused }
                    ChartMarketMonitorService.startSafely(
                        context = app,
                        fromBoot = false,
                        activeBotsCount = activeCount.coerceAtLeast(1)
                    )
                    strategyMonitorEngine.startMonitoring()
                    preferencesRepo.setEngineStatus(EngineStatus.MONITORING)

                    val alignNote = if (needsAlign) " • aligned live feed to $primarySym (${botTf.label})" else " on $primarySym (${botTf.label})"
                    _messages.emit("Started '${strategy.name}' 24/7 in background$alignNote.")

                    // Trigger immediate closed-bar evaluation as soon as candles for the aligned feed are ready
                    viewModelScope.launch {
                        val readySnap = container.waitForCandlesReady(primarySym, botTf, timeoutMs = 8_000L)
                        if (readySnap != null && readySnap.candles.isNotEmpty()) {
                            val price = readySnap.currentPrice ?: readySnap.candles.last().close
                            customStrategyCoordinator.evaluateBotNow(
                                strategyId = strategy.id,
                                symbol = readySnap.symbol,
                                timeframe = readySnap.timeframe,
                                marketCandles = readySnap.candles,
                                latestPrice = price
                            )
                        }
                    }
                },
                onFailure = { err -> _messages.emit("Cannot start '${strategy.name}': ${err.message}") }
            )
        }
    }

    fun pauseBot(strategy: CustomStrategyEntity) {
        viewModelScope.launch {
            customStrategyCoordinator.pauseBot(strategy)
            stopBackgroundServiceIfNoActiveBots()
            _messages.emit("Paused '${strategy.name}'.")
        }
    }

    fun stopBot(strategy: CustomStrategyEntity) {
        viewModelScope.launch {
            customStrategyCoordinator.stopBot(strategy)
            stopBackgroundServiceIfNoActiveBots()
            _messages.emit("Stopped '${strategy.name}'.")
        }
    }

    fun emergencyStopAllBots(closeAllPositions: Boolean) {
        viewModelScope.launch {
            val (stopped, closedPaper) = customStrategyCoordinator.emergencyStopAllBots(closeAllPositions)
            val brokerCloseSummary = if (closeAllPositions) {
                val msg = autoTradingOrchestrator.closeAllPositions()
                _uiState.update { it.copy(emergencyStopOpenPositionsPromptCount = null) }
                msg
            } else {
                null
            }
            val app = getApplication<Application>()
            strategyMonitorEngine.stopMonitoring()
            ChartMarketMonitorService.stop(app)
            preferencesRepo.setEngineStatus(EngineStatus.STOPPED)
            _messages.emit(
                if (closeAllPositions) {
                    "Emergency Stop: $stopped bot(s) stopped. ${brokerCloseSummary.orEmpty()}"
                } else {
                    "Emergency Stop: $stopped bot(s) stopped."
                }
            )
        }
    }

    private suspend fun stopBackgroundServiceIfNoActiveBots() {
        val remainingActiveBots = repository.getCustomStrategiesSnapshot().count { it.isEnabled && !it.isPaused }
        if (remainingActiveBots == 0) {
            val anyVisualEnabled = repository.getStrategiesSnapshot().any { it.isEnabled }
            if (!anyVisualEnabled || !strategyMonitorEngine.state.value.isMonitoringRequested) {
                val app = getApplication<Application>()
                strategyMonitorEngine.stopMonitoring()
                ChartMarketMonitorService.stop(app)
                preferencesRepo.setEngineStatus(EngineStatus.STOPPED)
            }
        }
    }

    fun toggleCustomStrategyEnabled(strategy: CustomStrategyEntity, enabled: Boolean) {
        if (enabled) startBot(strategy) else stopBot(strategy)
    }

    fun setCustomStrategyExecutionMode(
        strategy: CustomStrategyEntity,
        mode: StrategyExecutionMode,
        liveConfirmed: Boolean
    ) {
        viewModelScope.launch {
            if (mode == StrategyExecutionMode.LIVE_TRADING) {
                val validation = SandboxedScriptEngine.validate(
                    strategy.code,
                    StrategyLanguage.fromRaw(strategy.language)
                )
                if (!validation.isValid) {
                    _messages.emit("Strategy must pass compilation before enabling Live Trading.")
                    return@launch
                }
                if (!liveConfirmed) {
                    _messages.emit("Explicit user confirmation is required before enabling Live Trading.")
                    return@launch
                }
            }
            repository.saveCustomStrategy(
                strategy.copy(
                    executionMode = mode.name,
                    liveModeConfirmed = mode == StrategyExecutionMode.LIVE_TRADING && liveConfirmed,
                    updatedAtEpochMs = System.currentTimeMillis()
                )
            )
            repository.appendLog(
                if (mode == StrategyExecutionMode.LIVE_TRADING) LogLevel.WARN else LogLevel.INFO,
                "CUSTOM_STRATEGY",
                "Execution mode for '${strategy.name}' set to ${mode.label}."
            )
            _messages.emit("'${strategy.name}' mode set to ${mode.label}.")
        }
    }

    fun deleteCustomStrategy(
        strategy: CustomStrategyEntity,
        onDeleted: (Long) -> Unit = {}
    ) {
        viewModelScope.launch {
            repository.deleteCustomStrategy(strategy.id)
            onDeleted(strategy.id)
            repository.appendLog(LogLevel.INFO, "CUSTOM_STRATEGY", "Deleted bot '${strategy.name}'.")
            _messages.emit("Deleted '${strategy.name}'.")
        }
    }

    fun importHistoricalOhlcvCsv(
        csvContent: String,
        symbol: String,
        timeframe: String,
        datasetLabel: String
    ) {
        viewModelScope.launch {
            val parsed = OhlcvCsvParser.parseOhlcvCsv(
                csvContent = csvContent,
                symbol = symbol,
                timeframe = timeframe,
                datasetLabel = datasetLabel
            )
            if (parsed.errorMessage != null || parsed.candles.isEmpty()) {
                _messages.emit(parsed.errorMessage ?: "Could not parse historical CSV.")
                return@launch
            }
            repository.importCandlesDataset(datasetLabel, parsed.candles)
            val skipNote = if (parsed.skippedRows > 0) " (${parsed.skippedRows} skipped)" else ""
            val msg = "Imported ${parsed.candles.size} OHLCV bars for $symbol ($timeframe) into '$datasetLabel'$skipNote."
            repository.appendLog(LogLevel.INFO, "CUSTOM_STRATEGY", msg)
            _messages.emit(msg)
        }
    }

    fun deleteHistoricalDataset(datasetLabel: String) {
        viewModelScope.launch {
            repository.deleteCandlesDataset(datasetLabel)
            _messages.emit("Deleted dataset '$datasetLabel'.")
        }
    }

    fun runCustomStrategyBacktest(
        strategy: CustomStrategyEntity,
        datasetLabel: String,
        onBacktestFinished: (BacktestResult) -> Unit = {}
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isBacktesting = true) }
            try {
                val (symbol, timeframe, ohlcvCandles, resolvedLabel) = if (datasetLabel == CURRENT_CHART_DATASET_KEY) {
                    val snap = uiState.value.marketSnapshot
                    val mapped = snap.candles.map {
                        com.sidecandle.app.customstrategy.OhlcvCandle(it.openTimeEpochMs, it.open, it.high, it.low, it.close, it.volume)
                    }
                    Quad(snap.symbol, snap.timeframe.code, mapped, "Live Chart • ${snap.symbol} (${snap.timeframe.label})")
                } else {
                    val rows = repository.getCandlesByDataset(datasetLabel)
                    if (rows.isEmpty()) {
                        val snap = uiState.value.marketSnapshot
                        val mapped = snap.candles.map {
                            com.sidecandle.app.customstrategy.OhlcvCandle(it.openTimeEpochMs, it.open, it.high, it.low, it.close, it.volume)
                        }
                        Quad(snap.symbol, snap.timeframe.code, mapped, "Live Chart • ${snap.symbol} (${snap.timeframe.label})")
                    } else {
                        Quad(rows.first().symbol, rows.first().timeframe, rows.map { it.toOhlcv() }, datasetLabel)
                    }
                }
                if (ohlcvCandles.size < 5) {
                    _messages.emit("Need at least 5 market candles to run a backtest. Wait for live chart history or import CSV.")
                    return@launch
                }
                val result = customStrategyCoordinator.runIsolatedBacktest(
                    strategy = strategy,
                    symbol = symbol,
                    timeframe = timeframe,
                    datasetLabel = resolvedLabel,
                    candles = ohlcvCandles
                )
                _uiState.update { it.copy(latestBacktestResult = result) }
                onBacktestFinished(result)
                if (result.errorMessage != null) {
                    _messages.emit(result.errorMessage)
                } else {
                    _messages.emit(
                        "Backtest complete: ${result.totalTrades} trades • ${String.format(Locale.US, "%.1f", result.winRatePercent)}% win rate."
                    )
                }
            } finally {
                _uiState.update { it.copy(isBacktesting = false) }
            }
        }
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    fun importCustomStrategyText(
        rawText: String,
        fileName: String,
        onImported: (Long) -> Unit = {},
        onSynced: (CustomStrategyEntity, BotVersionEntity) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            val draft = OhlcvCsvParser.importStrategyText(rawText, fileName)
            val validation = SandboxedScriptEngine.validate(draft.code, draft.language)
            val firstErrLine = validation.diagnostics.firstOrNull { it.severity == com.sidecandle.app.customstrategy.DiagnosticSeverity.ERROR }?.line
            val now = System.currentTimeMillis()
            val entity = CustomStrategyEntity(
                name = draft.name,
                description = draft.description,
                language = draft.language.name,
                instrumentsCsv = draft.instrumentsCsv,
                timeframe = draft.timeframe,
                code = draft.code,
                executionMode = StrategyExecutionMode.ALERT_ONLY.name,
                isEnabled = false,
                isPaused = false,
                liveModeConfirmed = false,
                versionNumber = 1,
                lastValidationPassed = validation.isValid,
                lastValidationSummary = validation.summary,
                runtimeStatus = if (validation.isValid) CustomStrategyRuntimeStatus.IDLE.name else CustomStrategyRuntimeStatus.ERROR.name,
                lastErrorLine = if (validation.isValid) null else firstErrLine,
                lastErrorReport = if (validation.isValid) null else validation.summary,
                createdAtEpochMs = now,
                updatedAtEpochMs = now
            )
            val id = repository.saveCustomStrategy(entity)
            val persisted = entity.copy(id = id)
            val snap = repository.recordBotVersionSnapshot(
                strategyId = id,
                botName = persisted.name,
                language = persisted.language,
                code = persisted.code,
                changeNote = "Imported from $fileName"
            )
            onSynced(persisted, snap)
            _messages.emit("Imported '${persisted.name}' (${draft.language.shortBadge}) in Alert-Only mode.")
            onImported(id)
        }
    }

    fun buildCustomStrategyExportText(strategy: CustomStrategyEntity): String =
        OhlcvCsvParser.exportStrategyText(strategy)

    fun clearPaperTradesForStrategy(strategyId: Long) {
        viewModelScope.launch {
            repository.clearPaperTradesForStrategy(strategyId)
            _messages.emit("Cleared paper trades for this strategy.")
        }
    }

    fun clearCustomStrategyLogs(strategyId: Long) {
        viewModelScope.launch {
            repository.clearCustomStrategyLogs(strategyId)
            _messages.emit("Cleared sandbox execution logs.")
        }
    }

    // --- History & Risk Settings ---

    fun buildTradeHistoryCsv(): String = TradeCsvExporter.toCsv(_uiState.value.trades)

    fun selectTerminal(terminal: TradingTerminal) {
        viewModelScope.launch {
            preferencesRepo.setSelectedTerminal(terminal)
            repository.appendLog(LogLevel.INFO, "BROKER", "Selected trading terminal: ${terminal.displayName}.")
            _messages.emit("Trading engine set to ${terminal.displayName}.")
        }
    }

    fun setAccountMode(mode: AccountMode, doubleConfirmed: Boolean) {
        viewModelScope.launch {
            preferencesRepo.setAccountMode(AccountMode.DEMO, false)
            val currentAt = preferencesRepo.getAutoTradingConfigSnapshot()
            preferencesRepo.updateAutoTradingConfig(currentAt.copy(accountMode = AccountMode.DEMO))
            repository.appendLog(LogLevel.INFO, "RISK", "Trading mode managed by connected Exness account (Demo or Live).")
            _messages.emit("Trading mode follows your connected Exness account.")
        }
    }

    fun saveRiskSettings(settings: RiskSettings) {
        viewModelScope.launch {
            preferencesRepo.updateRiskSettings(settings)
            val currentAt = preferencesRepo.getAutoTradingConfigSnapshot()
            preferencesRepo.updateAutoTradingConfig(syncRiskSettingsToAutoTrading(currentAt, settings))
            repository.appendLog(
                LogLevel.INFO,
                "RISK",
                "Updated unified risk limits (applied to bots & auto-trade): max risk ${settings.maxRiskPercent}%, max daily loss $${settings.maxDailyLossUsd}, max lot ${settings.maxLotSize}, max open ${settings.maxOpenPositions}, max daily trades ${settings.maxDailyTrades}, UTC ${settings.tradingStartHourUtc}:00-${settings.tradingEndHourUtc}:00."
            )
            _messages.emit("Risk limits saved & applied to Auto-Trade.")
        }
    }

    // --- Side Candle Native Broker Engine Controls ---

    fun saveAutoTradingConfig(config: AutoTradingConfig) {
        viewModelScope.launch {
            preferencesRepo.updateAutoTradingConfig(config)
            val modeMsg = "${config.executionMode.label} • Exness API"
            repository.appendLog(LogLevel.INFO, "AUTO_TRADE", "Saved Auto-Trading Settings ($modeMsg).")
            _messages.emit("Auto-Trading Settings saved ($modeMsg).")
        }
    }

    fun refreshBrokerAccount(silent: Boolean = false, includeDeals: Boolean = true) {
        viewModelScope.launch {
            val snap = autoTradingOrchestrator.refreshAccountSnapshot(forceDeals = includeDeals)
            if (!silent) {
                _messages.emit(
                    when {
                        !snap.connected -> "Exness disconnected — open Settings → Exness Connection"
                        !snap.lastOrderSyncError.isNullOrBlank() -> "Exness sync error: ${snap.lastOrderSyncError}"
                        else -> "Exness refreshed • Balance $${String.format(Locale.US, "%,.2f", snap.balance)} • Equity $${String.format(Locale.US, "%,.2f", snap.equity)}"
                    }
                )
            }
        }
    }

    fun testOptionalBrokerServer(serverUrl: String, bearerToken: String) {
        viewModelScope.launch {
            preferencesRepo.updateAutoTradingConfig { it.copy(brokerServerBaseUrl = serverUrl.trim()) }
            val status = autoTradingOrchestrator.testOptionalBackendServer(serverUrl, bearerToken)
            _messages.emit(status.statusMessage)
        }
    }

    fun getLiveQuoteForSymbol(symbol: String): BrokerInstrumentQuote? =
        autoTradingOrchestrator.getLiveQuoteForSymbol(symbol)

    fun estimateManualOrder(
        symbol: String,
        direction: String,
        lotSize: Double,
        entryPriceOverride: Double?,
        stopLoss: Double?,
        takeProfit: Double?
    ): TradeEstimate = autoTradingOrchestrator.estimateManualOrder(
        symbol = symbol,
        direction = direction,
        lotSize = lotSize,
        entryPriceOverride = entryPriceOverride,
        stopLoss = stopLoss,
        takeProfit = takeProfit
    )

    fun submitManualOrder(
        symbol: String,
        direction: String,
        lotSize: Double,
        orderType: OrderExecutionType,
        entryPriceOverride: Double?,
        stopLoss: Double?,
        takeProfit: Double?
    ) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSubmittingManualOrder = true) }
            try {
                val res = autoTradingOrchestrator.submitManualOrder(
                    symbol = symbol,
                    direction = direction,
                    lotSize = lotSize,
                    orderType = orderType,
                    entryPriceOverride = entryPriceOverride,
                    stopLoss = stopLoss,
                    takeProfit = takeProfit
                )
                _messages.emit(res.message)
            } finally {
                _uiState.update { it.copy(isSubmittingManualOrder = false) }
            }
        }
    }

    fun modifyBrokerPositionSlTp(positionId: Long, newSl: Double?, newTp: Double?) {
        viewModelScope.launch {
            val res = autoTradingOrchestrator.modifyPositionSlTp(positionId, newSl, newTp)
            _messages.emit(res.message)
        }
    }

    fun partialCloseBrokerPosition(positionId: Long, closeVolume: Double) {
        viewModelScope.launch {
            val res = autoTradingOrchestrator.partialClosePosition(positionId, closeVolume)
            _messages.emit(res.message)
        }
    }

    fun closeBrokerPosition(positionId: Long) {
        viewModelScope.launch {
            val res = autoTradingOrchestrator.closePosition(positionId)
            _messages.emit(res.message)
        }
    }

    fun movePositionToBreakeven(positionId: Long) {
        viewModelScope.launch {
            val pos = autoTradingOrchestrator.liveOpenPositions.value.firstOrNull { it.id == positionId }
                ?: _uiState.value.openBrokerPositions.firstOrNull { it.id == positionId }
            if (pos == null) {
                _messages.emit("Position not found.")
                return@launch
            }
            if (pos.floatingPnlUsd <= 0.0) {
                _messages.emit("Breakeven requires the position to be in profit.")
                return@launch
            }
            val res = autoTradingOrchestrator.modifyPositionSlTp(
                positionId = pos.id,
                newSl = pos.entryPrice,
                newTp = pos.takeProfit
            )
            _messages.emit(
                if (res.success) "Stop Loss moved to breakeven (${SmartAlertEngine.formatPrice(pos.entryPrice)})"
                else res.message
            )
        }
    }

    fun closePositionsByFilter(profitableOnly: Boolean) {
        viewModelScope.launch {
            val liveList = autoTradingOrchestrator.liveOpenPositions.value.ifEmpty {
                _uiState.value.openBrokerPositions
            }
            val targets = liveList.filter { pos ->
                if (profitableOnly) pos.floatingPnlUsd > 0.0 else pos.floatingPnlUsd < 0.0
            }
            if (targets.isEmpty()) {
                _messages.emit(
                    if (profitableOnly) "No profitable open positions to close."
                    else "No losing open positions to close."
                )
                return@launch
            }
            var closedCount = 0
            targets.forEach { pos ->
                val res = autoTradingOrchestrator.closePosition(pos.id)
                if (res.success) closedCount++
            }
            val label = if (profitableOnly) "profitable" else "losing"
            _messages.emit("Closed $closedCount $label position${if (closedCount == 1) "" else "s"}.")
        }
    }

    fun closeAllBrokerPositions() {
        viewModelScope.launch {
            val msg = autoTradingOrchestrator.closeAllPositions()
            _uiState.update { it.copy(emergencyStopOpenPositionsPromptCount = null) }
            _messages.emit(msg)
        }
    }

    fun cancelPendingBrokerOrder(orderId: String) {
        viewModelScope.launch {
            val res = autoTradingOrchestrator.cancelPendingOrder(orderId)
            _messages.emit(res.message)
        }
    }

    fun approveAndExecuteSignal(signalId: Long) {
        viewModelScope.launch {
            val res = autoTradingOrchestrator.approveAndExecuteSignal(signalId)
            _messages.emit(res.message)
        }
    }

    fun dismissBrokerSignal(signalId: Long) {
        viewModelScope.launch {
            autoTradingOrchestrator.dismissSignal(signalId)
            _messages.emit("Signal dismissed.")
        }
    }

    fun dismissOrderFeedback() {
        autoTradingOrchestrator.dismissOrderFeedback()
    }

    fun triggerEmergencyStopWithPrompt() {
        val app = getApplication<Application>()
        ChartMarketMonitorService.stop(app)
        strategyMonitorEngine.stopMonitoring()
        viewModelScope.launch {
            preferencesRepo.setEngineStatus(EngineStatus.EMERGENCY_STOPPED)
            customStrategyCoordinator.emergencyStopAllBots(closeAllPaperPositions = false)
            val openPaperCount = _uiState.value.paperTrades.count { it.status == "OPEN" }
            val openBrokerCount = _uiState.value.openBrokerPositions.size
            val totalOpenCount = openBrokerCount + openPaperCount
            val msg = autoTradingOrchestrator.triggerEmergencyStop(closePositions = false)
            _uiState.update {
                it.copy(emergencyStopOpenPositionsPromptCount = if (totalOpenCount > 0) totalOpenCount else null)
            }
            _messages.emit(msg)
        }
    }

    fun dismissEmergencyStopPrompt() {
        _uiState.update { it.copy(emergencyStopOpenPositionsPromptCount = null) }
    }

    fun resetEmergencyStopLock() {
        autoTradingOrchestrator.resetEmergencyStop()
        viewModelScope.launch {
            preferencesRepo.setEngineStatus(EngineStatus.STOPPED)
            repository.appendLog(LogLevel.INFO, "RISK", "Emergency Stop cleared by user.")
            _messages.emit("Emergency Stop cleared. Auto trading remains OFF until re-enabled.")
        }
    }

    // ==================== 200 EMA Trendline Breakout Bot Actions ====================

    fun startEmaTrendlineBot() = emaTrendlineCoordinator.startBot()
    fun pauseEmaTrendlineBot() = emaTrendlineCoordinator.pauseBot()
    fun stopEmaTrendlineBot() = emaTrendlineCoordinator.stopBot()
    fun emergencyStopEmaTrendlineBot() = emaTrendlineCoordinator.triggerEmergencyStop()
    fun closeAllEmaTrendlinePositions() = emaTrendlineCoordinator.closeAllBotPositions()
    fun updateEmaTrendlineConfig(config: EmaTrendlineConfig) = emaTrendlineCoordinator.updateConfig(config)
    fun resetEmaTrendlineConfig() = emaTrendlineCoordinator.resetConfigToDefaults()
    fun confirmEmaTrendlineLiveMode() = emaTrendlineCoordinator.confirmAndEnableLiveMode()
    fun clearEmaTrendlineHistory() = emaTrendlineCoordinator.clearTradeHistory()
    fun cancelEmaTrendlineBacktest() = emaTrendlineCoordinator.cancelBacktest()

    fun runEmaTrendlineBacktest(params: BacktestParams, datasetSelection: String) {
        val st = _uiState.value
        val candles15m: List<OhlcvCandle> = if (datasetSelection == "ACTIVE_15M") {
            st.marketSnapshot.candles.map {
                OhlcvCandle(it.openTimeEpochMs, it.open, it.high, it.low, it.close, it.volume)
            }
        } else {
            st.recordedCandles
                .filter { it.datasetLabel == datasetSelection }
                .sortedBy { it.openTimeEpochMs }
                .map { it.toOhlcv() }
        }
        val label = if (datasetSelection == "ACTIVE_15M") {
            "${st.marketSnapshot.symbol} (${st.marketSnapshot.timeframe.label})"
        } else {
            datasetSelection
        }
        emaTrendlineCoordinator.runBacktest(candles15m, params, label)
    }

    // ==================== Webhooks, Heartbeat & Biometric Security ====================

    fun updateWebhookPreferences(prefs: WebhookPreferences) {
        viewModelScope.launch {
            preferencesRepo.updateWebhookPreferences(prefs)
            _messages.emit("Webhook settings saved on device.")
        }
    }

    fun sendTestWebhookAlert(prefs: WebhookPreferences) {
        viewModelScope.launch {
            preferencesRepo.updateWebhookPreferences(prefs)
            val report = webhookDispatcher.sendTestAlert(prefs)
            if (report.isSuccess) {
                _messages.emit("Test alert sent! ${report.summaryMessage()}")
            } else {
                _messages.emit("Webhook test issue: ${report.summaryMessage()}")
                repository.appendDiagnosticLog(
                    category = "WEBHOOK",
                    severity = "WARN",
                    symbol = "--",
                    timeframe = "--",
                    providerId = "WEBHOOK",
                    message = "Test alert failed: ${report.summaryMessage()}"
                )
            }
        }
    }

    fun updateSecurityPreferences(prefs: SecurityPreferences) {
        viewModelScope.launch {
            preferencesRepo.updateSecurityPreferences(prefs)
            _messages.emit(
                if (prefs.biometricAppLockEnabled) "Biometric App Lock enabled."
                else "Biometric App Lock disabled."
            )
        }
    }

    fun setUseDarkTheme(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepo.setUseDarkTheme(enabled)
        }
    }

    fun setNewsFilterEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepo.setNewsFilterEnabled(enabled)
            _messages.emit(
                if (enabled) "News Filter ON — bots pause around CPI, NFP & FOMC."
                else "News Filter OFF."
            )
        }
    }

    fun setNewsFilterBufferMinutes(minutes: Int) {
        viewModelScope.launch {
            preferencesRepo.setNewsFilterBufferMin(minutes)
        }
    }

    fun pingBrokerHeartbeatNow() {
        viewModelScope.launch(Dispatchers.IO) {
            heartbeatMonitor.pingNow()
        }
    }

    fun emitMessage(message: String) {
        viewModelScope.launch {
            _messages.emit(message)
        }
    }

    // ==================== AutoBot Run Quick-Control Actions ====================

    fun autoBotTurnOn(item: AutoBotRunItem) = autoBotRunController.turnBotOn(item)
    fun autoBotTurnOff(item: AutoBotRunItem) = autoBotRunController.turnBotOff(item)
    fun autoBotPause(item: AutoBotRunItem, duration: AutoBotPauseDuration) = autoBotRunController.pauseBot(item, duration)
    fun autoBotPauseAllRunning(items: List<AutoBotRunItem>, duration: AutoBotPauseDuration) = autoBotRunController.pauseAllRunning(items, duration)
    fun autoBotResumeNow(item: AutoBotRunItem) = autoBotRunController.resumeBotNow(item)
    fun autoBotTurnAllOff(items: List<AutoBotRunItem>) = autoBotRunController.turnAllOff(items)

    // ==================== HedgeBot Manual-Entry + Auto-Hedge Actions ====================

    fun toggleHedgeBotEnabled(enable: Boolean) {
        viewModelScope.launch {
            val ok = hedgeBotCoordinator.toggleEnabled(enable)
            if (!ok) {
                val reason = hedgeBotCoordinator.state.value.liveModeBlockedReason
                if (!reason.isNullOrBlank()) _messages.emit(reason)
            }
        }
    }

    fun pauseHedgeBot(durationMs: Long, label: String) {
        viewModelScope.launch {
            hedgeBotCoordinator.pauseFor(durationMs, label)
            _messages.emit("HedgeBot paused for $label")
        }
    }

    fun resumeHedgeBotNow() {
        viewModelScope.launch {
            hedgeBotCoordinator.resumeNow()
            _messages.emit("HedgeBot resumed")
        }
    }

    fun previewHedgeBotEdit(
        proposed: HedgeBotConfig,
        bypassRiskConfirm: Boolean = false,
        bypassThresholdConfirm: Boolean = false
    ): HedgeEditValidation = hedgeBotCoordinator.previewEditValidation(
        proposed = proposed,
        bypassRiskConfirm = bypassRiskConfirm,
        bypassThresholdConfirm = bypassThresholdConfirm
    )

    fun commitHedgeBotEdit(
        oldConfig: HedgeBotConfig,
        newConfig: HedgeBotConfig,
        summary: String,
        advisoryNote: String? = null
    ) {
        viewModelScope.launch {
            hedgeBotCoordinator.commitValidatedConfig(oldConfig, newConfig, summary, advisoryNote)
        }
    }

    fun undoHedgeBotEdit() {
        viewModelScope.launch {
            hedgeBotCoordinator.undoLastSettingChange()
        }
    }

    fun consumeHedgeBotToast() = hedgeBotCoordinator.consumeSettingToast()

    fun saveHedgeBotPreset(name: String) {
        viewModelScope.launch {
            val ok = hedgeBotCoordinator.saveNamedPreset(name)
            if (!ok) _messages.emit("Enter a preset name first.")
        }
    }

    fun loadHedgeBotPreset(preset: HedgeBotPreset) {
        viewModelScope.launch {
            hedgeBotCoordinator.loadPreset(preset)
        }
    }

    fun resetHedgeBotDefaults() {
        val cur = _uiState.value.hedgeBotState.config
        val defaults = HedgeBotEngine.buildSafeDefaults(symbol = cur.symbol).copy(
            isEnabled = cur.isEnabled,
            timeframe = cur.timeframe,
            magicNumber = if (_uiState.value.hedgeBotState.activeBasket != null) cur.magicNumber else com.sidecandle.app.hedgebot.HedgeBotDefaults.DEFAULT_MAGIC_NUMBER
        )
        viewModelScope.launch {
            hedgeBotCoordinator.commitValidatedConfig(cur, defaults, "Reset to Safe Defaults")
        }
    }

    fun placeHedgeBotManualLeg1(
        symbol: String,
        direction: String,
        lotSize: Double,
        stopLoss: Double?,
        takeProfit: Double?
    ) {
        viewModelScope.launch {
            val resp = autoTradingOrchestrator.withPendingOrderSide(direction) {
                hedgeBotCoordinator.placeManualLeg1AndAttach(
                    symbol = symbol,
                    direction = direction,
                    lotSize = lotSize,
                    stopLoss = stopLoss,
                    takeProfit = takeProfit
                )
            }
            if (resp.isConfirmed) {
                _messages.emit("Manual Leg 1 $direction $symbol (${String.format(Locale.US, "%.2f", lotSize)} lot) attached to HedgeBot")
            } else {
                _messages.emit(resp.message.ifBlank { "Manual entry failed" })
            }
        }
    }

    fun attachPositionToHedgeBot(position: BrokerPositionEntity) {
        viewModelScope.launch {
            hedgeBotCoordinator.attachExistingPosition(position, isAutoDetected = false)
            _messages.emit("Attached #${position.brokerOrderId.takeLast(6)} (${position.symbol}) to HedgeBot")
        }
    }

    fun emergencyCloseHedgeBasket(basketId: String) {
        viewModelScope.launch {
            val (closed, pnl) = hedgeBotCoordinator.executeCloseBasket(
                basketId = basketId,
                useCloseBy = _uiState.value.hedgeBotState.config.closeByOffsetting,
                closeReason = "EMERGENCY"
            )
            _messages.emit(
                if (closed > 0) "Closed $closed hedge leg(s) · Net ${HedgeBotEngine.formatSignedUsd(pnl)}"
                else "No open legs closed — synced with Exness. Refresh if closed externally."
            )
        }
    }

    fun closeHedgeBasketPair(basketId: String) {
        viewModelScope.launch {
            val (closed, pnl) = hedgeBotCoordinator.executeCloseBasket(
                basketId = basketId,
                useCloseBy = true,
                closeReason = "MANUAL_PAIR"
            )
            _messages.emit(
                if (closed > 0) "Close By settled $closed leg(s) · Net ${HedgeBotEngine.formatSignedUsd(pnl)}"
                else "No open legs closed — synced with Exness. Refresh if closed externally."
            )
        }
    }

    companion object {
        const val CURRENT_CHART_DATASET_KEY = "__CURRENT_CHART__"

        internal fun syncRiskSettingsToAutoTrading(
            existing: AutoTradingConfig,
            risk: RiskSettings
        ): AutoTradingConfig = existing.copy(
            riskPercentPerTrade = risk.maxRiskPercent.coerceIn(0.1, 10.0),
            maxDailyLossUsd = risk.maxDailyLossUsd.coerceIn(1.0, 100_000.0),
            fixedLotSize = existing.fixedLotSize.coerceAtMost(risk.maxLotSize.coerceAtLeast(0.01)),
            maxOpenPositions = risk.maxOpenPositions.coerceIn(1, 20),
            maxDailyTrades = risk.maxDailyTrades.coerceIn(1, 200),
            sessionStartHourUtc = risk.tradingStartHourUtc.coerceIn(0, 23),
            sessionEndHourUtc = risk.tradingEndHourUtc.coerceIn(0, 23)
        )
    }
}
