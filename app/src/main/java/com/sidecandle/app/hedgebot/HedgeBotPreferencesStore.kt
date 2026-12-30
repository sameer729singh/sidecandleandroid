package com.sidecandle.app.hedgebot

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.hedgeBotDataStore: DataStore<Preferences> by preferencesDataStore(name = "hedgebot_prefs")

class HedgeBotPreferencesStore(private val context: Context) {

    private object Keys {
        val CONFIG_JSON = stringPreferencesKey("hedgebot_config_json")
        val PRESETS_JSON = stringPreferencesKey("hedgebot_presets_json")
        val CYCLE_STATE_JSON = stringPreferencesKey("hedgebot_cycle_state_json")
    }

    val configFlow: Flow<HedgeBotConfig> = context.hedgeBotDataStore.data.map { prefs ->
        decodeConfig(prefs[Keys.CONFIG_JSON]) ?: HedgeBotEngine.buildSafeDefaults()
    }

    val presetsFlow: Flow<List<HedgeBotPreset>> = context.hedgeBotDataStore.data.map { prefs ->
        decodePresets(prefs[Keys.PRESETS_JSON])
    }

    val cycleStateFlow: Flow<HedgePersistedCycleState> = context.hedgeBotDataStore.data.map { prefs ->
        decodeCycleState(prefs[Keys.CYCLE_STATE_JSON])
    }

    suspend fun saveConfig(config: HedgeBotConfig) {
        context.hedgeBotDataStore.edit { prefs ->
            prefs[Keys.CONFIG_JSON] = encodeConfig(config).toString()
        }
    }

    suspend fun saveCycleState(cycleState: HedgePersistedCycleState) {
        context.hedgeBotDataStore.edit { prefs ->
            prefs[Keys.CYCLE_STATE_JSON] = encodeCycleState(cycleState).toString()
        }
    }

    suspend fun savePresets(presets: List<HedgeBotPreset>) {
        context.hedgeBotDataStore.edit { prefs ->
            val arr = JSONArray()
            presets.forEach { preset ->
                arr.put(
                    JSONObject().apply {
                        put("id", preset.id)
                        put("name", preset.name)
                        put("savedAtEpochMs", preset.savedAtEpochMs)
                        put("config", encodeConfig(preset.config))
                    }
                )
            }
            prefs[Keys.PRESETS_JSON] = arr.toString()
        }
    }

    private fun encodeCycleState(s: HedgePersistedCycleState): JSONObject = JSONObject().apply {
        if (!s.activeClosingBasketId.isNullOrBlank()) put("activeClosingBasketId", s.activeClosingBasketId)
        if (!s.activeClosingReason.isNullOrBlank()) put("activeClosingReason", s.activeClosingReason)
        put("closeState", s.closeState.name)
        put("closeAttempts", s.closeAttempts)
        s.lastCompletedCycle?.let { c ->
            put(
                "lastCompletedCycle",
                JSONObject().apply {
                    put("basketId", c.basketId)
                    put("symbol", c.symbol)
                    put("closeReason", c.closeReason)
                    put("closedLegsCount", c.closedLegsCount)
                    put("targetProfitUsd", c.targetProfitUsd)
                    put("finalRealizedPnlUsd", c.finalRealizedPnlUsd)
                    put("completedAtEpochMs", c.completedAtEpochMs)
                }
            )
        }
    }

    private fun decodeCycleState(raw: String?): HedgePersistedCycleState {
        if (raw.isNullOrBlank()) return HedgePersistedCycleState()
        return runCatching {
            val o = JSONObject(raw)
            val completedObj = o.optJSONObject("lastCompletedCycle")
            val completed = completedObj?.let { c ->
                val bId = c.optString("basketId", "")
                if (bId.isBlank()) null
                else HedgeCycleCompletionSummary(
                    basketId = bId,
                    symbol = c.optString("symbol", "XAUUSD"),
                    closeReason = c.optString("closeReason", "TP"),
                    closedLegsCount = c.optInt("closedLegsCount", 0),
                    targetProfitUsd = c.optDouble("targetProfitUsd", HedgeBotDefaults.DEFAULT_BASKET_TP_USD),
                    finalRealizedPnlUsd = c.optDouble("finalRealizedPnlUsd", 0.0),
                    completedAtEpochMs = c.optLong("completedAtEpochMs", 0L)
                )
            }
            HedgePersistedCycleState(
                activeClosingBasketId = o.optString("activeClosingBasketId", "").takeIf { it.isNotBlank() },
                activeClosingReason = o.optString("activeClosingReason", "").takeIf { it.isNotBlank() },
                closeState = HedgeCloseState.fromRaw(o.optString("closeState")),
                closeAttempts = o.optInt("closeAttempts", 0).coerceAtLeast(0),
                lastCompletedCycle = completed
            )
        }.getOrDefault(HedgePersistedCycleState())
    }

    private fun encodeConfig(c: HedgeBotConfig): JSONObject = JSONObject().apply {
        put("isEnabled", c.isEnabled)
        if (c.pauseUntilUtcMs != null) put("pauseUntilUtcMs", c.pauseUntilUtcMs)
        if (c.pauseDurationLabel != null) put("pauseDurationLabel", c.pauseDurationLabel)
        put("symbol", c.symbol)
        put("timeframe", c.timeframe)
        put("hedgeMode", c.hedgeMode.name)
        put("hedgeTriggerDistance", c.hedgeTriggerDistance)
        put("triggerUnit", c.triggerUnit.name)
        put("anchorMode", c.anchorMode.name)
        put("maxHedgeLegs", c.maxHedgeLegs)
        put("basketTpUsd", c.basketTpUsd)
        put("basketMaxLossUsd", c.basketMaxLossUsd)
        put("lotRatioPreset", c.lotRatioPreset.name)
        put("customLotRatio", c.customLotRatio)
        put("lotBasis", c.lotBasis.name)
        put("maxTotalBasketLots", c.maxTotalBasketLots)
        put("maxOpenPositions", c.maxOpenPositions)
        put("maxAllowedSpreadPts", c.maxAllowedSpreadPts)
        put("autoDetectManualOrder", c.autoDetectManualOrder)
        put("manualOrderFilter", c.manualOrderFilter.name)
        put("closeByOffsetting", c.closeByOffsetting)
        put("includeSwapsAndCommissions", c.includeSwapsAndCommissions)
        put("autoPauseAfterClose", c.autoPauseAfterClose.name)
        put("magicNumber", c.magicNumber)
        put("lastUpdatedEpochMs", c.lastUpdatedEpochMs)
    }

    private fun decodeConfig(raw: String?): HedgeBotConfig? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val o = JSONObject(raw)
            val rawMaxLegs = o.optInt("maxHedgeLegs", HedgeBotDefaults.DEFAULT_MAX_HEDGE_LEGS)
            val safeMaxLegs = if (rawMaxLegs <= 0) HedgeBotDefaults.UNLIMITED_LEGS_VALUE else rawMaxLegs.coerceAtLeast(2)
            HedgeBotConfig(
                isEnabled = o.optBoolean("isEnabled", false),
                pauseUntilUtcMs = if (o.has("pauseUntilUtcMs") && !o.isNull("pauseUntilUtcMs")) o.getLong("pauseUntilUtcMs") else null,
                pauseDurationLabel = if (o.has("pauseDurationLabel") && !o.isNull("pauseDurationLabel")) o.getString("pauseDurationLabel") else null,
                symbol = o.optString("symbol", "XAUUSD"),
                timeframe = o.optString("timeframe", "5m"),
                hedgeMode = HedgeBotMode.fromRaw(o.optString("hedgeMode")),
                hedgeTriggerDistance = o.optDouble("hedgeTriggerDistance", 250.0).takeIf { it.isFinite() && it > 0.0 } ?: 250.0,
                triggerUnit = HedgeTriggerUnit.fromRaw(o.optString("triggerUnit")),
                anchorMode = HedgeAnchorMode.fromRaw(o.optString("anchorMode")),
                maxHedgeLegs = safeMaxLegs,
                basketTpUsd = o.optDouble("basketTpUsd", HedgeBotDefaults.DEFAULT_BASKET_TP_USD)
                    .takeIf { it.isFinite() && it > 0.0 } ?: HedgeBotDefaults.DEFAULT_BASKET_TP_USD,
                basketMaxLossUsd = o.optDouble("basketMaxLossUsd", 100.0).takeIf { it.isFinite() && it > 0.0 } ?: 100.0,
                lotRatioPreset = HedgeLotRatioPreset.fromRaw(o.optString("lotRatioPreset")),
                customLotRatio = o.optDouble("customLotRatio", HedgeBotDefaults.DEFAULT_LOT_MULTIPLIER)
                    .coerceIn(1.0, HedgeBotDefaults.DEFAULT_MAX_RATIO_CEILING),
                lotBasis = HedgeLotBasis.fromRaw(o.optString("lotBasis")),
                maxTotalBasketLots = o.optDouble("maxTotalBasketLots", HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS)
                    .coerceIn(HedgeBotDefaults.MIN_LOT, HedgeBotDefaults.DEFAULT_MAX_TOTAL_LOTS_CEILING),
                maxOpenPositions = o.optInt("maxOpenPositions", HedgeBotDefaults.DEFAULT_MAX_OPEN_POSITIONS)
                    .coerceAtLeast(0),
                maxAllowedSpreadPts = o.optDouble("maxAllowedSpreadPts", 50.0).takeIf { it.isFinite() && it > 0.0 } ?: 50.0,
                autoDetectManualOrder = o.optBoolean("autoDetectManualOrder", true),
                manualOrderFilter = ManualOrderFilter.fromRaw(o.optString("manualOrderFilter")),
                closeByOffsetting = o.optBoolean("closeByOffsetting", true),
                includeSwapsAndCommissions = o.optBoolean("includeSwapsAndCommissions", true),
                autoPauseAfterClose = HedgeAutoPauseOption.fromRaw(o.optString("autoPauseAfterClose")),
                magicNumber = o.optInt("magicNumber", HedgeBotDefaults.DEFAULT_MAGIC_NUMBER).coerceAtLeast(1),
                lastUpdatedEpochMs = o.optLong("lastUpdatedEpochMs", 0L)
            )
        }.getOrNull()
    }

    private fun decodePresets(raw: String?): List<HedgeBotPreset> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    val cfg = decodeConfig(item.optJSONObject("config")?.toString()) ?: continue
                    add(
                        HedgeBotPreset(
                            id = item.optString("id", "preset_$i"),
                            name = item.optString("name", "Preset ${i + 1}"),
                            config = cfg,
                            savedAtEpochMs = item.optLong("savedAtEpochMs", 0L)
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
