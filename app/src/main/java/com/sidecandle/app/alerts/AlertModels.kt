package com.sidecandle.app.alerts

import com.sidecandle.app.db.TradingAlertEntity
import java.util.Locale

enum class TradingAlertType(val badge: String, val spokenLabel: String) {
    BUY("BUY", "BUY signal"),
    SELL("SELL", "SELL signal"),
    WARNING("WARNING", "Warning"),
    INFORMATION("INFORMATION", "Market update");

    companion object {
        fun fromRaw(raw: String): TradingAlertType =
            runCatching { valueOf(raw.uppercase(Locale.US)) }.getOrDefault(INFORMATION)
    }
}

enum class AlertPriority(val rank: Int, val label: String) {
    CRITICAL(4, "Critical"),
    HIGH(3, "High"),
    MEDIUM(2, "Medium"),
    LOW(1, "Low");

    val isCriticalOrHigh: Boolean get() = this == CRITICAL || this == HIGH

    companion object {
        fun fromRaw(raw: String): AlertPriority =
            runCatching { valueOf(raw.uppercase(Locale.US)) }.getOrDefault(MEDIUM)
    }
}

enum class AlertAckStatus(val label: String) {
    NEW("NEW"),
    ACKNOWLEDGED("ACKNOWLEDGED"),
    DISMISSED("DISMISSED");

    companion object {
        fun fromRaw(raw: String): AlertAckStatus =
            runCatching { valueOf(raw.uppercase(Locale.US)) }.getOrDefault(NEW)
    }
}

enum class AlertSource(val label: String) {
    LIVE_CHART_ENGINE("Live Chart Engine"),
    CUSTOM_STRATEGY("Custom Code Strategy"),
    MONITORING_SYSTEM("Market Feed Guard");

    companion object {
        fun fromRaw(raw: String): AlertSource =
            runCatching { valueOf(raw.uppercase(Locale.US)) }.getOrDefault(LIVE_CHART_ENGINE)
    }
}

enum class AlertCategory(val label: String) {
    STRATEGY_SIGNAL("BUY / SELL Signals"),
    POTENTIAL_ENTRY("Potential Entry Setups"),
    SL_TP_LEVEL("Stop Loss & Take Profit"),
    TREND_CHANGE("Market Trend Changes"),
    SYSTEM_WARNING("Market Feed & System Warnings");

    companion object {
        fun fromRaw(raw: String): AlertCategory =
            runCatching { valueOf(raw.uppercase(Locale.US)) }.getOrDefault(STRATEGY_SIGNAL)
    }
}

data class AlertPreferences(
    val masterEnabled: Boolean = true,
    val fullScreenEnabled: Boolean = true,
    val fullScreenAllAlerts: Boolean = true,
    val voiceEnabled: Boolean = false,
    val voiceAllAlerts: Boolean = true,
    val voiceSpeechRate: Float = 1.0f,
    val soundEnabled: Boolean = true,
    val vibrationEnabled: Boolean = true,
    val cooldownSeconds: Int = DEFAULT_COOLDOWN_SECONDS,
    val notifyStrategySignals: Boolean = true,
    val notifyPotentialEntries: Boolean = true,
    val notifySlTpLevels: Boolean = true,
    val notifyTrendChanges: Boolean = true,
    val notifySystemWarnings: Boolean = true,
    val notifyTradingViewNotifications: Boolean = false
) {
    fun isCategoryEnabled(category: AlertCategory): Boolean = when (category) {
        AlertCategory.STRATEGY_SIGNAL -> notifyStrategySignals
        AlertCategory.POTENTIAL_ENTRY -> notifyPotentialEntries
        AlertCategory.SL_TP_LEVEL -> notifySlTpLevels
        AlertCategory.TREND_CHANGE -> notifyTrendChanges
        AlertCategory.SYSTEM_WARNING -> notifySystemWarnings
    }

    fun shouldLaunchFullScreen(type: TradingAlertType, priority: AlertPriority): Boolean {
        if (!masterEnabled || !fullScreenEnabled) return false
        if (fullScreenAllAlerts) return true
        return type == TradingAlertType.BUY ||
            type == TradingAlertType.SELL ||
            type == TradingAlertType.WARNING ||
            priority.isCriticalOrHigh
    }

    fun shouldSpeakVoice(type: TradingAlertType, priority: AlertPriority): Boolean {
        if (!masterEnabled || !voiceEnabled) return false
        if (voiceAllAlerts) return true
        return type == TradingAlertType.BUY ||
            type == TradingAlertType.SELL ||
            type == TradingAlertType.WARNING ||
            priority.isCriticalOrHigh
    }

    companion object {
        const val DEFAULT_COOLDOWN_SECONDS = 30
        val COOLDOWN_OPTIONS_SECONDS = listOf(15, 30, 60, 180, 300)
    }
}

data class AlertCandidate(
    val title: String,
    val alertType: TradingAlertType,
    val priority: AlertPriority,
    val category: AlertCategory,
    val instrument: String,
    val timeframe: String,
    val chartLabel: String,
    val strategyName: String,
    val detectedPrice: Double?,
    val detectionConfidence: Float,
    val reason: String,
    val marketCondition: String,
    val suggestedEntryPrice: Double?,
    val stopLossPrice: Double?,
    val takeProfitPrice: Double?,
    val source: AlertSource,
    val fingerprint: String,
    val cooldownGroupKey: String,
    val spokenMessage: String,
    val triggeredAtEpochMs: Long
) {
    fun toEntity(): TradingAlertEntity = TradingAlertEntity(
        title = title,
        alertType = alertType.name,
        priority = priority.name,
        category = category.name,
        instrument = instrument,
        timeframe = timeframe,
        chartLabel = chartLabel,
        strategyName = strategyName,
        detectedPrice = detectedPrice,
        detectionConfidence = detectionConfidence,
        reason = reason,
        marketCondition = marketCondition,
        suggestedEntryPrice = suggestedEntryPrice,
        stopLossPrice = stopLossPrice,
        takeProfitPrice = takeProfitPrice,
        source = source.name,
        fingerprint = fingerprint,
        spokenMessage = spokenMessage,
        triggeredAtEpochMs = triggeredAtEpochMs,
        status = AlertAckStatus.NEW.name,
        actionTakenAtEpochMs = null
    )
}
