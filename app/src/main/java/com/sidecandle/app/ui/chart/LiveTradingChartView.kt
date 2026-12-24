package com.sidecandle.app.ui.chart

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.sidecandle.app.data.prefs.ChartWorkspacePreferences
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.db.ChartDrawingEntity
import com.sidecandle.app.db.PaperTradeEntity
import com.sidecandle.app.ematrendline.EmaTrendlineOverlaySnapshot
import com.sidecandle.app.marketdata.ChartDrawingType
import com.sidecandle.app.marketdata.ChartIndicatorEngine
import com.sidecandle.app.marketdata.ChartSignalMarker
import com.sidecandle.app.marketdata.IndicatorPoint
import com.sidecandle.app.marketdata.MarketDataSnapshot
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

object ChartJsonPayloadBuilder {

    fun buildPayload(
        market: MarketDataSnapshot,
        prefs: ChartWorkspacePreferences,
        drawings: List<ChartDrawingEntity>,
        openPositions: List<BrokerPositionEntity>,
        closedPositions: List<BrokerPositionEntity>,
        signalMarkers: List<ChartSignalMarker>
    ): String {
        val candles = market.candles
        val indicators = ChartIndicatorEngine.computeAll(
            candles = candles,
            smaPeriod = prefs.smaPeriod,
            rsiPeriod = prefs.rsiPeriod,
            bollingerPeriod = prefs.bollingerPeriod,
            atrPeriod = prefs.atrPeriod
        )

        val root = JSONObject()
        root.put("symbol", market.symbol)
        root.put("timeframe", market.timeframe.label)
        root.put("chartStyle", prefs.chartStyle)
        root.put("precision", market.pricePrecision)
        root.put("rsiPeriod", prefs.rsiPeriod)
        root.put("atrPeriod", prefs.atrPeriod)

        val candleArr = JSONArray()
        candles.forEach { c ->
            candleArr.put(
                JSONObject()
                    .put("time", c.openTimeEpochSec)
                    .put("open", c.open)
                    .put("high", c.high)
                    .put("low", c.low)
                    .put("close", c.close)
                    .put("volume", c.volume)
            )
        }
        root.put("candles", candleArr)

        if (prefs.showEma9) root.put("ema9", pointsToJson(indicators.ema9))
        if (prefs.showEma21) root.put("ema21", pointsToJson(indicators.ema21))
        if (prefs.showEma50) root.put("ema50", pointsToJson(indicators.ema50))
        if (prefs.showEma200) root.put("ema200", pointsToJson(indicators.ema200))
        if (prefs.showSma) root.put("sma", pointsToJson(indicators.sma))
        if (prefs.showVwap) root.put("vwap", pointsToJson(indicators.vwap))
        if (prefs.showBollinger && indicators.bollinger.isNotEmpty()) {
            root.put("bbUpper", pointsToJson(indicators.bollinger.map { IndicatorPoint(it.timeEpochSec, it.upper) }))
            root.put("bbLower", pointsToJson(indicators.bollinger.map { IndicatorPoint(it.timeEpochSec, it.lower) }))
        }
        if (prefs.showRsi) root.put("rsi", pointsToJson(indicators.rsi))
        if (prefs.showMacd && indicators.macd.isNotEmpty()) {
            val macdArr = JSONArray()
            indicators.macd.forEach { m ->
                macdArr.put(
                    JSONObject()
                        .put("time", m.timeEpochSec)
                        .put("macd", m.macd)
                        .put("signal", m.signal)
                        .put("histogram", m.histogram)
                )
            }
            root.put("macd", macdArr)
        }
        if (prefs.showAtr) root.put("atr", pointsToJson(indicators.atr))

        if (prefs.showPdhPdl) {
            market.previousDayHigh?.let { root.put("pdh", it) }
            market.previousDayLow?.let { root.put("pdl", it) }
        }
        if (prefs.showSupportResistance && indicators.supportResistance.isNotEmpty()) {
            val srArr = JSONArray()
            indicators.supportResistance.forEach { lv ->
                srArr.put(
                    JSONObject()
                        .put("price", lv.price)
                        .put("isResistance", lv.isResistance)
                        .put("label", lv.label)
                )
            }
            root.put("srLevels", srArr)
        }

        // User drawings for active symbol (expands Fibonacci Retracement into all 7 ratio levels)
        val drawingArr = JSONArray()
        drawings.filter { it.isVisible && it.symbol.equals(market.symbol, ignoreCase = true) }.forEach { d ->
            if (d.drawingType == ChartDrawingType.FIB_RETRACEMENT.name && d.endPrice != null) {
                val fibLevels = ChartIndicatorEngine.computeFibonacciLevels(d.startPrice, d.endPrice)
                fibLevels.forEach { (pctLabel, levelPrice) ->
                    drawingArr.put(
                        JSONObject()
                            .put("label", "${d.label} $pctLabel")
                            .put("startPrice", levelPrice)
                            .put("color", d.colorHex)
                            .put("lineStyle", 2)
                    )
                }
            } else {
                val obj = JSONObject()
                    .put("label", d.label)
                    .put("startPrice", d.startPrice)
                    .put("color", d.colorHex)
                d.endPrice?.let { obj.put("endPrice", it) }
                drawingArr.put(obj)
            }
        }
        root.put("drawings", drawingArr)

        // Live open positions on the active symbol (Entry, SL, TP, P/L)
        val posArr = JSONArray()
        openPositions.filter { it.symbol.equals(market.symbol, ignoreCase = true) }.forEach { p ->
            val obj = JSONObject()
                .put("direction", p.direction)
                .put("lotSize", p.lotSize)
                .put("entryPrice", p.entryPrice)
                .put("pnl", p.floatingPnlUsd)
            p.stopLoss?.let { obj.put("stopLoss", it) }
            p.takeProfit?.let { obj.put("takeProfit", it) }
            posArr.put(obj)
        }
        root.put("positions", posArr)

        // Signal markers + Closed position execution markers aligned to visible candles
        val markersArr = JSONArray()
        val firstCandleSec = candles.firstOrNull()?.openTimeEpochSec ?: 0L
        signalMarkers
            .filter { it.symbol.equals(market.symbol, ignoreCase = true) && it.timeframeCode == market.timeframe.code }
            .forEach { m ->
                if (m.candleTimeEpochSec >= firstCandleSec) {
                    markersArr.put(
                        JSONObject()
                            .put("time", m.candleTimeEpochSec)
                            .put("direction", m.direction)
                            .put("label", m.label)
                    )
                }
            }
        closedPositions
            .filter { it.symbol.equals(market.symbol, ignoreCase = true) && it.closedAtEpochMs != null }
            .take(15)
            .forEach { pos ->
                val closeSec = (pos.closedAtEpochMs ?: 0L) / 1000L
                val nearest = candles.minByOrNull { kotlin.math.abs(it.openTimeEpochSec - closeSec) }
                if (nearest != null && closeSec >= firstCandleSec) {
                    val pnl = pos.realizedPnlUsd ?: 0.0
                    val pnlTag = if (pnl >= 0) {
                        "+$${String.format(Locale.US, "%.2f", pnl)}"
                    } else {
                        "-$${String.format(Locale.US, "%.2f", -pnl)}"
                    }
                    markersArr.put(
                        JSONObject()
                            .put("time", nearest.openTimeEpochSec)
                            .put("direction", "CLOSED")
                            .put("label", "CLOSED $pnlTag")
                    )
                }
            }
        root.put("markers", markersArr)

        return root.toString()
    }

    private fun pointsToJson(points: List<IndicatorPoint>): JSONArray {
        val arr = JSONArray()
        points.forEach { p ->
            arr.put(JSONObject().put("time", p.timeEpochSec).put("value", p.value))
        }
        return arr
    }
}

@Composable
fun LiveTradingChartView(
    market: MarketDataSnapshot,
    prefs: ChartWorkspacePreferences,
    drawings: List<ChartDrawingEntity>,
    openPositions: List<BrokerPositionEntity>,
    closedPositions: List<BrokerPositionEntity>,
    signalMarkers: List<ChartSignalMarker>,
    fitContentTrigger: Int,
    modifier: Modifier = Modifier,
    openBotTrades: List<PaperTradeEntity> = emptyList(),
    closedBotTrades: List<PaperTradeEntity> = emptyList(),
    emaTrendlineOverlay: EmaTrendlineOverlaySnapshot? = null,
    hedgeBotOverlay: com.sidecandle.app.hedgebot.HedgeBotChartOverlay? = null
) {
    NativeTradingChartCanvas(
        market = market,
        prefs = prefs,
        drawings = drawings,
        openPositions = openPositions,
        closedPositions = closedPositions,
        signalMarkers = signalMarkers,
        fitContentTrigger = fitContentTrigger,
        modifier = modifier.fillMaxSize(),
        openBotTrades = openBotTrades,
        closedBotTrades = closedBotTrades,
        emaTrendlineOverlay = emaTrendlineOverlay,
        hedgeBotOverlay = hedgeBotOverlay
    )
}
