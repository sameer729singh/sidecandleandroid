package com.sidecandle.app.cloud

import android.content.Context
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.snapshots
import com.sidecandle.app.db.BrokerPositionEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import java.util.Locale

class CloudSyncRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private fun requireAuthenticatedUserId(expectedUid: String? = null): String {
        val uid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing cloud backup.")
        if (expectedUid != null) {
            check(uid == expectedUid) { "Signed-in user changed; refusing cross-user access." }
        }
        return uid
    }

    fun observeJournalEntries(userId: String): Flow<List<TradeJournalEntry>> = flow {
        requireAuthenticatedUserId(userId)
        val path = "users/$userId/journalEntries"
        emitAll(
            db.collection("users").document(userId).collection("journalEntries")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        TradeJournalEntry::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeTradeBackups(userId: String): Flow<List<TradeHistoryBackup>> = flow {
        requireAuthenticatedUserId(userId)
        val path = "users/$userId/tradeHistory"
        emitAll(
            db.collection("users").document(userId).collection("tradeHistory")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        TradeHistoryBackup::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.closedAtEpochMs }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeWatchlistFavorites(userId: String): Flow<List<String>?> = flow {
        requireAuthenticatedUserId(userId)
        val path = "users/$userId/preferences/watchlist"
        emitAll(
            db.collection("users").document(userId).collection("preferences").document("watchlist")
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) {
                        null
                    } else {
                        snapshot.toObject(
                            WatchlistPreference::class.java,
                            DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                        )?.favoriteSymbols
                    }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    suspend fun saveJournalEntry(
        userId: String,
        rawTradeKey: String,
        symbol: String,
        direction: String,
        setupTags: List<String>,
        disciplineTags: List<String>,
        rating: Int,
        notes: String
    ): Result<Unit> {
        val tradeKey = sanitizeFirestoreDocId(rawTradeKey, "trade")
        val docPath = "users/$userId/journalEntries/$tradeKey"
        return try {
            requireAuthenticatedUserId(userId)
            val cleanSymbol = symbol.trim().uppercase(Locale.US).take(24).ifEmpty { "UNKNOWN" }
            val cleanDir = if (direction.equals("SELL", ignoreCase = true)) "SELL" else "BUY"
            val cleanSetup = setupTags.map { it.trim().take(40) }.filter { it.isNotEmpty() }.distinct().take(10)
            val cleanDiscipline = disciplineTags.map { it.trim().take(40) }.filter { it.isNotEmpty() }.distinct().take(10)
            val cleanRating = rating.coerceIn(0, 5)
            val cleanNotes = notes.trim().take(1000)

            val docRef = db.collection("users").document(userId).collection("journalEntries").document(tradeKey)
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "symbol" to cleanSymbol,
                        "direction" to cleanDir,
                        "setupTags" to cleanSetup,
                        "disciplineTags" to cleanDiscipline,
                        "rating" to cleanRating,
                        "notes" to cleanNotes,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to userId,
                        "tradeKey" to tradeKey,
                        "symbol" to cleanSymbol,
                        "direction" to cleanDir,
                        "setupTags" to cleanSetup,
                        "disciplineTags" to cleanDiscipline,
                        "rating" to cleanRating,
                        "notes" to cleanNotes,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteJournalEntry(userId: String, rawTradeKey: String): Result<Unit> {
        val tradeKey = sanitizeFirestoreDocId(rawTradeKey, "trade")
        val docPath = "users/$userId/journalEntries/$tradeKey"
        return try {
            requireAuthenticatedUserId(userId)
            db.collection("users").document(userId)
                .collection("journalEntries").document(tradeKey)
                .delete()
                .await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun backupClosedTrade(userId: String, position: BrokerPositionEntity): Result<Unit> {
        val orderId = sanitizeFirestoreDocId(
            position.brokerOrderId.ifBlank { "pos_${position.id}" },
            "ord"
        )
        val docPath = "users/$userId/tradeHistory/$orderId"
        return try {
            requireAuthenticatedUserId(userId)
            val cleanSymbol = position.symbol.trim().uppercase(Locale.US).take(24).ifEmpty { "UNKNOWN" }
            val cleanDir = if (position.direction.equals("SELL", ignoreCase = true)) "SELL" else "BUY"
            val safeLot = position.lotSize.coerceIn(0.001, 1000.0)
            val safeEntry = position.entryPrice.coerceAtLeast(0.0)
            val safeExit = (position.exitPrice ?: position.currentPrice).coerceAtLeast(0.0)
            val safePnl = position.realizedPnlUsd ?: position.floatingPnlUsd
            val safeStrategy = position.strategyName.trim().take(120)
            val safeOpened = position.openedAtEpochMs.coerceAtLeast(0L)
            val safeClosed = (position.closedAtEpochMs ?: position.updatedAtEpochMs).coerceAtLeast(0L)

            val docRef = db.collection("users").document(userId).collection("tradeHistory").document(orderId)
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "exitPrice" to safeExit,
                        "realizedPnlUsd" to safePnl,
                        "closedAtEpochMs" to safeClosed,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to userId,
                        "brokerOrderId" to orderId,
                        "symbol" to cleanSymbol,
                        "direction" to cleanDir,
                        "lotSize" to safeLot,
                        "entryPrice" to safeEntry,
                        "exitPrice" to safeExit,
                        "realizedPnlUsd" to safePnl,
                        "strategyName" to safeStrategy,
                        "openedAtEpochMs" to safeOpened,
                        "closedAtEpochMs" to safeClosed,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun syncWatchlistFavorites(userId: String, favoriteSymbols: List<String>): Result<Unit> {
        val docPath = "users/$userId/preferences/watchlist"
        return try {
            requireAuthenticatedUserId(userId)
            val cleaned = favoriteSymbols
                .map { it.trim().uppercase(Locale.US).take(24) }
                .filter { it.isNotEmpty() }
                .distinct()
                .take(30)

            val docRef = db.collection("users").document(userId)
                .collection("preferences").document("watchlist")
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "favoriteSymbols" to cleaned,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to userId,
                        "favoriteSymbols" to cleaned,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    // ==================== Trading Bots Cloud Sync ====================

    fun observeBots(userId: String): Flow<List<TradingBotCloud>> = flow {
        requireAuthenticatedUserId(userId)
        val path = "users/$userId/bots"
        emitAll(
            db.collection("users").document(userId).collection("bots")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        TradingBotCloud::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeBotVersions(userId: String): Flow<List<BotVersionSnapshot>> = flow {
        requireAuthenticatedUserId(userId)
        val path = "users/$userId/botVersions"
        emitAll(
            db.collection("users").document(userId).collection("botVersions")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        BotVersionSnapshot::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.createdAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    fun observeBotRuns(userId: String): Flow<List<BotRunSummary>> = flow {
        requireAuthenticatedUserId(userId)
        val path = "users/$userId/botRuns"
        emitAll(
            db.collection("users").document(userId).collection("botRuns")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        BotRunSummary::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).sortedByDescending { it.updatedAt?.toDate()?.time ?: 0L }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == userId) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun syncBot(
        userId: String,
        bot: com.sidecandle.app.db.CustomStrategyEntity
    ): Result<Unit> {
        val botId = sanitizeFirestoreDocId("bot_${bot.id}", "bot")
        val docPath = "users/$userId/bots/$botId"
        return try {
            requireAuthenticatedUserId(userId)
            val safeName = bot.name.trim().take(100).ifEmpty { "Untitled Bot" }
            val safeDesc = bot.description.trim().take(400)
            val safeLang = when (bot.language.uppercase(Locale.US)) {
                "PYTHON_MT5_BOT", "PYTHON_API", "PINE_COMPAT" -> bot.language.uppercase(Locale.US)
                else -> "PYTHON_MT5_BOT"
            }
            val safeInstr = bot.instrumentsCsv.trim().take(200).ifEmpty { "XAUUSD" }
            val safeTf = bot.timeframe.trim().take(12).ifEmpty { "5m" }
            val safeCode = bot.code.take(60_000).ifEmpty { "# empty" }
            val safeMode = when (bot.executionMode.uppercase(Locale.US)) {
                "ALERT_ONLY", "PAPER_TRADING", "LIVE_TRADING" -> bot.executionMode.uppercase(Locale.US)
                else -> "PAPER_TRADING"
            }
            val safeLot = bot.lotSize.coerceIn(0.01, 100.0)
            val safeSl = bot.stopLossPoints.coerceIn(0.0, 100_000.0)
            val safeTp = bot.takeProfitPoints.coerceIn(0.0, 100_000.0)
            val safeMaxOpen = bot.maxOpenTrades.coerceIn(1, 50)
            val safeDailyLoss = bot.maxDailyLossUsd.coerceIn(0.0, 1_000_000.0)
            val safeVersion = bot.versionNumber.coerceIn(1, 10_000)

            val docRef = db.collection("users").document(userId).collection("bots").document(botId)
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "name" to safeName,
                        "description" to safeDesc,
                        "language" to safeLang,
                        "instrumentsCsv" to safeInstr,
                        "timeframe" to safeTf,
                        "code" to safeCode,
                        "executionMode" to safeMode,
                        "lotSize" to safeLot,
                        "stopLossPoints" to safeSl,
                        "takeProfitPoints" to safeTp,
                        "requireStopLoss" to bot.requireStopLoss,
                        "maxOpenTrades" to safeMaxOpen,
                        "maxDailyLossUsd" to safeDailyLoss,
                        "versionNumber" to safeVersion,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                docRef.set(
                    mapOf(
                        "userId" to userId,
                        "botId" to botId,
                        "name" to safeName,
                        "description" to safeDesc,
                        "language" to safeLang,
                        "instrumentsCsv" to safeInstr,
                        "timeframe" to safeTf,
                        "code" to safeCode,
                        "executionMode" to safeMode,
                        "lotSize" to safeLot,
                        "stopLossPoints" to safeSl,
                        "takeProfitPoints" to safeTp,
                        "requireStopLoss" to bot.requireStopLoss,
                        "maxOpenTrades" to safeMaxOpen,
                        "maxDailyLossUsd" to safeDailyLoss,
                        "versionNumber" to safeVersion,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun deleteCloudBot(userId: String, localStrategyId: Long): Result<Unit> {
        val botId = sanitizeFirestoreDocId("bot_$localStrategyId", "bot")
        val docPath = "users/$userId/bots/$botId"
        return try {
            requireAuthenticatedUserId(userId)
            db.collection("users").document(userId).collection("bots").document(botId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveBotVersionSnapshot(
        userId: String,
        version: com.sidecandle.app.db.BotVersionEntity
    ): Result<Unit> {
        val botId = sanitizeFirestoreDocId("bot_${version.strategyId}", "bot")
        val versionId = sanitizeFirestoreDocId("bot_${version.strategyId}_v${version.versionNumber}_${version.id}", "ver")
        val docPath = "users/$userId/botVersions/$versionId"
        return try {
            requireAuthenticatedUserId(userId)
            val safeLang = when (version.language.uppercase(Locale.US)) {
                "PYTHON_MT5_BOT", "PYTHON_API", "PINE_COMPAT" -> version.language.uppercase(Locale.US)
                else -> "PYTHON_MT5_BOT"
            }
            val docRef = db.collection("users").document(userId).collection("botVersions").document(versionId)
            docRef.set(
                mapOf(
                    "userId" to userId,
                    "versionId" to versionId,
                    "botId" to botId,
                    "versionNumber" to version.versionNumber.coerceIn(1, 10_000),
                    "botName" to version.botName.trim().take(100).ifEmpty { "Untitled Bot" },
                    "language" to safeLang,
                    "code" to version.code.take(60_000).ifEmpty { "# empty" },
                    "changeNote" to version.changeNote.trim().take(240),
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordBotRunSummary(
        userId: String,
        localStrategyId: Long,
        botName: String,
        mode: String,
        symbol: String,
        timeframe: String,
        status: String,
        totalTrades: Int,
        netPnlUsd: Double,
        winRatePercent: Double,
        maxDrawdownPercent: Double,
        summaryNote: String
    ): Result<Unit> {
        val botId = sanitizeFirestoreDocId("bot_$localStrategyId", "bot")
        val runId = sanitizeFirestoreDocId("run_${localStrategyId}_${System.currentTimeMillis()}", "run")
        val docPath = "users/$userId/botRuns/$runId"
        return try {
            requireAuthenticatedUserId(userId)
            val safeMode = when (mode.uppercase(Locale.US)) {
                "BACKTEST", "PAPER_TRADING", "LIVE_TRADING" -> mode.uppercase(Locale.US)
                else -> "BACKTEST"
            }
            val safeStatus = when (status.uppercase(Locale.US)) {
                "RUNNING", "PAUSED", "STOPPED", "COMPLETED", "ERROR" -> status.uppercase(Locale.US)
                else -> "COMPLETED"
            }
            db.collection("users").document(userId).collection("botRuns").document(runId).set(
                mapOf(
                    "userId" to userId,
                    "runId" to runId,
                    "botId" to botId,
                    "botName" to botName.trim().take(100).ifEmpty { "Untitled Bot" },
                    "mode" to safeMode,
                    "symbol" to symbol.trim().uppercase(Locale.US).take(24).ifEmpty { "XAUUSD" },
                    "timeframe" to timeframe.trim().take(12).ifEmpty { "5m" },
                    "status" to safeStatus,
                    "totalTrades" to totalTrades.coerceIn(0, 100_000),
                    "netPnlUsd" to netPnlUsd,
                    "winRatePercent" to winRatePercent.coerceIn(0.0, 100.0),
                    "maxDrawdownPercent" to maxDrawdownPercent.coerceIn(0.0, 1000.0),
                    "summaryNote" to summaryNote.trim().take(500),
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }
}
