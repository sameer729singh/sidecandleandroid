package com.sidecandle.app.ematrendline

import com.sidecandle.app.customstrategy.OhlcvCandle
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.max

/**
 * Deterministic, chronological backtesting engine for the 200 EMA Trendline Breakout bot.
 * Processes strictly bar-by-bar with zero look-ahead bias, accounting for spread, commission,
 * and slippage. Also provides shared [computePerformanceStats] used by live history.
 */
object EmaTrendlineBacktester {

    private val DAY_FORMATTER = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC)

    fun run(
        candles15mRaw: List<OhlcvCandle>,
        config: EmaTrendlineConfig,
        params: BacktestParams,
        datasetLabel: String = "Loaded 15m Candles",
        candles1mRaw: List<OhlcvCandle> = emptyList()
    ): EmaTrendlineBacktestReport {
        val cfg = config.sanitized()
        val contract = InstrumentContractSpec.forSymbol(cfg.symbol).copy(
            spreadPoints = params.spreadPoints.coerceAtLeast(0.0),
            feePerLotUsd = params.commissionPerLotUsd.coerceAtLeast(0.0)
        )
        val slippagePrice = params.slippagePoints.coerceAtLeast(0.0) * contract.tickSize

        val all15m = candles15mRaw.sortedUniqueByTime()
        if (all15m.size < cfg.emaTrendPeriod + 10) {
            return EmaTrendlineBacktestReport(
                symbol = cfg.symbol,
                timeframe = cfg.primaryTimeframe,
                datasetLabel = datasetLabel,
                barsEvaluated = all15m.size,
                startTimeMs = all15m.firstOrNull()?.timestampMs ?: 0L,
                endTimeMs = all15m.lastOrNull()?.timestampMs ?: 0L,
                startingEquityUsd = params.startingEquityUsd,
                endingEquityUsd = params.startingEquityUsd,
                stats = EmaTrendlinePerformanceStats(),
                equityCurve = listOf(params.startingEquityUsd),
                trades = emptyList(),
                errorMessage = "Need at least ${cfg.emaTrendPeriod + 10} closed 15m bars to warm up the ${cfg.emaTrendPeriod} EMA (loaded ${all15m.size})."
            )
        }

        val all1m = candles1mRaw.sortedUniqueByTime()
        val series = EmaTrendlineBreakoutEngine.computeSeries(all15m, cfg)
        val startFilterMs = params.startTimeMs ?: Long.MIN_VALUE
        val endFilterMs = params.endTimeMs ?: Long.MAX_VALUE

        var equity = params.startingEquityUsd.coerceAtLeast(100.0)
        val equityCurve = mutableListOf(equity)
        val openTrades = mutableListOf<EmaTrendlineTrade>()
        val closedTrades = mutableListOf<EmaTrendlineTrade>()
        val usedSetupKeys = mutableSetOf<String>()
        val rejections = mutableMapOf<String, Int>()
        var pending1m: Pending1mSetup? = null
        var dailyStats = DailyRiskStats()
        var tradeSeq = 0
        var barsEvaluated = 0

        val startIdx = cfg.emaTrendPeriod.coerceAtLeast(1)
        for (barIdx in startIdx until all15m.size) {
            val bar = all15m[barIdx]
            val prevBar = all15m[barIdx - 1]
            if (bar.timestampMs < startFilterMs || bar.timestampMs > endFilterMs) continue
            barsEvaluated++

            val dayKey = DAY_FORMATTER.format(Instant.ofEpochMilli(bar.timestampMs))
            if (dayKey != dailyStats.dayKeyUtc) {
                dailyStats = DailyRiskStats(dayKeyUtc = dayKey)
            }

            // Step 1: Update any open trades using strictly past-confirmed pivots
            if (openTrades.isNotEmpty()) {
                val pivots = EmaTrendlineBreakoutEngine.detectConfirmedPivots(all15m, cfg.pivotLength, barIdx)
                val latestPivotLow = pivots.lastOrNull { !it.isHigh && it.confirmedAtBarIndex <= barIdx }
                val latestPivotHigh = pivots.lastOrNull { it.isHigh && it.confirmedAtBarIndex <= barIdx }
                val ema9 = series.emaFast[barIdx]
                val ema20 = series.emaMid[barIdx]
                val prevEma9 = series.emaFast[barIdx - 1]
                val prevEma20 = series.emaMid[barIdx - 1]

                val nextOpen = mutableListOf<EmaTrendlineTrade>()
                for (t in openTrades) {
                    val prevPartial = t.partialRealizedPnlUsd
                    val updated = EmaTrendlineBreakoutEngine.updateOpenTradeOnBar(
                        trade = t,
                        bar = bar,
                        prevBar = prevBar,
                        ema9 = ema9,
                        ema20 = ema20,
                        prevEma9 = prevEma9,
                        prevEma20 = prevEma20,
                        latestConfirmedPivotLow = latestPivotLow,
                        latestConfirmedPivotHigh = latestPivotHigh,
                        config = cfg,
                        contract = contract,
                        slippagePrice = slippagePrice
                    )
                    if (updated.partialRealizedPnlUsd != prevPartial && updated.status == "OPEN") {
                        equity += (updated.partialRealizedPnlUsd - prevPartial)
                    }
                    if (updated.status == "CLOSED") {
                        // Credit remainder pnl (avoid double-counting partial already added to equity)
                        val alreadyCredited = if (t.partialClosed) t.partialRealizedPnlUsd else 0.0
                        val deltaPnl = updated.realizedPnlUsd - alreadyCredited
                        equity += deltaPnl
                        closedTrades += updated
                        dailyStats = dailyStats.copy(
                            realizedPnlUsd = dailyStats.realizedPnlUsd + updated.realizedPnlUsd,
                            consecutiveLosses = if (updated.realizedPnlUsd < 0.0) dailyStats.consecutiveLosses + 1 else 0
                        )
                        equityCurve += equity
                    } else {
                        nextOpen += updated
                    }
                }
                openTrades.clear()
                openTrades.addAll(nextOpen)
            }

            // Step 2: Slice 1m bars strictly up to current 15m bar close time (no look-ahead)
            val window1m = if (cfg.use1mConfirmation && all1m.isNotEmpty()) {
                all1m.filter { it.timestampMs <= bar.timestampMs }
            } else {
                emptyList()
            }

            // Step 3: Evaluate entry signal strictly at current closed bar
            val eval = EmaTrendlineBreakoutEngine.evaluateBar(
                candles15m = all15m,
                series = series,
                barIndex = barIdx,
                config = cfg,
                contract = contract,
                equityUsd = equity,
                openTradesCount = openTrades.size,
                usedSetupKeys = usedSetupKeys,
                dailyStats = dailyStats,
                pending1m = pending1m,
                candles1m = window1m
            )
            pending1m = eval.pending1m

            val candidate = eval.candidate
            if (candidate != null) {
                usedSetupKeys += candidate.setupKey
                tradeSeq++
                val isBuy = candidate.direction == "BUY"
                val entryFill = if (isBuy) {
                    candidate.entryPrice + contract.spreadPrice * 0.5 + slippagePrice
                } else {
                    candidate.entryPrice - contract.spreadPrice * 0.5 - slippagePrice
                }
                val entryFee = contract.feePerLotUsd * candidate.sizing.lotSize * 0.5
                equity -= entryFee
                openTrades += EmaTrendlineTrade(
                    id = "BT-$tradeSeq",
                    setupKey = candidate.setupKey,
                    symbol = candidate.symbol,
                    timeframe = candidate.timeframe,
                    direction = candidate.direction,
                    mode = EmaTrendlineExecutionMode.PAPER,
                    status = "OPEN",
                    openedAtMs = candidate.barTimeMs,
                    entryPrice = entryFill,
                    initialLotSize = candidate.sizing.lotSize,
                    remainingLotSize = candidate.sizing.lotSize,
                    initialHardStopLoss = candidate.initialStopLoss,
                    activeStopLoss = candidate.initialStopLoss,
                    firstTakeProfit = candidate.firstTakeProfit,
                    feesUsd = entryFee,
                    trailingMode = cfg.trailingMode,
                    entryReason = candidate.reason
                )
                dailyStats = dailyStats.copy(tradesTaken = dailyStats.tradesTaken + 1)
            } else if (eval.reason.startsWith("Rejected:") || eval.reason.startsWith("Risk lock:")) {
                val bucket = eval.reason.substringBefore("(").trim()
                rejections[bucket] = (rejections[bucket] ?: 0) + 1
            }
        }

        // Force-close remaining open trades at final bar close for accurate final equity
        val lastBar = all15m.last()
        val pricePerUnit = contract.tickValueUsd / contract.tickSize.coerceAtLeast(1e-9)
        for (t in openTrades) {
            val fill = if (t.isBuy) lastBar.close - slippagePrice else lastBar.close + slippagePrice
            val remGross = if (t.isBuy) {
                (fill - t.entryPrice) * t.remainingLotSize * pricePerUnit
            } else {
                (t.entryPrice - fill) * t.remainingLotSize * pricePerUnit
            }
            val exitFee = contract.feePerLotUsd * t.remainingLotSize * 0.5
            val total = t.partialRealizedPnlUsd + remGross - exitFee
            val initRiskUsd = t.initialRiskDistance * t.initialLotSize * pricePerUnit
            val closed = t.copy(
                status = "CLOSED",
                closedAtMs = lastBar.timestampMs,
                exitPrice = fill,
                remainingLotSize = 0.0,
                realizedPnlUsd = total,
                feesUsd = t.feesUsd + exitFee,
                rMultiple = if (initRiskUsd > 1e-6) total / initRiskUsd else 0.0,
                exitReason = "End of backtest window"
            )
            equity += (total - if (t.partialClosed) t.partialRealizedPnlUsd else 0.0)
            closedTrades += closed
            equityCurve += equity
        }

        val stats = computePerformanceStats(closedTrades, params.startingEquityUsd)
        val warnings = mutableListOf<String>()
        if (cfg.use1mConfirmation && all1m.isEmpty()) {
            warnings += "1m confirmation is ON, but no 1m historical bars were provided — backtest waited for 1m data."
        }
        if (barsEvaluated < 100) {
            warnings += "Small sample size ($barsEvaluated evaluated bars). Load more history for stronger validation."
        }

        return EmaTrendlineBacktestReport(
            symbol = cfg.symbol,
            timeframe = cfg.primaryTimeframe,
            datasetLabel = datasetLabel,
            barsEvaluated = barsEvaluated,
            startTimeMs = all15m.first().timestampMs,
            endTimeMs = all15m.last().timestampMs,
            startingEquityUsd = params.startingEquityUsd,
            endingEquityUsd = equity,
            stats = stats,
            equityCurve = equityCurve,
            trades = closedTrades,
            rejectionSummary = rejections,
            warnings = warnings
        )
    }

    fun computePerformanceStats(
        closedTrades: List<EmaTrendlineTrade>,
        startingEquityUsd: Double = 10_000.0
    ): EmaTrendlinePerformanceStats {
        if (closedTrades.isEmpty()) return EmaTrendlinePerformanceStats()
        val ordered = closedTrades.sortedBy { it.closedAtMs ?: it.openedAtMs }
        val total = ordered.size
        val wins = ordered.filter { it.realizedPnlUsd > 0.0 }
        val losses = ordered.filter { it.realizedPnlUsd <= 0.0 }
        val grossProfit = wins.sumOf { it.realizedPnlUsd }
        val grossLoss = -losses.sumOf { it.realizedPnlUsd }
        val net = ordered.sumOf { it.realizedPnlUsd }
        val winRate = (wins.size.toDouble() / total) * 100.0
        val pf = when {
            grossLoss > 1e-6 -> grossProfit / grossLoss
            grossProfit > 0.0 -> 99.99
            else -> 0.0
        }
        val expectancy = net / total
        val avgR = ordered.map { it.rMultiple }.average()

        var equity = startingEquityUsd.coerceAtLeast(100.0)
        var peak = equity
        var maxDdUsd = 0.0
        var maxDdPct = 0.0
        for (t in ordered) {
            equity += t.realizedPnlUsd
            if (equity > peak) peak = equity
            val dd = max(0.0, peak - equity)
            val ddPct = if (peak > 0.0) (dd / peak) * 100.0 else 0.0
            if (dd > maxDdUsd) maxDdUsd = dd
            if (ddPct > maxDdPct) maxDdPct = ddPct
        }

        return EmaTrendlinePerformanceStats(
            totalTrades = total,
            winningTrades = wins.size,
            losingTrades = losses.size,
            winRatePercent = winRate,
            netProfitUsd = net,
            grossProfitUsd = grossProfit,
            grossLossUsd = grossLoss,
            profitFactor = pf,
            maxDrawdownUsd = maxDdUsd,
            maxDrawdownPercent = maxDdPct,
            expectancyUsd = expectancy,
            avgRMultiple = avgR
        )
    }
}
