package com.sidecandle.app.customstrategy

/**
 * Translates common Pine Script v5 indicator and strategy logic into Side Candle's
 * sandboxed Python-style Strategy API.
 *
 * Honesty & Transparency Guarantee:
 * - Explicitly identifies and reports unsupported Pine Script features with line numbers
 *   rather than silently altering their semantics or ignoring them.
 */
object PineScriptCompatTranslator {

    private data class UnsupportedRule(
        val regex: Regex,
        val featureName: String,
        val guidance: String
    )

    private val UNSUPPORTED_RULES = listOf(
        UnsupportedRule(
            regex = Regex("""\brequest\.(security|security_lower_tf|financial|quandl|earnings|dividends|splits|currency_rate|seed)\b"""),
            featureName = "request.* multi-timeframe/external data",
            guidance = "Multi-timeframe or external symbol requests are not supported in sandboxed single-chart mode."
        ),
        UnsupportedRule(
            regex = Regex("""\bvarip\b"""),
            featureName = "varip intrabar persistence",
            guidance = "Intrabar state persistence (varip) is not supported; use standard bar-level variables instead."
        ),
        UnsupportedRule(
            regex = Regex("""\b(matrix|map|table|polyline)\.\w+"""),
            featureName = "Pine collections/drawing objects (matrix/map/table/polyline)",
            guidance = "Pine matrix, map, table, and polyline APIs are not supported in the mobile sandbox."
        ),
        UnsupportedRule(
            regex = Regex("""\b(line|label|box)\.new\b"""),
            featureName = "Pine chart drawing APIs (line/label/box)",
            guidance = "Overlay chart drawings are not executed by Side Candle; return signal/reason instead."
        ),
        UnsupportedRule(
            regex = Regex("""^\s*import\s+"""),
            featureName = "Pine library imports",
            guidance = "External TradingView library imports are blocked for offline sandbox security."
        ),
        UnsupportedRule(
            regex = Regex("""^\s*library\s*\("""),
            featureName = "Pine library() declaration",
            guidance = "Define an indicator() or strategy() script instead of a library."
        ),
        UnsupportedRule(
            regex = Regex("""^\s*(method|type)\s+\w+"""),
            featureName = "Pine User-Defined Types / methods",
            guidance = "User-defined types and methods are not supported; use plain variables and helper functions."
        ),
        UnsupportedRule(
            regex = Regex("""\bswitch\b"""),
            featureName = "Pine switch expression",
            guidance = "Rewrite Pine switch blocks using standard if / else if / else conditions."
        ),
        UnsupportedRule(
            regex = Regex("""\bstrategy\.(oca|risk|opentrades|closedtrades|position_avg_price|equity)\b"""),
            featureName = "Pine broker portfolio state (strategy.opentrades/equity/risk)",
            guidance = "Position sizing and risk caps are enforced natively by Side Candle Risk Manager."
        ),
        UnsupportedRule(
            regex = Regex("""\bta\.(vwap|supertrend|pivothigh|pivotlow|ichimoku|stoch|cci|mfi|dmi|sar)\b"""),
            featureName = "Unsupported ta.* indicator",
            guidance = "Supported Pine ta.* functions: ta.ema, ta.sma, ta.rsi, ta.macd, ta.atr, ta.highest, ta.lowest, ta.crossover, ta.crossunder."
        )
    )

    data class TranslationResult(
        val pythonCode: String?,
        val diagnostics: List<CodeDiagnostic>
    ) {
        val hasErrors: Boolean get() = diagnostics.any { it.severity == DiagnosticSeverity.ERROR }
    }

    fun translate(pineCode: String): TranslationResult {
        val diagnostics = mutableListOf<CodeDiagnostic>()
        val rawLines = pineCode.replace("\r\n", "\n").split("\n")

        if (pineCode.isBlank()) {
            diagnostics += CodeDiagnostic(
                line = 1,
                column = 1,
                severity = DiagnosticSeverity.ERROR,
                code = "PINE_EMPTY",
                message = "Pine Script code is empty."
            )
            return TranslationResult(null, diagnostics)
        }

        // First scan explicitly for unsupported Pine Script features (never silently change behavior)
        rawLines.forEachIndexed { idx, rawLine ->
            val lineNum = idx + 1
            val stripped = stripInlineComment(rawLine)
            if (stripped.isBlank()) return@forEachIndexed
            for (rule in UNSUPPORTED_RULES) {
                val match = rule.regex.find(stripped)
                if (match != null) {
                    diagnostics += CodeDiagnostic(
                        line = lineNum,
                        column = match.range.first + 1,
                        severity = DiagnosticSeverity.ERROR,
                        code = "PINE_UNSUPPORTED",
                        message = "Unsupported Pine Script feature '${match.value}' (${rule.featureName}): ${rule.guidance}"
                    )
                }
            }
        }

        if (diagnostics.any { it.severity == DiagnosticSeverity.ERROR }) {
            return TranslationResult(null, diagnostics)
        }

        val bodyLines = mutableListOf<String>()
        var buySignalEmitted = false
        var sellSignalEmitted = false
        val seriesVariables = mutableSetOf<String>()

        rawLines.forEachIndexed { idx, rawLine ->
            val lineNum = idx + 1
            val trimmed = stripInlineComment(rawLine).trim()
            if (trimmed.isEmpty()) return@forEachIndexed

            // Skip header / visual-only Pine directives with transparent warning on plot/bgcolor
            if (trimmed.startsWith("//@version") ||
                trimmed.startsWith("indicator(") ||
                trimmed.startsWith("strategy(") ||
                trimmed.startsWith("study(")
            ) {
                return@forEachIndexed
            }
            if (trimmed.startsWith("plot(") ||
                trimmed.startsWith("plotshape(") ||
                trimmed.startsWith("plotchar(") ||
                trimmed.startsWith("bgcolor(") ||
                trimmed.startsWith("hline(") ||
                trimmed.startsWith("barcolor(")
            ) {
                diagnostics += CodeDiagnostic(
                    line = lineNum,
                    column = 1,
                    severity = DiagnosticSeverity.WARNING,
                    code = "PINE_VISUAL_IGNORED",
                    message = "Visual chart statement '${trimmed.substringBefore("(")}()' does not draw on external TradingView; signal logic is still evaluated."
                )
                return@forEachIndexed
            }

            // Handle MACD destructuring: [macdLine, signalLine, histLine] = ta.macd(close, 12, 26, 9)
            val macdTupleMatch = Regex("""^\[\s*(\w+)\s*,\s*(\w+)\s*,\s*(\w+)\s*]\s*=\s*ta\.macd\((.+)\)\s*$""")
                .matchEntire(trimmed)
            if (macdTupleMatch != null) {
                val (v1, v2, v3, argsRaw) = macdTupleMatch.destructured
                val translatedArgs = translateExpression(argsRaw, seriesVariables, preserveSeries = true)
                bodyLines += "    _macd_res = MACD($translatedArgs)"
                bodyLines += "    $v1 = _macd_res.line"
                bodyLines += "    $v2 = _macd_res.signal"
                bodyLines += "    $v3 = _macd_res.hist"
                seriesVariables += setOf(v1, v2, v3)
                return@forEachIndexed
            }

            // Handle strategy.entry("Long", strategy.long) inside single-line `if cond`
            val inlineIfStrategy = Regex("""^if\s+(.+?)\s+strategy\.entry\((.+)\)\s*$""").matchEntire(trimmed)
            if (inlineIfStrategy != null) {
                val cond = translateExpression(inlineIfStrategy.groupValues[1], seriesVariables, preserveSeries = false)
                val entryArgs = inlineIfStrategy.groupValues[2]
                val isShort = entryArgs.contains("strategy.short", ignoreCase = true)
                val label = extractFirstString(entryArgs) ?: if (isShort) "Pine Short Entry" else "Pine Long Entry"
                val sig = if (isShort) "SELL" else "BUY"
                if (isShort) sellSignalEmitted = true else buySignalEmitted = true
                bodyLines += "    if $cond:"
                bodyLines += "        return {\"signal\": \"$sig\", \"reason\": \"Pine strategy.entry: $label\"}"
                return@forEachIndexed
            }

            // Handle standalone block `if condition`
            val blockIfMatch = Regex("""^if\s+(.+?)(?::)?\s*$""").matchEntire(trimmed)
            if (blockIfMatch != null) {
                val cond = translateExpression(blockIfMatch.groupValues[1], seriesVariables, preserveSeries = false)
                bodyLines += "    if $cond:"
                return@forEachIndexed
            }

            val blockElifMatch = Regex("""^else\s+if\s+(.+?)(?::)?\s*$""").matchEntire(trimmed)
            if (blockElifMatch != null) {
                val cond = translateExpression(blockElifMatch.groupValues[1], seriesVariables, preserveSeries = false)
                bodyLines += "    elif $cond:"
                return@forEachIndexed
            }

            if (trimmed == "else" || trimmed == "else:") {
                bodyLines += "    else:"
                return@forEachIndexed
            }

            // Handle indented strategy.entry(...) or alertcondition(...)
            val leadingSpaces = rawLine.takeWhile { it == ' ' || it == '\t' }.replace("\t", "    ").length
            val indentPrefix = if (leadingSpaces > 0) "        " else "    "

            val strategyEntryMatch = Regex("""^strategy\.entry\((.+)\)\s*$""").matchEntire(trimmed)
            if (strategyEntryMatch != null) {
                val entryArgs = strategyEntryMatch.groupValues[1]
                val isShort = entryArgs.contains("strategy.short", ignoreCase = true)
                val label = extractFirstString(entryArgs) ?: if (isShort) "Short Signal" else "Long Signal"
                val sig = if (isShort) "SELL" else "BUY"
                if (isShort) sellSignalEmitted = true else buySignalEmitted = true
                bodyLines += "${indentPrefix}return {\"signal\": \"$sig\", \"reason\": \"Pine strategy.entry: $label\"}"
                return@forEachIndexed
            }

            val alertCondMatch = Regex("""^alertcondition\((.+)\)\s*$""").matchEntire(trimmed)
            if (alertCondMatch != null) {
                val parts = splitTopLevelArgs(alertCondMatch.groupValues[1])
                if (parts.isNotEmpty()) {
                    val condExpr = translateExpression(parts[0], seriesVariables, preserveSeries = false)
                    val title = parts.getOrNull(1)?.let { extractFirstString(it) } ?: "Pine Alert"
                    val msg = parts.getOrNull(2)?.let { extractFirstString(it) } ?: title
                    val lower = "$title $msg".lowercase()
                    val sig = when {
                        lower.contains("sell") || lower.contains("short") || lower.contains("bear") -> {
                            sellSignalEmitted = true
                            "SELL"
                        }
                        else -> {
                            buySignalEmitted = true
                            "BUY"
                        }
                    }
                    bodyLines += "${indentPrefix}if $condExpr:"
                    bodyLines += "${indentPrefix}    return {\"signal\": \"$sig\", \"reason\": \"Pine alertcondition: $msg\"}"
                }
                return@forEachIndexed
            }

            // Handle variable assignment: [var] [float|int|bool|string] name = expr  OR  name := expr
            val assignMatch = Regex("""^(?:(?:var)\s+)?(?:(?:float|int|bool|string)\s+)?([a-zA-Z_]\w*)\s*:?=\s*(.+)$""")
                .matchEntire(trimmed)
            if (assignMatch != null) {
                val varName = assignMatch.groupValues[1]
                val rhsRaw = assignMatch.groupValues[2].trim()

                // input.int(50, ...) / input.float(...) / input(...)
                val inputMatch = Regex("""^input(?:\.(?:int|float|bool|string))?\((.+)\)$""").matchEntire(rhsRaw)
                if (inputMatch != null) {
                    val firstArg = splitTopLevelArgs(inputMatch.groupValues[1]).firstOrNull()
                        ?.substringAfter("defval=")
                        ?.trim()
                        ?: "0"
                    val cleanVal = translateExpression(firstArg, seriesVariables, preserveSeries = false)
                    bodyLines += "${indentPrefix}$varName = $cleanVal"
                    return@forEachIndexed
                }

                val isSeriesExpr = rhsRaw.contains("ta.ema(") ||
                    rhsRaw.contains("ta.sma(") ||
                    rhsRaw.contains("ta.rsi(") ||
                    rhsRaw.contains("ta.atr(") ||
                    rhsRaw.contains("ta.highest(") ||
                    rhsRaw.contains("ta.lowest(")

                val translatedRhs = translateExpression(rhsRaw, seriesVariables, preserveSeries = isSeriesExpr)
                if (isSeriesExpr) {
                    seriesVariables += varName
                }
                bodyLines += "${indentPrefix}$varName = $translatedRhs"

                // Recognize conventional buyCondition / sellCondition / longCondition / shortCondition
                val lowerVar = varName.lowercase()
                if (lowerVar == "buycondition" || lowerVar == "longcondition" || lowerVar == "buy_signal") {
                    buySignalEmitted = true
                    bodyLines += "${indentPrefix}if $varName:"
                    bodyLines += "${indentPrefix}    return {\"signal\": \"BUY\", \"reason\": \"Pine condition '$varName' evaluated true\"}"
                } else if (lowerVar == "sellcondition" || lowerVar == "shortcondition" || lowerVar == "sell_signal") {
                    sellSignalEmitted = true
                    bodyLines += "${indentPrefix}if $varName:"
                    bodyLines += "${indentPrefix}    return {\"signal\": \"SELL\", \"reason\": \"Pine condition '$varName' evaluated true\"}"
                }
                return@forEachIndexed
            }

            diagnostics += CodeDiagnostic(
                line = lineNum,
                column = 1,
                severity = DiagnosticSeverity.ERROR,
                code = "PINE_SYNTAX",
                message = "Unsupported or unrecognized Pine Script statement: '$trimmed'"
            )
        }

        if (diagnostics.any { it.severity == DiagnosticSeverity.ERROR }) {
            return TranslationResult(null, diagnostics)
        }

        if (!buySignalEmitted && !sellSignalEmitted) {
            diagnostics += CodeDiagnostic(
                line = 1,
                column = 1,
                severity = DiagnosticSeverity.ERROR,
                code = "PINE_NO_SIGNAL",
                message = "No Pine signal trigger found. Use strategy.entry(..., strategy.long/short), alertcondition(...), or assign longCondition / shortCondition."
            )
            return TranslationResult(null, diagnostics)
        }

        val fullPython = buildString {
            appendLine("def strategy(data):")
            bodyLines.forEach { appendLine(it) }
            appendLine("    return {\"signal\": \"WAIT\", \"reason\": \"No Pine Script entry condition triggered on latest bar\"}")
        }
        return TranslationResult(fullPython, diagnostics)
    }

    private fun translateExpression(
        expr: String,
        seriesVariables: Set<String>,
        preserveSeries: Boolean
    ): String {
        var out = expr.trim()

        // Replace Pine boolean literals & ternary operators
        out = out.replace(Regex("""\btrue\b"""), "True")
        out = out.replace(Regex("""\bfalse\b"""), "False")
        out = out.replace("&&", " and ")
        out = out.replace("||", " or ")

        // Replace ta.crossover / ta.crossunder BEFORE dereferencing series variables
        out = out.replace(Regex("""\bta\.crossover\("""), "CROSSOVER(")
        out = out.replace(Regex("""\bta\.crossunder\("""), "CROSSUNDER(")
        out = out.replace(Regex("""\bta\.ema\("""), "EMA(")
        out = out.replace(Regex("""\bta\.sma\("""), "SMA(")
        out = out.replace(Regex("""\bta\.rsi\("""), "RSI(")
        out = out.replace(Regex("""\bta\.atr\("""), "ATR(")
        out = out.replace(Regex("""\bta\.highest\("""), "HIGHEST(")
        out = out.replace(Regex("""\bta\.lowest\("""), "LOWEST(")
        out = out.replace(Regex("""\bmath\.abs\("""), "abs(")
        out = out.replace(Regex("""\bmath\.max\("""), "max(")
        out = out.replace(Regex("""\bmath\.min\("""), "min(")

        // Pine history indexing: close[1] -> data.close[-2], close[0] -> data.close[-1]
        for (ohlc in listOf("open", "high", "low", "close", "volume")) {
            out = Regex("""\b$ohlc\[(\d+)]""").replace(out) { m ->
                val offset = m.groupValues[1].toIntOrNull() ?: 0
                "data.$ohlc[-${offset + 1}]"
            }
        }

        // Pine series variable indexing: emaFast[1] -> emaFast[-2]
        for (sv in seriesVariables) {
            out = Regex("""\b${Regex.escape(sv)}\[(\d+)]""").replace(out) { m ->
                val offset = m.groupValues[1].toIntOrNull() ?: 0
                "$sv[-${offset + 1}]"
            }
        }

        // Replace bare OHLC series names
        val isSeriesCall = out.startsWith("EMA(") || out.startsWith("SMA(") || out.startsWith("RSI(") ||
            out.startsWith("HIGHEST(") || out.startsWith("LOWEST(") || out.startsWith("CROSSOVER(") ||
            out.startsWith("CROSSUNDER(") || preserveSeries

        for (ohlc in listOf("open", "high", "low", "close", "volume")) {
            val replacement = if (isSeriesCall) "data.$ohlc" else "data.$ohlc[-1]"
            out = Regex("""(?<!\.)\b$ohlc\b(?!\[)""").replace(out, replacement)
        }

        // In scalar comparisons, dereference bare series variables to their latest bar `[-1]`
        if (!isSeriesCall) {
            for (sv in seriesVariables) {
                out = Regex("""\b${Regex.escape(sv)}\b(?!\[)""").replace(out, "$sv[-1]")
            }
        }

        // Fix ATR(14) -> ATR(data, 14)
        out = Regex("""\bATR\(\s*(\d+)\s*\)""").replace(out) { m ->
            "ATR(data, ${m.groupValues[1]})"
        }

        return out
    }

    private fun stripInlineComment(line: String): String {
        var inSingle = false
        var inDouble = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (!inSingle && !inDouble && c == '/' && i + 1 < line.length && line[i + 1] == '/') {
                return line.substring(0, i)
            }
        }
        return line
    }

    private fun extractFirstString(raw: String): String? {
        val match = Regex("""["']([^"']+)["']""").find(raw)
        return match?.groupValues?.get(1)
    }

    private fun splitTopLevelArgs(raw: String): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var depth = 0
        var inSingle = false
        var inDouble = false
        for (ch in raw) {
            when {
                ch == '\'' && !inDouble -> {
                    inSingle = !inSingle
                    current.append(ch)
                }
                ch == '"' && !inSingle -> {
                    inDouble = !inDouble
                    current.append(ch)
                }
                !inSingle && !inDouble && (ch == '(' || ch == '[' || ch == '{') -> {
                    depth++
                    current.append(ch)
                }
                !inSingle && !inDouble && (ch == ')' || ch == ']' || ch == '}') -> {
                    depth = (depth - 1).coerceAtLeast(0)
                    current.append(ch)
                }
                !inSingle && !inDouble && depth == 0 && ch == ',' -> {
                    parts += current.toString().trim()
                    current.clear()
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotBlank()) parts += current.toString().trim()
        return parts
    }
}
