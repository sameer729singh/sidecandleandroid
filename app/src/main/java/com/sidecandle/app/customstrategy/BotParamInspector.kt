package com.sidecandle.app.customstrategy

import java.util.Locale

enum class BotParamType {
    BOOLEAN,
    INTEGER,
    DECIMAL
}

data class BotParamSpec(
    val name: String,
    val label: String,
    val type: BotParamType,
    val rawValue: String
)

/**
 * Two-way inspector and updater for `self.set_param("name", value)` declarations inside
 * Python-style MT5 Bot scripts. Keeps visual Quick Bot Settings controls and source code
 * strictly synchronized with zero duplicate storage.
 */
object BotParamInspector {

    private val SET_PARAM_REGEX = Regex(
        """(self\.set_param\(\s*["']([A-Za-z_][A-Za-z0-9_]*)["']\s*,\s*)(True|False|-?\d+(?:\.\d+)?)(\s*\))"""
    )

    private val FRIENDLY_LABELS: Map<String, String> = mapOf(
        "lots" to "Lot Size",
        "lot_size" to "Lot Size",
        "sl_points" to "Stop Loss (pts)",
        "tp_points" to "Take Profit (pts)",
        "magic" to "Magic Number",
        "no_wick" to "Flat HA Candle (No Wick)",
        "close_on_flip" to "Close on HA Color Flip",
        "use_ema" to "EMA Trend Filter",
        "ema_period" to "EMA Period",
        "max_spread" to "Max Spread (pts)",
        "start_hour" to "Session Start Hour",
        "end_hour" to "Session End Hour",
        "fast_period" to "Fast EMA Period",
        "slow_period" to "Slow EMA Period",
        "rsi_period" to "RSI Period",
        "oversold" to "RSI Oversold",
        "overbought" to "RSI Overbought",
        "max_levels" to "Max Grid Levels",
        "grid_mult" to "Grid ATR Multiplier",
        "basket_tp_usd" to "Basket Take Profit ($)"
    )

    fun extractParams(code: String): List<BotParamSpec> {
        val seen = LinkedHashSet<String>()
        val result = mutableListOf<BotParamSpec>()
        for (match in SET_PARAM_REGEX.findAll(code)) {
            val name = match.groupValues[2]
            if (!seen.add(name)) continue
            val raw = match.groupValues[3]
            val type = when {
                raw == "True" || raw == "False" -> BotParamType.BOOLEAN
                raw.contains('.') -> BotParamType.DECIMAL
                else -> BotParamType.INTEGER
            }
            result += BotParamSpec(
                name = name,
                label = FRIENDLY_LABELS[name] ?: humanizeName(name),
                type = type,
                rawValue = raw
            )
        }
        return result
    }

    fun updateParam(code: String, name: String, newLiteral: String): String {
        val sanitized = newLiteral.trim()
        if (sanitized.isEmpty()) return code
        var replaced = false
        return SET_PARAM_REGEX.replace(code) { match ->
            if (!replaced && match.groupValues[2] == name) {
                replaced = true
                "${match.groupValues[1]}$sanitized${match.groupValues[4]}"
            } else {
                match.value
            }
        }
    }

    private fun humanizeName(name: String): String = name
        .split('_')
        .filter { it.isNotBlank() }
        .joinToString(" ") { part ->
            part.replaceFirstChar { ch ->
                if (ch.isLowerCase()) ch.titlecase(Locale.US) else ch.toString()
            }
        }
}
