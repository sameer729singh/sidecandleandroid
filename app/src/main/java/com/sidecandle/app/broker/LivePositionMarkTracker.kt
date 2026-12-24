package com.sidecandle.app.broker

import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.exnessapi.ExnessQuote
import com.sidecandle.app.marketdata.LiveQuoteTick
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.round

/**
 * Computes real-time Bid/Ask mark-to-market prices and floating P&L for ALL open positions
 * (including manual, bot, and "HedgeBot Manual Entry" basket legs).
 *
 * Price priority:
 * 1. Fresh Exness live quote (Bid for BUY, Ask for SELL)
 * 2. Live chart tick fallback (Bid for BUY, Ask for SELL)
 *
 * Emits instant in-memory updates via [livePositions] while throttling Room persistence
 * per position via [PERSIST_THROTTLE_MS]. Never executes simulated fills or local SL/TP closes.
 */
class LivePositionMarkTracker(
    private val persistThrottleMs: Long = PERSIST_THROTTLE_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() }
) {
    private val lock = Any()
    private val basePositionsById = LinkedHashMap<Long, BrokerPositionEntity>()
    private val livePositionsById = LinkedHashMap<Long, BrokerPositionEntity>()
    private val lastPersistedAtById = ConcurrentHashMap<Long, Long>()

    private val _livePositions = MutableStateFlow<List<BrokerPositionEntity>>(emptyList())
    val livePositions: StateFlow<List<BrokerPositionEntity>> = _livePositions.asStateFlow()

    /**
     * Synchronizes the base open position list from Room without clobbering fresher
     * in-memory live marks for positions that remain open.
     */
    fun syncBasePositions(roomPositions: List<BrokerPositionEntity>): List<BrokerPositionEntity> = synchronized(lock) {
        val roomIds = roomPositions.mapTo(HashSet()) { it.id }
        basePositionsById.keys.retainAll(roomIds)
        livePositionsById.keys.retainAll(roomIds)
        lastPersistedAtById.keys.retainAll(roomIds)

        for (pos in roomPositions) {
            basePositionsById[pos.id] = pos
            val existingLive = livePositionsById[pos.id]
            livePositionsById[pos.id] = if (existingLive != null &&
                existingLive.entryPrice == pos.entryPrice &&
                existingLive.lotSize == pos.lotSize &&
                existingLive.direction == pos.direction &&
                existingLive.updatedAtEpochMs >= pos.updatedAtEpochMs
            ) {
                pos.copy(
                    currentPrice = existingLive.currentPrice,
                    floatingPnlUsd = existingLive.floatingPnlUsd,
                    updatedAtEpochMs = existingLive.updatedAtEpochMs
                )
            } else {
                pos
            }
        }
        val snapshot = livePositionsById.values.toList()
        _livePositions.value = snapshot
        snapshot
    }

    /**
     * Marks ALL open positions (or only those matching [symbolFilter] when non-null) using
     * Exness-first quote resolution with live chart tick fallback.
     *
     * Returns the subset of updated positions whose Room writes are due under throttling.
     */
    fun applyLiveQuotes(
        exnessQuoteProvider: (String) -> ExnessQuote?,
        chartTickProvider: (String) -> LiveQuoteTick?,
        symbolFilter: String? = null
    ): List<BrokerPositionEntity> = synchronized(lock) {
        if (livePositionsById.isEmpty()) return emptyList()
        val now = clockMs()
        var anyUiChange = false
        val dueForPersist = mutableListOf<BrokerPositionEntity>()

        for ((id, pos) in livePositionsById.entries.toList()) {
            if (symbolFilter != null && !InstrumentSymbolResolver.isSameInstrument(pos.symbol, symbolFilter)) {
                continue
            }
            val quote = resolveBestQuote(
                symbol = pos.symbol,
                exnessQuote = exnessQuoteProvider(pos.symbol),
                chartTick = chartTickProvider(pos.symbol)
            ) ?: continue

            val marked = markPosition(pos, quote.bid, quote.ask, now)
            val priceChanged = abs(marked.currentPrice - pos.currentPrice) > 1e-8
            val pnlChanged = abs(marked.floatingPnlUsd - pos.floatingPnlUsd) > 1e-4

            if (priceChanged || pnlChanged) {
                livePositionsById[id] = marked
                anyUiChange = true

                val lastPersist = lastPersistedAtById[id] ?: 0L
                if (now - lastPersist >= persistThrottleMs) {
                    lastPersistedAtById[id] = now
                    dueForPersist.add(marked)
                }
            }
        }

        if (anyUiChange) {
            _livePositions.value = livePositionsById.values.toList()
        }
        dueForPersist
    }

    /**
     * Reconciles live floating P&L into the Exness account summary snapshot without drifting
     * or double-counting balance/margin.
     */
    fun applyLiveEquity(
        baseSnapshot: BrokerAccountSnapshot,
        positions: List<BrokerPositionEntity>
    ): BrokerAccountSnapshot {
        if (!baseSnapshot.connected || positions.isEmpty()) {
            return baseSnapshot
        }
        val liveFloating = round2(positions.sumOf { it.floatingPnlUsd })
        val liveEquity = round2(baseSnapshot.balance + liveFloating)
        val liveFreeMargin = round2((liveEquity - baseSnapshot.usedMargin).coerceAtLeast(0.0))
        val liveMarginLevel = if (baseSnapshot.usedMargin > 0.0) {
            round2((liveEquity / baseSnapshot.usedMargin) * 100.0)
        } else {
            null
        }
        return baseSnapshot.copy(
            floatingPnlUsd = liveFloating,
            equity = liveEquity,
            freeMargin = liveFreeMargin,
            availableMargin = liveFreeMargin,
            marginLevel = liveMarginLevel,
            openPositionsCount = maxOf(baseSnapshot.openPositionsCount, positions.size)
        )
    }

    data class ResolvedBidAsk(val bid: Double, val ask: Double, val fromExness: Boolean)

    companion object {
        const val PERSIST_THROTTLE_MS = 2_500L

        /**
         * Resolves the best live Bid/Ask pair: Exness quote first, chart tick fallback.
         */
        fun resolveBestQuote(
            @Suppress("UNUSED_PARAMETER") symbol: String,
            exnessQuote: ExnessQuote?,
            chartTick: LiveQuoteTick?
        ): ResolvedBidAsk? {
            if (exnessQuote != null &&
                exnessQuote.bidDouble.isFinite() && exnessQuote.askDouble.isFinite() &&
                exnessQuote.bidDouble > 0.0 && exnessQuote.askDouble > 0.0
            ) {
                return ResolvedBidAsk(
                    bid = exnessQuote.bidDouble,
                    ask = exnessQuote.askDouble,
                    fromExness = true
                )
            }
            if (chartTick != null &&
                chartTick.bid.isFinite() && chartTick.ask.isFinite() &&
                chartTick.bid > 0.0 && chartTick.ask > 0.0
            ) {
                return ResolvedBidAsk(
                    bid = chartTick.bid,
                    ask = chartTick.ask,
                    fromExness = false
                )
            }
            return null
        }

        /**
         * Marks a single position using Bid for BUY and Ask for SELL, recalculating floating P&L
         * using [ProfitLossCalculator.calculatePnlUsd] (contract size e.g. XAUUSD = 100 oz/lot).
         */
        fun markPosition(
            position: BrokerPositionEntity,
            bid: Double,
            ask: Double,
            nowEpochMs: Long = System.currentTimeMillis()
        ): BrokerPositionEntity {
            val isBuy = position.direction.uppercase(Locale.US) == "BUY"
            val markPrice = if (isBuy) bid else ask
            if (!markPrice.isFinite() || markPrice <= 0.0) return position
            val floating = ProfitLossCalculator.calculatePnlUsd(
                symbol = position.symbol,
                direction = position.direction,
                entryPrice = position.entryPrice,
                currentPrice = markPrice,
                lotSize = position.lotSize
            )
            return position.copy(
                currentPrice = markPrice,
                floatingPnlUsd = floating,
                updatedAtEpochMs = nowEpochMs
            )
        }

        private fun round2(v: Double): Double = round(v * 100.0) / 100.0
    }
}
