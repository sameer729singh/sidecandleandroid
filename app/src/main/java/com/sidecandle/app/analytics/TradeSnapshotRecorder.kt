package com.sidecandle.app.analytics

import com.sidecandle.app.cloud.sanitizeFirestoreDocId
import com.sidecandle.app.data.SideCandleRepository
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.TradeSnapshotEntity
import com.sidecandle.app.marketdata.MarketCandle
import org.json.JSONArray
import org.json.JSONObject

data class SnapshotCandleBar(
    val openTimeEpochMs: Long,
    val open: Double,
    val high: Double,
    val low: Double,
    val close: Double
)

object TradeSnapshotCodec {
    private const val MAX_BARS = 42

    fun encode(candles: List<MarketCandle>): String {
        if (candles.isEmpty()) return "[]"
        val window = if (candles.size > MAX_BARS) candles.takeLast(MAX_BARS) else candles
        val arr = JSONArray()
        for (c in window) {
            val obj = JSONObject()
                .put("t", c.openTimeEpochMs)
                .put("o", c.open)
                .put("h", c.high)
                .put("l", c.low)
                .put("c", c.close)
            arr.put(obj)
        }
        return arr.toString()
    }

    fun decode(json: String): List<SnapshotCandleBar> {
        if (json.isBlank() || json == "[]") return emptyList()
        return runCatching {
            val arr = JSONArray(json)
            val list = ArrayList<SnapshotCandleBar>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                list.add(
                    SnapshotCandleBar(
                        openTimeEpochMs = obj.optLong("t", 0L),
                        open = obj.optDouble("o", 0.0),
                        high = obj.optDouble("h", 0.0),
                        low = obj.optDouble("l", 0.0),
                        close = obj.optDouble("c", 0.0)
                    )
                )
            }
            list
        }.getOrDefault(emptyList())
    }
}

class TradeSnapshotRecorder(
    private val repository: SideCandleRepository,
    private val candlesProvider: (symbol: String) -> Pair<String, List<MarketCandle>>
) {
    private val recordedOpenKeys = HashSet<String>()
    private val recordedCloseKeys = HashSet<String>()

    suspend fun syncPositions(
        openPositions: List<BrokerPositionEntity>,
        closedPositions: List<BrokerPositionEntity>
    ) {
        for (pos in openPositions) {
            val key = sanitizeFirestoreDocId(pos.brokerOrderId.ifBlank { "pos_${pos.id}" }, "trd")
            if (key in recordedOpenKeys) continue
            val existing = repository.getTradeSnapshot(key)
            if (existing != null) {
                recordedOpenKeys.add(key)
                continue
            }
            val (tf, bars) = candlesProvider(pos.symbol)
            val encoded = TradeSnapshotCodec.encode(bars)
            repository.upsertTradeSnapshot(
                TradeSnapshotEntity(
                    tradeKey = key,
                    symbol = pos.symbol,
                    direction = pos.direction,
                    timeframe = tf,
                    strategyName = pos.strategyName,
                    entryPrice = pos.entryPrice,
                    exitPrice = pos.exitPrice,
                    stopLoss = pos.stopLoss,
                    takeProfit = pos.takeProfit,
                    entryCandlesJson = encoded,
                    exitCandlesJson = "[]",
                    openedAtEpochMs = pos.openedAtEpochMs,
                    closedAtEpochMs = pos.closedAtEpochMs
                )
            )
            recordedOpenKeys.add(key)
        }

        for (pos in closedPositions.take(60)) {
            val key = sanitizeFirestoreDocId(pos.brokerOrderId.ifBlank { "pos_${pos.id}" }, "trd")
            if (key in recordedCloseKeys) continue
            val existing = repository.getTradeSnapshot(key)
            if (existing != null && existing.exitCandlesJson.length > 4 && existing.exitPrice != null) {
                recordedCloseKeys.add(key)
                continue
            }
            val (tf, bars) = candlesProvider(pos.symbol)
            val encoded = TradeSnapshotCodec.encode(bars)
            val exitPrice = pos.exitPrice ?: pos.currentPrice
            val closedAt = pos.closedAtEpochMs ?: pos.updatedAtEpochMs

            if (existing != null) {
                repository.updateTradeExitSnapshot(
                    tradeKey = key,
                    exitPrice = exitPrice,
                    exitCandlesJson = encoded,
                    closedAtEpochMs = closedAt
                )
            } else {
                repository.upsertTradeSnapshot(
                    TradeSnapshotEntity(
                        tradeKey = key,
                        symbol = pos.symbol,
                        direction = pos.direction,
                        timeframe = tf,
                        strategyName = pos.strategyName,
                        entryPrice = pos.entryPrice,
                        exitPrice = exitPrice,
                        stopLoss = pos.stopLoss,
                        takeProfit = pos.takeProfit,
                        entryCandlesJson = encoded,
                        exitCandlesJson = encoded,
                        openedAtEpochMs = pos.openedAtEpochMs,
                        closedAtEpochMs = closedAt
                    )
                )
            }
            recordedCloseKeys.add(key)
        }
    }
}
