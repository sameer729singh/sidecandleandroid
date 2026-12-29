package com.sidecandle.app.autobotrun

import com.sidecandle.app.alerts.AlertRuntimeCoordinator
import com.sidecandle.app.customstrategy.CustomStrategyRuntimeCoordinator
import com.sidecandle.app.customstrategy.OhlcvCandle
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.data.prefs.SideCandlePreferencesRepository
import com.sidecandle.app.ematrendline.EmaTrendlineCoordinator
import com.sidecandle.app.marketdata.ChartTimeframe
import com.sidecandle.app.marketdata.MarketDataEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Application-scoped coordinator for AutoBot Run:
 * - Persists pauseUntil UTC timestamps in DataStore across navigation, backgrounding, and restarts.
 * - Runs a single lightweight 1s expiration loop ONLY while at least one pause timer exists.
 * - Resumes expired paused bots automatically (never touching bots manually turned OFF).
 * - Logs every manual ON, OFF, Pause (1m/1h), Resume Now, and Auto-Resume event to History > Alerts.
 */
class AutoBotRunController(
    private val scope: CoroutineScope,
    private val repository: SideCandleRepository,
    private val preferences: SideCandlePreferencesRepository,
    private val marketDataEngine: MarketDataEngine,
    private val customStrategyCoordinator: CustomStrategyRuntimeCoordinator,
    private val emaTrendlineCoordinator: EmaTrendlineCoordinator,
    private val alertCoordinator: AlertRuntimeCoordinator,
    private val hedgeBotCoordinator: com.sidecandle.app.hedgebot.HedgeBotCoordinator? = null,
    private val onEnsureMonitoringRunning: (() -> Unit)? = null
) {
    private val _toasts = MutableSharedFlow<String>(extraBufferCapacity = 24)
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()

    @Volatile
    private var timerLoopJob: Job? = null
    private var isStarted = false

    fun start() {
        if (isStarted) return
        isStarted = true
        scope.launch {
            preferences.botPauseTimersFlow.collect { timers ->
                if (timers.isEmpty()) {
                    timerLoopJob?.cancel()
                    timerLoopJob = null
                } else {
                    processExpiredTimers(timers)
                    ensureTimerLoopRunning()
                }
            }
        }
    }

    private fun ensureTimerLoopRunning() {
        if (timerLoopJob?.isActive == true) return
        timerLoopJob = scope.launch {
            while (isActive) {
                delay(1_000L)
                val timers = preferences.getBotPauseTimersSnapshot()
                if (timers.isEmpty()) break
                processExpiredTimers(timers)
            }
        }
    }

    private suspend fun processExpiredTimers(timers: Map<String, BotPauseRecord>) {
        val now = System.currentTimeMillis()
        val expired = timers.filter { (_, rec) -> rec.pauseUntilUtcMs <= now }
        if (expired.isEmpty()) return

        for ((botKey, record) in expired) {
            preferences.clearBotPauseTimer(botKey)
            resumeInternal(
                botKey = botKey,
                isAutoResume = true,
                durationLabel = record.durationLabel
            )
        }
    }

    fun turnBotOn(item: AutoBotRunItem) {
        scope.launch {
            preferences.clearBotPauseTimer(item.botKey)
            when (item.source) {
                AutoBotSource.CUSTOM -> {
                    val entity = item.customStrategyId?.let { repository.getCustomStrategyById(it) } ?: return@launch
                    val snap = marketDataEngine.snapshot.value
                    val initialCandles = if (snap.candles.isNotEmpty()) {
                        snap.candles.map {
                            OhlcvCandle(it.openTimeEpochMs, it.open, it.high, it.low, it.close, it.volume)
                        }
                    } else {
                        emptyList()
                    }
                    customStrategyCoordinator.startBot(entity, initialCandles)
                }
                AutoBotSource.BUILT_IN -> {
                    val id = item.builtInStrategyId ?: return@launch
                    repository.setStrategyEnabled(id, true)
                }
                AutoBotSource.EMA_200 -> {
                    emaTrendlineCoordinator.startBot()
                }
                AutoBotSource.HEDGE_BOT -> {
                    hedgeBotCoordinator?.toggleEnabled(true)
                }
            }
            onEnsureMonitoringRunning?.invoke()
            alertCoordinator.onBotLifecycleAuditEvent(
                botName = item.name,
                actionLabel = "Turned ON",
                reason = "Manually started on ${item.symbol} (${item.timeframe}).",
                instrument = item.symbol,
                timeframe = item.timeframe
            )
            _toasts.emit("${item.name} is now ON")
        }
    }

    fun turnBotOff(item: AutoBotRunItem) {
        scope.launch {
            preferences.clearBotPauseTimer(item.botKey)
            when (item.source) {
                AutoBotSource.CUSTOM -> {
                    val entity = item.customStrategyId?.let { repository.getCustomStrategyById(it) } ?: return@launch
                    customStrategyCoordinator.stopBot(entity)
                }
                AutoBotSource.BUILT_IN -> {
                    val id = item.builtInStrategyId ?: return@launch
                    repository.setStrategyEnabled(id, false)
                }
                AutoBotSource.EMA_200 -> {
                    emaTrendlineCoordinator.stopBot()
                }
                AutoBotSource.HEDGE_BOT -> {
                    hedgeBotCoordinator?.toggleEnabled(false)
                }
            }
            alertCoordinator.onBotLifecycleAuditEvent(
                botName = item.name,
                actionLabel = "Turned OFF",
                reason = "Stopped new entries manually. Existing open trades keep their SL/TP.",
                instrument = item.symbol,
                timeframe = item.timeframe
            )
            _toasts.emit("${item.name} turned OFF")
        }
    }

    fun pauseBot(item: AutoBotRunItem, duration: AutoBotPauseDuration) {
        scope.launch {
            val now = System.currentTimeMillis()
            val record = BotPauseRecord(
                pauseUntilUtcMs = now + duration.durationMs,
                durationLabel = duration.shortLabel,
                pausedAtUtcMs = now
            )
            preferences.setBotPauseTimer(item.botKey, record)
            applyEnginePause(item, duration)
            alertCoordinator.onBotLifecycleAuditEvent(
                botName = item.name,
                actionLabel = "Paused (${duration.shortLabel})",
                reason = "Paused for ${duration.shortLabel}. Auto-resumes automatically when timer ends.",
                instrument = item.symbol,
                timeframe = item.timeframe,
                isWarning = true
            )
            _toasts.emit("${item.name} paused for ${duration.shortLabel}")
        }
    }

    fun pauseAllRunning(items: List<AutoBotRunItem>, duration: AutoBotPauseDuration) {
        scope.launch {
            val running = items.filter { it.status == AutoBotRunStatus.RUNNING }
            if (running.isEmpty()) {
                _toasts.emit("No running bots to pause")
                return@launch
            }
            val now = System.currentTimeMillis()
            val records = running.associate { item ->
                item.botKey to BotPauseRecord(
                    pauseUntilUtcMs = now + duration.durationMs,
                    durationLabel = duration.shortLabel,
                    pausedAtUtcMs = now
                )
            }
            preferences.setBotPauseTimersBulk(records)
            running.forEach { item ->
                applyEnginePause(item, duration)
                alertCoordinator.onBotLifecycleAuditEvent(
                    botName = item.name,
                    actionLabel = "Paused (${duration.shortLabel})",
                    reason = "Paused via Pause All for ${duration.shortLabel}. Auto-resumes when timer ends.",
                    instrument = item.symbol,
                    timeframe = item.timeframe,
                    isWarning = true
                )
            }
            _toasts.emit("Paused ${running.size} running bot${if (running.size == 1) "" else "s"} for ${duration.shortLabel}")
        }
    }

    fun resumeBotNow(item: AutoBotRunItem) {
        scope.launch {
            preferences.clearBotPauseTimer(item.botKey)
            resumeInternal(
                botKey = item.botKey,
                isAutoResume = false,
                durationLabel = item.pauseDurationLabel ?: ""
            )
        }
    }

    fun turnAllOff(items: List<AutoBotRunItem>) {
        scope.launch {
            val active = items.filter { it.status != AutoBotRunStatus.OFF }
            preferences.clearAllBotPauseTimers()
            active.forEach { item ->
                when (item.source) {
                    AutoBotSource.CUSTOM -> {
                        val entity = item.customStrategyId?.let { repository.getCustomStrategyById(it) }
                        if (entity != null) customStrategyCoordinator.stopBot(entity)
                    }
                    AutoBotSource.BUILT_IN -> {
                        val id = item.builtInStrategyId
                        if (id != null) repository.setStrategyEnabled(id, false)
                    }
                    AutoBotSource.EMA_200 -> {
                        emaTrendlineCoordinator.stopBot()
                    }
                    AutoBotSource.HEDGE_BOT -> {
                        hedgeBotCoordinator?.toggleEnabled(false)
                    }
                }
                alertCoordinator.onBotLifecycleAuditEvent(
                    botName = item.name,
                    actionLabel = "Turned OFF",
                    reason = "Stopped via Turn All Off. Existing open trades keep their SL/TP.",
                    instrument = item.symbol,
                    timeframe = item.timeframe,
                    isWarning = true
                )
            }
            _toasts.emit("All bots turned OFF — open trades stay active with SL/TP")
        }
    }

    private suspend fun applyEnginePause(item: AutoBotRunItem, duration: AutoBotPauseDuration) {
        when (item.source) {
            AutoBotSource.CUSTOM -> {
                val entity = item.customStrategyId?.let { repository.getCustomStrategyById(it) } ?: return
                customStrategyCoordinator.pauseBot(entity)
            }
            AutoBotSource.BUILT_IN -> {
                val id = item.builtInStrategyId ?: return
                repository.setStrategyEnabled(id, false)
            }
            AutoBotSource.EMA_200 -> {
                emaTrendlineCoordinator.pauseBot()
            }
            AutoBotSource.HEDGE_BOT -> {
                hedgeBotCoordinator?.pauseFor(duration.durationMs, duration.shortLabel)
            }
        }
    }

    private suspend fun resumeInternal(
        botKey: String,
        isAutoResume: Boolean,
        durationLabel: String
    ) {
        val actionLabel = if (isAutoResume) "Auto-Resumed" else "Resumed Now"
        val reason = if (isAutoResume) {
            "Pause timer (${durationLabel.ifBlank { "cooldown" }}) finished — resumed automatically."
        } else {
            "Manually resumed before timer finished."
        }

        when {
            botKey == AutoBotRunKeys.HEDGE_BOT -> {
                hedgeBotCoordinator?.resumeNow(isAutoResume = isAutoResume)
                onEnsureMonitoringRunning?.invoke()
                _toasts.emit(
                    if (isAutoResume) "HedgeBot auto-resumed"
                    else "HedgeBot resumed"
                )
            }
            botKey == AutoBotRunKeys.EMA_200 -> {
                val ema = emaTrendlineCoordinator.state.value
                if (isAutoResume && (!ema.isEnabled || ema.emergencyStopped)) return
                emaTrendlineCoordinator.startBot()
                onEnsureMonitoringRunning?.invoke()
                alertCoordinator.onBotLifecycleAuditEvent(
                    botName = "200 EMA Trendline Breakout",
                    actionLabel = actionLabel,
                    reason = reason,
                    instrument = ema.config.symbol.ifBlank { "XAUUSD" },
                    timeframe = ChartTimeframe.M15.code
                )
                _toasts.emit(
                    if (isAutoResume) "200 EMA Trendline Breakout auto-resumed"
                    else "200 EMA Trendline Breakout resumed"
                )
            }
            botKey.startsWith("custom:") -> {
                val id = botKey.removePrefix("custom:").toLongOrNull() ?: return
                val entity = repository.getCustomStrategyById(id) ?: return
                if (isAutoResume && !entity.isEnabled) return
                val snap = marketDataEngine.snapshot.value
                val initialCandles = if (snap.candles.isNotEmpty()) {
                    snap.candles.map {
                        OhlcvCandle(it.openTimeEpochMs, it.open, it.high, it.low, it.close, it.volume)
                    }
                } else {
                    emptyList()
                }
                customStrategyCoordinator.startBot(entity, initialCandles)
                onEnsureMonitoringRunning?.invoke()
                val sym = entity.instrumentsCsv.split(',', ';', ' ').firstOrNull { it.isNotBlank() } ?: "XAUUSD"
                alertCoordinator.onBotLifecycleAuditEvent(
                    botName = entity.name,
                    actionLabel = actionLabel,
                    reason = reason,
                    instrument = sym,
                    timeframe = entity.timeframe.ifBlank { "5m" }
                )
                _toasts.emit(
                    if (isAutoResume) "${entity.name} auto-resumed"
                    else "${entity.name} resumed"
                )
            }
            botKey.startsWith("builtin:") -> {
                val id = botKey.removePrefix("builtin:").toLongOrNull() ?: return
                val strat = repository.getStrategiesSnapshot().firstOrNull { it.id == id } ?: return
                repository.setStrategyEnabled(id, true)
                onEnsureMonitoringRunning?.invoke()
                alertCoordinator.onBotLifecycleAuditEvent(
                    botName = strat.name,
                    actionLabel = actionLabel,
                    reason = reason,
                    instrument = strat.symbol.ifBlank { "XAUUSD" },
                    timeframe = strat.timeframe.ifBlank { "5m" }
                )
                _toasts.emit(
                    if (isAutoResume) "${strat.name} auto-resumed"
                    else "${strat.name} resumed"
                )
            }
        }
    }
}
