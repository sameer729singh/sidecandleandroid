package com.sidecandle.app.customstrategy

/**
 * 8 ready-made, validated, copyable, and customizable trading strategy templates.
 * Every template compiles cleanly and runs deterministically inside [SandboxedScriptEngine].
 */
object CustomStrategyTemplates {

    const val HEIKIN_ASHI_SCALPER_TEMPLATE_ID = "tpl_mt5_heikin_ashi_scalper"

    val ALL: List<CustomStrategyTemplate> = listOf(
        CustomStrategyTemplate(
            id = HEIKIN_ASHI_SCALPER_TEMPLATE_ID,
            name = "HeikinAshiScalper (MT5 EA)",
            category = "MT5 Bot • Scalping",
            description = "Ported from HeikinAshiScalper.mq5: closed-bar Heikin Ashi color flip with flat-candle no-wick filter, EMA 50 trend filter, flip exit, session hours, and spread cap.",
            language = StrategyLanguage.PYTHON_MT5_BOT,
            recommendedInstruments = listOf("XAUUSD", "EURUSD", "GBPUSD", "BTCUSDT"),
            recommendedTimeframe = "5m",
            indicatorsUsed = listOf("Heikin Ashi", "EMA 50", "No-Wick Filter", "Session & Spread"),
            code = """
# Ported from HeikinAshiScalper.mq5 (Baseline Heikin Ashi scalping EA)
class HeikinAshiScalperBot(Bot):
    def on_init(self):
        # Trading inputs
        self.set_param("lots", 0.01)
        self.set_param("sl_points", 300)
        self.set_param("tp_points", 300)
        self.set_param("magic", 20260501)
        # Heikin Ashi rules
        self.set_param("no_wick", True)
        self.set_param("close_on_flip", True)
        # Trend, spread & session filters
        self.set_param("use_ema", True)
        self.set_param("ema_period", 50)
        self.set_param("max_spread", 30)
        self.set_param("start_hour", 0)
        self.set_param("end_hour", 24)
        self.log("HeikinAshiScalper initialized on " + self.symbol + " (" + self.timeframe + ")")

    def in_session(self, hour):
        start_h = int(self.start_hour)
        end_h = int(self.end_hour)
        if start_h <= end_h:
            return hour >= start_h and hour < end_h
        return hour >= start_h or hour < end_h

    def on_bar(self, bar):
        candles = self.get_candles(self.symbol, self.timeframe, 100)
        min_bars = 10
        if self.use_ema:
            min_bars = max(10, int(self.ema_period) + 2)
        if len(candles) < min_bars:
            return

        # Build Heikin Ashi candles (latest closed bar = -1, prior closed bar = -2)
        ha = self.indicators.heikin_ashi(candles)
        ha_o = ha["open"]
        ha_h = ha["high"]
        ha_l = ha["low"]
        ha_c = ha["close"]

        s_bull = ha_c[-1] > ha_o[-1]
        s_bear = ha_c[-1] < ha_o[-1]
        p_bull = ha_c[-2] > ha_o[-2]
        p_bear = ha_c[-2] < ha_o[-2]

        info = self.symbol_info(self.symbol)
        tol = info["point"]
        no_lower_wick = (ha_o[-1] - ha_l[-1]) <= tol
        no_upper_wick = (ha_h[-1] - ha_o[-1]) <= tol

        buy_signal = s_bull and p_bear and ((not self.no_wick) or no_lower_wick)
        sell_signal = s_bear and p_bull and ((not self.no_wick) or no_upper_wick)

        # EMA trend filter
        if self.use_ema:
            ema = self.indicators.ema(candles, int(self.ema_period))
            close_price = bar["close"]
            if close_price <= ema[-1]:
                buy_signal = False
            if close_price >= ema[-1]:
                sell_signal = False

        # Exit on opposite Heikin Ashi colour flip
        open_pos = self.positions(self.symbol)
        remaining_open = len(open_pos)
        if self.close_on_flip and remaining_open > 0:
            for p in open_pos:
                if p["direction"] == "BUY" and s_bear:
                    self.close(p["id"])
                    remaining_open -= 1
                    self.log("HA flip exit: closed BUY on bearish Heikin Ashi bar")
                elif p["direction"] == "SELL" and s_bull:
                    self.close(p["id"])
                    remaining_open -= 1
                    self.log("HA flip exit: closed SELL on bullish Heikin Ashi bar")

        # Entry guards: single open position, session window, max spread
        if remaining_open > 0:
            return
        if not self.in_session(int(bar["hour"])):
            return

        tick = self.get_tick(self.symbol)
        if tick["spread"] > self.max_spread:
            return

        ask = tick["ask"]
        bid = tick["bid"]

        if buy_signal:
            sl = 0.0
            tp = 0.0
            if self.sl_points > 0:
                sl = ask - self.sl_points * tol
            if self.tp_points > 0:
                tp = ask + self.tp_points * tol
            self.buy(self.symbol, lot=self.lots, sl=sl, tp=tp, comment="HA buy")
            self.log("HA buy @ " + str(round(ask, 2)) + " | lot=" + str(self.lots) + " | SL=" + str(round(sl, 2)))
        elif sell_signal:
            sl = 0.0
            tp = 0.0
            if self.sl_points > 0:
                sl = bid + self.sl_points * tol
            if self.tp_points > 0:
                tp = bid - self.tp_points * tol
            self.sell(self.symbol, lot=self.lots, sl=sl, tp=tp, comment="HA sell")
            self.log("HA sell @ " + str(round(bid, 2)) + " | lot=" + str(self.lots) + " | SL=" + str(round(sl, 2)))

    def on_stop(self):
        self.log("HeikinAshiScalper stopped.")
            """.trimIndent()
        ),
        CustomStrategyTemplate(
            id = "tpl_mt5_ema_crossover",
            name = "MT5 EMA Crossover Bot (20 / 50)",
            category = "MT5 Bot • Trend",
            description = "MT5-style Bot class using EMA 20/50 crossovers with ATR-based SL/TP, reverse close, and live console logging.",
            language = StrategyLanguage.PYTHON_MT5_BOT,
            recommendedInstruments = listOf("XAUUSD", "EURUSD", "BTCUSD"),
            recommendedTimeframe = "5m",
            indicatorsUsed = listOf("EMA 20", "EMA 50", "ATR 14", "Crossover"),
            code = """
import math

class EmaCrossoverBot(Bot):
    def on_init(self):
        self.set_param("fast_period", 20)
        self.set_param("slow_period", 50)
        self.set_param("lot_size", 0.05)
        self.log("EMA Crossover Bot initialized on " + self.symbol)

    def on_bar(self, bar):
        candles = self.get_candles(self.symbol, self.timeframe, 120)
        if len(candles) < 55:
            return

        fast = self.indicators.ema(candles, int(self.fast_period))
        slow = self.indicators.ema(candles, int(self.slow_period))
        atr = self.indicators.atr(candles, 14)
        info = self.symbol_info(self.symbol)
        price = bar["close"]
        sl_dist = max(atr[-1] * 1.5, info["point"] * 120)
        tp_dist = max(atr[-1] * 3.0, info["point"] * 240)
        open_pos = self.positions(self.symbol)

        if self.indicators.crossover(fast, slow):
            for p in open_pos:
                if p["direction"] == "SELL":
                    self.close(p["id"])
            if len(open_pos) == 0:
                self.buy(self.symbol, lot=self.lot_size, sl=price - sl_dist, tp=price + tp_dist)
                self.log("BUY Golden Cross @ " + str(round(price, 2)) + " | SL=" + str(round(price - sl_dist, 2)))

        elif self.indicators.crossunder(fast, slow):
            for p in open_pos:
                if p["direction"] == "BUY":
                    self.close(p["id"])
            if len(open_pos) == 0:
                self.sell(self.symbol, lot=self.lot_size, sl=price + sl_dist, tp=price - tp_dist)
                self.log("SELL Death Cross @ " + str(round(price, 2)) + " | SL=" + str(round(price + sl_dist, 2)))

    def on_stop(self):
        self.log("EMA Crossover Bot stopped cleanly.")
            """.trimIndent()
        ),
        CustomStrategyTemplate(
            id = "tpl_mt5_rsi_reversion",
            name = "MT5 RSI Mean-Reversion Bot",
            category = "MT5 Bot • Reversal",
            description = "Trades RSI 14 oversold/overbought recoveries confirmed by Bollinger Band extremes with dynamic ATR stops.",
            language = StrategyLanguage.PYTHON_MT5_BOT,
            recommendedInstruments = listOf("XAUUSD", "EURUSD", "GBPUSD"),
            recommendedTimeframe = "15m",
            indicatorsUsed = listOf("RSI 14", "Bollinger 20", "ATR 14"),
            code = """
class RsiReversionBot(Bot):
    def on_init(self):
        self.set_param("rsi_period", 14)
        self.set_param("oversold", 30)
        self.set_param("overbought", 70)
        self.set_param("lot_size", 0.05)
        self.log("RSI Mean-Reversion Bot ready on " + self.symbol)

    def on_bar(self, bar):
        candles = self.get_candles(self.symbol, self.timeframe, 80)
        if len(candles) < 25:
            return

        rsi = self.indicators.rsi(candles, int(self.rsi_period))
        bb = self.indicators.bollinger(candles, 20, 2.0)
        atr = self.indicators.atr(candles, 14)
        price = bar["close"]
        open_pos = self.positions(self.symbol)

        if len(open_pos) > 0:
            # Close at midline recovery
            mid = bb["middle"][-1]
            for p in open_pos:
                if p["direction"] == "BUY" and price >= mid:
                    self.close(p["id"])
                    self.log("Closed BUY at Bollinger midline " + str(round(mid, 2)))
                elif p["direction"] == "SELL" and price <= mid:
                    self.close(p["id"])
                    self.log("Closed SELL at Bollinger midline " + str(round(mid, 2)))
            return

        sl_dist = max(atr[-1] * 1.4, price * 0.002)
        tp_dist = max(atr[-1] * 2.6, price * 0.004)

        if rsi[-2] <= self.oversold and rsi[-1] > self.oversold and price <= bb["middle"][-1]:
            self.buy(self.symbol, lot=self.lot_size, sl=price - sl_dist, tp=price + tp_dist)
            self.log("BUY RSI recovery (" + str(round(rsi[-1], 1)) + ") @ " + str(round(price, 2)))

        elif rsi[-2] >= self.overbought and rsi[-1] < self.overbought and price >= bb["middle"][-1]:
            self.sell(self.symbol, lot=self.lot_size, sl=price + sl_dist, tp=price - tp_dist)
            self.log("SELL RSI drop (" + str(round(rsi[-1], 1)) + ") @ " + str(round(price, 2)))

    def on_stop(self):
        self.log("RSI Mean-Reversion Bot stopped.")
            """.trimIndent()
        ),
        CustomStrategyTemplate(
            id = "tpl_mt5_grid_bot",
            name = "MT5 Smart Grid Bot",
            category = "MT5 Bot • Grid",
            description = "Places staggered grid entries around a dynamic anchor price using ATR spacing with portfolio profit target and max-grid cap.",
            language = StrategyLanguage.PYTHON_MT5_BOT,
            recommendedInstruments = listOf("EURUSD", "GBPUSD", "XAUUSD"),
            recommendedTimeframe = "5m",
            indicatorsUsed = listOf("ATR 14", "Account Equity", "Grid Spacing"),
            code = """
import math

class SmartGridBot(Bot):
    def on_init(self):
        self.set_param("lot_size", 0.02)
        self.set_param("max_levels", 3)
        self.set_param("grid_mult", 1.2)
        self.set_param("basket_tp_usd", 25.0)
        self.anchor_price = 0.0
        self.log("Smart Grid Bot armed on " + self.symbol)

    def on_bar(self, bar):
        candles = self.get_candles(self.symbol, self.timeframe, 60)
        if len(candles) < 20:
            return

        price = bar["close"]
        atr = self.indicators.atr(candles, 14)
        step = max(atr[-1] * self.grid_mult, price * 0.0015)
        open_pos = self.positions(self.symbol)

        # Check combined basket take profit
        basket_pnl = 0.0
        for p in open_pos:
            basket_pnl += p["profit"]
        if len(open_pos) > 0 and basket_pnl >= self.basket_tp_usd:
            self.close_all(self.symbol)
            self.anchor_price = price
            self.log("Grid basket TP hit: +" + str(round(basket_pnl, 2)) + " USD")
            return

        if self.anchor_price <= 0.0:
            self.anchor_price = price
            return

        if len(open_pos) >= int(self.max_levels):
            return

        sl_dist = step * 3.0
        tp_dist = step * 1.6
        if price <= self.anchor_price - step:
            self.buy(self.symbol, lot=self.lot_size, sl=price - sl_dist, tp=price + tp_dist)
            self.anchor_price = price
            self.log("Grid BUY level #" + str(len(open_pos) + 1) + " @ " + str(round(price, 2)))
        elif price >= self.anchor_price + step:
            self.sell(self.symbol, lot=self.lot_size, sl=price + sl_dist, tp=price - tp_dist)
            self.anchor_price = price
            self.log("Grid SELL level #" + str(len(open_pos) + 1) + " @ " + str(round(price, 2)))

    def on_stop(self):
        self.log("Smart Grid Bot stopped.")
            """.trimIndent()
        ),
        CustomStrategyTemplate(
            id = "tpl_ema_crossover",
            name = "EMA Crossover (50 / 200)",
            category = "Trend Following",
            description = "Detects Golden Cross (EMA 50 above EMA 200) and Death Cross (EMA 50 below EMA 200) trend shifts.",
            language = StrategyLanguage.PYTHON_API,
            recommendedInstruments = listOf("XAUUSD", "EURUSD", "BTCUSD"),
            recommendedTimeframe = "5m",
            indicatorsUsed = listOf("EMA 50", "EMA 200", "CROSSOVER", "CROSSUNDER"),
            code = """
def strategy(data):
    ema50 = EMA(data.close, 50)
    ema200 = EMA(data.close, 200)

    if CROSSOVER(ema50, ema200):
        return {
            "signal": "BUY",
            "reason": "EMA 50 crossed above EMA 200 (Golden Cross)",
            "market_condition": "Bullish Trend Shift",
            "checking": "EMA 50 vs EMA 200 crossover passed",
            "next_step": "Confirm entry and protect with configured Stop Loss"
        }

    if CROSSUNDER(ema50, ema200):
        return {
            "signal": "SELL",
            "reason": "EMA 50 crossed below EMA 200 (Death Cross)",
            "market_condition": "Bearish Trend Shift",
            "checking": "EMA 50 vs EMA 200 crossunder passed",
            "next_step": "Confirm short setup and monitor structure"
        }

    trend = "Bullish"
    if ema50[-1] < ema200[-1]:
        trend = "Bearish"

    return {
        "signal": "WAIT",
        "reason": "EMA 50 (" + round(ema50[-1], 2) + ") vs EMA 200 (" + round(ema200[-1], 2) + ") — no fresh crossover",
        "market_condition": trend,
        "checking": "Monitoring EMA 50 / EMA 200 separation",
        "next_step": "Wait for EMA 50 to cross EMA 200 on candle close"
    }
            """.trimIndent()
        ),
        CustomStrategyTemplate(
            id = "tpl_rsi_reversal",
            name = "RSI Overbought / Oversold",
            category = "Mean Reversion",
            description = "Triggers BUY when RSI 14 recovers out of oversold (<30) and SELL when RSI drops out of overbought (>70).",
            language = StrategyLanguage.PYTHON_API,
            recommendedInstruments = listOf("XAUUSD", "GBPUSD", "EURUSD"),
            recommendedTimeframe = "15m",
            indicatorsUsed = listOf("RSI 14", "Candle Confirmation"),
            code = """
def strategy(data):
    rsi = RSI(data.close, 14)
    prev_rsi = rsi[-2]
    curr_rsi = rsi[-1]
    bullish_candle = data.close[-1] > data.open[-1]
    bearish_candle = data.close[-1] < data.open[-1]

    if prev_rsi <= 30 and curr_rsi > 30 and bullish_candle:
        return {
            "signal": "BUY",
            "reason": "RSI 14 exited oversold (" + round(curr_rsi, 1) + ") with bullish confirmation candle",
            "market_condition": "Oversold Reversal",
            "checking": "RSI recovery > 30 + bullish close PASSED",
            "next_step": "Watch momentum toward RSI 50 midline"
        }

    if prev_rsi >= 70 and curr_rsi < 70 and bearish_candle:
        return {
            "signal": "SELL",
            "reason": "RSI 14 exited overbought (" + round(curr_rsi, 1) + ") with bearish confirmation candle",
            "market_condition": "Overbought Reversal",
            "checking": "RSI drop < 70 + bearish close PASSED",
            "next_step": "Manage risk above recent swing high"
        }

    return {
        "signal": "WAIT",
        "reason": "RSI 14 is " + round(curr_rsi, 1) + " (watching 30 / 70 reversal zones)",
        "market_condition": "Neutral Momentum",
        "checking": "Checking RSI 14 extremes (<=30 or >=70)",
        "next_step": "Wait for RSI extreme followed by reversal candle"
    }
            """.trimIndent()
        ),
        CustomStrategyTemplate(
            id = "tpl_macd_crossover",
            name = "MACD Crossover (12 / 26 / 9)",
            category = "Momentum",
            description = "Captures momentum accelerations when the MACD line crosses its Signal line with histogram confirmation.",
            language = StrategyLanguage.PYTHON_API,
            recommendedInstruments = listOf("BTCUSD", "XAUUSD", "NAS100"),
            recommendedTimeframe = "15m",
            indicatorsUsed = listOf("MACD 12/26/9", "CROSSOVER", "CROSSUNDER"),
            code = """
def strategy(data):
    m = MACD(data.close, 12, 26, 9)

    if CROSSOVER(m.line, m.signal) and m.hist[-1] > 0:
        return {
            "signal": "BUY",
            "reason": "MACD line crossed above Signal line with positive histogram (" + round(m.hist[-1], 4) + ")",
            "market_condition": "Bullish Momentum",
            "checking": "MACD signal crossover + positive histogram PASSED",
            "next_step": "Track histogram expansion on next candles"
        }

    if CROSSUNDER(m.line, m.signal) and m.hist[-1] < 0:
        return {
            "signal": "SELL",
            "reason": "MACD line crossed below Signal line with negative histogram (" + round(m.hist[-1], 4) + ")",
            "market_condition": "Bearish Momentum",
            "checking": "MACD signal crossunder + negative histogram PASSED",
            "next_step": "Monitor downside momentum follow-through"
        }

    return {
        "signal": "WAIT",
        "reason": "MACD hist at " + round(m.hist[-1], 4) + " — awaiting clean signal-line cross",
        "market_condition": "Consolidating Momentum",
        "checking": "Comparing MACD line vs Signal line",
        "next_step": "Wait for MACD crossover with histogram flip"
    }
            """.trimIndent()
        ),
        CustomStrategyTemplate(
            id = "tpl_prev_day_hl",
            name = "Previous Day High / Low Breakout",
            category = "Breakout",
            description = "Triggers on verified candle closes breaking above Previous Day High (PDH) or below Previous Day Low (PDL).",
            language = StrategyLanguage.PYTHON_API,
            recommendedInstruments = listOf("XAUUSD", "US30", "EURUSD"),
            recommendedTimeframe = "15m",
            indicatorsUsed = listOf("PREV_DAY_HIGH", "PREV_DAY_LOW"),
            code = """
def strategy(data):
    pdh = PREV_DAY_HIGH(data)
    pdl = PREV_DAY_LOW(data)
    prev_close = data.close[-2]
    curr_close = data.close[-1]

    if prev_close <= pdh and curr_close > pdh:
        return {
            "signal": "BUY",
            "reason": "Candle closed above Previous Day High (" + round(pdh, 2) + ") at " + round(curr_close, 2),
            "market_condition": "Bullish Breakout",
            "checking": "PDH breakout close confirmed",
            "next_step": "Watch retest of PDH as new support"
        }

    if prev_close >= pdl and curr_close < pdl:
        return {
            "signal": "SELL",
            "reason": "Candle closed below Previous Day Low (" + round(pdl, 2) + ") at " + round(curr_close, 2),
            "market_condition": "Bearish Breakdown",
            "checking": "PDL breakdown close confirmed",
            "next_step": "Watch retest of PDL as resistance"
        }

    return {
        "signal": "WAIT",
        "reason": "Price " + round(curr_close, 2) + " trading inside PDH (" + round(pdh, 2) + ") / PDL (" + round(pdl, 2) + ")",
        "market_condition": "Inside Prior Day Range",
        "checking": "Checking breakout beyond PDH / PDL levels",
        "next_step": "Wait for candle close outside previous day range"
    }
            """.trimIndent()
        ),
        CustomStrategyTemplate(
            id = "tpl_liquidity_sweep",
            name = "Liquidity Sweep Reversal",
            category = "Smart Money / ICT",
            description = "Spots stop-hunts that raid prior swing lows/highs and snap back inside structure on the same bar.",
            language = StrategyLanguage.PYTHON_API,
            recommendedInstruments = listOf("XAUUSD", "GBPUSD", "BTCUSD"),
            recommendedTimeframe = "5m",
            indicatorsUsed = listOf("LIQUIDITY_SWEEP", "RSI 14"),
            code = """
def strategy(data):
    sweep = LIQUIDITY_SWEEP(data, 15)
    rsi = RSI(data.close, 14)

    if sweep == "BULLISH_SWEEP" and rsi[-1] < 55:
        return {
            "signal": "BUY",
            "reason": "Bullish liquidity sweep below 15-bar low with strong reclaim close (RSI " + round(rsi[-1], 1) + ")",
            "market_condition": "Sell-Side Liquidity Swept",
            "checking": "Stop-hunt wick + reclaim close PASSED",
            "next_step": "Protect below sweep wick low"
        }

    if sweep == "BEARISH_SWEEP" and rsi[-1] > 45:
        return {
            "signal": "SELL",
            "reason": "Bearish liquidity sweep above 15-bar high with rejection close (RSI " + round(rsi[-1], 1) + ")",
            "market_condition": "Buy-Side Liquidity Swept",
            "checking": "Upper stop-hunt wick + rejection close PASSED",
            "next_step": "Protect above sweep wick high"
        }

    return {
        "signal": "WAIT",
        "reason": "No liquidity sweep detected across recent 15-bar swing high/low",
        "market_condition": "Balanced Liquidity",
        "checking": "Scanning swing high/low stop raids",
        "next_step": "Wait for wick sweep and structural reclaim"
    }
            """.trimIndent()
        ),
        CustomStrategyTemplate(
            id = "tpl_support_resistance",
            name = "Support & Resistance Reaction",
            category = "Structure",
            description = "Identifies high-probability bounces off dynamic 20-bar Support and Resistance zones using ATR buffer.",
            language = StrategyLanguage.PYTHON_API,
            recommendedInstruments = listOf("EURUSD", "XAUUSD", "USOIL"),
            recommendedTimeframe = "30m",
            indicatorsUsed = listOf("SUPPORT", "RESISTANCE", "ATR 14"),
            code = """
def strategy(data):
    sup = SUPPORT(data, 20)
    res = RESISTANCE(data, 20)
    atr = ATR(data, 14)
    buffer = atr[-1] * 0.35
    close_now = data.close[-1]
    open_now = data.open[-1]

    if data.low[-1] <= sup + buffer and close_now > open_now and close_now > sup:
        return {
            "signal": "BUY",
            "reason": "Bullish rejection off 20-bar Support (" + round(sup, 2) + ") with ATR buffer",
            "market_condition": "Demand / Support Bounce",
            "checking": "Support test + bullish rejection candle PASSED",
            "next_step": "Target mid-range or resistance level"
        }

    if data.high[-1] >= res - buffer and close_now < open_now and close_now < res:
        return {
            "signal": "SELL",
            "reason": "Bearish rejection off 20-bar Resistance (" + round(res, 2) + ") with ATR buffer",
            "market_condition": "Supply / Resistance Rejection",
            "checking": "Resistance test + bearish rejection candle PASSED",
            "next_step": "Target mid-range or support level"
        }

    return {
        "signal": "WAIT",
        "reason": "Price " + round(close_now, 2) + " between Support " + round(sup, 2) + " and Resistance " + round(res, 2),
        "market_condition": "Mid-Range Structure",
        "checking": "Measuring distance to 20-bar Support & Resistance",
        "next_step": "Wait for price to tap key S/R zone"
    }
            """.trimIndent()
        ),
        CustomStrategyTemplate(
            id = "tpl_heikin_ashi",
            name = "Heikin Ashi Trend Flip",
            category = "Trend Smoothing",
            description = "Uses smoothed Heikin Ashi candle color flips aligned with EMA 50 trend direction to filter noise.",
            language = StrategyLanguage.PYTHON_API,
            recommendedInstruments = listOf("XAUUSD", "BTCUSD", "ETHUSD"),
            recommendedTimeframe = "15m",
            indicatorsUsed = listOf("HEIKIN_ASHI", "EMA 50"),
            code = """
def strategy(data):
    ha = HEIKIN_ASHI(data)
    ema50 = EMA(data.close, 50)

    prev_bull = ha.close[-2] > ha.open[-2]
    curr_bull = ha.close[-1] > ha.open[-1]
    prev_bear = ha.close[-2] < ha.open[-2]
    curr_bear = ha.close[-1] < ha.open[-1]

    if prev_bear and curr_bull and data.close[-1] > ema50[-1]:
        return {
            "signal": "BUY",
            "reason": "Heikin Ashi flipped bullish above EMA 50 (" + round(ema50[-1], 2) + ")",
            "market_condition": "Bullish Heikin Ashi Impulse",
            "checking": "HA green flip + price > EMA 50 PASSED",
            "next_step": "Ride trend while Heikin Ashi stays green"
        }

    if prev_bull and curr_bear and data.close[-1] < ema50[-1]:
        return {
            "signal": "SELL",
            "reason": "Heikin Ashi flipped bearish below EMA 50 (" + round(ema50[-1], 2) + ")",
            "market_condition": "Bearish Heikin Ashi Impulse",
            "checking": "HA red flip + price < EMA 50 PASSED",
            "next_step": "Ride trend while Heikin Ashi stays red"
        }

    return {
        "signal": "WAIT",
        "reason": "No fresh Heikin Ashi reversal aligned with EMA 50",
        "market_condition": "Trend Continuation / Filter",
        "checking": "Tracking Heikin Ashi candle color vs EMA 50",
        "next_step": "Wait for aligned Heikin Ashi color flip"
    }
            """.trimIndent()
        ),
        CustomStrategyTemplate(
            id = "tpl_price_action",
            name = "Custom Price Action (Engulfing + Pin Bar)",
            category = "Price Action",
            description = "Combines bullish/bearish engulfing candles and strong rejection pin-bar wicks with EMA 20 trend bias.",
            language = StrategyLanguage.PYTHON_API,
            recommendedInstruments = listOf("XAUUSD", "EURUSD", "GBPUSD"),
            recommendedTimeframe = "1h",
            indicatorsUsed = listOf("EMA 20", "Engulfing", "Pin Bar Wick"),
            code = """
def strategy(data):
    ema20 = EMA(data.close, 20)
    o1 = data.open[-2]
    c1 = data.close[-2]
    o2 = data.open[-1]
    c2 = data.close[-1]
    h2 = data.high[-1]
    l2 = data.low[-1]

    body = abs(c2 - o2)
    lower_wick = min(o2, c2) - l2
    upper_wick = h2 - max(o2, c2)

    bull_engulf = c1 < o1 and c2 > o2 and c2 >= o1 and o2 <= c1
    bear_engulf = c1 > o1 and c2 < o2 and c2 <= o1 and o2 >= c1
    bull_pin = body > 0 and lower_wick > body * 2.0 and c2 >= o2
    bear_pin = body > 0 and upper_wick > body * 2.0 and c2 <= o2

    if (bull_engulf or bull_pin) and c2 > ema20[-1]:
        pattern = "Bullish Engulfing"
        if bull_pin and not bull_engulf:
            pattern = "Bullish Pin Bar"
        return {
            "signal": "BUY",
            "reason": pattern + " confirmed above EMA 20 (" + round(ema20[-1], 2) + ")",
            "market_condition": "Bullish Price Action",
            "checking": "Candlestick pattern + EMA 20 trend bias PASSED",
            "next_step": "Verify spread and place stop below pattern low"
        }

    if (bear_engulf or bear_pin) and c2 < ema20[-1]:
        pattern = "Bearish Engulfing"
        if bear_pin and not bear_engulf:
            pattern = "Bearish Pin Bar"
        return {
            "signal": "SELL",
            "reason": pattern + " confirmed below EMA 20 (" + round(ema20[-1], 2) + ")",
            "market_condition": "Bearish Price Action",
            "checking": "Candlestick pattern + EMA 20 trend bias PASSED",
            "next_step": "Verify spread and place stop above pattern high"
        }

    return {
        "signal": "WAIT",
        "reason": "Scanning candles for engulfing or 2x wick pin-bar pattern around EMA 20",
        "market_condition": "No Actionable Pattern",
        "checking": "Evaluating candle body and wick ratios",
        "next_step": "Wait for clean price-action candle close"
    }
            """.trimIndent()
        )
    )

    val STARTER_MT5_BOT_CODE: String = ALL.first { it.language == StrategyLanguage.PYTHON_MT5_BOT }.code

    val STARTER_PYTHON_CODE: String = ALL.first { it.language == StrategyLanguage.PYTHON_API }.code

    val STARTER_PINE_CODE: String = """
//@version=5
strategy("EMA Crossover Compat", overlay=true)
fastLen = input.int(50, "Fast EMA")
slowLen = input.int(200, "Slow EMA")

emaFast = ta.ema(close, fastLen)
emaSlow = ta.ema(close, slowLen)

longCondition = ta.crossover(emaFast, emaSlow)
shortCondition = ta.crossunder(emaFast, emaSlow)
    """.trimIndent()
}
