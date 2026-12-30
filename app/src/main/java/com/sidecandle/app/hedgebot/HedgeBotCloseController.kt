package com.sidecandle.app.hedgebot

import com.sidecandle.app.broker.BrokerEngine
import com.sidecandle.app.db.BrokerPositionEntity
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.round

/**
 * Abstraction over broker close execution, verification, persistence, and logging so both
 * production [HedgeBotCoordinator] and deterministic JVM unit tests run the exact same
 * close-all state machine:
 *
 * NORMAL -> PROFIT_TARGET_REACHED -> CLOSING_ALL -> VERIFYING -> COMPLETED
 */
interface HedgeCycleBrokerAdapter {
    suspend fun getOpenPositions(): List<BrokerPositionEntity>
    suspend fun getClosedPositions(): List<BrokerPositionEntity>
    suspend fun closeBasketLegs(
        basketId: String,
        magicNumber: Int,
        reasonLabel: String
    ): BrokerEngine.BasketCloseExecutionReport

    suspend fun verifyRemainingOpenLegs(basketId: String, magicNumber: Int): Int
    suspend fun persistCycleState(cycleState: HedgePersistedCycleState)
    suspend fun onCycleCompleted(
        summary: HedgeCycleCompletionSummary,
        closedLegs: List<BrokerPositionEntity>
    )

    fun log(title: String, detail: String, isWarning: Boolean)
}

data class HedgeCloseCycleResult(
    val completed: Boolean,
    val remainingOpenLegs: Int,
    val closedLegsCount: Int,
    val finalRealizedPnlUsd: Double,
    val attempts: Int,
    val summary: HedgeCycleCompletionSummary? = null
)

class HedgeBotCloseController(
    private val adapter: HedgeCycleBrokerAdapter,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val delayFn: suspend (Long) -> Unit = { delay(it) },
    private val maxAttemptsPerBurst: Int = DEFAULT_MAX_ATTEMPTS_PER_BURST
) {
    @Volatile
    var closeState: HedgeCloseState = HedgeCloseState.NORMAL
        private set

    @Volatile
    var activeClosingBasketId: String? = null
        private set

    @Volatile
    var activeClosingReason: String? = null
        private set

    @Volatile
    var closeAttempts: Int = 0
        private set

    @Volatile
    var remainingOpenLegsToClose: Int = 0
        private set

    @Volatile
    var lastCompletedCycle: HedgeCycleCompletionSummary? = null
        private set

    @Volatile
    var lastStatusMessage: String? = null
        private set

    fun canOpenNewLeg(): Boolean = !closeState.isClosingOrVerifying

    fun shouldIgnoreHedgeSignal(basketId: String?): Boolean {
        if (!closeState.isClosingOrVerifying) return false
        return activeClosingBasketId == null || basketId == null || activeClosingBasketId == basketId
    }

    /**
     * Restores persisted close-all state across app/bot restarts.
     * - If a cycle was interrupted while CLOSING_ALL / VERIFYING and still has open legs,
     *   keeps it in VERIFYING so the coordinator immediately resumes closing & verifying.
     * - If a cycle was already fully closed while offline, marks COMPLETED.
     */
    suspend fun restoreFromPersisted(
        persisted: HedgePersistedCycleState,
        openPositions: List<BrokerPositionEntity>,
        config: HedgeBotConfig,
        onStateChanged: (HedgeCloseState, String?, String?, Int, Int, HedgeCycleCompletionSummary?) -> Unit
    ): Boolean {
        lastCompletedCycle = persisted.lastCompletedCycle
        val closingId = persisted.activeClosingBasketId
        if (!closingId.isNullOrBlank() && persisted.closeState.isClosingOrVerifying) {
            val stillOpen = openPositions.count {
                it.basketId == closingId && HedgeBotEngine.isCycleLegForBot(it, config.magicNumber, symbolFilter = null)
            }
            if (stillOpen > 0) {
                closeState = HedgeCloseState.VERIFYING
                activeClosingBasketId = closingId
                activeClosingReason = persisted.activeClosingReason ?: "TP"
                closeAttempts = persisted.closeAttempts
                remainingOpenLegsToClose = stillOpen
                lastStatusMessage = "Recovered closing cycle $closingId ($stillOpen leg(s) remaining) — resuming close-all."
                adapter.log(
                    title = "Hedging Cycle Recovered ($closingId)",
                    detail = lastStatusMessage.orEmpty(),
                    isWarning = true
                )
                onStateChanged(
                    closeState,
                    activeClosingReason,
                    lastStatusMessage,
                    closeAttempts,
                    remainingOpenLegsToClose,
                    lastCompletedCycle
                )
                return true
            } else {
                // All legs already closed before restart — finalize as COMPLETED cleanly
                val closedLegs = adapter.getClosedPositions().filter {
                    it.basketId == closingId && HedgeBotEngine.isCycleLegForBot(it, config.magicNumber, symbolFilter = null)
                }
                val finalPnl = round2(closedLegs.sumOf { it.realizedPnlUsd ?: 0.0 })
                val summary = HedgeCycleCompletionSummary(
                    basketId = closingId,
                    symbol = closedLegs.firstOrNull()?.symbol ?: config.symbol,
                    closeReason = persisted.activeClosingReason ?: "TP",
                    closedLegsCount = closedLegs.size,
                    targetProfitUsd = config.basketTpUsd,
                    finalRealizedPnlUsd = finalPnl,
                    completedAtEpochMs = clockMs()
                )
                closeState = HedgeCloseState.COMPLETED
                activeClosingBasketId = null
                activeClosingReason = null
                closeAttempts = persisted.closeAttempts
                remainingOpenLegsToClose = 0
                lastCompletedCycle = summary
                lastStatusMessage = "Status: COMPLETED · All Hedging Trades: CLOSED · Final Realized Profit: ${HedgeBotEngine.formatSignedUsd(finalPnl)}"
                adapter.persistCycleState(
                    HedgePersistedCycleState(
                        activeClosingBasketId = null,
                        activeClosingReason = null,
                        closeState = HedgeCloseState.COMPLETED,
                        closeAttempts = closeAttempts,
                        lastCompletedCycle = summary
                    )
                )
                adapter.onCycleCompleted(summary, closedLegs)
                onStateChanged(
                    closeState,
                    null,
                    lastStatusMessage,
                    closeAttempts,
                    0,
                    summary
                )
                return false
            }
        }

        // Normal restart with open trades still running — rebuild ALL hedging groups & keep NORMAL so monitoring resumes
        val recoveredOpen = openPositions.filter {
            HedgeBotEngine.isCycleLegForBot(it, config.magicNumber, symbolFilter = null)
        }
        if (recoveredOpen.isNotEmpty()) {
            closeState = HedgeCloseState.NORMAL
            activeClosingBasketId = null
            activeClosingReason = null
            remainingOpenLegsToClose = recoveredOpen.size
            val groupIds = recoveredOpen.mapNotNull { it.basketId?.trim()?.takeIf(String::isNotEmpty) }.distinct()
            val summaryIds = groupIds.joinToString(", ")
            lastStatusMessage = "Recovered ${groupIds.size} hedging group(s) ($summaryIds) with ${recoveredOpen.size} total open leg(s). Monitoring resumed."
            adapter.log(
                title = "Hedging Groups Recovered (${groupIds.size})",
                detail = lastStatusMessage.orEmpty(),
                isWarning = false
            )
            onStateChanged(
                closeState,
                null,
                lastStatusMessage,
                0,
                remainingOpenLegsToClose,
                lastCompletedCycle
            )
        } else if (persisted.closeState == HedgeCloseState.COMPLETED && persisted.lastCompletedCycle != null) {
            closeState = HedgeCloseState.COMPLETED
            lastStatusMessage = "Status: COMPLETED · All Hedging Trades: CLOSED · Final Realized Profit: ${HedgeBotEngine.formatSignedUsd(persisted.lastCompletedCycle.finalRealizedPnlUsd)}"
            onStateChanged(
                closeState,
                null,
                lastStatusMessage,
                persisted.closeAttempts,
                0,
                persisted.lastCompletedCycle
            )
        }
        return false
    }

    /**
     * Resets COMPLETED back to NORMAL when a brand-new hedging cycle starts.
     * Never resets while CLOSING_ALL / VERIFYING.
     */
    suspend fun resetForNewCycleIfCompleted(
        newBasketId: String,
        onStateChanged: (HedgeCloseState, String?, String?, Int, Int, HedgeCycleCompletionSummary?) -> Unit
    ) {
        if (closeState.isClosingOrVerifying) return
        if (closeState == HedgeCloseState.COMPLETED) {
            closeState = HedgeCloseState.NORMAL
            activeClosingBasketId = null
            activeClosingReason = null
            closeAttempts = 0
            remainingOpenLegsToClose = 0
            lastStatusMessage = "Monitoring new hedging cycle $newBasketId."
            adapter.persistCycleState(
                HedgePersistedCycleState(
                    activeClosingBasketId = null,
                    activeClosingReason = null,
                    closeState = HedgeCloseState.NORMAL,
                    closeAttempts = 0,
                    lastCompletedCycle = lastCompletedCycle
                )
            )
            onStateChanged(
                closeState,
                null,
                lastStatusMessage,
                0,
                0,
                lastCompletedCycle
            )
        }
    }

    /**
     * Drives the full close-all state machine for [basketId]:
     * NORMAL -> PROFIT_TARGET_REACHED -> CLOSING_ALL -> VERIFYING -> COMPLETED
     *
     * Retries failed/pending leg closures safely until broker confirms zero remaining open legs.
     * Never marks COMPLETED while any leg remains open.
     */
    suspend fun executeCloseCycle(
        basketId: String,
        config: HedgeBotConfig,
        closeReason: String,
        netPnlAtTriggerUsd: Double,
        onStateChanged: (HedgeCloseState, String?, String?, Int, Int, HedgeCycleCompletionSummary?) -> Unit
    ): HedgeCloseCycleResult {
        val reasonText = when (closeReason) {
            "TP" -> "Total Profit Target ($${String.format(Locale.US, "%.2f", config.basketTpUsd)})"
            "MAX_LOSS" -> "Basket Max Loss Stop"
            "MANUAL_PAIR" -> "Close Pair (Close By)"
            else -> "Emergency Close All"
        }

        val initialOpen = adapter.getOpenPositions().filter {
            it.basketId == basketId && HedgeBotEngine.isCycleLegForBot(it, config.magicNumber, symbolFilter = null)
        }
        if (initialOpen.isEmpty() && !closeState.isClosingOrVerifying) {
            return HedgeCloseCycleResult(
                completed = false,
                remainingOpenLegs = 0,
                closedLegsCount = 0,
                finalRealizedPnlUsd = 0.0,
                attempts = 0
            )
        }

        // Step 1: PROFIT_TARGET_REACHED (blocks new hedging legs immediately)
        if (!closeState.isClosingOrVerifying) {
            closeState = HedgeCloseState.PROFIT_TARGET_REACHED
            activeClosingBasketId = basketId
            activeClosingReason = closeReason
            closeAttempts = 0
            remainingOpenLegsToClose = initialOpen.size
            lastStatusMessage = "PROFIT TARGET REACHED (${HedgeBotEngine.formatSignedUsd(netPnlAtTriggerUsd)}) — stopping new legs & closing ${initialOpen.size} leg(s)."
            adapter.persistCycleState(
                HedgePersistedCycleState(
                    activeClosingBasketId = basketId,
                    activeClosingReason = closeReason,
                    closeState = closeState,
                    closeAttempts = 0,
                    lastCompletedCycle = lastCompletedCycle
                )
            )
            adapter.log(
                title = "Profit Target Reached ($basketId)",
                detail = "Reason=$reasonText · Net=${HedgeBotEngine.formatSignedUsd(netPnlAtTriggerUsd)} · ActiveLegs=${initialOpen.size} · New hedging legs BLOCKED.",
                isWarning = false
            )
            onStateChanged(
                closeState,
                activeClosingReason,
                lastStatusMessage,
                closeAttempts,
                remainingOpenLegsToClose,
                lastCompletedCycle
            )
        }

        val effReason = activeClosingReason ?: closeReason
        var remaining = initialOpen.size
        var burstAttempt = 0

        while (burstAttempt < maxAttemptsPerBurst) {
            burstAttempt++
            closeAttempts++

            // Step 2: CLOSING_ALL
            closeState = HedgeCloseState.CLOSING_ALL
            lastStatusMessage = "CLOSING ALL TRADES · Attempt $closeAttempts · $remaining leg(s) open"
            adapter.persistCycleState(
                HedgePersistedCycleState(
                    activeClosingBasketId = basketId,
                    activeClosingReason = effReason,
                    closeState = closeState,
                    closeAttempts = closeAttempts,
                    lastCompletedCycle = lastCompletedCycle
                )
            )
            onStateChanged(
                closeState,
                effReason,
                lastStatusMessage,
                closeAttempts,
                remaining,
                lastCompletedCycle
            )

            val report = adapter.closeBasketLegs(
                basketId = basketId,
                magicNumber = config.magicNumber,
                reasonLabel = reasonText
            )

            // Detailed per-leg broker execution response log
            report.legOutcomes.forEach { out ->
                adapter.log(
                    title = "Close Request #${out.ticketId} (${out.direction} ${String.format(Locale.US, "%.2f", out.lotSize)})",
                    detail = "Cycle=$basketId · Status=${out.status} · Confirmed=${out.confirmedClosed} · ${out.message}",
                    isWarning = !out.confirmedClosed
                )
            }

            // Step 3: VERIFYING against broker open positions
            closeState = HedgeCloseState.VERIFYING
            remaining = adapter.verifyRemainingOpenLegs(basketId, config.magicNumber)
            remainingOpenLegsToClose = remaining
            lastStatusMessage = if (remaining == 0) {
                "VERIFYING · Confirmed 0 open leg(s) remaining for $basketId."
            } else {
                "VERIFYING · $remaining leg(s) still open for $basketId — retrying close safely."
            }
            adapter.persistCycleState(
                HedgePersistedCycleState(
                    activeClosingBasketId = basketId,
                    activeClosingReason = effReason,
                    closeState = closeState,
                    closeAttempts = closeAttempts,
                    lastCompletedCycle = lastCompletedCycle
                )
            )
            onStateChanged(
                closeState,
                effReason,
                lastStatusMessage,
                closeAttempts,
                remaining,
                lastCompletedCycle
            )

            if (remaining == 0) {
                // Step 4: COMPLETED — compute final realized profit from ALL closed legs in cycle (no double-counting)
                val closedLegs = adapter.getClosedPositions()
                    .filter {
                        it.executionStatus.equals("CLOSED", ignoreCase = true) &&
                            it.basketId == basketId &&
                            HedgeBotEngine.isCycleLegForBot(it, config.magicNumber, symbolFilter = null)
                    }
                    .distinctBy { if (it.brokerOrderId.isNotBlank()) "T:${it.brokerOrderId}" else "ID:${it.id}" }

                val finalRealized = if (closedLegs.isNotEmpty()) {
                    round2(closedLegs.sumOf { it.realizedPnlUsd ?: 0.0 })
                } else {
                    round2(report.totalRealizedPnlUsd)
                }

                val summary = HedgeCycleCompletionSummary(
                    basketId = basketId,
                    symbol = closedLegs.firstOrNull()?.symbol ?: config.symbol,
                    closeReason = effReason,
                    closedLegsCount = maxOf(closedLegs.size, report.confirmedClosedCount),
                    targetProfitUsd = config.basketTpUsd,
                    finalRealizedPnlUsd = finalRealized,
                    completedAtEpochMs = clockMs()
                )
                closeState = HedgeCloseState.COMPLETED
                activeClosingBasketId = null
                activeClosingReason = null
                remainingOpenLegsToClose = 0
                lastCompletedCycle = summary
                lastStatusMessage = "Status: COMPLETED · All Hedging Trades: CLOSED · Final Realized Profit: ${HedgeBotEngine.formatSignedUsd(finalRealized)}"
                adapter.persistCycleState(
                    HedgePersistedCycleState(
                        activeClosingBasketId = null,
                        activeClosingReason = null,
                        closeState = HedgeCloseState.COMPLETED,
                        closeAttempts = closeAttempts,
                        lastCompletedCycle = summary
                    )
                )
                adapter.onCycleCompleted(summary, closedLegs)
                adapter.log(
                    title = "Hedging Cycle COMPLETED ($basketId)",
                    detail = "All ${summary.closedLegsCount} trade(s) verified CLOSED · Reason=$reasonText · Final Realized Profit=${HedgeBotEngine.formatSignedUsd(finalRealized)} (Target $${String.format(Locale.US, "%.2f", config.basketTpUsd)}) · Attempts=$closeAttempts.",
                    isWarning = finalRealized < 0.0
                )
                onStateChanged(
                    closeState,
                    null,
                    lastStatusMessage,
                    closeAttempts,
                    0,
                    summary
                )
                return HedgeCloseCycleResult(
                    completed = true,
                    remainingOpenLegs = 0,
                    closedLegsCount = summary.closedLegsCount,
                    finalRealizedPnlUsd = finalRealized,
                    attempts = closeAttempts,
                    summary = summary
                )
            }

            if (burstAttempt < maxAttemptsPerBurst) {
                val backoffMs = computeRetryBackoffMs(burstAttempt)
                adapter.log(
                    title = "Close Retry Scheduled ($basketId)",
                    detail = "$remaining open leg(s) remain after attempt $closeAttempts. Retrying in ${backoffMs}ms.",
                    isWarning = true
                )
                delayFn(backoffMs)
            }
        }

        // Still open after burst — stay in VERIFYING so subsequent ticks/syncs keep retrying!
        lastStatusMessage = "CLOSING IN PROGRESS · $remaining leg(s) still open for $basketId after $closeAttempts attempts. Retrying on next sync."
        adapter.log(
            title = "Close Pending Verification ($basketId)",
            detail = lastStatusMessage.orEmpty(),
            isWarning = true
        )
        onStateChanged(
            closeState,
            effReason,
            lastStatusMessage,
            closeAttempts,
            remaining,
            lastCompletedCycle
        )
        return HedgeCloseCycleResult(
            completed = false,
            remainingOpenLegs = remaining,
            closedLegsCount = 0,
            finalRealizedPnlUsd = 0.0,
            attempts = closeAttempts
        )
    }

    private fun computeRetryBackoffMs(attempt: Int): Long =
        (500L * (1L shl (attempt - 1).coerceAtMost(3))).coerceAtMost(5_000L)

    private fun round2(v: Double): Double = round(v * 100.0) / 100.0

    companion object {
        const val DEFAULT_MAX_ATTEMPTS_PER_BURST = 5
    }
}
