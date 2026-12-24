package com.sidecandle.app.ui.customstrategy

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.TextRange
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.sidecandle.app.customstrategy.StrategyLanguage

data class CodeCompletionItem(
    val label: String,
    val snippet: String
)

/**
 * Syntax highlighter VisualTransformation for Python-style Strategy API and Pine Script v5 Compat.
 */
class StrategySyntaxVisualTransformation(
    private val language: StrategyLanguage,
    private val errorLines: Set<Int>
) : VisualTransformation {

    private val keywordColor = Color(0xFF7DD3FC)
    private val indicatorColor = BullishEmerald
    private val stringColor = GoldAmber
    private val numberColor = Color(0xFFC4B5FD)
    private val commentColor = Color(0xFF64748B)
    private val signalColor = DiagnosticCyan
    private val errorBgColor = BearishCrimson.copy(alpha = 0.16f)

    private val keywords = setOf(
        "class", "def", "import", "from", "as", "is", "if", "elif", "else", "while", "for", "in",
        "return", "and", "or", "not", "True", "False", "None", "pass", "break", "continue",
        "var", "true", "false", "indicator", "strategy", "input", "alertcondition", "Bot"
    )

    private val indicators = setOf(
        "EMA", "SMA", "RSI", "MACD", "ATR", "HIGHEST", "LOWEST", "CROSSOVER", "CROSSUNDER",
        "HEIKIN_ASHI", "BOLLINGER", "PREV_DAY_HIGH", "PREV_DAY_LOW", "SUPPORT", "RESISTANCE",
        "LIQUIDITY_SWEEP", "abs", "min", "max", "len", "round", "range", "int", "float", "str", "bool",
        "ta", "math", "ema", "sma", "rsi", "macd", "atr", "bollinger", "crossover", "crossunder",
        "on_init", "on_tick", "on_bar", "on_stop", "symbol_info", "get_candles", "get_tick",
        "buy", "sell", "close_all", "positions", "orders", "account", "log", "set_param", "get_param"
    )

    private val builtInObjects = setOf(
        "self", "indicators", "data", "bar", "tick", "close", "open", "high", "low", "volume"
    )

    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val builder = AnnotatedString.Builder(raw)

        // Highlight error lines background first
        if (errorLines.isNotEmpty()) {
            var lineNo = 1
            var lineStart = 0
            for (i in raw.indices) {
                if (raw[i] == '\n') {
                    if (lineNo in errorLines) {
                        builder.addStyle(SpanStyle(background = errorBgColor), lineStart, i)
                    }
                    lineNo++
                    lineStart = i + 1
                }
            }
            if (lineNo in errorLines && lineStart < raw.length) {
                builder.addStyle(SpanStyle(background = errorBgColor), lineStart, raw.length)
            }
        }

        // Token-by-token scan for accurate syntax coloring without overlapping string/comment conflicts
        var i = 0
        val n = raw.length
        while (i < n) {
            val c = raw[i]
            when {
                // Python # comment or Pine // comment
                c == '#' || (c == '/' && i + 1 < n && raw[i + 1] == '/') -> {
                    val start = i
                    while (i < n && raw[i] != '\n') i++
                    builder.addStyle(SpanStyle(color = commentColor), start, i)
                }
                // String literal (including f-strings)
                c == '"' || c == '\'' || ((c == 'f' || c == 'F') && i + 1 < n && (raw[i + 1] == '"' || raw[i + 1] == '\'')) -> {
                    val start = i
                    if (c == 'f' || c == 'F') i++
                    val quote = raw[i]
                    i++
                    while (i < n && raw[i] != '\n') {
                        if (raw[i] == '\\' && i + 1 < n) {
                            i += 2
                        } else if (raw[i] == quote) {
                            i++
                            break
                        } else {
                            i++
                        }
                    }
                    val lit = raw.substring(start, i)
                    val color = if (lit == "\"BUY\"" || lit == "'BUY'") {
                        BullishEmerald
                    } else if (lit == "\"SELL\"" || lit == "'SELL'") {
                        BearishCrimson
                    } else if (lit == "\"WAIT\"" || lit == "'WAIT'") {
                        signalColor
                    } else {
                        stringColor
                    }
                    builder.addStyle(SpanStyle(color = color), start, i)
                }
                // Number
                c.isDigit() -> {
                    val start = i
                    while (i < n && (raw[i].isDigit() || raw[i] == '.')) i++
                    builder.addStyle(SpanStyle(color = numberColor), start, i)
                }
                // Identifier / keyword / indicator
                c.isLetter() || c == '_' -> {
                    val start = i
                    while (i < n && (raw[i].isLetterOrDigit() || raw[i] == '_')) i++
                    val word = raw.substring(start, i)
                    when {
                        word in keywords -> builder.addStyle(
                            SpanStyle(color = keywordColor, fontWeight = FontWeight.SemiBold),
                            start,
                            i
                        )
                        word in indicators -> builder.addStyle(
                            SpanStyle(color = indicatorColor, fontWeight = FontWeight.SemiBold),
                            start,
                            i
                        )
                        word in builtInObjects ->
                            builder.addStyle(SpanStyle(color = signalColor), start, i)
                    }
                }
                else -> i++
            }
        }

        return TransformedText(builder.toAnnotatedString(), OffsetMapping.Identity)
    }
}

object CodeEditorHelpers {

    fun completionsFor(language: StrategyLanguage): List<CodeCompletionItem> = when (language) {
        StrategyLanguage.PYTHON_MT5_BOT -> listOf(
            CodeCompletionItem("self.buy()", "self.buy(self.symbol, lot=0.05, sl=price - sl_dist, tp=price + tp_dist)"),
            CodeCompletionItem("self.sell()", "self.sell(self.symbol, lot=0.05, sl=price + sl_dist, tp=price - tp_dist)"),
            CodeCompletionItem("self.close()", "self.close(position_id)"),
            CodeCompletionItem("self.close_all()", "self.close_all()"),
            CodeCompletionItem("self.get_candles", "self.get_candles(self.symbol, self.timeframe, 100)"),
            CodeCompletionItem("self.get_tick", "self.get_tick(self.symbol)"),
            CodeCompletionItem("self.symbol_info", "self.symbol_info(self.symbol)"),
            CodeCompletionItem("indicators.ema", "self.indicators.ema(candles, 20)"),
            CodeCompletionItem("indicators.sma", "self.indicators.sma(candles, 50)"),
            CodeCompletionItem("indicators.rsi", "self.indicators.rsi(candles, 14)"),
            CodeCompletionItem("indicators.macd", "self.indicators.macd(candles, 12, 26, 9)"),
            CodeCompletionItem("indicators.atr", "self.indicators.atr(candles, 14)"),
            CodeCompletionItem("indicators.bollinger", "self.indicators.bollinger(candles, 20, 2.0)"),
            CodeCompletionItem("indicators.heikin_ashi", "self.indicators.heikin_ashi(candles)"),
            CodeCompletionItem("crossover", "self.indicators.crossover(fast, slow)"),
            CodeCompletionItem("crossunder", "self.indicators.crossunder(fast, slow)"),
            CodeCompletionItem("self.positions()", "self.positions(self.symbol)"),
            CodeCompletionItem("self.orders()", "self.orders(self.symbol)"),
            CodeCompletionItem("self.account()", "self.account()"),
            CodeCompletionItem("self.log()", "self.log(\"Signal triggered\")"),
            CodeCompletionItem("self.set_param()", "self.set_param(\"lot_size\", 0.05)")
        )
        StrategyLanguage.PYTHON_API -> listOf(
            CodeCompletionItem("EMA(50)", "EMA(data.close, 50)"),
            CodeCompletionItem("EMA(200)", "EMA(data.close, 200)"),
            CodeCompletionItem("RSI(14)", "RSI(data.close, 14)"),
            CodeCompletionItem("MACD()", "MACD(data.close, 12, 26, 9)"),
            CodeCompletionItem("CROSSOVER", "CROSSOVER(a, b)"),
            CodeCompletionItem("CROSSUNDER", "CROSSUNDER(a, b)"),
            CodeCompletionItem("data.close[-1]", "data.close[-1]"),
            CodeCompletionItem("PREV_DAY_HIGH", "PREV_DAY_HIGH(data)"),
            CodeCompletionItem("PREV_DAY_LOW", "PREV_DAY_LOW(data)"),
            CodeCompletionItem("LIQUIDITY_SWEEP", "LIQUIDITY_SWEEP(data, 15)"),
            CodeCompletionItem("SUPPORT", "SUPPORT(data, 20)"),
            CodeCompletionItem("RESISTANCE", "RESISTANCE(data, 20)"),
            CodeCompletionItem("HEIKIN_ASHI", "HEIKIN_ASHI(data)"),
            CodeCompletionItem("ATR(14)", "ATR(data, 14)"),
            CodeCompletionItem("Return BUY", "return {\"signal\": \"BUY\", \"reason\": \"Condition met\"}"),
            CodeCompletionItem("Return SELL", "return {\"signal\": \"SELL\", \"reason\": \"Condition met\"}"),
            CodeCompletionItem("Return WAIT", "return {\"signal\": \"WAIT\", \"reason\": \"No setup\"}")
        )
        StrategyLanguage.PINE_COMPAT -> listOf(
            CodeCompletionItem("ta.ema", "ta.ema(close, 50)"),
            CodeCompletionItem("ta.sma", "ta.sma(close, 20)"),
            CodeCompletionItem("ta.rsi", "ta.rsi(close, 14)"),
            CodeCompletionItem("ta.macd", "[macdLine, sigLine, histLine] = ta.macd(close, 12, 26, 9)"),
            CodeCompletionItem("ta.crossover", "ta.crossover(emaFast, emaSlow)"),
            CodeCompletionItem("ta.crossunder", "ta.crossunder(emaFast, emaSlow)"),
            CodeCompletionItem("ta.atr", "ta.atr(14)"),
            CodeCompletionItem("strategy.long", "strategy.entry(\"Long\", strategy.long)"),
            CodeCompletionItem("strategy.short", "strategy.entry(\"Short\", strategy.short)"),
            CodeCompletionItem("alertcondition", "alertcondition(longCondition, \"BUY\", \"Signal triggered\")")
        )
    }

    private val MT5_SELF_MEMBERS = listOf(
        CodeCompletionItem("self.buy(...)", "self.buy(self.symbol, lot=0.05, sl=price - sl_dist, tp=price + tp_dist)"),
        CodeCompletionItem("self.sell(...)", "self.sell(self.symbol, lot=0.05, sl=price + sl_dist, tp=price - tp_dist)"),
        CodeCompletionItem("self.close(id)", "self.close(position_id)"),
        CodeCompletionItem("self.close_all()", "self.close_all()"),
        CodeCompletionItem("self.get_candles(...)", "self.get_candles(self.symbol, self.timeframe, 100)"),
        CodeCompletionItem("self.get_tick(...)", "self.get_tick(self.symbol)"),
        CodeCompletionItem("self.symbol_info(...)", "self.symbol_info(self.symbol)"),
        CodeCompletionItem("self.positions()", "self.positions(self.symbol)"),
        CodeCompletionItem("self.orders()", "self.orders(self.symbol)"),
        CodeCompletionItem("self.account()", "self.account()"),
        CodeCompletionItem("self.log(...)", "self.log(\"Message\")"),
        CodeCompletionItem("self.set_param(...)", "self.set_param(\"lot_size\", 0.05)"),
        CodeCompletionItem("self.get_param(...)", "self.get_param(\"lot_size\", 0.05)"),
        CodeCompletionItem("self.indicators.", "self.indicators.")
    )

    private val MT5_INDICATOR_MEMBERS = listOf(
        CodeCompletionItem("ema(candles, 20)", "self.indicators.ema(candles, 20)"),
        CodeCompletionItem("sma(candles, 50)", "self.indicators.sma(candles, 50)"),
        CodeCompletionItem("rsi(candles, 14)", "self.indicators.rsi(candles, 14)"),
        CodeCompletionItem("macd(candles, 12, 26, 9)", "self.indicators.macd(candles, 12, 26, 9)"),
        CodeCompletionItem("atr(candles, 14)", "self.indicators.atr(candles, 14)"),
        CodeCompletionItem("bollinger(candles, 20, 2.0)", "self.indicators.bollinger(candles, 20, 2.0)"),
        CodeCompletionItem("heikin_ashi(candles)", "self.indicators.heikin_ashi(candles)"),
        CodeCompletionItem("crossover(fast, slow)", "self.indicators.crossover(fast, slow)"),
        CodeCompletionItem("crossunder(fast, slow)", "self.indicators.crossunder(fast, slow)")
    )

    /**
     * Returns contextual MT5 Bot API autocomplete suggestions when the cursor is right after
     * `self.` or `self.indicators.` (including partial member prefixes like `self.bu` or `self.indicators.rs`).
     */
    fun contextualSuggestions(
        current: TextFieldValue,
        language: StrategyLanguage
    ): Pair<String, List<CodeCompletionItem>> {
        if (language != StrategyLanguage.PYTHON_MT5_BOT) return "" to emptyList()
        val cursor = current.selection.start.coerceIn(0, current.text.length)
        if (cursor == 0 || current.selection.start != current.selection.end) return "" to emptyList()
        val lineStart = current.text.lastIndexOf('\n', cursor - 1).let { if (it < 0) 0 else it + 1 }
        val beforeCursor = current.text.substring(lineStart, cursor)
        val token = beforeCursor.takeLastWhile { it.isLetterOrDigit() || it == '_' || it == '.' }
        return when {
            token.startsWith("self.indicators.") -> {
                val partial = token.removePrefix("self.indicators.").lowercase()
                token to MT5_INDICATOR_MEMBERS.filter {
                    partial.isEmpty() || it.label.lowercase().startsWith(partial)
                }
            }
            token.startsWith("self.") -> {
                val partial = token.removePrefix("self.").lowercase()
                token to MT5_SELF_MEMBERS.filter {
                    partial.isEmpty() || it.snippet.removePrefix("self.").lowercase().startsWith(partial)
                }
            }
            else -> "" to emptyList()
        }
    }

    fun applyContextualCompletion(
        current: TextFieldValue,
        matchedPrefix: String,
        snippet: String
    ): TextFieldValue {
        val cursor = current.selection.start.coerceIn(0, current.text.length)
        val replaceStart = (cursor - matchedPrefix.length).coerceAtLeast(0)
        val newText = current.text.substring(0, replaceStart) + snippet + current.text.substring(cursor)
        val newCursor = replaceStart + snippet.length
        return current.copy(text = newText, selection = TextRange(newCursor))
    }

    /**
     * Moves editor cursor to the start of a 1-indexed line number (used when tapping an error diagnostic).
     */
    fun jumpToLine(current: TextFieldValue, targetLine: Int): TextFieldValue {
        val text = current.text
        if (targetLine <= 1) return current.copy(selection = TextRange(0))
        var line = 1
        var idx = 0
        while (idx < text.length && line < targetLine) {
            if (text[idx] == '\n') line++
            idx++
        }
        return current.copy(selection = TextRange(idx.coerceIn(0, text.length)))
    }

    /**
     * Applies smart Python/Pine auto-indentation when the user inserts a newline.
     */
    fun applyAutoIndentIfNewlineInserted(
        previous: TextFieldValue,
        incoming: TextFieldValue
    ): TextFieldValue {
        if (incoming.text.length != previous.text.length + 1) return incoming
        val cursor = incoming.selection.start
        if (cursor <= 0 || cursor > incoming.text.length) return incoming
        if (incoming.text[cursor - 1] != '\n') return incoming

        // Extract previous line before the newly inserted '\n'
        val lineStart = incoming.text.lastIndexOf('\n', cursor - 2).let { if (it < 0) 0 else it + 1 }
        val prevLine = incoming.text.substring(lineStart, cursor - 1)
        val leadingSpaces = prevLine.takeWhile { it == ' ' || it == '\t' }.replace("\t", "    ")
        val trimmed = prevLine.trimEnd()
        val extraIndent = if (trimmed.endsWith(":")) "    " else ""
        val indentToInsert = leadingSpaces + extraIndent
        if (indentToInsert.isEmpty()) return incoming

        val newText = incoming.text.substring(0, cursor) + indentToInsert + incoming.text.substring(cursor)
        val newCursor = cursor + indentToInsert.length
        return incoming.copy(
            text = newText,
            selection = TextRange(newCursor)
        )
    }

    fun insertSnippetAtCursor(current: TextFieldValue, snippet: String): TextFieldValue {
        val start = current.selection.min.coerceIn(0, current.text.length)
        val end = current.selection.max.coerceIn(start, current.text.length)
        val newText = current.text.substring(0, start) + snippet + current.text.substring(end)
        val newCursor = start + snippet.length
        return current.copy(text = newText, selection = TextRange(newCursor))
    }
}
