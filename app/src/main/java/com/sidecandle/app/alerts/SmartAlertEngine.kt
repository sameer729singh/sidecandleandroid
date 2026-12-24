package com.sidecandle.app.alerts

import com.sidecandle.app.db.BrokerPositionEntity
import java.util.Locale
import kotlin.math.abs

/**
 * Pure-JVM Smart Alert Intelligence Engine powered exclusively by Side Candle's native
 * live market data & indicator engine.
 *
 * - Never invents fake prices, signals, or alerts.
 * - Prevents duplicate alerts for unchanged conditions across consecutive bars/ticks.
 * - Enforces configurable per-symbol/strategy cooldown.
 */
class SmartAlertEngine {

    private val lock = Any()
    private val lastFiredByGroupMs = mutableMapOf<String, Long>()
    private val lastFiredByFingerprintMs = mutableMapOf<String, Long>()
    private val lastVerifiedTrendByChart = mutableMapOf<String, String>()

    fun evaluateLiveChartSignal(
        signalId: String,
        symbol: String,
        timeframe: String,
        direction: String,
        strategyName: String,
        price: Double,
        stopLossPrice: Double?,
        takeProfitPrice: Double?,
        reason: String,
        marketCondition: String,
        isConfirmedClose: Boolean,
        alertPreferences: AlertPreferences,
        nowMillis: Long = System.currentTimeMillis()
    ): AlertCandidate? = synchronized(lock) {
        if (!alertPreferences.masterEnabled || !alertPreferences.isCategoryEnabled(AlertCategory.STRATEGY_SIGNAL)) {
            return null
        }
        val normDir = direction.uppercase(Locale.US)
        if (normDir != "BUY" && normDir != "SELL") return null
        val alertType = if (normDir == "BUY") TradingAlertType.BUY else TradingAlertType.SELL
        val normSym = normalizeSymbol(symbol)
        val confirmTag = if (isConfirmedClose) "Confirmed Close" else "Provisional Intrabar"
        val title = "$normSym $normDir — $strategyName"
        val spoken = buildSpokenMessage(
            instrument = normSym,
            alertType = alertType,
            price = price,
            timeframe = timeframe,
            strategyName = strategyName,
            shortReason = reason.take(140)
        )
        val candidate = AlertCandidate(
            title = title,
            alertType = alertType,
            priority = if (isConfirmedClose) AlertPriority.CRITICAL else AlertPriority.HIGH,
            category = AlertCategory.STRATEGY_SIGNAL,
            instrument = normSym,
            timeframe = timeframe,
            chartLabel = "$normSym ($timeframe) • $confirmTag",
            strategyName = strategyName,
            detectedPrice = price,
            detectionConfidence = if (isConfirmedClose) 1.0f else 0.78f,
            reason = reason,
            marketCondition = marketCondition.ifBlank { if (normDir == "BUY") "Bullish" else "Bearish" },
            suggestedEntryPrice = price,
            stopLossPrice = stopLossPrice,
            takeProfitPrice = takeProfitPrice,
            source = AlertSource.LIVE_CHART_ENGINE,
            fingerprint = signalId,
            cooldownGroupKey = "$normSym|$strategyName|${AlertCategory.STRATEGY_SIGNAL.name}",
            spokenMessage = spoken,
            triggeredAtEpochMs = nowMillis
        )
        if (shouldEmitLocked(candidate, alertPreferences.cooldownSeconds, nowMillis)) candidate else null
    }

    fun evaluateOpenPositionsSlTp(
        symbol: String,
        timeframe: String,
        livePrice: Double,
        openPositions: List<BrokerPositionEntity>,
        alertPreferences: AlertPreferences,
        nowMillis: Long = System.currentTimeMillis()
    ): List<AlertCandidate> = synchronized(lock) {
        if (!alertPreferences.masterEnabled || !alertPreferences.isCategoryEnabled(AlertCategory.SL_TP_LEVEL)) {
            return emptyList()
        }
        val normSym = normalizeSymbol(symbol)
        val out = mutableListOf<AlertCandidate>()
        openPositions.filter {
            it.executionStatus in setOf("OPEN", "MODIFIED") && normalizeSymbol(it.symbol) == normSym
        }.forEach { pos ->
            val isBuy = pos.direction.equals("BUY", ignoreCase = true)
            val sl = pos.stopLoss
            val tp = pos.takeProfit
            val slHit = sl != null && ((isBuy && livePrice <= sl) || (!isBuy && livePrice >= sl))
            val tpHit = tp != null && ((isBuy && livePrice >= tp) || (!isBuy && livePrice <= tp))
            if (sl != null && slHit) {
                val cand = AlertCandidate(
                    title = "$normSym Stop Loss Reached",
                    alertType = TradingAlertType.WARNING,
                    priority = AlertPriority.CRITICAL,
                    category = AlertCategory.SL_TP_LEVEL,
                    instrument = normSym,
                    timeframe = timeframe,
                    chartLabel = "$normSym ($timeframe)",
                    strategyName = pos.strategyName,
                    detectedPrice = livePrice,
                    detectionConfidence = 1.0f,
                    reason = "Open ${pos.direction} position (#${pos.brokerOrderId}) touched Stop Loss ${formatPrice(sl)} at live price ${formatPrice(livePrice)}.",
                    marketCondition = "Stop Loss Touched",
                    suggestedEntryPrice = pos.entryPrice,
                    stopLossPrice = sl,
                    takeProfitPrice = tp,
                    source = AlertSource.LIVE_CHART_ENGINE,
                    fingerprint = "SL_HIT|${pos.id}|$normSym",
                    cooldownGroupKey = "$normSym|POS_${pos.id}|SL",
                    spokenMessage = "${spokenInstrument(normSym)} warning. Stop loss reached at ${formatPrice(livePrice)}.",
                    triggeredAtEpochMs = nowMillis
                )
                if (shouldEmitLocked(cand, alertPreferences.cooldownSeconds, nowMillis)) out += cand
            } else if (tp != null && tpHit) {
                val cand = AlertCandidate(
                    title = "$normSym Take Profit Reached",
                    alertType = TradingAlertType.INFORMATION,
                    priority = AlertPriority.HIGH,
                    category = AlertCategory.SL_TP_LEVEL,
                    instrument = normSym,
                    timeframe = timeframe,
                    chartLabel = "$normSym ($timeframe)",
                    strategyName = pos.strategyName,
                    detectedPrice = livePrice,
                    detectionConfidence = 1.0f,
                    reason = "Open ${pos.direction} position (#${pos.brokerOrderId}) reached Take Profit ${formatPrice(tp)} at live price ${formatPrice(livePrice)}.",
                    marketCondition = "Take Profit Reached",
                    suggestedEntryPrice = pos.entryPrice,
                    stopLossPrice = sl,
                    takeProfitPrice = tp,
                    source = AlertSource.LIVE_CHART_ENGINE,
                    fingerprint = "TP_HIT|${pos.id}|$normSym",
                    cooldownGroupKey = "$normSym|POS_${pos.id}|TP",
                    spokenMessage = "${spokenInstrument(normSym)} take profit reached at ${formatPrice(livePrice)}.",
                    triggeredAtEpochMs = nowMillis
                )
                if (shouldEmitLocked(cand, alertPreferences.cooldownSeconds, nowMillis)) out += cand
            }
        }
        out
    }

    fun evaluateTrendChange(
        symbol: String,
        timeframe: String,
        price: Double,
        marketTrend: String,
        alertPreferences: AlertPreferences,
        nowMillis: Long = System.currentTimeMillis()
    ): AlertCandidate? = synchronized(lock) {
        if (!alertPreferences.masterEnabled || !alertPreferences.isCategoryEnabled(AlertCategory.TREND_CHANGE)) {
            return null
        }
        if (marketTrend != "Bullish" && marketTrend != "Bearish") return null
        val normSym = normalizeSymbol(symbol)
        val chartKey = "$normSym|$timeframe"
        val prev = lastVerifiedTrendByChart[chartKey]
        lastVerifiedTrendByChart[chartKey] = marketTrend
        if (prev == null || prev == marketTrend) return null

        val cand = AlertCandidate(
            title = "$normSym Trend Shifted to $marketTrend",
            alertType = TradingAlertType.INFORMATION,
            priority = AlertPriority.MEDIUM,
            category = AlertCategory.TREND_CHANGE,
            instrument = normSym,
            timeframe = timeframe,
            chartLabel = "$normSym ($timeframe)",
            strategyName = "Native Trend Monitor",
            detectedPrice = price,
            detectionConfidence = 1.0f,
            reason = "EMA trend structure on $normSym ($timeframe) shifted from $prev to $marketTrend at ${formatPrice(price)}.",
            marketCondition = marketTrend,
            suggestedEntryPrice = null,
            stopLossPrice = null,
            takeProfitPrice = null,
            source = AlertSource.LIVE_CHART_ENGINE,
            fingerprint = "TREND|$chartKey|$prev->$marketTrend",
            cooldownGroupKey = "$normSym|$timeframe|${AlertCategory.TREND_CHANGE.name}",
            spokenMessage = "${spokenInstrument(normSym)} trend changed from $prev to $marketTrend on $timeframe at ${formatPrice(price)}.",
            triggeredAtEpochMs = nowMillis
        )
        if (shouldEmitLocked(cand, alertPreferences.cooldownSeconds, nowMillis)) cand else null
    }

    fun evaluateSystemWarning(
        eventKey: String,
        title: String,
        reason: String,
        instrument: String = "--",
        timeframe: String = "--",
        priority: AlertPriority = AlertPriority.HIGH,
        alertPreferences: AlertPreferences,
        nowMillis: Long = System.currentTimeMillis()
    ): AlertCandidate? = synchronized(lock) {
        if (!alertPreferences.masterEnabled || !alertPreferences.isCategoryEnabled(AlertCategory.SYSTEM_WARNING)) {
            return null
        }
        val cleanInstrument = instrument.ifBlank { "--" }
        val candidate = AlertCandidate(
            title = title,
            alertType = TradingAlertType.WARNING,
            priority = priority,
            category = AlertCategory.SYSTEM_WARNING,
            instrument = cleanInstrument,
            timeframe = timeframe.ifBlank { "--" },
            chartLabel = if (cleanInstrument == "--") "Market Feed Guard" else "$cleanInstrument ($timeframe)",
            strategyName = "Market Feed Guard",
            detectedPrice = null,
            detectionConfidence = 1.0f,
            reason = reason,
            marketCondition = "Feed Attention Needed",
            suggestedEntryPrice = null,
            stopLossPrice = null,
            takeProfitPrice = null,
            source = AlertSource.MONITORING_SYSTEM,
            fingerprint = "SYS|$eventKey",
            cooldownGroupKey = "SYS|$eventKey",
            spokenMessage = "Side Candle warning. $title. $reason",
            triggeredAtEpochMs = nowMillis
        )
        if (shouldEmitLocked(candidate, alertPreferences.cooldownSeconds, nowMillis)) candidate else null
    }

    fun reset() = synchronized(lock) {
        lastFiredByGroupMs.clear()
        lastFiredByFingerprintMs.clear()
        lastVerifiedTrendByChart.clear()
    }

    private fun shouldEmitLocked(
        candidate: AlertCandidate,
        cooldownSeconds: Int,
        nowMillis: Long
    ): Boolean {
        val cooldownMs = cooldownSeconds.coerceAtLeast(5) * 1000L
        val lastSameFp = lastFiredByFingerprintMs[candidate.fingerprint]
        if (lastSameFp != null) {
            if (candidate.category == AlertCategory.STRATEGY_SIGNAL) return false
            if (abs(nowMillis - lastSameFp) < cooldownMs) return false
        }
        val lastSameGroup = lastFiredByGroupMs[candidate.cooldownGroupKey]
        if (lastSameGroup != null && abs(nowMillis - lastSameGroup) < cooldownMs) return false
        lastFiredByFingerprintMs[candidate.fingerprint] = nowMillis
        lastFiredByGroupMs[candidate.cooldownGroupKey] = nowMillis
        return true
    }

    companion object {
        fun calculateConfiguredLevels(
            symbol: String,
            direction: String,
            entryPrice: Double,
            stopLossPoints: Double,
            takeProfitPoints: Double
        ): Pair<Double?, Double?> {
            val pointSize = inferPointSize(symbol, entryPrice)
            val sl = if (stopLossPoints > 0.0) {
                if (direction.equals("BUY", ignoreCase = true)) {
                    entryPrice - stopLossPoints * pointSize
                } else {
                    entryPrice + stopLossPoints * pointSize
                }
            } else null

            val tp = if (takeProfitPoints > 0.0) {
                if (direction.equals("BUY", ignoreCase = true)) {
                    entryPrice + takeProfitPoints * pointSize
                } else {
                    entryPrice - takeProfitPoints * pointSize
                }
            } else null

            return sl to tp
        }

        fun inferPointSize(symbol: String, price: Double): Double {
            val norm = normalizeSymbol(symbol)
            return when {
                norm.startsWith("XAU") || norm.startsWith("GOLD") -> 0.01
                norm.endsWith("JPY") -> 0.001
                price < 20.0 -> 0.0001
                price < 1000.0 -> 0.01
                else -> 0.1
            }
        }

        fun buildSpokenMessage(
            instrument: String,
            alertType: TradingAlertType,
            price: Double?,
            timeframe: String,
            strategyName: String,
            shortReason: String
        ): String {
            val spokenName = spokenInstrument(instrument)
            val pricePart = price?.let { " Price ${formatPrice(it)}." } ?: ""
            val tfPart = if (timeframe.isNotBlank() && timeframe != "--") " on $timeframe." else "."
            val cleanReason = shortReason.trim().trimEnd('.')
            val strategyPart = if (strategyName.isNotBlank()) " Strategy: $strategyName." else ""
            return "$spokenName ${alertType.spokenLabel} detected$tfPart$pricePart $cleanReason.$strategyPart"
                .replace("..", ".")
                .replace(Regex("""\s+"""), " ")
                .trim()
        }

        fun spokenInstrument(symbol: String): String {
            return when (normalizeSymbol(symbol)) {
                "XAUUSD", "GOLD" -> "Gold"
                "XAGUSD", "SILVER" -> "Silver"
                "EURUSD" -> "Euro Dollar"
                "GBPUSD" -> "Pound Dollar"
                "USDJPY" -> "Dollar Yen"
                "BTCUSD", "BTCUSDT" -> "Bitcoin"
                "ETHUSD", "ETHUSDT" -> "Ethereum"
                "NIFTY" -> "Nifty 50"
                "USOIL", "WTI" -> "Crude Oil"
                else -> symbol
            }
        }

        fun formatPrice(value: Double): String =
            String.format(Locale.US, "%.5f", value).trimEnd('0').trimEnd('.')

        private fun normalizeSymbol(symbol: String): String =
            symbol.uppercase(Locale.US).replace("/", "").replace("-", "").trim()
    }
}
