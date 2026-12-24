package com.sidecandle.app.bridge

import androidx.annotation.Keep
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.security.MessageDigest

/**
 * Publishes strictly non-secret BUY/SELL strategy signals to Cloud Firestore
 * (/users/{uid}/bot_signals/{signalId}) for the user's local desktop Playwright
 * companion runner ("Trade with Exness (Demo)").
 *
 * Contains ZERO Exness API keys, credentials, or browser automation code.
 */
@Keep
@IgnoreExtraProperties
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

class BotSignalBridge(
    private val firestore: FirebaseFirestore
) {
    fun observeRecentSignals(uid: String, limit: Long = 25): Flow<List<BotSignalRecord>> = callbackFlow {
        val reg: ListenerRegistration = firestore
            .collection("users")
            .document(uid)
            .collection("bot_signals")
            .orderBy("createdAtEpochMs", Query.Direction.DESCENDING)
            .limit(limit)
            .addSnapshotListener { snap, err ->
                if (err != null) {
                    close(err)
                    return@addSnapshotListener
                }
                val rows = snap?.documents?.mapNotNull { doc ->
                    doc.toObject(BotSignalRecord::class.java)
                }.orEmpty()
                trySend(rows)
            }
        awaitClose { reg.remove() }
    }

    suspend fun publishSignal(
        uid: String,
        strategyName: String,
        symbol: String,
        side: String,
        candleTimestampMs: Long,
        lotSize: Double,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null
    ): Result<BotSignalRecord> = runCatching {
        val cleanUid = uid.trim()
        require(cleanUid.isNotEmpty()) { "Sign in with Google before publishing bot signals." }
        val normSide = side.trim().uppercase()
        require(normSide == "BUY" || normSide == "SELL") { "Signal side must be BUY or SELL." }
        val normSymbol = symbol.trim().uppercase()
        require(normSymbol.length in 2..24) { "Invalid symbol." }
        require(lotSize in 0.01..100.0) { "Lot size must be between 0.01 and 100.0." }

        val signalId = BotSignalIdGenerator.computeSignalId(strategyName, normSymbol, normSide, candleTimestampMs)
        val nowMs = System.currentTimeMillis()
        val record = BotSignalRecord(
            signalId = signalId,
            userId = cleanUid,
            strategyName = strategyName.trim().take(80),
            symbol = normSymbol,
            side = normSide,
            candleTimestampMs = candleTimestampMs,
            suggestedLotSize = lotSize,
            stopLossPrice = stopLossPrice,
            takeProfitPrice = takeProfitPrice,
            status = "PENDING",
            createdAtEpochMs = nowMs
        )
        val payload = hashMapOf<String, Any>(
            "signalId" to record.signalId,
            "userId" to record.userId,
            "strategyName" to record.strategyName,
            "symbol" to record.symbol,
            "side" to record.side,
            "candleTimestampMs" to record.candleTimestampMs,
            "suggestedLotSize" to record.suggestedLotSize,
            "status" to "PENDING",
            "source" to record.source,
            "createdAtEpochMs" to nowMs,
            "createdAt" to FieldValue.serverTimestamp()
        )
        stopLossPrice?.let { if (it > 0.0) payload["stopLossPrice"] = it }
        takeProfitPrice?.let { if (it > 0.0) payload["takeProfitPrice"] = it }

        firestore.collection("users")
            .document(cleanUid)
            .collection("bot_signals")
            .document(signalId)
            .set(payload)
            .await()

        record
    }
}
