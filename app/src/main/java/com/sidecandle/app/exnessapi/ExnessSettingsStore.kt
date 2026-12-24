package com.sidecandle.app.exnessapi

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Stores strictly non-secret Exness FastAPI client preferences, dedup signal IDs,
 * daily trade counters, and execution history. Zero Exness API keys are stored on Android.
 */
class ExnessSettingsStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadSettings(): ExnessApiSettings = loadSettingsWithSanitization().first

    /**
     * Loads settings and immediately wipes any previously saved secret-shaped value
     * from backendBaseUrl so mistyped Exness keys never remain on disk.
     */
    fun loadSettingsWithSanitization(): Pair<ExnessApiSettings, Boolean> {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return ExnessApiSettings() to false
        return runCatching {
            val j = JSONObject(raw)
            val storedUrl = j.optString("backendBaseUrl", "").trim()
            val secretCleared = ExnessSecretScrubber.looksLikeExnessCredential(storedUrl)
            val loaded = ExnessApiSettings(
                backendBaseUrl = if (secretCleared) "" else storedUrl,
                defaultLotSize = j.optDouble("defaultLotSize", 0.01).coerceIn(0.01, 100.0),
                stopLossPoints = j.optDouble("stopLossPoints", 0.0).coerceAtLeast(0.0),
                takeProfitPoints = j.optDouble("takeProfitPoints", 0.0).coerceAtLeast(0.0),
                maxTradesPerDay = j.optInt("maxTradesPerDay", 10).coerceIn(1, 500),
                maxLossPerDayUsd = j.optDouble("maxLossPerDayUsd", 100.0).coerceAtLeast(0.0),
                oneOpenPerSymbol = j.optBoolean("oneOpenPerSymbol", true),
                allowedSymbolsCsv = j.optString("allowedSymbolsCsv", "")
            )
            if (secretCleared) {
                saveSettings(loaded)
            }
            loaded to secretCleared
        }.getOrElse { ExnessApiSettings() to false }
    }

    fun saveSettings(settings: ExnessApiSettings) {
        val rawUrl = settings.backendBaseUrl.trim()
        val safeUrl = if (ExnessSecretScrubber.looksLikeExnessCredential(rawUrl)) "" else rawUrl
        val j = JSONObject()
            .put("backendBaseUrl", safeUrl)
            .put("defaultLotSize", settings.defaultLotSize)
            .put("stopLossPoints", settings.stopLossPoints)
            .put("takeProfitPoints", settings.takeProfitPoints)
            .put("maxTradesPerDay", settings.maxTradesPerDay)
            .put("maxLossPerDayUsd", settings.maxLossPerDayUsd)
            .put("oneOpenPerSymbol", settings.oneOpenPerSymbol)
            .put("allowedSymbolsCsv", settings.allowedSymbolsCsv.trim())
        prefs.edit().putString(KEY_SETTINGS, j.toString()).apply()
    }

    fun loadProcessedSignalIds(): Set<String> {
        val raw = prefs.getString(KEY_PROCESSED_SIGNALS, null) ?: return emptySet()
        return runCatching {
            val arr = JSONArray(raw)
            buildSet {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotEmpty()) add(v)
                }
            }
        }.getOrElse { emptySet() }
    }

    fun saveProcessedSignalIds(ids: Set<String>) {
        val arr = JSONArray()
        ids.toList().takeLast(MAX_SIGNAL_IDS).forEach { arr.put(it) }
        prefs.edit().putString(KEY_PROCESSED_SIGNALS, arr.toString()).apply()
    }

    fun loadDailyCounters(): Pair<Int, Double> {
        val storedDate = prefs.getString(KEY_DAILY_DATE, "") ?: ""
        if (storedDate != todayKey()) return 0 to 0.0
        val trades = prefs.getInt(KEY_DAILY_TRADES, 0)
        val loss = java.lang.Double.longBitsToDouble(prefs.getLong(KEY_DAILY_LOSS_BITS, 0L))
        return trades to loss.coerceAtLeast(0.0)
    }

    fun saveDailyCounters(trades: Int, lossUsd: Double) {
        prefs.edit()
            .putString(KEY_DAILY_DATE, todayKey())
            .putInt(KEY_DAILY_TRADES, trades.coerceAtLeast(0))
            .putLong(KEY_DAILY_LOSS_BITS, java.lang.Double.doubleToRawLongBits(lossUsd.coerceAtLeast(0.0)))
            .apply()
    }

    fun loadHistory(): List<ExnessApiHistoryEntry> {
        val raw = prefs.getString(KEY_HISTORY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    add(
                        ExnessApiHistoryEntry(
                            id = o.optString("id"),
                            timestampEpochMs = o.optLong("timestampEpochMs", 0L),
                            signalId = o.optString("signalId"),
                            operationId = o.optString("operationId"),
                            strategyName = o.optString("strategyName"),
                            symbol = o.optString("symbol"),
                            side = o.optString("side"),
                            lotSize = o.optDouble("lotSize", 0.0),
                            status = o.optString("status", "INFO"),
                            errorCode = o.optString("errorCode"),
                            reason = ExnessSecretScrubber.scrub(o.optString("reason"))
                        )
                    )
                }
            }
        }.getOrElse { emptyList() }
    }

    fun saveHistory(entries: List<ExnessApiHistoryEntry>) {
        val arr = JSONArray()
        entries.take(MAX_HISTORY_ENTRIES).forEach { e ->
            arr.put(
                JSONObject()
                    .put("id", e.id)
                    .put("timestampEpochMs", e.timestampEpochMs)
                    .put("signalId", e.signalId)
                    .put("operationId", e.operationId)
                    .put("strategyName", e.strategyName)
                    .put("symbol", e.symbol)
                    .put("side", e.side)
                    .put("lotSize", e.lotSize)
                    .put("status", e.status)
                    .put("errorCode", e.errorCode)
                    .put("reason", ExnessSecretScrubber.scrub(e.reason))
            )
        }
        prefs.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun clearHistory() {
        prefs.edit().remove(KEY_HISTORY).apply()
    }

    private fun todayKey(): String =
        SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    companion object {
        private const val PREFS_NAME = "sidecandle_exness_backend_prefs_v2"
        private const val KEY_SETTINGS = "settings_json"
        private const val KEY_PROCESSED_SIGNALS = "processed_signal_ids"
        private const val KEY_DAILY_DATE = "daily_date"
        private const val KEY_DAILY_TRADES = "daily_trades"
        private const val KEY_DAILY_LOSS_BITS = "daily_loss_bits"
        private const val KEY_HISTORY = "history_json"
        private const val MAX_HISTORY_ENTRIES = 250
        private const val MAX_SIGNAL_IDS = 500
    }
}
