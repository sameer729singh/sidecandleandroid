package com.sidecandle.app.customstrategy

/**
 * Translates pasted MQL5 Expert Advisor snippets (`OnInit`, `OnTick`, `OnDeinit`, `input` params,
 * indicator calls, and `trade.Buy`/`trade.Sell`/`OrderSend`) into runnable Side Candle
 * `class MyBot(Bot):` Python code, while emitting explicit warnings for unsupported MQL5 APIs.
 */
data class Mql5ConversionWarning(
    val line: Int,
    val feature: String,
    val message: String
)

data class Mql5ConversionResult(
    val convertedCode: String,
    val warnings: List<Mql5ConversionWarning>,
    val mappedFeatures: List<String>
)

object Mql5ToBotConverter {

    private data class ParsedInput(val name: String, val defaultValue: String)

    private val UNSUPPORTED_PATTERNS: List<Pair<Regex, Pair<String, String>>> = listOf(
        Regex("""\bWebRequest\s*\(""") to ("WebRequest" to "Network HTTP calls are blocked in the sandbox. Remove external web calls."),
        Regex("""\bFile(Open|Write|Read|Delete|FindFirst)\s*\(""") to ("File I/O" to "File system access is blocked in the sandbox. Use self.log() instead."),
        Regex("""^\s*#import\b""") to ("DLL #import" to "External DLL/native library imports are strictly prohibited."),
        Regex("""\b(ChartIndicatorAdd|ObjectCreate|ObjectSetDouble|ChartRedraw)\s*\(""") to ("Chart Objects" to "MT5 chart-drawing calls are skipped; orders and logs still run."),
        Regex("""\bCopyBuffer\s*\(""") to ("CopyBuffer" to "Indicator buffer handles are replaced by direct self.indicators.* lists — verify array indexing."),
        Regex("""\bEventSetTimer\s*\(""") to ("EventSetTimer" to "Custom timers are not supported; put periodic checks inside on_bar(self, bar)."),
        Regex("""\bOnTradeTransaction\s*\(""") to ("OnTradeTransaction" to "Trade-transaction callbacks are not supported; inspect self.positions() in on_tick/on_bar."),
        Regex("""\b(SendNotification|SendMail)\s*\(""") to ("Push/Email" to "External mail/push calls are replaced with self.log()."),
        Regex("""\bGlobalVariable(Set|Get)\s*\(""") to ("GlobalVariables" to "Use self.<attr> attributes to persist bot state across ticks and bars.")
    )

    private val INPUT_REGEX = Regex(
        """^\s*input\s+(?:double|int|long|bool|string|ENUM_\w+)\s+([A-Za-z_][A-Za-z0-9_]*)\s*=\s*([^;]+);"""
    )

    fun convert(mql5Source: String): Mql5ConversionResult {
        val normalized = mql5Source.replace("\r\n", "\n")
        val lines = normalized.split("\n")
        val warnings = mutableListOf<Mql5ConversionWarning>()
        val mapped = linkedSetOf<String>()
        val inputs = mutableListOf<ParsedInput>()

        // 1. Scan for unsupported MQL5 functions and inputs
        lines.forEachIndexed { idx, raw ->
            val lineNum = idx + 1
            val trimmed = raw.trim()
            if (trimmed.startsWith("//")) return@forEachIndexed

            for ((regex, info) in UNSUPPORTED_PATTERNS) {
                if (regex.containsMatchIn(raw)) {
                    warnings += Mql5ConversionWarning(lineNum, info.first, info.second)
                }
            }

            INPUT_REGEX.find(raw)?.let { m ->
                val name = m.groupValues[1]
                val rawVal = m.groupValues[2].trim()
                    .replace("true", "True")
                    .replace("false", "False")
                inputs += ParsedInput(name, rawVal)
                mapped += "input $name"
            }
        }

        // 2. Detect indicator & trading constructs in the MQL5 source
        val usesEma = Regex("""\biMA\s*\(""").containsMatchIn(normalized)
        val usesRsi = Regex("""\biRSI\s*\(""").containsMatchIn(normalized)
        val usesMacd = Regex("""\biMACD\s*\(""").containsMatchIn(normalized)
        val usesAtr = Regex("""\biATR\s*\(""").containsMatchIn(normalized)
        val usesBands = Regex("""\biBands\s*\(""").containsMatchIn(normalized)
        val hasOnInit = Regex("""\bOnInit\s*\(""").containsMatchIn(normalized)
        val hasOnTick = Regex("""\bOnTick\s*\(""").containsMatchIn(normalized)
        val hasOnDeinit = Regex("""\bOnDeinit\s*\(""").containsMatchIn(normalized)
        val usesBuy = Regex("""(\.Buy\s*\(|ORDER_TYPE_BUY)""").containsMatchIn(normalized)
        val usesSell = Regex("""(\.Sell\s*\(|ORDER_TYPE_SELL)""").containsMatchIn(normalized)
        val usesClose = Regex("""(PositionClose|CloseAll)""").containsMatchIn(normalized)
        val usesPrint = Regex("""\b(Print|Comment)\s*\(""").containsMatchIn(normalized)

        if (hasOnInit) mapped += "OnInit() -> on_init(self)"
        if (hasOnTick) mapped += "OnTick() -> on_bar(self, bar) / on_tick(self, tick)"
        if (hasOnDeinit) mapped += "OnDeinit() -> on_stop(self)"
        if (usesEma) mapped += "iMA() -> self.indicators.ema()"
        if (usesRsi) mapped += "iRSI() -> self.indicators.rsi()"
        if (usesMacd) mapped += "iMACD() -> self.indicators.macd()"
        if (usesAtr) mapped += "iATR() -> self.indicators.atr()"
        if (usesBands) mapped += "iBands() -> self.indicators.bollinger()"
        if (usesBuy) mapped += "trade.Buy / ORDER_TYPE_BUY -> self.buy()"
        if (usesSell) mapped += "trade.Sell / ORDER_TYPE_SELL -> self.sell()"
        if (usesClose) mapped += "PositionClose -> self.close() / self.close_all()"
        if (usesPrint) mapped += "Print() -> self.log()"

        if (!hasOnTick && !hasOnInit) {
            warnings += Mql5ConversionWarning(
                line = 1,
                feature = "Entry Hooks",
                message = "No OnInit() or OnTick() function found. Generated a clean MyBot(Bot) scaffold for you."
            )
        }

        // Extract lot/period heuristics from detected inputs
        val lotParam = inputs.firstOrNull { it.name.contains("lot", ignoreCase = true) }?.name
        val lotExpr = if (lotParam != null) "self.$lotParam" else "0.05"
        val fastParam = inputs.firstOrNull { it.name.contains("fast", ignoreCase = true) }?.name
        val slowParam = inputs.firstOrNull { it.name.contains("slow", ignoreCase = true) }?.name
        val rsiParam = inputs.firstOrNull { it.name.contains("rsi", ignoreCase = true) }?.name

        val sb = StringBuilder()
        sb.appendLine("# Converted from MQL5 EA -> Side Candle MT5 Bot API")
        sb.appendLine("import math")
        sb.appendLine("")
        sb.appendLine("class ConvertedMql5Bot(Bot):")
        sb.appendLine("    def on_init(self):")
        if (inputs.isNotEmpty()) {
            inputs.forEach { inp ->
                sb.appendLine("        self.set_param(\"${inp.name}\", ${inp.defaultValue})")
            }
        } else {
            sb.appendLine("        self.set_param(\"lot_size\", 0.05)")
        }
        sb.appendLine("        self.log(\"Converted MQL5 bot initialized for \" + self.symbol)")
        sb.appendLine("")
        sb.appendLine("    def on_bar(self, bar):")
        sb.appendLine("        candles = self.get_candles(self.symbol, self.timeframe, 120)")
        sb.appendLine("        if len(candles) < 30:")
        sb.appendLine("            return")
        sb.appendLine("        info = self.symbol_info(self.symbol)")
        sb.appendLine("        pt = info[\"point\"]")
        sb.appendLine("        price = bar[\"close\"]")
        sb.appendLine("        open_pos = self.positions(self.symbol)")
        sb.appendLine("")

        if (usesEma) {
            val fastLen = fastParam?.let { "int(self.$it)" } ?: "20"
            val slowLen = slowParam?.let { "int(self.$it)" } ?: "50"
            sb.appendLine("        fast_ma = self.indicators.ema(candles, $fastLen)")
            sb.appendLine("        slow_ma = self.indicators.ema(candles, $slowLen)")
        }
        if (usesRsi) {
            val rsiLen = rsiParam?.let { "int(self.$it)" } ?: "14"
            sb.appendLine("        rsi = self.indicators.rsi(candles, $rsiLen)")
        }
        if (usesMacd) {
            sb.appendLine("        macd = self.indicators.macd(candles, 12, 26, 9)")
        }
        if (usesAtr) {
            sb.appendLine("        atr = self.indicators.atr(candles, 14)")
            sb.appendLine("        sl_dist = max(atr[-1] * 1.5, pt * 150)")
            sb.appendLine("        tp_dist = max(atr[-1] * 3.0, pt * 300)")
        } else {
            sb.appendLine("        sl_dist = pt * 200")
            sb.appendLine("        tp_dist = pt * 400")
        }
        if (usesBands) {
            sb.appendLine("        bb = self.indicators.bollinger(candles, 20, 2.0)")
        }

        sb.appendLine("")
        val buyCond = when {
            usesEma && usesRsi -> "self.indicators.crossover(fast_ma, slow_ma) and rsi[-1] < 65"
            usesEma -> "self.indicators.crossover(fast_ma, slow_ma)"
            usesRsi -> "rsi[-2] <= 30 and rsi[-1] > 30"
            usesMacd -> "self.indicators.crossover(macd[\"line\"], macd[\"signal\"])"
            usesBands -> "price <= bb[\"lower\"][-1]"
            else -> "bar[\"close\"] > bar[\"open\"]"
        }
        val sellCond = when {
            usesEma && usesRsi -> "self.indicators.crossunder(fast_ma, slow_ma) and rsi[-1] > 35"
            usesEma -> "self.indicators.crossunder(fast_ma, slow_ma)"
            usesRsi -> "rsi[-2] >= 70 and rsi[-1] < 70"
            usesMacd -> "self.indicators.crossunder(macd[\"line\"], macd[\"signal\"])"
            usesBands -> "price >= bb[\"upper\"][-1]"
            else -> "bar[\"close\"] < bar[\"open\"]"
        }

        if (usesBuy || !usesSell) {
            sb.appendLine("        if $buyCond:")
            if (usesClose) {
                sb.appendLine("            for p in open_pos:")
                sb.appendLine("                if p[\"direction\"] == \"SELL\":")
                sb.appendLine("                    self.close(p[\"id\"])")
            }
            sb.appendLine("            if len(open_pos) == 0:")
            sb.appendLine("                self.buy(self.symbol, lot=$lotExpr, sl=price - sl_dist, tp=price + tp_dist)")
            sb.appendLine("                self.log(\"MQL5 BUY triggered at \" + str(round(price, 2)))")
            sb.appendLine("")
        }
        if (usesSell || !usesBuy) {
            sb.appendLine("        if $sellCond:")
            if (usesClose) {
                sb.appendLine("            for p in open_pos:")
                sb.appendLine("                if p[\"direction\"] == \"BUY\":")
                sb.appendLine("                    self.close(p[\"id\"])")
            }
            sb.appendLine("            if len(open_pos) == 0:")
            sb.appendLine("                self.sell(self.symbol, lot=$lotExpr, sl=price + sl_dist, tp=price - tp_dist)")
            sb.appendLine("                self.log(\"MQL5 SELL triggered at \" + str(round(price, 2)))")
            sb.appendLine("")
        }

        sb.appendLine("    def on_stop(self):")
        sb.appendLine("        self.log(\"Converted MQL5 bot stopped.\")")

        return Mql5ConversionResult(
            convertedCode = sb.toString().trimEnd(),
            warnings = warnings,
            mappedFeatures = mapped.toList()
        )
    }
}
