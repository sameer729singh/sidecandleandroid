package com.sidecandle.app.cloud

import androidx.lifecycle.ViewModel
import com.sidecandle.app.db.BotVersionEntity
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.CustomStrategyEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.update

data class CloudSyncUiState(
    val userId: String = "",
    val isLoading: Boolean = false,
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

/**
 * Local in-memory state controller for journals, trade snapshots, bot summaries,
 * and watchlist metadata (replacing the removed cloud SDK sync layer).
 * All durable trading records continue to persist in the local Room database.
 */
class CloudSyncViewModel(
    private val currentUserId: String
) : ViewModel() {

    private val _uiState = MutableStateFlow(CloudSyncUiState(userId = currentUserId, isLoading = false))
    val uiState: StateFlow<CloudSyncUiState> = _uiState.asStateFlow()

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
        val key = sanitizeDocumentKey(rawTradeKey, "trd")
        val now = System.currentTimeMillis()
        val entry = TradeJournalEntry(
            id = key,
            userId = currentUserId,
            tradeKey = key,
            symbol = symbol.trim().uppercase(),
            direction = direction.trim().uppercase(),
            setupTags = setupTags,
            disciplineTags = disciplineTags,
            rating = rating.toLong().coerceIn(0L, 5L),
            notes = notes.trim(),
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        _uiState.update { st ->
            st.copy(
                journalByTradeKey = st.journalByTradeKey + (key to entry),
                lastSyncedEpochMs = now,
                errorMessage = null
            )
        }
        onResult(true, "Journal note saved locally.")
    }

    fun deleteJournalEntry(
        rawTradeKey: String,
        onResult: (Boolean, String) -> Unit = { _, _ -> }
    ) {
        val key = sanitizeDocumentKey(rawTradeKey, "trd")
        _uiState.update { st ->
            st.copy(
                journalByTradeKey = st.journalByTradeKey - key,
                lastSyncedEpochMs = System.currentTimeMillis(),
                errorMessage = null
            )
        }
        onResult(true, "Journal note deleted.")
    }

    fun backupClosedTradesIfNeeded(
        closedPositions: List<BrokerPositionEntity>,
        forceAll: Boolean = false,
        onComplete: ((Boolean, String) -> Unit)? = null
    ) {
        val now = System.currentTimeMillis()
        val existingIds = _uiState.value.cloudTradeBackups.map { it.id }.toSet()
        val mapped = closedPositions
            .filter { pos ->
                val key = sanitizeDocumentKey(pos.brokerOrderId.ifBlank { "pos_${pos.id}" }, "ord")
                forceAll || key !in existingIds
            }
            .take(50)
            .map { pos ->
                val key = sanitizeDocumentKey(pos.brokerOrderId.ifBlank { "pos_${pos.id}" }, "ord")
                TradeHistoryBackup(
                    id = key,
                    userId = currentUserId,
                    brokerOrderId = pos.brokerOrderId,
                    symbol = pos.symbol,
                    direction = pos.direction,
                    lotSize = pos.lotSize,
                    entryPrice = pos.entryPrice,
                    exitPrice = pos.exitPrice ?: pos.currentPrice,
                    realizedPnlUsd = pos.realizedPnlUsd ?: pos.floatingPnlUsd,
                    strategyName = pos.strategyName,
                    openedAtEpochMs = pos.openedAtEpochMs,
                    closedAtEpochMs = pos.closedAtEpochMs ?: now,
                    createdAtEpochMs = now,
                    updatedAtEpochMs = now
                )
            }
        if (mapped.isNotEmpty()) {
            _uiState.update { st ->
                val merged = (st.cloudTradeBackups.associateBy { it.id } + mapped.associateBy { it.id })
                    .values
                    .sortedByDescending { it.closedAtEpochMs }
                st.copy(cloudTradeBackups = merged, lastSyncedEpochMs = now, errorMessage = null)
            }
        }
        onComplete?.invoke(true, "Closed trades indexed locally.")
    }

    fun syncWatchlistFavorites(
        favoriteSymbols: List<String>,
        onComplete: ((Boolean, String) -> Unit)? = null
    ) {
        _uiState.update {
            it.copy(
                cloudFavoriteSymbols = favoriteSymbols.map { sym -> sym.trim().uppercase() }.distinct().sorted(),
                lastSyncedEpochMs = System.currentTimeMillis(),
                errorMessage = null
            )
        }
        onComplete?.invoke(true, "Watchlist saved locally.")
    }

    fun syncAllNow(
        closedPositions: List<BrokerPositionEntity>,
        favoriteSymbols: List<String>,
        onResult: (Boolean, String) -> Unit
    ) {
        backupClosedTradesIfNeeded(closedPositions, forceAll = true)
        syncWatchlistFavorites(favoriteSymbols)
        onResult(true, "Local snapshot updated (${closedPositions.size} trade(s) & ${favoriteSymbols.size} favorite(s)).")
    }

    fun syncBot(bot: CustomStrategyEntity) {
        if (bot.id <= 0L) return
        val now = System.currentTimeMillis()
        val key = "bot_${bot.id}"
        val record = TradingBotCloud(
            id = key,
            userId = currentUserId,
            botId = key,
            name = bot.name,
            description = bot.description,
            language = bot.language,
            instrumentsCsv = bot.instrumentsCsv,
            timeframe = bot.timeframe,
            code = bot.code,
            executionMode = bot.executionMode,
            lotSize = bot.lotSize,
            stopLossPoints = bot.stopLossPoints,
            takeProfitPoints = bot.takeProfitPoints,
            requireStopLoss = bot.requireStopLoss,
            maxOpenTrades = bot.maxOpenTrades.toLong(),
            maxDailyLossUsd = bot.maxDailyLossUsd,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        _uiState.update { st ->
            val updated = (st.cloudBots.filterNot { it.id == key } + record)
                .sortedByDescending { it.updatedAtEpochMs ?: 0L }
            st.copy(cloudBots = updated, lastSyncedEpochMs = now)
        }
    }

    fun deleteCloudBot(localStrategyId: Long) {
        val key = "bot_$localStrategyId"
        _uiState.update { st ->
            st.copy(cloudBots = st.cloudBots.filterNot { it.id == key })
        }
    }

    fun syncBotVersionSnapshot(version: BotVersionEntity) {
        val now = System.currentTimeMillis()
        val record = BotVersionSnapshot(
            id = "ver_${version.id}",
            userId = currentUserId,
            versionId = "ver_${version.id}",
            botId = "bot_${version.strategyId}",
            versionNumber = version.versionNumber.toLong(),
            botName = version.botName,
            language = version.language,
            code = version.code,
            changeNote = version.changeNote,
            createdAtEpochMs = now
        )
        _uiState.update { st ->
            st.copy(cloudBotVersions = (listOf(record) + st.cloudBotVersions.filterNot { it.id == record.id }).take(100))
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
        val now = System.currentTimeMillis()
        val record = BotRunSummary(
            id = "run_${localStrategyId}_$now",
            userId = currentUserId,
            runId = "run_${localStrategyId}_$now",
            botId = "bot_$localStrategyId",
            botName = botName,
            mode = mode,
            symbol = symbol,
            timeframe = timeframe,
            status = status,
            totalTrades = totalTrades.toLong(),
            netPnlUsd = netPnlUsd,
            winRatePercent = winRatePercent,
            maxDrawdownPercent = maxDrawdownPercent,
            summaryNote = summaryNote,
            createdAtEpochMs = now,
            updatedAtEpochMs = now
        )
        _uiState.update { st ->
            st.copy(cloudBotRuns = (listOf(record) + st.cloudBotRuns).take(100))
        }
    }

    fun clearError() {
        _uiState.update { it.copy(errorMessage = null) }
    }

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
                    if (error is CancellationException) throw error
                    val msg = "$streamName sync unavailable: ${error.message ?: "check connection"}"
                    onError(streamName, msg, error)
                }
                .collect { value ->
                    onValue(streamName, value)
                }
        }
    }
}
