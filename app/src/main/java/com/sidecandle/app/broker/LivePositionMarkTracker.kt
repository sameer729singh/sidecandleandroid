package com.sidecandle.app.broker

import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.exnessapi.ExnessQuote
import com.sidecandle.app.marketdata.LiveQuoteTick
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.round

/** Lightweight immutable mark payload for scoped Compose leaf recomposition. */
data class LivePositionMark(
    val currentPrice: Double,
    val floatingPnlUsd: Double,
    val updatedAtEpochMs: Long
)

/** Lightweight immutable equity overlay synced with the 120ms conflated tick stream. */
data class LiveEquityOverlay(
    val floatingPnlUsd: Double,
    val equity: Double,
    val freeMargin: Double,
    val marginLevel: Double?
)

/**
 * Computes real-time Bid/Ask mark-to-market prices and floating P&L for ALL open positions
 * (including manual, bot, and "HedgeBot Manual Entry" basket legs).
 *
 * Price priority:
 * 1. Fresh Exness live quote (Bid for BUY, Ask for SELL)
 * 2. Live chart tick fallback (Bid for BUY, Ask for SELL)
 *
 * Performance:
 * - Updates internal state immediately on every incoming tick (zero main-thread JSON/logging).
 * - Coalesces rapid tick bursts via a 120ms conflated UI throttle (`uiMarksById` + `livePositions`)
 *   so Compose repaints smoothly (~8 Hz) without dropping the latest Bid/Ask.
 * - Throttles Room writes per position via [PERSIST_THROTTLE_MS].
 */
class LivePositionMarkTracker(
    private val persistThrottleMs: Long = PERSIST_THROTTLE_MS,
    private val uiThrottleMs: Long = DEFAULT_UI_THROTTLE_MS,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val throttleScope: CoroutineScope? = null
) {
    private val lock = Any()
    private val basePositionsById = LinkedHashMap<Long, BrokerPositionEntity>()
    private val livePositionsById = LinkedHashMap<Long, BrokerPositionEntity>()
    private val lastPersistedAtById = ConcurrentHashMap<Long, Long>()

    @Volatile
    private var lastUiEmitMs: Long = 0L

    @Volatile
    private var hasPendingUiFlush: Boolean = false

    private var trailingFlushJob: Job? = null

    private val _livePositions = MutableStateFlow<List<BrokerPositionEntity>>(emptyList())
    val livePositions: StateFlow<List<BrokerPositionEntity>> = _livePositions.asStateFlow()

    private val _uiMarksById = MutableStateFlow<Map<Long, LivePositionMark>>(emptyMap())
    val uiMarksById: StateFlow<Map<Long, LivePositionMark>> = _uiMarksById.asStateFlow()

    @Volatile
    private var lastLatencyLogMs: Long = 0L

    @Volatile
    private var emittedCountInWindow: Int = 0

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
        flushUiSnapshotLocked(clockMs())
        livePositionsById.values.toList()
    }

    /**
     * Marks ALL open positions (or only those matching [symbolFilter] when non-null) using
     * Exness-first quote resolution with live chart tick fallback.
     *
     * Emits immediately on the first tick, then coalesces rapid bursts via [uiThrottleMs] (80ms)
     * with trailing flush so updates stay well under 200ms without dropping the latest Bid/Ask.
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
        val calcStartNs = System.nanoTime()
        var anyUiChange = false
        var lastSource = "none"
        var lastSymbol = ""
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
                lastSource = if (quote.fromExness) "exness" else "chart_ws"
                lastSymbol = pos.symbol

                val lastPersist = lastPersistedAtById[id] ?: 0L
                if (now - lastPersist >= persistThrottleMs) {
                    lastPersistedAtById[id] = now
                    dueForPersist.add(marked)
                }
            }
        }

        if (anyUiChange) {
            if (uiThrottleMs <= 0L || throttleScope == null || now - lastUiEmitMs >= uiThrottleMs) {
                flushUiSnapshotLocked(now)
                recordLatencyLocked(now, calcStartNs, lastSource, lastSymbol)
            } else {
                hasPendingUiFlush = true
                scheduleTrailingFlushLocked(waitMs = (uiThrottleMs - (now - lastUiEmitMs)).coerceAtLeast(16L))
            }
        }
        dueForPersist
    }

    /** Forces any buffered conflated UI mark snapshot to publish immediately. */
    fun flushNow() = synchronized(lock) {
        if (hasPendingUiFlush) {
            flushUiSnapshotLocked(clockMs())
        }
    }

    private fun scheduleTrailingFlushLocked(waitMs: Long) {
        if (trailingFlushJob?.isActive == true) return
        val scope = throttleScope ?: return
        trailingFlushJob = scope.launch {
            delay(waitMs)
            synchronized(lock) {
                if (hasPendingUiFlush) {
                    flushUiSnapshotLocked(clockMs())
                }
            }
        }
    }

    private fun flushUiSnapshotLocked(now: Long) {
        hasPendingUiFlush = false
        lastUiEmitMs = now
        emittedCountInWindow++
        val snapshot = livePositionsById.values.toList()
        val markMap = HashMap<Long, LivePositionMark>(snapshot.size)
        for (p in snapshot) {
            markMap[p.id] = LivePositionMark(
                currentPrice = p.currentPrice,
                floatingPnlUsd = p.floatingPnlUsd,
                updatedAtEpochMs = p.updatedAtEpochMs
            )
        }
        _uiMarksById.value = markMap
        _livePositions.value = snapshot
    }

    private fun recordLatencyLocked(nowMs: Long, calcStartNs: Long, source: String, symbol: String) {
        if (nowMs - lastLatencyLogMs < 2_000L) return
        val elapsedMs = (System.nanoTime() - calcStartNs) / 1_000_000.0
        val count = emittedCountInWindow
        emittedCountInWindow = 0
        lastLatencyLogMs = nowMs
        if (symbol.isNotBlank()) {
            runCatching {
                android.util.Log.d(
                    "TickLatency",
                    String.format(
                        Locale.US,
                        "src=%s sym=%s localCalcAndEmit=%.2fms emitsPer2s=%d",
                        source,
                        symbol,
                        elapsedMs,
                        count
                    )
                )
            }
        }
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
        val overlay = computeEquityOverlay(baseSnapshot, positions) ?: return baseSnapshot
        return baseSnapshot.copy(
            floatingPnlUsd = overlay.floatingPnlUsd,
            equity = overlay.equity,
            freeMargin = overlay.freeMargin,
            availableMargin = overlay.freeMargin,
            marginLevel = overlay.marginLevel,
            openPositionsCount = maxOf(baseSnapshot.openPositionsCount, positions.size)
        )
    }

    fun computeEquityOverlay(
        baseSnapshot: BrokerAccountSnapshot,
        positions: List<BrokerPositionEntity>
    ): LiveEquityOverlay? {
        if (!baseSnapshot.connected || positions.isEmpty()) return null
        val liveFloating = round2(positions.sumOf { it.floatingPnlUsd })
        val liveEquity = round2(baseSnapshot.balance + liveFloating)
        val liveFreeMargin = round2((liveEquity - baseSnapshot.usedMargin).coerceAtLeast(0.0))
        val liveMarginLevel = if (baseSnapshot.usedMargin > 0.0) {
            round2((liveEquity / baseSnapshot.usedMargin) * 100.0)
        } else {
            null
        }
        return LiveEquityOverlay(
            floatingPnlUsd = liveFloating,
            equity = liveEquity,
            freeMargin = liveFreeMargin,
            marginLevel = liveMarginLevel
        )
    }

    data class ResolvedBidAsk(val bid: Double, val ask: Double, val fromExness: Boolean)

    companion object {
        const val PERSIST_THROTTLE_MS = 2_500L
        const val DEFAULT_UI_THROTTLE_MS = 80L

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

        fun defaultThrottleScope(): CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

        private fun round2(v: Double): Double = round(v * 100.0) / 100.0
    }
}
