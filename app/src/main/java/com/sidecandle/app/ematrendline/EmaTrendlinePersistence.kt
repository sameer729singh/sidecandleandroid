package com.sidecandle.app.ematrendline

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.first

private val Context.emaTrendlineDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ema_trendline_bot_store"
)

data class PersistedEmaTrendlineSnapshot(
    val config: EmaTrendlineConfig = EmaTrendlineConfig(),
    val isEnabled: Boolean = false,
    val isPaused: Boolean = false,
    val emergencyStopped: Boolean = false,
    val liveModeConfirmed: Boolean = false,
    val lastProcessed15mBarMs: Long = 0L,
    val openTrades: List<EmaTrendlineTrade> = emptyList(),
    val closedTrades: List<EmaTrendlineTrade> = emptyList(),
    val decisionLogs: List<DecisionLogEntry> = emptyList(),
    val usedSetupKeys: Set<String> = emptySet(),
    val dailyStats: DailyRiskStats = DailyRiskStats()
)

/**
 * Isolated DataStore persistence for the 200 EMA Trendline Breakout bot.
 * Kept completely separate from existing Room bot tables and preferences so
 * existing bots and chart configurations are never altered or risked.
 */
class EmaTrendlinePersistence(private val context: Context) {

    private val moshi: Moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()

    private val configAdapter = moshi.adapter(EmaTrendlineConfig::class.java)
    private val dailyStatsAdapter = moshi.adapter(DailyRiskStats::class.java)
    private val tradesAdapter = moshi.adapter<List<EmaTrendlineTrade>>(
        Types.newParameterizedType(List::class.java, EmaTrendlineTrade::class.java)
    )
    private val logsAdapter = moshi.adapter<List<DecisionLogEntry>>(
        Types.newParameterizedType(List::class.java, DecisionLogEntry::class.java)
    )
    private val keysAdapter = moshi.adapter<List<String>>(
        Types.newParameterizedType(List::class.java, String::class.java)
    )

    suspend fun load(): PersistedEmaTrendlineSnapshot {
        val prefs = context.emaTrendlineDataStore.data.first()
        val config = prefs[KEY_CONFIG]?.let { runCatching { configAdapter.fromJson(it) }.getOrNull() }
            ?.sanitized() ?: EmaTrendlineConfig()
        val openTrades = prefs[KEY_OPEN_TRADES]?.let { runCatching { tradesAdapter.fromJson(it) }.getOrNull() }.orEmpty()
        val closedTrades = prefs[KEY_CLOSED_TRADES]?.let { runCatching { tradesAdapter.fromJson(it) }.getOrNull() }.orEmpty()
        val logs = prefs[KEY_DECISION_LOGS]?.let { runCatching { logsAdapter.fromJson(it) }.getOrNull() }.orEmpty()
        val usedKeys = prefs[KEY_USED_KEYS]?.let { runCatching { keysAdapter.fromJson(it) }.getOrNull() }?.toSet().orEmpty()
        val daily = prefs[KEY_DAILY_STATS]?.let { runCatching { dailyStatsAdapter.fromJson(it) }.getOrNull() } ?: DailyRiskStats()

        return PersistedEmaTrendlineSnapshot(
            config = config,
            isEnabled = prefs[KEY_ENABLED] ?: false,
            isPaused = prefs[KEY_PAUSED] ?: false,
            emergencyStopped = prefs[KEY_EMERGENCY_STOPPED] ?: false,
            liveModeConfirmed = prefs[KEY_LIVE_CONFIRMED] ?: false,
            lastProcessed15mBarMs = prefs[KEY_LAST_BAR_MS] ?: 0L,
            openTrades = openTrades,
            closedTrades = closedTrades,
            decisionLogs = logs,
            usedSetupKeys = usedKeys,
            dailyStats = daily
        )
    }

    suspend fun save(snapshot: PersistedEmaTrendlineSnapshot) {
        context.emaTrendlineDataStore.edit { prefs ->
            prefs[KEY_CONFIG] = configAdapter.toJson(snapshot.config.sanitized())
            prefs[KEY_ENABLED] = snapshot.isEnabled
            prefs[KEY_PAUSED] = snapshot.isPaused
            prefs[KEY_EMERGENCY_STOPPED] = snapshot.emergencyStopped
            prefs[KEY_LIVE_CONFIRMED] = snapshot.liveModeConfirmed
            prefs[KEY_LAST_BAR_MS] = snapshot.lastProcessed15mBarMs
            prefs[KEY_OPEN_TRADES] = tradesAdapter.toJson(snapshot.openTrades)
            prefs[KEY_CLOSED_TRADES] = tradesAdapter.toJson(snapshot.closedTrades.takeLast(MAX_CLOSED_TRADES))
            prefs[KEY_DECISION_LOGS] = logsAdapter.toJson(snapshot.decisionLogs.takeLast(MAX_DECISION_LOGS))
            prefs[KEY_USED_KEYS] = keysAdapter.toJson(snapshot.usedSetupKeys.toList().takeLast(MAX_USED_KEYS))
            prefs[KEY_DAILY_STATS] = dailyStatsAdapter.toJson(snapshot.dailyStats)
        }
    }

    companion object {
        private const val MAX_CLOSED_TRADES = 300
        private const val MAX_DECISION_LOGS = 200
        private const val MAX_USED_KEYS = 400

        private val KEY_CONFIG = stringPreferencesKey("etb_config_json")
        private val KEY_ENABLED = booleanPreferencesKey("etb_enabled")
        private val KEY_PAUSED = booleanPreferencesKey("etb_paused")
        private val KEY_EMERGENCY_STOPPED = booleanPreferencesKey("etb_emergency_stopped")
        private val KEY_LIVE_CONFIRMED = booleanPreferencesKey("etb_live_confirmed")
        private val KEY_LAST_BAR_MS = longPreferencesKey("etb_last_15m_bar_ms")
        private val KEY_OPEN_TRADES = stringPreferencesKey("etb_open_trades_json")
        private val KEY_CLOSED_TRADES = stringPreferencesKey("etb_closed_trades_json")
        private val KEY_DECISION_LOGS = stringPreferencesKey("etb_decision_logs_json")
        private val KEY_USED_KEYS = stringPreferencesKey("etb_used_setup_keys_json")
        private val KEY_DAILY_STATS = stringPreferencesKey("etb_daily_stats_json")
    }
}
