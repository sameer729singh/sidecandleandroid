package com.sidecandle.app.broker

import android.content.Context
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.domain.AccountMode
import com.sidecandle.app.exnessapi.ExnessAccountMode
import com.sidecandle.app.exnessapi.ExnessApiUiState
import kotlin.math.round

/**
 * Mirrors live Exness API account telemetry into [BrokerAccountSnapshot].
 * Local paper balances, mock wallets, and paper resets have been removed completely.
 */
class AccountManager(@Suppress("UNUSED_PARAMETER") context: Context? = null) {

    @Volatile
    private var latestSnapshot: BrokerAccountSnapshot = BrokerAccountSnapshot()

    fun getBalanceUsd(): Double = latestSnapshot.balance
    fun getInitialBalanceUsd(): Double = latestSnapshot.initialBalance
    fun getLeverage(): Int = latestSnapshot.leverage
    fun getClosedPnlUsd(): Double = latestSnapshot.closedPnlUsd

    fun updateFromExness(state: ExnessApiUiState): BrokerAccountSnapshot {
        val connected = state.isBackendSignedIn && state.isConnected && state.exnessAuthenticated
        val info = state.accountInfo
        val acct = state.accountState
        val parsedLeverage = info?.leverage?.substringAfter(':')?.filter { it.isDigit() }?.toIntOrNull() ?: 0
        val mode = if (state.accountMode == ExnessAccountMode.LIVE) AccountMode.REAL else AccountMode.DEMO
        val bal = round2(acct.balanceDouble)
        val eq = round2(acct.equityDouble)
        val used = round2(acct.usedMarginDouble)
        val free = round2(acct.freeMarginDouble)
        val floating = round2(acct.unrealizedPnlDouble)
        val marginLevel = if (used > 0.0) round2((eq / used) * 100.0) else null
        val activeOpenCount = com.sidecandle.app.exnessapi.ExnessOrderMapper.filterActiveOpenPositions(state.openPositions).size
        val activePendingCount = com.sidecandle.app.exnessapi.ExnessOrderMapper.filterActivePendingOrders(state.activeOrders).size
        val snap = BrokerAccountSnapshot(
            accountId = state.accountId,
            accountName = info?.accountName?.ifBlank { state.accountMode.badgeLabel } ?: state.accountMode.badgeLabel,
            executionMode = BrokerExecutionMode.EXNESS_API,
            accountMode = mode,
            currency = info?.currency?.ifBlank { "USD" } ?: "USD",
            initialBalance = bal,
            balance = bal,
            equity = eq,
            usedMargin = used,
            freeMargin = free,
            availableMargin = free,
            marginLevel = marginLevel,
            leverage = parsedLeverage,
            floatingPnlUsd = floating,
            closedPnlUsd = round2(state.dealsHistory.sumOf { it.profit.toDoubleOrNull() ?: 0.0 }),
            openPositionsCount = activeOpenCount,
            pendingOrdersCount = activePendingCount,
            connected = connected,
            statusMessage = state.statusBanner,
            lastSyncedEpochMs = state.lastOrderSyncMs.takeIf { it > 0L } ?: state.lastSyncMs,
            lastOrderSyncError = state.lastOrderSyncError,
            availableInstruments = state.availableInstruments.ifEmpty { BrokerAccountSnapshot.DEFAULT_INSTRUMENTS }
        )
        latestSnapshot = snap
        return snap
    }

    fun buildSnapshot(
        openPositions: List<BrokerPositionEntity> = emptyList(),
        pendingOrdersCount: Int = 0,
        availableInstruments: List<String> = BrokerAccountSnapshot.DEFAULT_INSTRUMENTS,
        additionalFloatingPnlUsd: Double = 0.0,
        additionalUsedMarginUsd: Double = 0.0,
        additionalOpenPositionsCount: Int = 0
    ): BrokerAccountSnapshot {
        val base = latestSnapshot
        if (!base.connected) {
            return base.copy(availableInstruments = availableInstruments)
        }
        return base.copy(
            openPositionsCount = if (base.openPositionsCount > 0) base.openPositionsCount else openPositions.size + additionalOpenPositionsCount,
            pendingOrdersCount = if (base.pendingOrdersCount > 0) base.pendingOrdersCount else pendingOrdersCount,
            availableInstruments = base.availableInstruments.ifEmpty { availableInstruments }
        )
    }

    private fun round2(v: Double): Double = round(v * 100.0) / 100.0

    companion object {
        const val DEFAULT_LEVERAGE = 0
    }
}
