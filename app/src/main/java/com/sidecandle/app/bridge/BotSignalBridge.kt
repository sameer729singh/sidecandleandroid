package com.sidecandle.app.bridge

import androidx.annotation.Keep
import java.security.MessageDigest

/**
 * Non-secret BUY/SELL strategy signal record and deterministic SHA-256 signal ID generator.
 * Prevents duplicate orders across app/backend restarts.
 * Contains ZERO Exness API keys, credentials, or browser automation code.
 */
@Keep
data class BotSignalRecord(
    val signalId: String = "",
    val userId: String = "",
    val strategyName: String = "",
    val symbol: String = "",
    val side: String = "BUY",
    val candleTimestampMs: Long = 0L,
    val suggestedLotSize: Double = 0.01,
    val stopLossPrice: Double? = null,
    val takeProfitPrice: Double? = null,
    val status: String = "PENDING",
    val source: String = "SIDE_CANDLE_ANDROID",
    val createdAtEpochMs: Long = 0L
)

object BotSignalIdGenerator {
    /** Deterministic SHA-256 signal ID preventing duplicate orders across app/PC restarts. */
    fun computeSignalId(
        strategyName: String,
        symbol: String,
        side: String,
        candleTimestampMs: Long
    ): String {
        val raw = "${strategyName.trim().uppercase()}|${symbol.trim().uppercase()}|${side.trim().uppercase()}|$candleTimestampMs"
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return "sig_" + digest.joinToString("") { "%02x".format(it) }.take(24)
    }
}
