package com.sidecandle.app.broker

import android.content.Context
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.domain.AccountMode
import java.util.Locale
import kotlin.math.round

/**
 * AccountManager — persists and recalculates the user's independent Side Candle paper-trading
 * account (balance, initial balance, leverage, equity, used/free/available margin, floating & closed P/L).
 */
class AccountManager(context: Context?) {

    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    @Volatile
    private var initialBalanceUsd: Double = loadDouble(KEY_INITIAL_BALANCE_USD, DEFAULT_BALANCE_USD)

    @Volatile
    private var balanceUsd: Double = loadDouble(KEY_BALANCE_USD, initialBalanceUsd)

    @Volatile
    private var closedPnlUsd: Double = loadDouble(KEY_CLOSED_PNL_USD, 0.0, allowNegative = true)

    @Volatile
    private var leverageValue: Int = loadInt(KEY_LEVERAGE, DEFAULT_LEVERAGE)

    @Volatile
    private var accountNameValue: String = prefs?.getString(KEY_ACCOUNT_NAME, DEFAULT_ACCOUNT_NAME)
        ?.takeIf { it.isNotBlank() } ?: DEFAULT_ACCOUNT_NAME

    private fun loadDouble(key: String, defaultValue: Double, allowNegative: Boolean = false): Double {
        val raw = prefs?.getString(key, null)?.toDoubleOrNull() ?: return defaultValue
        if (raw.isNaN() || raw.isInfinite()) return defaultValue
        return if (!allowNegative && raw < 0.0) defaultValue else raw
    }

    private fun loadInt(key: String, defaultValue: Int): Int {
        val raw = prefs?.getInt(key, defaultValue) ?: defaultValue
        return raw.coerceIn(1, 2000)
    }

    private fun persist() {
        prefs?.edit()
            ?.putString(KEY_INITIAL_BALANCE_USD, String.format(Locale.US, "%.2f", initialBalanceUsd))
            ?.putString(KEY_BALANCE_USD, String.format(Locale.US, "%.2f", balanceUsd))
            ?.putString(KEY_CLOSED_PNL_USD, String.format(Locale.US, "%.2f", closedPnlUsd))
            ?.putInt(KEY_LEVERAGE, leverageValue)
            ?.putString(KEY_ACCOUNT_NAME, accountNameValue)
            ?.apply()
    }

    fun getBalanceUsd(): Double = balanceUsd
    fun getInitialBalanceUsd(): Double = initialBalanceUsd
    fun getLeverage(): Int = leverageValue
    fun getClosedPnlUsd(): Double = closedPnlUsd

    @Synchronized
    fun configurePaperAccount(
        newInitialBalanceUsd: Double? = null,
        newLeverage: Int? = null,
        resetCurrentBalance: Boolean = false,
        newAccountName: String? = null
    ) {
        if (newInitialBalanceUsd != null) {
            initialBalanceUsd = round2(newInitialBalanceUsd.coerceIn(100.0, 10_000_000.0))
            if (resetCurrentBalance) {
                balanceUsd = initialBalanceUsd
                closedPnlUsd = 0.0
            }
        } else if (resetCurrentBalance) {
            balanceUsd = initialBalanceUsd
            closedPnlUsd = 0.0
        }
        if (newLeverage != null) {
            leverageValue = newLeverage.coerceIn(1, 2000)
        }
        if (!newAccountName.isNullOrBlank()) {
            accountNameValue = newAccountName.trim().take(60)
        }
        persist()
    }

    @Synchronized
    fun applyRealizedPnl(realizedPnlUsd: Double) {
        balanceUsd = round2((balanceUsd + realizedPnlUsd).coerceAtLeast(0.0))
        closedPnlUsd = round2(closedPnlUsd + realizedPnlUsd)
        persist()
    }

    fun buildSnapshot(
        openPositions: List<BrokerPositionEntity>,
        pendingOrdersCount: Int,
        availableInstruments: List<String> = BrokerAccountSnapshot.DEFAULT_INSTRUMENTS,
        additionalFloatingPnlUsd: Double = 0.0,
        additionalUsedMarginUsd: Double = 0.0,
        additionalOpenPositionsCount: Int = 0
    ): BrokerAccountSnapshot {
        val balance = round2(balanceUsd)
        val floatingPnl = round2(openPositions.sumOf { it.floatingPnlUsd } + additionalFloatingPnlUsd)
        val equity = round2((balance + floatingPnl).coerceAtLeast(0.0))
        val usedMargin = round2(MarginCalculator.totalUsedMarginUsd(openPositions, leverageValue) + additionalUsedMarginUsd)
        val freeMargin = MarginCalculator.freeMarginUsd(equity, usedMargin)
        val availableMargin = MarginCalculator.availableMarginUsd(equity, usedMargin)
        val marginLevel = MarginCalculator.marginLevelPercent(equity, usedMargin)

        return BrokerAccountSnapshot(
            accountId = DEFAULT_ACCOUNT_ID,
            accountName = accountNameValue,
            executionMode = BrokerExecutionMode.PAPER_SIMULATION,
            accountMode = AccountMode.DEMO,
            currency = "USD",
            initialBalance = initialBalanceUsd,
            balance = balance,
            equity = equity,
            usedMargin = usedMargin,
            freeMargin = freeMargin,
            availableMargin = availableMargin,
            marginLevel = marginLevel,
            leverage = leverageValue,
            floatingPnlUsd = floatingPnl,
            closedPnlUsd = round2(closedPnlUsd),
            openPositionsCount = openPositions.size + additionalOpenPositionsCount,
            pendingOrdersCount = pendingOrdersCount,
            connected = true,
            statusMessage = "Paper Broker Active • $${String.format(Locale.US, "%,.2f", balance)} USD • 1:$leverageValue • Live Chart Prices",
            lastSyncedEpochMs = System.currentTimeMillis(),
            availableInstruments = availableInstruments
        )
    }

    private fun round2(v: Double): Double = round(v * 100.0) / 100.0

    companion object {
        private const val PREFS_NAME = "side_candle_native_broker_account"
        private const val KEY_INITIAL_BALANCE_USD = "initial_balance_usd"
        private const val KEY_BALANCE_USD = "balance_usd"
        private const val KEY_CLOSED_PNL_USD = "closed_pnl_usd"
        private const val KEY_LEVERAGE = "leverage"
        private const val KEY_ACCOUNT_NAME = "account_name"
        const val DEFAULT_ACCOUNT_ID = "SC-PAPER-001"
        const val DEFAULT_ACCOUNT_NAME = "Side Candle Paper Account"
        const val DEFAULT_BALANCE_USD = 10_000.0
        const val DEFAULT_LEVERAGE = 200
    }
}
