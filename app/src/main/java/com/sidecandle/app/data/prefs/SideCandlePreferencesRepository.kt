package com.sidecandle.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.sidecandle.app.alerts.AlertPreferences
import com.sidecandle.app.bridge.ExnessDemoBridgePrefs
import com.sidecandle.app.broker.AutoTradingConfig
import com.sidecandle.app.broker.AutoTradingExecutionMode
import com.sidecandle.app.broker.PositionSizingMode
import com.sidecandle.app.autobotrun.BotPauseRecord
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.domain.EnginePreferences
import com.sidecandle.app.domain.EngineStatus
import com.sidecandle.app.domain.RiskSettings
import com.sidecandle.app.domain.TradingTerminal
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.sideCandleDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "side_candle_preferences"
)

data class ChartWorkspacePreferences(
    val selectedSymbol: String = "XAUUSD",
    val selectedTimeframeCode: String = "5m",
    val chartStyle: String = "CANDLESTICK", // "CANDLESTICK", "LINE", "AREA"
    val showEma9: Boolean = true,
    val showEma21: Boolean = true,
    val showEma50: Boolean = true,
    val showEma200: Boolean = true,
    val showSma: Boolean = false,
    val smaPeriod: Int = 20,
    val showRsi: Boolean = true,
    val rsiPeriod: Int = 14,
    val showMacd: Boolean = false,
    val showBollinger: Boolean = false,
    val bollingerPeriod: Int = 20,
    val showAtr: Boolean = false,
    val atrPeriod: Int = 14,
    val showVwap: Boolean = false,
    val showPdhPdl: Boolean = true,
    val showSupportResistance: Boolean = true,
    val evaluateOnTick: Boolean = false, // false = confirmed candle close (anti-repainting default)
    val signalCooldownSec: Int = 60
)

data class WebhookPreferences(
    val telegramEnabled: Boolean = false,
    val telegramBotToken: String = "",
    val telegramChatId: String = "",
    val customWebhookEnabled: Boolean = false,
    val customWebhookUrl: String = "",
    val notifyTradeOpened: Boolean = true,
    val notifyTradeClosed: Boolean = true,
    val notifyDailySummary: Boolean = true,
    val notifyErrors: Boolean = true,
    val lastDailySummaryDate: String = ""
)

data class SecurityPreferences(
    val biometricAppLockEnabled: Boolean = false,
    val requireBiometricForLive: Boolean = true
)

class SideCandlePreferencesRepository(private val context: Context) {

    val preferencesFlow: Flow<EnginePreferences> = context.sideCandleDataStore.data.map { prefs ->
        val status = runCatching {
            EngineStatus.valueOf(prefs[KEY_ENGINE_STATUS] ?: EngineStatus.STOPPED.name)
        }.getOrDefault(EngineStatus.STOPPED)

        val terminal = runCatching {
            TradingTerminal.valueOf(prefs[KEY_SELECTED_TERMINAL] ?: TradingTerminal.SIDE_CANDLE.name)
        }.getOrDefault(TradingTerminal.SIDE_CANDLE)

        val accountMode = runCatching {
            AccountMode.valueOf(prefs[KEY_ACCOUNT_MODE] ?: AccountMode.DEMO.name)
        }.getOrDefault(AccountMode.DEMO)

        EnginePreferences(
            engineStatus = status,
            selectedTerminal = terminal,
            accountMode = accountMode,
            realModeDoubleConfirmed = prefs[KEY_REAL_CONFIRMED] ?: false,
            riskSettings = RiskSettings(
                maxRiskPercent = prefs[KEY_MAX_RISK_PERCENT] ?: 1.0,
                maxDailyLossUsd = prefs[KEY_MAX_DAILY_LOSS] ?: 500.0,
                maxLotSize = prefs[KEY_MAX_LOT_SIZE] ?: 5.0,
                maxOpenPositions = prefs[KEY_MAX_OPEN_POSITIONS] ?: 5,
                maxDailyTrades = prefs[KEY_MAX_DAILY_TRADES] ?: 25,
                tradingStartHourUtc = prefs[KEY_TRADING_START_HOUR] ?: 0,
                tradingEndHourUtc = prefs[KEY_TRADING_END_HOUR] ?: 23
            )
        )
    }

    val alertPreferencesFlow: Flow<AlertPreferences> = context.sideCandleDataStore.data.map { prefs ->
        AlertPreferences(
            masterEnabled = prefs[KEY_ALERT_MASTER_ENABLED] ?: true,
            fullScreenEnabled = prefs[KEY_ALERT_FULLSCREEN_ENABLED] ?: true,
            fullScreenAllAlerts = prefs[KEY_ALERT_FULLSCREEN_ALL] ?: true,
            voiceEnabled = prefs[KEY_ALERT_VOICE_ENABLED] ?: false,
            voiceAllAlerts = prefs[KEY_ALERT_VOICE_ALL] ?: true,
            voiceSpeechRate = (prefs[KEY_ALERT_VOICE_RATE] ?: 1.0f).coerceIn(0.6f, 1.6f),
            soundEnabled = prefs[KEY_ALERT_SOUND_ENABLED] ?: true,
            vibrationEnabled = prefs[KEY_ALERT_VIBRATION_ENABLED] ?: true,
            cooldownSeconds = (prefs[KEY_ALERT_COOLDOWN_SEC] ?: AlertPreferences.DEFAULT_COOLDOWN_SECONDS)
                .coerceIn(5, 3600),
            notifyStrategySignals = prefs[KEY_ALERT_CAT_SIGNALS] ?: true,
            notifyPotentialEntries = prefs[KEY_ALERT_CAT_POTENTIAL] ?: true,
            notifySlTpLevels = prefs[KEY_ALERT_CAT_SLTP] ?: true,
            notifyTrendChanges = prefs[KEY_ALERT_CAT_TREND] ?: true,
            notifySystemWarnings = prefs[KEY_ALERT_CAT_WARNINGS] ?: true,
            notifyTradingViewNotifications = prefs[KEY_ALERT_CAT_TV_PUSH] ?: true
        )
    }

    val autoTradingConfigFlow: Flow<AutoTradingConfig> = context.sideCandleDataStore.data.map { prefs ->
        AutoTradingConfig(
            autoTradingEnabled = prefs[KEY_AT_ENABLED] ?: true,
            executionMode = AutoTradingExecutionMode.fromRaw(prefs[KEY_AT_EXECUTION_MODE]),
            accountMode = AccountMode.DEMO,
            tradingSymbol = prefs[KEY_AT_SYMBOL] ?: "XAUUSD",
            positionSizingMode = PositionSizingMode.fromRaw(prefs[KEY_AT_SIZING_MODE]),
            fixedLotSize = (prefs[KEY_AT_FIXED_LOT] ?: 0.01).coerceIn(0.01, 50.0),
            riskPercentPerTrade = (prefs[KEY_AT_RISK_PCT] ?: 1.0).coerceIn(0.1, 10.0),
            defaultStopLossPoints = (prefs[KEY_AT_SL_POINTS] ?: 250.0).coerceIn(5.0, 50_000.0),
            defaultTakeProfitPoints = (prefs[KEY_AT_TP_POINTS] ?: 500.0).coerceIn(5.0, 100_000.0),
            maxOpenPositions = (prefs[KEY_AT_MAX_OPEN] ?: 5).coerceIn(1, 20),
            maxDailyLossUsd = (prefs[KEY_AT_MAX_DAILY_LOSS] ?: 500.0).coerceIn(1.0, 100_000.0),
            maxDailyTrades = (prefs[KEY_AT_MAX_DAILY_TRADES] ?: 25).coerceIn(1, 200),
            maxSpreadPoints = (prefs[KEY_AT_MAX_SPREAD] ?: 80.0).coerceIn(1.0, 5_000.0),
            sessionStartHourUtc = (prefs[KEY_AT_SESSION_START] ?: 0).coerceIn(0, 23),
            sessionEndHourUtc = (prefs[KEY_AT_SESSION_END] ?: 23).coerceIn(0, 23),
            selectedStrategyName = prefs[KEY_AT_SELECTED_STRATEGY] ?: "All Enabled Strategies",
            duplicateSignalCooldownSeconds = (prefs[KEY_AT_DUPLICATE_COOLDOWN] ?: 60).coerceIn(10, 3600),
            brokerServerBaseUrl = prefs[KEY_AT_BACKEND_BASE_URL] ?: ""
        )
    }

    val chartWorkspacePrefsFlow: Flow<ChartWorkspacePreferences> = context.sideCandleDataStore.data.map { prefs ->
        ChartWorkspacePreferences(
            selectedSymbol = (prefs[KEY_CW_SYMBOL] ?: "XAUUSD").uppercase(),
            selectedTimeframeCode = prefs[KEY_CW_TIMEFRAME] ?: "5m",
            chartStyle = prefs[KEY_CW_CHART_STYLE] ?: "CANDLESTICK",
            showEma9 = prefs[KEY_CW_EMA9] ?: true,
            showEma21 = prefs[KEY_CW_EMA21] ?: true,
            showEma50 = prefs[KEY_CW_EMA50] ?: true,
            showEma200 = prefs[KEY_CW_EMA200] ?: true,
            showSma = prefs[KEY_CW_SMA] ?: false,
            smaPeriod = (prefs[KEY_CW_SMA_PERIOD] ?: 20).coerceIn(2, 400),
            showRsi = prefs[KEY_CW_RSI] ?: true,
            rsiPeriod = (prefs[KEY_CW_RSI_PERIOD] ?: 14).coerceIn(2, 100),
            showMacd = prefs[KEY_CW_MACD] ?: false,
            showBollinger = prefs[KEY_CW_BB] ?: false,
            bollingerPeriod = (prefs[KEY_CW_BB_PERIOD] ?: 20).coerceIn(5, 100),
            showAtr = prefs[KEY_CW_ATR] ?: false,
            atrPeriod = (prefs[KEY_CW_ATR_PERIOD] ?: 14).coerceIn(2, 100),
            showVwap = prefs[KEY_CW_VWAP] ?: false,
            showPdhPdl = prefs[KEY_CW_PDH_PDL] ?: true,
            showSupportResistance = prefs[KEY_CW_SR] ?: true,
            evaluateOnTick = prefs[KEY_CW_EVAL_ON_TICK] ?: false,
            signalCooldownSec = (prefs[KEY_CW_SIGNAL_COOLDOWN] ?: 60).coerceIn(10, 3600)
        )
    }

    suspend fun getChartWorkspacePrefsSnapshot(): ChartWorkspacePreferences = chartWorkspacePrefsFlow.first()

    suspend fun updateChartWorkspacePrefs(update: (ChartWorkspacePreferences) -> ChartWorkspacePreferences) {
        val next = update(getChartWorkspacePrefsSnapshot())
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_CW_SYMBOL] = next.selectedSymbol.trim().uppercase().ifBlank { "XAUUSD" }
            prefs[KEY_CW_TIMEFRAME] = next.selectedTimeframeCode.ifBlank { "5m" }
            prefs[KEY_CW_CHART_STYLE] = next.chartStyle.ifBlank { "CANDLESTICK" }
            prefs[KEY_CW_EMA9] = next.showEma9
            prefs[KEY_CW_EMA21] = next.showEma21
            prefs[KEY_CW_EMA50] = next.showEma50
            prefs[KEY_CW_EMA200] = next.showEma200
            prefs[KEY_CW_SMA] = next.showSma
            prefs[KEY_CW_SMA_PERIOD] = next.smaPeriod.coerceIn(2, 400)
            prefs[KEY_CW_RSI] = next.showRsi
            prefs[KEY_CW_RSI_PERIOD] = next.rsiPeriod.coerceIn(2, 100)
            prefs[KEY_CW_MACD] = next.showMacd
            prefs[KEY_CW_BB] = next.showBollinger
            prefs[KEY_CW_BB_PERIOD] = next.bollingerPeriod.coerceIn(5, 100)
            prefs[KEY_CW_ATR] = next.showAtr
            prefs[KEY_CW_ATR_PERIOD] = next.atrPeriod.coerceIn(2, 100)
            prefs[KEY_CW_VWAP] = next.showVwap
            prefs[KEY_CW_PDH_PDL] = next.showPdhPdl
            prefs[KEY_CW_SR] = next.showSupportResistance
            prefs[KEY_CW_EVAL_ON_TICK] = next.evaluateOnTick
            prefs[KEY_CW_SIGNAL_COOLDOWN] = next.signalCooldownSec.coerceIn(10, 3600)
        }
    }

    suspend fun getAutoTradingConfigSnapshot(): AutoTradingConfig = autoTradingConfigFlow.first()

    suspend fun updateAutoTradingConfig(update: (AutoTradingConfig) -> AutoTradingConfig) {
        updateAutoTradingConfig(update(getAutoTradingConfigSnapshot()))
    }

    suspend fun updateAutoTradingConfig(config: AutoTradingConfig) {
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_AT_ENABLED] = config.autoTradingEnabled
            prefs[KEY_AT_EXECUTION_MODE] = config.executionMode.name
            prefs[KEY_AT_SYMBOL] = config.tradingSymbol.trim().uppercase().ifBlank { "XAUUSD" }
            prefs[KEY_AT_SIZING_MODE] = config.positionSizingMode.name
            prefs[KEY_AT_FIXED_LOT] = config.fixedLotSize.coerceIn(0.01, 50.0)
            prefs[KEY_AT_RISK_PCT] = config.riskPercentPerTrade.coerceIn(0.1, 10.0)
            prefs[KEY_AT_SL_POINTS] = config.defaultStopLossPoints.coerceIn(5.0, 50_000.0)
            prefs[KEY_AT_TP_POINTS] = config.defaultTakeProfitPoints.coerceIn(5.0, 100_000.0)
            prefs[KEY_AT_MAX_OPEN] = config.maxOpenPositions.coerceIn(1, 20)
            prefs[KEY_AT_MAX_DAILY_LOSS] = config.maxDailyLossUsd.coerceIn(1.0, 100_000.0)
            prefs[KEY_AT_MAX_DAILY_TRADES] = config.maxDailyTrades.coerceIn(1, 200)
            prefs[KEY_AT_MAX_SPREAD] = config.maxSpreadPoints.coerceIn(1.0, 5_000.0)
            prefs[KEY_AT_SESSION_START] = config.sessionStartHourUtc.coerceIn(0, 23)
            prefs[KEY_AT_SESSION_END] = config.sessionEndHourUtc.coerceIn(0, 23)
            prefs[KEY_AT_SELECTED_STRATEGY] = config.selectedStrategyName.ifBlank { "All Enabled Strategies" }
            prefs[KEY_AT_DUPLICATE_COOLDOWN] = config.duplicateSignalCooldownSeconds.coerceIn(10, 3600)
            prefs[KEY_AT_BACKEND_BASE_URL] = config.brokerServerBaseUrl.trim()
        }
    }

    /**
     * One-time preference upgrade so existing installs automatically transition to:
     * - Auto-Trade ON (`AUTOMATIC_EXECUTION`) for BUY/SELL alerts
     * - Voice Message Alerts OFF by default
     * Future manual toggles by the user are always preserved.
     */
    suspend fun ensureAutoTradeAndVoiceDefaultsV1() {
        context.sideCandleDataStore.edit { prefs ->
            if (prefs[KEY_MIGRATED_AUTO_TRADE_VOICE_V1] == true) return@edit
            prefs[KEY_AT_ENABLED] = true
            prefs[KEY_AT_EXECUTION_MODE] = AutoTradingExecutionMode.AUTOMATIC_EXECUTION.name
            prefs[KEY_ALERT_VOICE_ENABLED] = false
            prefs[KEY_MIGRATED_AUTO_TRADE_VOICE_V1] = true
        }
    }

    suspend fun setVoiceAlertsEnabled(enabled: Boolean) {
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_ALERT_VOICE_ENABLED] = enabled
        }
    }

    suspend fun getAlertPreferencesSnapshot(): AlertPreferences = alertPreferencesFlow.first()

    suspend fun getEnginePreferencesSnapshot(): EnginePreferences = preferencesFlow.first()

    suspend fun updateAlertPreferences(settings: AlertPreferences) {
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_ALERT_MASTER_ENABLED] = settings.masterEnabled
            prefs[KEY_ALERT_FULLSCREEN_ENABLED] = settings.fullScreenEnabled
            prefs[KEY_ALERT_FULLSCREEN_ALL] = settings.fullScreenAllAlerts
            prefs[KEY_ALERT_VOICE_ENABLED] = settings.voiceEnabled
            prefs[KEY_ALERT_VOICE_ALL] = settings.voiceAllAlerts
            prefs[KEY_ALERT_VOICE_RATE] = settings.voiceSpeechRate.coerceIn(0.6f, 1.6f)
            prefs[KEY_ALERT_SOUND_ENABLED] = settings.soundEnabled
            prefs[KEY_ALERT_VIBRATION_ENABLED] = settings.vibrationEnabled
            prefs[KEY_ALERT_COOLDOWN_SEC] = settings.cooldownSeconds.coerceIn(5, 3600)
            prefs[KEY_ALERT_CAT_SIGNALS] = settings.notifyStrategySignals
            prefs[KEY_ALERT_CAT_POTENTIAL] = settings.notifyPotentialEntries
            prefs[KEY_ALERT_CAT_SLTP] = settings.notifySlTpLevels
            prefs[KEY_ALERT_CAT_TREND] = settings.notifyTrendChanges
            prefs[KEY_ALERT_CAT_WARNINGS] = settings.notifySystemWarnings
            prefs[KEY_ALERT_CAT_TV_PUSH] = settings.notifyTradingViewNotifications
        }
    }

    suspend fun setEngineStatus(status: EngineStatus) {
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_ENGINE_STATUS] = status.name
        }
    }

    suspend fun setSelectedTerminal(terminal: TradingTerminal) {
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_SELECTED_TERMINAL] = terminal.name
        }
    }

    suspend fun setAccountMode(mode: AccountMode, doubleConfirmed: Boolean) {
        context.sideCandleDataStore.edit { prefs ->
            val effectiveMode = if (mode == AccountMode.REAL && doubleConfirmed) {
                AccountMode.REAL
            } else {
                AccountMode.DEMO
            }
            prefs[KEY_ACCOUNT_MODE] = effectiveMode.name
            prefs[KEY_REAL_CONFIRMED] = (effectiveMode == AccountMode.REAL)
        }
    }

    suspend fun updateRiskSettings(settings: RiskSettings) {
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_MAX_RISK_PERCENT] = settings.maxRiskPercent.coerceIn(0.1, 10.0)
            prefs[KEY_MAX_DAILY_LOSS] = settings.maxDailyLossUsd.coerceIn(1.0, 100_000.0)
            prefs[KEY_MAX_LOT_SIZE] = settings.maxLotSize.coerceIn(0.01, 50.0)
            prefs[KEY_MAX_OPEN_POSITIONS] = settings.maxOpenPositions.coerceIn(1, 20)
            prefs[KEY_MAX_DAILY_TRADES] = settings.maxDailyTrades.coerceIn(1, 200)
            prefs[KEY_TRADING_START_HOUR] = settings.tradingStartHourUtc.coerceIn(0, 23)
            prefs[KEY_TRADING_END_HOUR] = settings.tradingEndHourUtc.coerceIn(0, 23)
        }
    }

    val webhookPreferencesFlow: Flow<WebhookPreferences> = context.sideCandleDataStore.data.map { prefs ->
        WebhookPreferences(
            telegramEnabled = prefs[KEY_WH_TG_ENABLED] ?: false,
            telegramBotToken = prefs[KEY_WH_TG_TOKEN] ?: "",
            telegramChatId = prefs[KEY_WH_TG_CHAT_ID] ?: "",
            customWebhookEnabled = prefs[KEY_WH_CUSTOM_ENABLED] ?: false,
            customWebhookUrl = prefs[KEY_WH_CUSTOM_URL] ?: "",
            notifyTradeOpened = prefs[KEY_WH_NOTIFY_OPEN] ?: true,
            notifyTradeClosed = prefs[KEY_WH_NOTIFY_CLOSE] ?: true,
            notifyDailySummary = prefs[KEY_WH_NOTIFY_DAILY] ?: true,
            notifyErrors = prefs[KEY_WH_NOTIFY_ERRORS] ?: true,
            lastDailySummaryDate = prefs[KEY_WH_LAST_DAILY_DATE] ?: ""
        )
    }

    suspend fun getWebhookPreferencesSnapshot(): WebhookPreferences = webhookPreferencesFlow.first()

    suspend fun updateWebhookPreferences(settings: WebhookPreferences) {
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_WH_TG_ENABLED] = settings.telegramEnabled
            prefs[KEY_WH_TG_TOKEN] = settings.telegramBotToken.trim()
            prefs[KEY_WH_TG_CHAT_ID] = settings.telegramChatId.trim()
            prefs[KEY_WH_CUSTOM_ENABLED] = settings.customWebhookEnabled
            prefs[KEY_WH_CUSTOM_URL] = settings.customWebhookUrl.trim()
            prefs[KEY_WH_NOTIFY_OPEN] = settings.notifyTradeOpened
            prefs[KEY_WH_NOTIFY_CLOSE] = settings.notifyTradeClosed
            prefs[KEY_WH_NOTIFY_DAILY] = settings.notifyDailySummary
            prefs[KEY_WH_NOTIFY_ERRORS] = settings.notifyErrors
            prefs[KEY_WH_LAST_DAILY_DATE] = settings.lastDailySummaryDate.trim()
        }
    }

    val securityPreferencesFlow: Flow<SecurityPreferences> = context.sideCandleDataStore.data.map { prefs ->
        SecurityPreferences(
            biometricAppLockEnabled = prefs[KEY_SEC_APP_LOCK] ?: false,
            requireBiometricForLive = prefs[KEY_SEC_LIVE_BIOMETRIC] ?: true
        )
    }

    suspend fun updateSecurityPreferences(settings: SecurityPreferences) {
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_SEC_APP_LOCK] = settings.biometricAppLockEnabled
            prefs[KEY_SEC_LIVE_BIOMETRIC] = settings.requireBiometricForLive
        }
    }

    val useDarkThemeFlow: Flow<Boolean> = context.sideCandleDataStore.data.map { prefs ->
        prefs[KEY_USE_DARK_THEME] ?: false
    }

    suspend fun setUseDarkTheme(enabled: Boolean) {
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_USE_DARK_THEME] = enabled
        }
    }

    val newsFilterEnabledFlow: Flow<Boolean> = context.sideCandleDataStore.data.map { prefs ->
        prefs[KEY_NEWS_FILTER_ENABLED] ?: true
    }

    val newsFilterBufferMinFlow: Flow<Int> = context.sideCandleDataStore.data.map { prefs ->
        (prefs[KEY_NEWS_FILTER_BUFFER_MIN] ?: 15).coerceIn(5, 60)
    }

    suspend fun setNewsFilterEnabled(enabled: Boolean) {
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_NEWS_FILTER_ENABLED] = enabled
        }
    }

    suspend fun setNewsFilterBufferMin(minutes: Int) {
        context.sideCandleDataStore.edit { prefs ->
            prefs[KEY_NEWS_FILTER_BUFFER_MIN] = minutes.coerceIn(5, 60)
        }
    }

    val botPauseTimersFlow: Flow<Map<String, BotPauseRecord>> = context.sideCandleDataStore.data.map { prefs ->
        decodePauseTimers(prefs[KEY_AUTOBOT_PAUSE_TIMERS])
    }

    suspend fun getBotPauseTimersSnapshot(): Map<String, BotPauseRecord> = botPauseTimersFlow.first()

    suspend fun setBotPauseTimer(botKey: String, record: BotPauseRecord) {
        context.sideCandleDataStore.edit { prefs ->
            val map = decodePauseTimers(prefs[KEY_AUTOBOT_PAUSE_TIMERS]).toMutableMap()
            map[botKey] = record
            prefs[KEY_AUTOBOT_PAUSE_TIMERS] = encodePauseTimers(map)
        }
    }

    suspend fun setBotPauseTimersBulk(records: Map<String, BotPauseRecord>) {
        if (records.isEmpty()) return
        context.sideCandleDataStore.edit { prefs ->
            val map = decodePauseTimers(prefs[KEY_AUTOBOT_PAUSE_TIMERS]).toMutableMap()
            map.putAll(records)
            prefs[KEY_AUTOBOT_PAUSE_TIMERS] = encodePauseTimers(map)
        }
    }

    suspend fun clearBotPauseTimer(botKey: String) {
        context.sideCandleDataStore.edit { prefs ->
            val map = decodePauseTimers(prefs[KEY_AUTOBOT_PAUSE_TIMERS]).toMutableMap()
            if (map.remove(botKey) != null) {
                prefs[KEY_AUTOBOT_PAUSE_TIMERS] = encodePauseTimers(map)
            }
        }
    }

    suspend fun clearAllBotPauseTimers() {
        context.sideCandleDataStore.edit { prefs ->
            prefs.remove(KEY_AUTOBOT_PAUSE_TIMERS)
        }
    }

    val exnessDemoBridgePrefsFlow: Flow<ExnessDemoBridgePrefs> = context.sideCandleDataStore.data.map { prefs ->
        ExnessDemoBridgePrefs(
            runnerBaseUrl = prefs[KEY_BRIDGE_RUNNER_URL] ?: "http://192.168.1.100:8787",
            pairingToken = prefs[KEY_BRIDGE_PAIRING_TOKEN] ?: "",
            autoPublishEnabled = prefs[KEY_BRIDGE_AUTO_PUBLISH] ?: true,
            defaultLotSize = (prefs[KEY_BRIDGE_LOT_SIZE] ?: 0.01).coerceIn(0.01, 100.0),
            stopLossPoints = (prefs[KEY_BRIDGE_SL_POINTS] ?: 0.0).coerceAtLeast(0.0),
            takeProfitPoints = (prefs[KEY_BRIDGE_TP_POINTS] ?: 0.0).coerceAtLeast(0.0)
        )
    }

    suspend fun getExnessDemoBridgePrefsSnapshot(): ExnessDemoBridgePrefs =
        exnessDemoBridgePrefsFlow.first()

    suspend fun updateExnessDemoBridgePrefs(transform: (ExnessDemoBridgePrefs) -> ExnessDemoBridgePrefs) {
        context.sideCandleDataStore.edit { prefs ->
            val current = ExnessDemoBridgePrefs(
                runnerBaseUrl = prefs[KEY_BRIDGE_RUNNER_URL] ?: "http://192.168.1.100:8787",
                pairingToken = prefs[KEY_BRIDGE_PAIRING_TOKEN] ?: "",
                autoPublishEnabled = prefs[KEY_BRIDGE_AUTO_PUBLISH] ?: true,
                defaultLotSize = (prefs[KEY_BRIDGE_LOT_SIZE] ?: 0.01).coerceIn(0.01, 100.0),
                stopLossPoints = (prefs[KEY_BRIDGE_SL_POINTS] ?: 0.0).coerceAtLeast(0.0),
                takeProfitPoints = (prefs[KEY_BRIDGE_TP_POINTS] ?: 0.0).coerceAtLeast(0.0)
            )
            val next = transform(current)
            prefs[KEY_BRIDGE_RUNNER_URL] = next.runnerBaseUrl.trim()
            prefs[KEY_BRIDGE_PAIRING_TOKEN] = next.pairingToken.trim()
            prefs[KEY_BRIDGE_AUTO_PUBLISH] = next.autoPublishEnabled
            prefs[KEY_BRIDGE_LOT_SIZE] = next.defaultLotSize.coerceIn(0.01, 100.0)
            prefs[KEY_BRIDGE_SL_POINTS] = next.stopLossPoints.coerceAtLeast(0.0)
            prefs[KEY_BRIDGE_TP_POINTS] = next.takeProfitPoints.coerceAtLeast(0.0)
        }
    }

    private fun decodePauseTimers(raw: String?): Map<String, BotPauseRecord> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val root = org.json.JSONObject(raw)
            val result = mutableMapOf<String, BotPauseRecord>()
            val keys = root.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val obj = root.optJSONObject(key) ?: continue
                val until = obj.optLong("until", 0L)
                if (until > 0L) {
                    result[key] = BotPauseRecord(
                        pauseUntilUtcMs = until,
                        durationLabel = obj.optString("label", "1m"),
                        pausedAtUtcMs = obj.optLong("pausedAt", 0L)
                    )
                }
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun encodePauseTimers(map: Map<String, BotPauseRecord>): String {
        val root = org.json.JSONObject()
        map.forEach { (key, record) ->
            val obj = org.json.JSONObject()
                .put("until", record.pauseUntilUtcMs)
                .put("label", record.durationLabel)
                .put("pausedAt", record.pausedAtUtcMs)
            root.put(key, obj)
        }
        return root.toString()
    }

    companion object {
        private val KEY_ENGINE_STATUS = stringPreferencesKey("engine_status")
        private val KEY_SELECTED_TERMINAL = stringPreferencesKey("selected_terminal")
        private val KEY_ACCOUNT_MODE = stringPreferencesKey("account_mode")
        private val KEY_REAL_CONFIRMED = booleanPreferencesKey("real_mode_double_confirmed")
        private val KEY_MAX_RISK_PERCENT = doublePreferencesKey("max_risk_percent")
        private val KEY_MAX_DAILY_LOSS = doublePreferencesKey("max_daily_loss_usd")
        private val KEY_MAX_LOT_SIZE = doublePreferencesKey("max_lot_size")
        private val KEY_MAX_OPEN_POSITIONS = intPreferencesKey("max_open_positions")
        private val KEY_MAX_DAILY_TRADES = intPreferencesKey("max_daily_trades")
        private val KEY_TRADING_START_HOUR = intPreferencesKey("trading_start_hour_utc")
        private val KEY_TRADING_END_HOUR = intPreferencesKey("trading_end_hour_utc")

        private val KEY_ALERT_MASTER_ENABLED = booleanPreferencesKey("alert_master_enabled")
        private val KEY_ALERT_FULLSCREEN_ENABLED = booleanPreferencesKey("alert_fullscreen_enabled")
        private val KEY_ALERT_FULLSCREEN_ALL = booleanPreferencesKey("alert_fullscreen_all_alerts")
        private val KEY_ALERT_VOICE_ENABLED = booleanPreferencesKey("alert_voice_enabled")
        private val KEY_ALERT_VOICE_ALL = booleanPreferencesKey("alert_voice_all_alerts")
        private val KEY_ALERT_VOICE_RATE = floatPreferencesKey("alert_voice_speech_rate")
        private val KEY_ALERT_SOUND_ENABLED = booleanPreferencesKey("alert_sound_enabled")
        private val KEY_ALERT_VIBRATION_ENABLED = booleanPreferencesKey("alert_vibration_enabled")
        private val KEY_ALERT_COOLDOWN_SEC = intPreferencesKey("alert_cooldown_seconds")
        private val KEY_ALERT_CAT_SIGNALS = booleanPreferencesKey("alert_cat_strategy_signals")
        private val KEY_ALERT_CAT_POTENTIAL = booleanPreferencesKey("alert_cat_potential_entries")
        private val KEY_ALERT_CAT_SLTP = booleanPreferencesKey("alert_cat_sl_tp_levels")
        private val KEY_ALERT_CAT_TREND = booleanPreferencesKey("alert_cat_trend_changes")
        private val KEY_ALERT_CAT_WARNINGS = booleanPreferencesKey("alert_cat_system_warnings")
        private val KEY_ALERT_CAT_TV_PUSH = booleanPreferencesKey("alert_cat_tv_notifications")

        private val KEY_AT_ENABLED = booleanPreferencesKey("at_enabled")
        private val KEY_AT_EXECUTION_MODE = stringPreferencesKey("at_execution_mode")
        private val KEY_AT_SYMBOL = stringPreferencesKey("at_symbol")
        private val KEY_AT_SIZING_MODE = stringPreferencesKey("at_sizing_mode")
        private val KEY_AT_FIXED_LOT = doublePreferencesKey("at_fixed_lot")
        private val KEY_AT_RISK_PCT = doublePreferencesKey("at_risk_pct")
        private val KEY_AT_SL_POINTS = doublePreferencesKey("at_sl_points")
        private val KEY_AT_TP_POINTS = doublePreferencesKey("at_tp_points")
        private val KEY_AT_MAX_OPEN = intPreferencesKey("at_max_open")
        private val KEY_AT_MAX_DAILY_LOSS = doublePreferencesKey("at_max_daily_loss")
        private val KEY_AT_MAX_DAILY_TRADES = intPreferencesKey("at_max_daily_trades")
        private val KEY_AT_MAX_SPREAD = doublePreferencesKey("at_max_spread")
        private val KEY_AT_SESSION_START = intPreferencesKey("at_session_start_utc")
        private val KEY_AT_SESSION_END = intPreferencesKey("at_session_end_utc")
        private val KEY_AT_SELECTED_STRATEGY = stringPreferencesKey("at_selected_strategy")
        private val KEY_AT_DUPLICATE_COOLDOWN = intPreferencesKey("at_duplicate_cooldown")
        private val KEY_AT_BACKEND_BASE_URL = stringPreferencesKey("at_backend_base_url")

        private val KEY_CW_SYMBOL = stringPreferencesKey("cw_symbol")
        private val KEY_CW_TIMEFRAME = stringPreferencesKey("cw_timeframe")
        private val KEY_CW_CHART_STYLE = stringPreferencesKey("cw_chart_style")
        private val KEY_CW_EMA9 = booleanPreferencesKey("cw_ema9")
        private val KEY_CW_EMA21 = booleanPreferencesKey("cw_ema21")
        private val KEY_CW_EMA50 = booleanPreferencesKey("cw_ema50")
        private val KEY_CW_EMA200 = booleanPreferencesKey("cw_ema200")
        private val KEY_CW_SMA = booleanPreferencesKey("cw_sma")
        private val KEY_CW_SMA_PERIOD = intPreferencesKey("cw_sma_period")
        private val KEY_CW_RSI = booleanPreferencesKey("cw_rsi")
        private val KEY_CW_RSI_PERIOD = intPreferencesKey("cw_rsi_period")
        private val KEY_CW_MACD = booleanPreferencesKey("cw_macd")
        private val KEY_CW_BB = booleanPreferencesKey("cw_bb")
        private val KEY_CW_BB_PERIOD = intPreferencesKey("cw_bb_period")
        private val KEY_CW_ATR = booleanPreferencesKey("cw_atr")
        private val KEY_CW_ATR_PERIOD = intPreferencesKey("cw_atr_period")
        private val KEY_CW_VWAP = booleanPreferencesKey("cw_vwap")
        private val KEY_CW_PDH_PDL = booleanPreferencesKey("cw_pdh_pdl")
        private val KEY_CW_SR = booleanPreferencesKey("cw_sr")
        private val KEY_CW_EVAL_ON_TICK = booleanPreferencesKey("cw_eval_on_tick")
        private val KEY_CW_SIGNAL_COOLDOWN = intPreferencesKey("cw_signal_cooldown")
        private val KEY_MIGRATED_AUTO_TRADE_VOICE_V1 = booleanPreferencesKey("migrated_auto_trade_voice_v1")

        private val KEY_WH_TG_ENABLED = booleanPreferencesKey("wh_tg_enabled")
        private val KEY_WH_TG_TOKEN = stringPreferencesKey("wh_tg_token")
        private val KEY_WH_TG_CHAT_ID = stringPreferencesKey("wh_tg_chat_id")
        private val KEY_WH_CUSTOM_ENABLED = booleanPreferencesKey("wh_custom_enabled")
        private val KEY_WH_CUSTOM_URL = stringPreferencesKey("wh_custom_url")
        private val KEY_WH_NOTIFY_OPEN = booleanPreferencesKey("wh_notify_open")
        private val KEY_WH_NOTIFY_CLOSE = booleanPreferencesKey("wh_notify_close")
        private val KEY_WH_NOTIFY_DAILY = booleanPreferencesKey("wh_notify_daily")
        private val KEY_WH_NOTIFY_ERRORS = booleanPreferencesKey("wh_notify_errors")
        private val KEY_WH_LAST_DAILY_DATE = stringPreferencesKey("wh_last_daily_date")

        private val KEY_SEC_APP_LOCK = booleanPreferencesKey("sec_biometric_app_lock")
        private val KEY_SEC_LIVE_BIOMETRIC = booleanPreferencesKey("sec_live_biometric")
        private val KEY_AUTOBOT_PAUSE_TIMERS = stringPreferencesKey("autobot_pause_timers_json")
        private val KEY_USE_DARK_THEME = booleanPreferencesKey("ui_use_dark_theme")
        private val KEY_NEWS_FILTER_ENABLED = booleanPreferencesKey("news_filter_enabled")
        private val KEY_NEWS_FILTER_BUFFER_MIN = intPreferencesKey("news_filter_buffer_min")

        private val KEY_BRIDGE_RUNNER_URL = stringPreferencesKey("exness_demo_runner_url")
        private val KEY_BRIDGE_PAIRING_TOKEN = stringPreferencesKey("exness_demo_pairing_token")
        private val KEY_BRIDGE_AUTO_PUBLISH = booleanPreferencesKey("exness_demo_auto_publish")
        private val KEY_BRIDGE_LOT_SIZE = doublePreferencesKey("exness_demo_lot_size")
        private val KEY_BRIDGE_SL_POINTS = doublePreferencesKey("exness_demo_sl_points")
        private val KEY_BRIDGE_TP_POINTS = doublePreferencesKey("exness_demo_tp_points")
    }
}
