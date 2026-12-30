package com.sidecandle.app.exnessapi

import com.sidecandle.app.auth.BackendHealth
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

/**
 * Unified trading engine repository backed exclusively by the FastAPI Exness Gateway.
 * Shared across Home, Trade, Open Positions, Bots, HedgeBot, and Settings.
 * Fail-closed: never falls back to mock balances or simulated paper fills.
 */
class ExnessTradingRepository(
    val coordinator: ExnessApiCoordinator
) {
    val state: StateFlow<ExnessApiUiState> = coordinator.uiState

    val currentAccountMode: ExnessAccountMode
        get() = coordinator.uiState.value.accountMode

    val isTradingReady: Boolean
        get() {
            val s = coordinator.uiState.value
            return s.isConnected && s.exnessAuthenticated
        }

    fun resolveSymbol(rawSymbol: String): String =
        ExnessSymbolMapper.toExnessInstrument(rawSymbol, coordinator.uiState.value.availableInstruments)

    fun quoteFor(rawSymbol: String): ExnessQuote? {
        val map = coordinator.uiState.value.quotesBySymbol
        val mapped = resolveSymbol(rawSymbol).uppercase(Locale.US)
        val uiBase = ExnessSymbolMapper.normalizeUiBase(rawSymbol)
        return map[mapped]
            ?: map[rawSymbol.trim().uppercase(Locale.US)]
            ?: map[uiBase]
    }

    fun estimateMargin(symbol: String, lotSize: Double, priceOverride: Double? = null): Double? {
        val st = coordinator.uiState.value
        val leverage = st.accountInfo?.leverage.orEmpty()
        val livePrice = priceOverride?.takeIf { it > 0.0 }
            ?: quoteFor(symbol)?.midDouble?.takeIf { it > 0.0 }
            ?: return null
        return ExnessMarginCalculator.estimateMarginUsd(
            symbol = symbol,
            lotSize = lotSize,
            price = livePrice,
            leverageRaw = leverage
        )
    }

    fun refreshAuthState() = coordinator.refreshAuthState()

    fun updateSettings(updated: ExnessApiSettings) = coordinator.updateSettings(updated)

    fun loadCredentials(): ExnessCredentials = coordinator.loadCredentials()

    suspend fun saveCredentialsAndConnect(credentials: ExnessCredentials): Result<ExnessConnectionResult> =
        coordinator.saveCredentialsAndConnect(credentials)

    fun clearCredentials() = coordinator.clearCredentials()

    fun startEmbeddedServer(): Result<String> = coordinator.startEmbeddedServer()

    fun stopEmbeddedServer() = coordinator.stopEmbeddedServer()

    fun localServerToken(): String = coordinator.localServerToken()

    suspend fun getCandles(
        instrument: String,
        timeframe: String,
        fromIso: String,
        toIso: String? = null,
        count: Int? = 200,
        priceType: String = "bid"
    ): Result<List<ExnessCandleBar>> =
        coordinator.getCandles(instrument, timeframe, fromIso, toIso, count, priceType)

    suspend fun checkHealth(urlOverride: String? = null): Result<BackendHealth> =
        coordinator.checkBackendHealth(urlOverride)

    suspend fun connect(urlOverride: String? = null): Result<ExnessConnectionResult> =
        coordinator.connectAccount(urlOverride)

    suspend fun refreshBalance(): Result<Unit> = coordinator.refreshBalance()

    suspend fun refreshDeals(): Result<List<ExnessDealItem>> = coordinator.refreshDealsHistory()

    suspend fun refreshQuotes(symbols: List<String> = ExnessApiCoordinator.DEFAULT_QUOTE_SYMBOLS): Result<List<ExnessQuote>> =
        coordinator.refreshQuotes(symbols)

    suspend fun refreshAll(symbols: List<String> = ExnessApiCoordinator.DEFAULT_QUOTE_SYMBOLS): Result<Unit> =
        coordinator.refreshAll(symbols)

    suspend fun runDiagnostics(urlOverride: String? = null): Result<ExnessDiagnostics> =
        coordinator.runDiagnostics(urlOverride)

    suspend fun startAutoTrading(): Result<Unit> = coordinator.startAutoTrading()

    fun stopAutoTrading(reason: String, notifyAlert: Boolean = false) =
        coordinator.stopAutoTrading(reason, notifyAlert)

    suspend fun placeMarketOrder(
        side: String,
        symbol: String,
        lotSize: Double,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        comment: String = "SideCandle",
        idempotencyKey: String? = null
    ): Result<ExnessOrderResult> = coordinator.placeMarketOrder(
        side = side,
        symbol = symbol,
        lotSize = lotSize,
        stopLossPrice = stopLossPrice,
        takeProfitPrice = takeProfitPrice,
        comment = comment,
        idempotencyKey = idempotencyKey
    )

    fun enqueueBotSignal(signal: ExnessApiSignal, bypassAutoRunningCheck: Boolean = false) =
        coordinator.enqueueSignal(signal, bypassAutoRunningCheck)

    suspend fun closePosition(
        positionId: String,
        volume: Double? = null,
        instrumentLabel: String = ""
    ): Result<ExnessOrderResult> = coordinator.closePositionSuspend(
        positionId = positionId,
        volume = volume,
        instrumentLabel = instrumentLabel
    )

    suspend fun modifyPositionSlTp(
        positionId: String,
        stopLossPrice: Double?,
        takeProfitPrice: Double?,
        instrumentLabel: String = ""
    ): Result<ExnessOrderResult> = coordinator.modifyPositionSlTp(
        positionId = positionId,
        stopLossPrice = stopLossPrice,
        takeProfitPrice = takeProfitPrice,
        instrumentLabel = instrumentLabel
    )

    suspend fun cancelOrder(
        orderId: String,
        idempotencyKey: String? = null
    ): Result<ExnessOrderResult> = coordinator.cancelOrder(
        orderId = orderId,
        idempotencyKey = idempotencyKey
    )

    fun clearHistory() = coordinator.clearHistory()

    /** Computes realized P&L across today's deals returned by Exness. */
    fun computeTodayDealsPnl(): Double {
        val deals = coordinator.uiState.value.dealsHistory
        val todayPrefix = java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US).format(java.util.Date())
        return deals
            .filter { it.time.startsWith(todayPrefix) || it.time.isBlank() }
            .sumOf { it.profit.toDoubleOrNull() ?: 0.0 }
    }

    /** Computes a simple cumulative equity curve from Exness deal history for sparklines. */
    fun computeEquitySparkline(): List<Double> {
        val st = coordinator.uiState.value
        val deals = st.dealsHistory
        val currentBal = st.accountState.equityDouble.takeIf { it > 0.0 } ?: st.accountState.balanceDouble
        if (deals.isEmpty()) {
            return if (currentBal > 0.0) listOf(currentBal, currentBal) else emptyList()
        }
        val profits = deals.take(20).reversed().map { it.profit.toDoubleOrNull() ?: 0.0 }
        var running = currentBal - profits.sum()
        val points = mutableListOf<Double>()
        points.add(running)
        profits.forEach { p ->
            running += p
            points.add(running)
        }
        return points
    }
}
