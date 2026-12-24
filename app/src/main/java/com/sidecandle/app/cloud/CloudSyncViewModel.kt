package com.sidecandle.app.cloud

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.firestore.FirebaseFirestoreException
import com.sidecandle.app.db.BrokerPositionEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CloudSyncUiState(
    val userId: String = "",
    val isLoading: Boolean = true,
    val isSyncing: Boolean = false,
    val journalByTradeKey: Map<String, TradeJournalEntry> = emptyMap(),
    val cloudTradeBackups: List<TradeHistoryBackup> = emptyList(),
    val cloudFavoriteSymbols: List<String>? = null,
    val cloudBots: List<TradingBotCloud> = emptyList(),
    val cloudBotVersions: List<BotVersionSnapshot> = emptyList(),
    val cloudBotRuns: List<BotRunSummary> = emptyList(),
    val lastSyncedEpochMs: Long? = null,
    val errorMessage: String? = null
)

class CloudSyncViewModel(
    private val repository: CloudSyncRepository,
    private val currentUserId: String,
    private val errorLogger: (String, Throwable) -> Unit = { msg, err ->
        runCatching { Log.w(TAG, msg, err) }
    }
) : ViewModel() {

    private val _transientState = MutableStateFlow(TransientSyncState())
    private val _streamErrors = MutableStateFlow<Map<String, String>>(emptyMap())
    private val _loadedStreamsCount = MutableStateFlow(0)
    private val backedUpOrderIds = mutableSetOf<String>()

    private val journalsFlow = isolateStream("Journal", emptyList<TradeJournalEntry>()) {
        repository.observeJournalEntries(currentUserId)
    }
    private val tradeBackupsFlow = isolateStream("Trades", emptyList<TradeHistoryBackup>()) {
        repository.observeTradeBackups(currentUserId)
    }
    private val favoritesFlow = isolateStream<List<String>?>("Watchlist", null) {
        repository.observeWatchlistFavorites(currentUserId)
    }
    private val botsFlow = isolateStream("Bots", emptyList<TradingBotCloud>()) {
        repository.observeBots(currentUserId)
    }
    private val botVersionsFlow = isolateStream("Bot Versions", emptyList<BotVersionSnapshot>()) {
        repository.observeBotVersions(currentUserId)
    }
    private val botRunsFlow = isolateStream("Bot Runs", emptyList<BotRunSummary>()) {
        repository.observeBotRuns(currentUserId)
    }

    private fun <T> isolateStream(
        streamName: String,
        initialValue: T,
        sourceFactory: () -> Flow<T>
    ): StateFlow<T> {
        val state = MutableStateFlow(initialValue)
        var counted = false
        viewModelScope.launch {
            isolateCloudStream(
                streamName = streamName,
                source = sourceFactory(),
                onError = { name, msg, err ->
                    errorLogger("Cloud sync stream '$name' error", err)
                    _streamErrors.update { it + (name to msg) }
                    if (!counted) {
                        counted = true
                        _loadedStreamsCount.update { it + 1 }
                    }
                },
                onValue = { name, value ->
                    state.value = value
                    _streamErrors.update { it - name }
                    if (!counted) {
                        counted = true
                        _loadedStreamsCount.update { it + 1 }
                    }
                }
            )
        }
        return state.asStateFlow()
    }

    val uiState: StateFlow<CloudSyncUiState> = combine(
        journalsFlow,
        tradeBackupsFlow,
        favoritesFlow,
        botsFlow,
        botVersionsFlow,
        botRunsFlow,
        _transientState,
        _streamErrors,
        _loadedStreamsCount
    ) { values ->
        @Suppress("UNCHECKED_CAST")
        val journals = values[0] as List<TradeJournalEntry>
        @Suppress("UNCHECKED_CAST")
        val backups = values[1] as List<TradeHistoryBackup>
        @Suppress("UNCHECKED_CAST")
        val favorites = values[2] as List<String>?
        @Suppress("UNCHECKED_CAST")
        val bots = values[3] as List<TradingBotCloud>
        @Suppress("UNCHECKED_CAST")
        val versions = values[4] as List<BotVersionSnapshot>
        @Suppress("UNCHECKED_CAST")
        val runs = values[5] as List<BotRunSummary>
        val transient = values[6] as TransientSyncState
        @Suppress("UNCHECKED_CAST")
        val streamErrors = values[7] as Map<String, String>
        val loadedCount = values[8] as Int

        val combinedError = transient.errorMessage ?: streamErrors.values.firstOrNull()
        CloudSyncUiState(
            userId = currentUserId,
            isLoading = loadedCount == 0,
            isSyncing = transient.isSyncing,
            journalByTradeKey = journals.associateBy { it.tradeKey },
            cloudTradeBackups = backups,
            cloudFavoriteSymbols = favorites,
            cloudBots = bots,
            cloudBotVersions = versions,
            cloudBotRuns = runs,
            lastSyncedEpochMs = transient.lastSyncedEpochMs
                ?: bots.firstOrNull()?.updatedAt?.toDate()?.time
                ?: backups.firstOrNull()?.updatedAt?.toDate()?.time,
            errorMessage = combinedError
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000L),
        initialValue = CloudSyncUiState(userId = currentUserId, isLoading = true)
    )

    fun saveJournalEntry(
        rawTradeKey: String,
        symbol: String,
        direction: String,
        setupTags: List<String>,
        disciplineTags: List<String>,
        rating: Int,
        notes: String,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            _transientState.update { it.copy(isSyncing = true, errorMessage = null) }
            val result = repository.saveJournalEntry(
                userId = currentUserId,
                rawTradeKey = rawTradeKey,
                symbol = symbol,
                direction = direction,
                setupTags = setupTags,
                disciplineTags = disciplineTags,
                rating = rating,
                notes = notes
            )
            result.fold(
                onSuccess = {
                    _transientState.update {
                        it.copy(isSyncing = false, lastSyncedEpochMs = System.currentTimeMillis(), errorMessage = null)
                    }
                    onResult(true, "Journal note saved & synced to cloud")
                },
                onFailure = { err ->
                    val msg = err.localizedMessage ?: "Failed to save journal entry"
                    _transientState.update { it.copy(isSyncing = false, errorMessage = msg) }
                    onResult(false, msg)
                }
            )
        }
    }

    fun deleteJournalEntry(
        rawTradeKey: String,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        viewModelScope.launch {
            _transientState.update { it.copy(isSyncing = true, errorMessage = null) }
            val result = repository.deleteJournalEntry(currentUserId, rawTradeKey)
            result.fold(
                onSuccess = {
                    _transientState.update {
                        it.copy(isSyncing = false, lastSyncedEpochMs = System.currentTimeMillis(), errorMessage = null)
                    }
                    onResult(true, "Journal note deleted")
                },
                onFailure = { err ->
                    val msg = err.localizedMessage ?: "Failed to delete journal note"
                    _transientState.update { it.copy(isSyncing = false, errorMessage = msg) }
                    onResult(false, msg)
                }
            )
        }
    }

    fun backupClosedTradesIfNeeded(
        closedPositions: List<BrokerPositionEntity>,
        forceAll: Boolean = false,
        onComplete: ((Boolean, String) -> Unit)? = null
    ) {
        val pending = closedPositions.filter { pos ->
            val key = sanitizeFirestoreDocId(pos.brokerOrderId.ifBlank { "pos_${pos.id}" }, "ord")
            forceAll || key !in backedUpOrderIds
        }
        if (pending.isEmpty()) {
            onComplete?.invoke(true, "All closed trades are already backed up.")
            return
        }

        viewModelScope.launch {
            _transientState.update { it.copy(isSyncing = true, errorMessage = null) }
            var hadError: String? = null
            var succeededCount = 0
            val batch = pending.take(50)
            batch.forEach { pos ->
                val key = sanitizeFirestoreDocId(pos.brokerOrderId.ifBlank { "pos_${pos.id}" }, "ord")
                val res = repository.backupClosedTrade(currentUserId, pos)
                if (res.isSuccess) {
                    backedUpOrderIds.add(key)
                    succeededCount++
                } else {
                    hadError = res.exceptionOrNull()?.localizedMessage ?: "Backup failed"
                }
            }
            _transientState.update {
                it.copy(
                    isSyncing = false,
                    lastSyncedEpochMs = if (hadError == null) System.currentTimeMillis() else it.lastSyncedEpochMs,
                    errorMessage = hadError
                )
            }
            if (hadError == null) {
                onComplete?.invoke(true, "Backed up $succeededCount trade(s) to cloud.")
            } else {
                onComplete?.invoke(false, "Sync partial/failed ($succeededCount/${batch.size}): $hadError")
            }
        }
    }

    fun syncWatchlistFavorites(
        favoriteSymbols: List<String>,
        onComplete: ((Boolean, String) -> Unit)? = null
    ) {
        viewModelScope.launch {
            _transientState.update { it.copy(isSyncing = true, errorMessage = null) }
            val res = repository.syncWatchlistFavorites(currentUserId, favoriteSymbols)
            res.fold(
                onSuccess = {
                    _transientState.update {
                        it.copy(isSyncing = false, lastSyncedEpochMs = System.currentTimeMillis(), errorMessage = null)
                    }
                    onComplete?.invoke(true, "Watchlist synced.")
                },
                onFailure = { err ->
                    val msg = err.localizedMessage ?: "Failed to sync watchlist"
                    _transientState.update { it.copy(isSyncing = false, errorMessage = msg) }
                    onComplete?.invoke(false, msg)
                }
            )
        }
    }

    /**
     * Runs a full manual backup of closed trades and watchlist favorites, reporting
     * completion strictly after all Firestore writes finish.
     */
    fun syncAllNow(
        closedPositions: List<BrokerPositionEntity>,
        favoriteSymbols: List<String>,
        onResult: (Boolean, String) -> Unit
    ) {
        viewModelScope.launch {
            _transientState.update { it.copy(isSyncing = true, errorMessage = null) }
            val batch = closedPositions.take(50)
            var tradesSucceeded = 0
            var failedCount = 0
            var firstError: String? = null

            batch.forEach { pos ->
                val key = sanitizeFirestoreDocId(pos.brokerOrderId.ifBlank { "pos_${pos.id}" }, "ord")
                val res = repository.backupClosedTrade(currentUserId, pos)
                if (res.isSuccess) {
                    backedUpOrderIds.add(key)
                    tradesSucceeded++
                } else {
                    failedCount++
                    if (firstError == null) {
                        firstError = res.exceptionOrNull()?.localizedMessage ?: "Trade backup failed"
                    }
                }
            }

            val favRes = repository.syncWatchlistFavorites(currentUserId, favoriteSymbols)
            if (favRes.isFailure) {
                failedCount++
                if (firstError == null) {
                    firstError = favRes.exceptionOrNull()?.localizedMessage ?: "Watchlist sync failed"
                }
            }

            _transientState.update {
                it.copy(
                    isSyncing = false,
                    lastSyncedEpochMs = if (failedCount == 0) System.currentTimeMillis() else it.lastSyncedEpochMs,
                    errorMessage = firstError
                )
            }

            if (failedCount == 0) {
                onResult(true, "Cloud sync complete ($tradesSucceeded trade(s) & watchlist backed up).")
            } else {
                onResult(false, "Cloud sync finished with $failedCount error(s): ${firstError ?: "unknown error"}")
            }
        }
    }

    fun syncBot(bot: com.sidecandle.app.db.CustomStrategyEntity) {
        if (bot.id <= 0L) return
        viewModelScope.launch {
            _transientState.update { it.copy(isSyncing = true, errorMessage = null) }
            val res = repository.syncBot(currentUserId, bot)
            res.fold(
                onSuccess = {
                    _transientState.update {
                        it.copy(isSyncing = false, lastSyncedEpochMs = System.currentTimeMillis(), errorMessage = null)
                    }
                },
                onFailure = { err ->
                    _transientState.update {
                        it.copy(isSyncing = false, errorMessage = err.localizedMessage ?: "Failed to sync bot")
                    }
                }
            )
        }
    }

    fun deleteCloudBot(localStrategyId: Long) {
        if (localStrategyId <= 0L) return
        viewModelScope.launch {
            repository.deleteCloudBot(currentUserId, localStrategyId)
        }
    }

    fun syncBotVersionSnapshot(version: com.sidecandle.app.db.BotVersionEntity) {
        viewModelScope.launch {
            repository.saveBotVersionSnapshot(currentUserId, version)
        }
    }

    fun recordBotRunSummary(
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
    ) {
        if (localStrategyId <= 0L) return
        viewModelScope.launch {
            repository.recordBotRunSummary(
                userId = currentUserId,
                localStrategyId = localStrategyId,
                botName = botName,
                mode = mode,
                symbol = symbol,
                timeframe = timeframe,
                status = status,
                totalTrades = totalTrades,
                netPnlUsd = netPnlUsd,
                winRatePercent = winRatePercent,
                maxDrawdownPercent = maxDrawdownPercent,
                summaryNote = summaryNote
            )
        }
    }

    fun clearError() {
        _transientState.update { it.copy(errorMessage = null) }
        _streamErrors.value = emptyMap()
    }

    private data class TransientSyncState(
        val isSyncing: Boolean = false,
        val lastSyncedEpochMs: Long? = null,
        val errorMessage: String? = null
    )

    internal companion object {
        const val TAG = "CloudSyncVM"

        internal suspend fun <T> isolateCloudStream(
            streamName: String,
            source: Flow<T>,
            onError: (streamName: String, message: String, error: Throwable) -> Unit,
            onValue: (streamName: String, value: T) -> Unit
        ) {
            source
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val rootError = firestoreError ?: error
                    val msg = "$streamName sync unavailable: ${rootError.message ?: "check connection"}"
                    onError(streamName, msg, rootError)
                }
                .collect { value ->
                    onValue(streamName, value)
                }
        }
    }
}
