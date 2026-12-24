package com.sidecandle.app.broker

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * PendingOrderManager — persists Buy Limit, Sell Limit, Buy Stop, and Sell Stop orders and
 * evaluates trigger conditions whenever the existing chart market-price feed emits a tick.
 */
class PendingOrderManager(context: Context?) {

    private val prefs = context?.applicationContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val orders = mutableListOf<BrokerPendingOrder>()

    init {
        loadFromPrefs()
    }

    @Synchronized
    fun listPending(): List<BrokerPendingOrder> = orders.toList()

    @Synchronized
    fun addPending(order: BrokerPendingOrder): List<BrokerPendingOrder> {
        orders.add(0, order)
        persistToPrefs()
        return orders.toList()
    }

    @Synchronized
    fun cancelPending(orderId: String): BrokerPendingOrder? {
        val idx = orders.indexOfFirst { it.orderId == orderId }
        if (idx < 0) return null
        val removed = orders.removeAt(idx)
        persistToPrefs()
        return removed
    }

    @Synchronized
    fun cancelAll(): Int {
        val count = orders.size
        orders.clear()
        persistToPrefs()
        return count
    }

    @Synchronized
    fun popTriggeredOrders(symbol: String, bid: Double, ask: Double): List<BrokerPendingOrder> {
        if (bid <= 0.0 || ask <= 0.0) return emptyList()
        val triggered = mutableListOf<BrokerPendingOrder>()
        val iter = orders.iterator()
        while (iter.hasNext()) {
            val pending = iter.next()
            if (InstrumentSymbolResolver.isSameInstrument(pending.symbol, symbol) &&
                shouldTrigger(pending, bid = bid, ask = ask)
            ) {
                triggered += pending
                iter.remove()
            }
        }
        if (triggered.isNotEmpty()) {
            persistToPrefs()
        }
        return triggered
    }

    private fun loadFromPrefs() {
        val raw = prefs?.getString(KEY_PENDING_JSON, null) ?: return
        runCatching {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                orders += BrokerPendingOrder(
                    orderId = obj.getString("orderId"),
                    idempotencyKey = obj.optString("idempotencyKey", obj.getString("orderId")),
                    symbol = obj.getString("symbol"),
                    direction = obj.getString("direction"),
                    orderType = OrderExecutionType.fromRaw(obj.getString("orderType")),
                    lotSize = obj.getDouble("lotSize"),
                    entryPrice = obj.getDouble("entryPrice"),
                    stopLoss = if (obj.isNull("stopLoss")) null else obj.optDouble("stopLoss").takeIf { it > 0.0 },
                    takeProfit = if (obj.isNull("takeProfit")) null else obj.optDouble("takeProfit").takeIf { it > 0.0 },
                    origin = TradeOrigin.fromRaw(obj.optString("origin", "MANUAL")),
                    strategyName = obj.optString("strategyName", "Manual Order"),
                    status = obj.optString("status", "PENDING"),
                    createdAtEpochMs = obj.optLong("createdAtEpochMs", System.currentTimeMillis())
                )
            }
        }
    }

    private fun persistToPrefs() {
        val activePrefs = prefs ?: return
        val arr = JSONArray()
        orders.forEach { o ->
            val obj = JSONObject()
                .put("orderId", o.orderId)
                .put("idempotencyKey", o.idempotencyKey)
                .put("symbol", o.symbol)
                .put("direction", o.direction)
                .put("orderType", o.orderType.name)
                .put("lotSize", o.lotSize)
                .put("entryPrice", o.entryPrice)
                .put("stopLoss", o.stopLoss ?: JSONObject.NULL)
                .put("takeProfit", o.takeProfit ?: JSONObject.NULL)
                .put("origin", o.origin.name)
                .put("strategyName", o.strategyName)
                .put("status", o.status)
                .put("createdAtEpochMs", o.createdAtEpochMs)
            arr.put(obj)
        }
        activePrefs.edit().putString(KEY_PENDING_JSON, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "side_candle_native_pending_orders"
        private const val KEY_PENDING_JSON = "pending_orders_json"

        fun shouldTrigger(order: BrokerPendingOrder, bid: Double, ask: Double): Boolean {
            if (bid <= 0.0 || ask <= 0.0) return false
            return when (order.orderType) {
                OrderExecutionType.BUY_LIMIT -> ask <= order.entryPrice
                OrderExecutionType.SELL_LIMIT -> bid >= order.entryPrice
                OrderExecutionType.BUY_STOP -> ask >= order.entryPrice
                OrderExecutionType.SELL_STOP -> bid <= order.entryPrice
                OrderExecutionType.MARKET -> false
            }
        }

        fun validatePendingPlacement(
            orderType: OrderExecutionType,
            entryPrice: Double,
            bid: Double?,
            ask: Double?
        ): String? {
            if (entryPrice <= 0.0) return "${orderType.label} requires a positive entry price."
            if (bid == null || ask == null || bid <= 0.0 || ask <= 0.0) return null
            return when (orderType) {
                OrderExecutionType.BUY_LIMIT ->
                    if (entryPrice >= ask) "Buy Limit (${String.format(Locale.US, "%.5g", entryPrice)}) must be below current Ask (${String.format(Locale.US, "%.5g", ask)})." else null
                OrderExecutionType.SELL_LIMIT ->
                    if (entryPrice <= bid) "Sell Limit (${String.format(Locale.US, "%.5g", entryPrice)}) must be above current Bid (${String.format(Locale.US, "%.5g", bid)})." else null
                OrderExecutionType.BUY_STOP ->
                    if (entryPrice <= ask) "Buy Stop (${String.format(Locale.US, "%.5g", entryPrice)}) must be above current Ask (${String.format(Locale.US, "%.5g", ask)})." else null
                OrderExecutionType.SELL_STOP ->
                    if (entryPrice >= bid) "Sell Stop (${String.format(Locale.US, "%.5g", entryPrice)}) must be below current Bid (${String.format(Locale.US, "%.5g", bid)})." else null
                OrderExecutionType.MARKET -> null
            }
        }
    }
}
