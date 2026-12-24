package com.sidecandle.app.customstrategy

import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round

/**
 * Pure-Kotlin, zero-reflection, deterministic sandboxed strategy scripting engine.
 *
 * Security & Compliance:
 * - Zero Dynamic Code Loading (.dex/.jar/.so) — strictly Play Policy compliant.
 * - Zero file, network, reflection, process, or Android OS access.
 * - Enforces hard instruction count, recursion depth, memory allocation, and wall-clock timeout limits.
 * - Designed to execute inside the isolated `:strategy_sandbox` process as well as pure-JVM unit tests.
 */
object SandboxedScriptEngine {

    private val BANNED_SECURITY_PATTERNS = listOf(
        Regex("""\bimport\s+""") to "Module imports are prohibited inside the strategy sandbox.",
        Regex("""\bfrom\s+\w+\s+import\b""") to "Module imports are prohibited inside the strategy sandbox.",
        Regex("""\b(exec|eval|compile|__import__|getattr|setattr|globals|locals|open)\s*\(""") to "System/reflection/file built-ins are prohibited.",
        Regex("""\b(os|sys|subprocess|socket|urllib|http|requests|shutil|pathlib|java|android|Runtime|ProcessBuilder)\.""") to "OS, network, and file-system access are prohibited."
    )

    fun validate(
        code: String,
        language: StrategyLanguage
    ): StrategyValidationResult {
        if (language == StrategyLanguage.PYTHON_MT5_BOT) {
            return Mt5BotSandboxEngine.validate(code)
        }
        if (code.isBlank()) {
            return StrategyValidationResult(
                isValid = false,
                language = language,
                diagnostics = listOf(
                    CodeDiagnostic(1, 1, DiagnosticSeverity.ERROR, "EMPTY", "Strategy code cannot be empty.")
                ),
                summary = "Validation failed: code is empty."
            )
        }

        val diagnostics = mutableListOf<CodeDiagnostic>()
        val effectiveCode: String

        if (language == StrategyLanguage.PINE_COMPAT) {
            val translated = PineScriptCompatTranslator.translate(code)
            diagnostics += translated.diagnostics
            if (translated.hasErrors || translated.pythonCode == null) {
                return StrategyValidationResult(
                    isValid = false,
                    language = language,
                    diagnostics = diagnostics,
                    summary = "${diagnostics.count { it.severity == DiagnosticSeverity.ERROR }} Pine compatibility error(s) found."
                )
            }
            effectiveCode = translated.pythonCode
        } else {
            effectiveCode = code
        }

        // Security scan
        val lines = effectiveCode.replace("\r\n", "\n").split("\n")
        lines.forEachIndexed { idx, line ->
            val stripped = stripHashComment(line)
            for ((regex, msg) in BANNED_SECURITY_PATTERNS) {
                val m = regex.find(stripped)
                if (m != null) {
                    diagnostics += CodeDiagnostic(
                        line = idx + 1,
                        column = m.range.first + 1,
                        severity = DiagnosticSeverity.ERROR,
                        code = "SECURITY_BLOCK",
                        message = msg
                    )
                }
            }
        }
        if (diagnostics.any { it.severity == DiagnosticSeverity.ERROR }) {
            return StrategyValidationResult(
                isValid = false,
                language = language,
                diagnostics = diagnostics,
                summary = "Blocked by sandbox security validator."
            )
        }

        return try {
            val tokens = Lexer(effectiveCode).tokenize()
            val program = Parser(tokens).parseProgram()
            val hasStrategyFn = program.statements.any { it is Stmt.FuncDef && it.name == "strategy" }
            if (!hasStrategyFn) {
                diagnostics += CodeDiagnostic(
                    line = 1,
                    column = 1,
                    severity = DiagnosticSeverity.ERROR,
                    code = "MISSING_ENTRY",
                    message = "Entry function 'def strategy(data):' is required."
                )
                StrategyValidationResult(
                    isValid = false,
                    language = language,
                    diagnostics = diagnostics,
                    summary = "Missing required 'def strategy(data):' function."
                )
            } else {
                val warnCount = diagnostics.count { it.severity == DiagnosticSeverity.WARNING }
                StrategyValidationResult(
                    isValid = true,
                    language = language,
                    diagnostics = diagnostics,
                    summary = if (warnCount > 0) {
                        "Compiled cleanly with $warnCount compatibility notice(s)."
                    } else {
                        "Compiled & validated successfully. Ready for backtesting and sandboxed execution."
                    },
                    effectivePythonCode = effectiveCode
                )
            }
        } catch (ex: ScriptCompileException) {
            diagnostics += CodeDiagnostic(
                line = ex.line,
                column = ex.column,
                severity = DiagnosticSeverity.ERROR,
                code = ex.code,
                message = ex.message ?: "Syntax error"
            )
            StrategyValidationResult(
                isValid = false,
                language = language,
                diagnostics = diagnostics,
                summary = "Line ${ex.line}: ${ex.message}"
            )
        }
    }

    fun executeSingleBar(
        code: String,
        language: StrategyLanguage,
        symbol: String,
        timeframe: String,
        candles: List<OhlcvCandle>,
        limits: SandboxExecutionLimits = SandboxExecutionLimits()
    ): SandboxExecutionResult {
        val startMs = System.currentTimeMillis()
        if (candles.isEmpty()) {
            return SandboxExecutionResult(
                success = false,
                errorCode = "NO_DATA",
                errorMessage = "No market candles available to evaluate strategy.",
                durationMs = System.currentTimeMillis() - startMs
            )
        }

        val validation = validate(code, language)
        if (!validation.isValid || validation.effectivePythonCode == null) {
            return SandboxExecutionResult(
                success = false,
                errorCode = "COMPILE_ERROR",
                errorMessage = validation.summary,
                diagnostics = validation.diagnostics,
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        }

        return try {
            val tokens = Lexer(validation.effectivePythonCode).tokenize()
            val program = Parser(tokens).parseProgram()
            executeCompiledProgram(
                program = program,
                symbol = symbol,
                timeframe = timeframe,
                candles = candles,
                limits = limits,
                startMs = startMs
            )
        } catch (ex: ScriptCompileException) {
            SandboxExecutionResult(
                success = false,
                errorCode = ex.code,
                errorMessage = "Line ${ex.line}: ${ex.message}",
                diagnostics = listOf(CodeDiagnostic(ex.line, ex.column, DiagnosticSeverity.ERROR, ex.code, ex.message ?: "Syntax error")),
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        } catch (ex: SandboxLimitException) {
            SandboxExecutionResult(
                success = false,
                errorCode = ex.code,
                errorMessage = ex.message ?: "Sandbox limit exceeded",
                instructionsExecuted = ex.instructionsExecuted,
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        } catch (ex: ScriptRuntimeException) {
            SandboxExecutionResult(
                success = false,
                errorCode = ex.code,
                errorMessage = "Runtime error (line ${ex.line}): ${ex.message}",
                diagnostics = listOf(CodeDiagnostic(ex.line, 1, DiagnosticSeverity.ERROR, ex.code, ex.message ?: "Runtime error")),
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        } catch (ex: Throwable) {
            SandboxExecutionResult(
                success = false,
                errorCode = "SANDBOX_CRASH",
                errorMessage = "Unexpected sandbox fault: ${ex.message ?: ex.javaClass.simpleName}",
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        }
    }

    internal fun compileProgram(code: String, language: StrategyLanguage): Pair<StrategyValidationResult, Program?> {
        val validation = validate(code, language)
        if (!validation.isValid || validation.effectivePythonCode == null) {
            return validation to null
        }
        val tokens = Lexer(validation.effectivePythonCode).tokenize()
        val program = Parser(tokens).parseProgram()
        return validation to program
    }

    internal fun executeCompiledProgram(
        program: Program,
        symbol: String,
        timeframe: String,
        candles: List<OhlcvCandle>,
        limits: SandboxExecutionLimits,
        startMs: Long = System.currentTimeMillis()
    ): SandboxExecutionResult {
        val interpreter = Interpreter(
            candles = candles,
            symbol = symbol,
            timeframe = timeframe,
            limits = limits,
            deadlineMs = startMs + limits.timeoutMs.coerceAtLeast(100L)
        )
        return try {
            val resultValue = interpreter.runProgram(program)
            val durationMs = (System.currentTimeMillis() - startMs).coerceAtLeast(0L)
            val output = validateAndExtractOutput(
                value = resultValue,
                candles = candles,
                instructions = interpreter.instructionsExecuted,
                durationMs = durationMs
            )
            SandboxExecutionResult(
                success = true,
                output = output,
                instructionsExecuted = interpreter.instructionsExecuted,
                durationMs = durationMs
            )
        } catch (ex: SandboxLimitException) {
            SandboxExecutionResult(
                success = false,
                errorCode = ex.code,
                errorMessage = ex.message ?: "Sandbox limit exceeded",
                instructionsExecuted = interpreter.instructionsExecuted,
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        } catch (ex: ScriptRuntimeException) {
            SandboxExecutionResult(
                success = false,
                errorCode = ex.code,
                errorMessage = "Runtime error (line ${ex.line}): ${ex.message}",
                diagnostics = listOf(CodeDiagnostic(ex.line, 1, DiagnosticSeverity.ERROR, ex.code, ex.message ?: "Runtime error")),
                instructionsExecuted = interpreter.instructionsExecuted,
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        }
    }

    private fun validateAndExtractOutput(
        value: SVal,
        candles: List<OhlcvCandle>,
        instructions: Int,
        durationMs: Long
    ): StrategySignalOutput {
        if (value !is SVal.Dict) {
            throw ScriptRuntimeException(
                line = 1,
                code = "INVALID_RETURN",
                message = "strategy(data) must return a dict like {\"signal\": \"BUY\", \"reason\": \"...\"}."
            )
        }
        val rawSignal = (value.entries["signal"] as? SVal.Str)?.value?.trim()?.uppercase(Locale.US)
            ?: throw ScriptRuntimeException(
                line = 1,
                code = "MISSING_SIGNAL",
                message = "Return dict must contain string key 'signal' ('BUY', 'SELL', or 'WAIT')."
            )
        val normalizedSignal = when (rawSignal) {
            "BUY", "LONG" -> "BUY"
            "SELL", "SHORT" -> "SELL"
            "WAIT", "HOLD", "NONE" -> "WAIT"
            else -> throw ScriptRuntimeException(
                line = 1,
                code = "INVALID_SIGNAL",
                message = "Invalid signal '$rawSignal'. Allowed values: BUY, SELL, WAIT."
            )
        }
        val reason = (value.entries["reason"] as? SVal.Str)?.value?.trim()?.take(400)
            ?.ifBlank { "Condition evaluated to $normalizedSignal" }
            ?: "Condition evaluated to $normalizedSignal"

        val inferredCondition = when {
            normalizedSignal == "BUY" -> "Bullish"
            normalizedSignal == "SELL" -> "Bearish"
            candles.size >= 2 && candles.last().close > candles[candles.size - 2].close -> "Bullish Drift"
            candles.size >= 2 && candles.last().close < candles[candles.size - 2].close -> "Bearish Drift"
            else -> "Neutral"
        }

        val marketCondition = (value.entries["market_condition"] as? SVal.Str)?.value?.trim()?.take(80)
            ?.ifBlank { inferredCondition } ?: inferredCondition

        val checking = (value.entries["checking"] as? SVal.Str)?.value?.trim()?.take(180)
            ?.ifBlank { null }
            ?: when (normalizedSignal) {
                "BUY" -> "BUY setup confirmed on latest bar"
                "SELL" -> "SELL setup confirmed on latest bar"
                else -> "Scanning indicators & price action on latest bar"
            }

        val nextStep = (value.entries["next_step"] as? SVal.Str)?.value?.trim()?.take(180)
            ?.ifBlank { null }
            ?: when (normalizedSignal) {
                "BUY" -> "Dispatch BUY alert & verify execution mode / Risk Manager"
                "SELL" -> "Dispatch SELL alert & verify execution mode / Risk Manager"
                else -> "Wait for next candle close and re-evaluate conditions"
            }

        val suggestedSl = (value.entries["stop_loss"] as? SVal.Num)?.value?.takeIf { it.isFinite() && it > 0.0 }
        val suggestedTp = (value.entries["take_profit"] as? SVal.Num)?.value?.takeIf { it.isFinite() && it > 0.0 }

        return StrategySignalOutput(
            signal = normalizedSignal,
            reason = reason,
            marketCondition = marketCondition,
            checking = checking,
            nextStep = nextStep,
            suggestedStopLoss = suggestedSl,
            suggestedTakeProfit = suggestedTp,
            instructionsExecuted = instructions,
            durationMs = durationMs
        )
    }

    private fun stripHashComment(line: String): String {
        var inSingle = false
        var inDouble = false
        for (i in line.indices) {
            val c = line[i]
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (!inSingle && !inDouble && c == '#') return line.substring(0, i)
        }
        return line
    }

    // ==================== Exceptions ====================

    private class ScriptCompileException(val line: Int, val column: Int, val code: String, message: String) : Exception(message)
    private class ScriptRuntimeException(val line: Int, val code: String, message: String) : Exception(message)
    private class SandboxLimitException(val code: String, val instructionsExecuted: Int, message: String) : Exception(message)
    private class ReturnSignal(val value: SVal) : RuntimeException(null, null, false, false)
    private object BreakSignal : RuntimeException(null, null, false, false)
    private object ContinueSignal : RuntimeException(null, null, false, false)

    // ==================== Lexer ====================

    private enum class TokType {
        IDENT, NUMBER, STRING,
        DEF, IF, ELIF, ELSE, WHILE, FOR, IN, RETURN, AND, OR, NOT, TRUE, FALSE, NONE, PASS, BREAK, CONTINUE,
        PLUS, MINUS, STAR, SLASH, PERCENT,
        EQ, EQEQ, NEQ, LT, LTE, GT, GTE, PLUSEQ, MINUSEQ,
        LPAREN, RPAREN, LBRACKET, RBRACKET, LBRACE, RBRACE, COMMA, COLON, DOT,
        NEWLINE, INDENT, DEDENT, EOF
    }

    private data class Token(val type: TokType, val text: String, val line: Int, val column: Int)

    private class Lexer(private val source: String) {
        private val keywords = mapOf(
            "def" to TokType.DEF,
            "if" to TokType.IF,
            "elif" to TokType.ELIF,
            "else" to TokType.ELSE,
            "while" to TokType.WHILE,
            "for" to TokType.FOR,
            "in" to TokType.IN,
            "return" to TokType.RETURN,
            "and" to TokType.AND,
            "or" to TokType.OR,
            "not" to TokType.NOT,
            "True" to TokType.TRUE,
            "False" to TokType.FALSE,
            "None" to TokType.NONE,
            "pass" to TokType.PASS,
            "break" to TokType.BREAK,
            "continue" to TokType.CONTINUE
        )

        fun tokenize(): List<Token> {
            val tokens = mutableListOf<Token>()
            val indentStack = ArrayDeque<Int>().apply { addLast(0) }
            val lines = source.replace("\r\n", "\n").split("\n")
            var bracketDepth = 0

            for (lineIndex in lines.indices) {
                val rawLine = lines[lineIndex]
                val lineNum = lineIndex + 1

                // Measure leading indentation (tabs expanded to 4 spaces)
                var idx = 0
                var indent = 0
                while (idx < rawLine.length) {
                    when (rawLine[idx]) {
                        ' ' -> { indent++; idx++ }
                        '\t' -> { indent += 4; idx++ }
                        else -> break
                    }
                }

                // Skip blank and comment-only lines
                if (idx >= rawLine.length || rawLine[idx] == '#') continue

                // Indentation transitions apply only at bracketDepth == 0
                if (bracketDepth == 0) {
                    val currentIndent = indentStack.last()
                    if (indent > currentIndent) {
                        indentStack.addLast(indent)
                        tokens += Token(TokType.INDENT, "", lineNum, 1)
                    } else if (indent < currentIndent) {
                        while (indentStack.size > 1 && indent < indentStack.last()) {
                            indentStack.removeLast()
                            tokens += Token(TokType.DEDENT, "", lineNum, 1)
                        }
                        if (indent != indentStack.last()) {
                            throw ScriptCompileException(lineNum, 1, "INDENT_ERROR", "Inconsistent indentation level.")
                        }
                    }
                }

                // Lex tokens on this line
                while (idx < rawLine.length) {
                    val c = rawLine[idx]
                    val col = idx + 1
                    when {
                        c == ' ' || c == '\t' -> idx++
                        c == '#' -> break
                        c == '(' -> { bracketDepth++; tokens += Token(TokType.LPAREN, "(", lineNum, col); idx++ }
                        c == ')' -> { bracketDepth = (bracketDepth - 1).coerceAtLeast(0); tokens += Token(TokType.RPAREN, ")", lineNum, col); idx++ }
                        c == '[' -> { bracketDepth++; tokens += Token(TokType.LBRACKET, "[", lineNum, col); idx++ }
                        c == ']' -> { bracketDepth = (bracketDepth - 1).coerceAtLeast(0); tokens += Token(TokType.RBRACKET, "]", lineNum, col); idx++ }
                        c == '{' -> { bracketDepth++; tokens += Token(TokType.LBRACE, "{", lineNum, col); idx++ }
                        c == '}' -> { bracketDepth = (bracketDepth - 1).coerceAtLeast(0); tokens += Token(TokType.RBRACE, "}", lineNum, col); idx++ }
                        c == ',' -> { tokens += Token(TokType.COMMA, ",", lineNum, col); idx++ }
                        c == ':' -> { tokens += Token(TokType.COLON, ":", lineNum, col); idx++ }
                        c == '.' -> { tokens += Token(TokType.DOT, ".", lineNum, col); idx++ }
                        c == '*' -> { tokens += Token(TokType.STAR, "*", lineNum, col); idx++ }
                        c == '/' -> { tokens += Token(TokType.SLASH, "/", lineNum, col); idx++ }
                        c == '%' -> { tokens += Token(TokType.PERCENT, "%", lineNum, col); idx++ }
                        c == '+' -> {
                            if (idx + 1 < rawLine.length && rawLine[idx + 1] == '=') {
                                tokens += Token(TokType.PLUSEQ, "+=", lineNum, col); idx += 2
                            } else {
                                tokens += Token(TokType.PLUS, "+", lineNum, col); idx++
                            }
                        }
                        c == '-' -> {
                            if (idx + 1 < rawLine.length && rawLine[idx + 1] == '=') {
                                tokens += Token(TokType.MINUSEQ, "-=", lineNum, col); idx += 2
                            } else {
                                tokens += Token(TokType.MINUS, "-", lineNum, col); idx++
                            }
                        }
                        c == '=' -> {
                            if (idx + 1 < rawLine.length && rawLine[idx + 1] == '=') {
                                tokens += Token(TokType.EQEQ, "==", lineNum, col); idx += 2
                            } else {
                                tokens += Token(TokType.EQ, "=", lineNum, col); idx++
                            }
                        }
                        c == '!' -> {
                            if (idx + 1 < rawLine.length && rawLine[idx + 1] == '=') {
                                tokens += Token(TokType.NEQ, "!=", lineNum, col); idx += 2
                            } else {
                                throw ScriptCompileException(lineNum, col, "UNEXPECTED_CHAR", "Unexpected '!' (use 'not' or '!=').")
                            }
                        }
                        c == '<' -> {
                            if (idx + 1 < rawLine.length && rawLine[idx + 1] == '=') {
                                tokens += Token(TokType.LTE, "<=", lineNum, col); idx += 2
                            } else {
                                tokens += Token(TokType.LT, "<", lineNum, col); idx++
                            }
                        }
                        c == '>' -> {
                            if (idx + 1 < rawLine.length && rawLine[idx + 1] == '=') {
                                tokens += Token(TokType.GTE, ">=", lineNum, col); idx += 2
                            } else {
                                tokens += Token(TokType.GT, ">", lineNum, col); idx++
                            }
                        }
                        c == '"' || c == '\'' -> {
                            val quote = c
                            idx++
                            val sb = StringBuilder()
                            var closed = false
                            while (idx < rawLine.length) {
                                val ch = rawLine[idx]
                                if (ch == '\\' && idx + 1 < rawLine.length) {
                                    when (rawLine[idx + 1]) {
                                        'n' -> sb.append('\n')
                                        't' -> sb.append('\t')
                                        '\\' -> sb.append('\\')
                                        '"' -> sb.append('"')
                                        '\'' -> sb.append('\'')
                                        else -> sb.append(rawLine[idx + 1])
                                    }
                                    idx += 2
                                } else if (ch == quote) {
                                    closed = true
                                    idx++
                                    break
                                } else {
                                    sb.append(ch)
                                    idx++
                                }
                            }
                            if (!closed) {
                                throw ScriptCompileException(lineNum, col, "UNTERMINATED_STRING", "Unterminated string literal.")
                            }
                            tokens += Token(TokType.STRING, sb.toString(), lineNum, col)
                        }
                        c.isDigit() -> {
                            val start = idx
                            var dotSeen = false
                            while (idx < rawLine.length) {
                                val ch = rawLine[idx]
                                if (ch.isDigit()) idx++
                                else if (ch == '.' && !dotSeen) { dotSeen = true; idx++ }
                                else break
                            }
                            tokens += Token(TokType.NUMBER, rawLine.substring(start, idx), lineNum, col)
                        }
                        c.isLetter() || c == '_' -> {
                            val start = idx
                            while (idx < rawLine.length && (rawLine[idx].isLetterOrDigit() || rawLine[idx] == '_')) {
                                idx++
                            }
                            val word = rawLine.substring(start, idx)
                            val type = keywords[word] ?: TokType.IDENT
                            tokens += Token(type, word, lineNum, col)
                        }
                        else -> throw ScriptCompileException(lineNum, col, "UNEXPECTED_CHAR", "Unexpected character '$c'.")
                    }
                }

                if (bracketDepth == 0) {
                    tokens += Token(TokType.NEWLINE, "\n", lineNum, rawLine.length + 1)
                }
            }

            if (bracketDepth > 0) {
                throw ScriptCompileException(lines.size.coerceAtLeast(1), 1, "UNCLOSED_BRACKET", "Unclosed parenthesis, bracket, or brace.")
            }

            while (indentStack.size > 1) {
                indentStack.removeLast()
                tokens += Token(TokType.DEDENT, "", lines.size.coerceAtLeast(1), 1)
            }
            tokens += Token(TokType.EOF, "", lines.size.coerceAtLeast(1), 1)
            return tokens
        }
    }

    // ==================== AST ====================

    internal data class Program(val statements: List<Stmt>)

    internal sealed class Stmt(val line: Int) {
        class FuncDef(line: Int, val name: String, val params: List<String>, val body: List<Stmt>) : Stmt(line)
        class Assign(line: Int, val name: String, val op: String, val value: Expr) : Stmt(line)
        class IfStmt(
            line: Int,
            val branches: List<Pair<Expr, List<Stmt>>>,
            val elseBody: List<Stmt>
        ) : Stmt(line)
        class WhileStmt(line: Int, val condition: Expr, val body: List<Stmt>) : Stmt(line)
        class ForRangeStmt(line: Int, val varName: String, val iterable: Expr, val body: List<Stmt>) : Stmt(line)
        class ReturnStmt(line: Int, val expr: Expr?) : Stmt(line)
        class ExprStmt(line: Int, val expr: Expr) : Stmt(line)
        class PassStmt(line: Int) : Stmt(line)
        class BreakStmt(line: Int) : Stmt(line)
        class ContinueStmt(line: Int) : Stmt(line)
    }

    internal sealed class Expr(val line: Int) {
        class NumberLit(line: Int, val value: Double) : Expr(line)
        class StringLit(line: Int, val value: String) : Expr(line)
        class BoolLit(line: Int, val value: Boolean) : Expr(line)
        class NoneLit(line: Int) : Expr(line)
        class VarRef(line: Int, val name: String) : Expr(line)
        class ListLit(line: Int, val elements: List<Expr>) : Expr(line)
        class DictLit(line: Int, val pairs: List<Pair<Expr, Expr>>) : Expr(line)
        class Unary(line: Int, val op: String, val operand: Expr) : Expr(line)
        class Binary(line: Int, val op: String, val left: Expr, val right: Expr) : Expr(line)
        class Call(line: Int, val target: Expr, val args: List<Expr>) : Expr(line)
        class Index(line: Int, val target: Expr, val index: Expr) : Expr(line)
        class Member(line: Int, val target: Expr, val member: String) : Expr(line)
    }

    // ==================== Parser ====================

    private class Parser(private val tokens: List<Token>) {
        private var pos = 0

        fun parseProgram(): Program {
            val stmts = mutableListOf<Stmt>()
            skipNewlines()
            while (!isAtEnd()) {
                stmts += parseStatement()
                skipNewlines()
            }
            return Program(stmts)
        }

        private fun parseStatement(): Stmt {
            return when (peek().type) {
                TokType.DEF -> parseFuncDef()
                TokType.IF -> parseIf()
                TokType.WHILE -> parseWhile()
                TokType.FOR -> parseFor()
                TokType.RETURN -> parseReturn()
                TokType.PASS -> { val t = advance(); expectEndOfSimpleStmt(); Stmt.PassStmt(t.line) }
                TokType.BREAK -> { val t = advance(); expectEndOfSimpleStmt(); Stmt.BreakStmt(t.line) }
                TokType.CONTINUE -> { val t = advance(); expectEndOfSimpleStmt(); Stmt.ContinueStmt(t.line) }
                else -> parseSimpleStatement()
            }
        }

        private fun parseFuncDef(): Stmt.FuncDef {
            val defTok = consume(TokType.DEF, "Expected 'def'.")
            val nameTok = consume(TokType.IDENT, "Expected function name after 'def'.")
            consume(TokType.LPAREN, "Expected '(' after function name.")
            val params = mutableListOf<String>()
            if (peek().type != TokType.RPAREN) {
                do {
                    params += consume(TokType.IDENT, "Expected parameter name.").text
                } while (match(TokType.COMMA))
            }
            consume(TokType.RPAREN, "Expected ')' after parameter list.")
            consume(TokType.COLON, "Expected ':' after function header.")
            val body = parseBlock()
            return Stmt.FuncDef(defTok.line, nameTok.text, params, body)
        }

        private fun parseIf(): Stmt.IfStmt {
            val ifTok = consume(TokType.IF, "Expected 'if'.")
            val branches = mutableListOf<Pair<Expr, List<Stmt>>>()
            val firstCond = parseExpression()
            consume(TokType.COLON, "Expected ':' after if condition.")
            branches += firstCond to parseBlock()

            while (match(TokType.ELIF)) {
                val cond = parseExpression()
                consume(TokType.COLON, "Expected ':' after elif condition.")
                branches += cond to parseBlock()
            }

            val elseBody = if (match(TokType.ELSE)) {
                consume(TokType.COLON, "Expected ':' after else.")
                parseBlock()
            } else {
                emptyList()
            }
            return Stmt.IfStmt(ifTok.line, branches, elseBody)
        }

        private fun parseWhile(): Stmt.WhileStmt {
            val tok = consume(TokType.WHILE, "Expected 'while'.")
            val cond = parseExpression()
            consume(TokType.COLON, "Expected ':' after while condition.")
            val body = parseBlock()
            return Stmt.WhileStmt(tok.line, cond, body)
        }

        private fun parseFor(): Stmt.ForRangeStmt {
            val tok = consume(TokType.FOR, "Expected 'for'.")
            val varName = consume(TokType.IDENT, "Expected loop variable name.").text
            consume(TokType.IN, "Expected 'in' in for loop.")
            val iterable = parseExpression()
            consume(TokType.COLON, "Expected ':' after for header.")
            val body = parseBlock()
            return Stmt.ForRangeStmt(tok.line, varName, iterable, body)
        }

        private fun parseReturn(): Stmt.ReturnStmt {
            val tok = consume(TokType.RETURN, "Expected 'return'.")
            val expr = if (peek().type == TokType.NEWLINE || peek().type == TokType.DEDENT || peek().type == TokType.EOF) {
                null
            } else {
                parseExpression()
            }
            expectEndOfSimpleStmt()
            return Stmt.ReturnStmt(tok.line, expr)
        }

        private fun parseSimpleStatement(): Stmt {
            val startTok = peek()
            if (startTok.type == TokType.IDENT && pos + 1 < tokens.size) {
                val next = tokens[pos + 1].type
                if (next == TokType.EQ || next == TokType.PLUSEQ || next == TokType.MINUSEQ) {
                    val nameTok = advance()
                    val opTok = advance()
                    val value = parseExpression()
                    expectEndOfSimpleStmt()
                    return Stmt.Assign(nameTok.line, nameTok.text, opTok.text, value)
                }
            }
            val expr = parseExpression()
            expectEndOfSimpleStmt()
            return Stmt.ExprStmt(startTok.line, expr)
        }

        private fun parseBlock(): List<Stmt> {
            consume(TokType.NEWLINE, "Expected newline before indented block.")
            skipNewlines()
            consume(TokType.INDENT, "Expected indented block.")
            val stmts = mutableListOf<Stmt>()
            skipNewlines()
            while (peek().type != TokType.DEDENT && !isAtEnd()) {
                stmts += parseStatement()
                skipNewlines()
            }
            consume(TokType.DEDENT, "Expected end of indented block.")
            if (stmts.isEmpty()) {
                throw ScriptCompileException(peek().line, peek().column, "EMPTY_BLOCK", "Block cannot be empty.")
            }
            return stmts
        }

        private fun parseExpression(): Expr = parseOr()

        private fun parseOr(): Expr {
            var left = parseAnd()
            while (match(TokType.OR)) {
                val opLine = previous().line
                val right = parseAnd()
                left = Expr.Binary(opLine, "or", left, right)
            }
            return left
        }

        private fun parseAnd(): Expr {
            var left = parseNot()
            while (match(TokType.AND)) {
                val opLine = previous().line
                val right = parseNot()
                left = Expr.Binary(opLine, "and", left, right)
            }
            return left
        }

        private fun parseNot(): Expr {
            if (match(TokType.NOT)) {
                val tok = previous()
                return Expr.Unary(tok.line, "not", parseNot())
            }
            return parseComparison()
        }

        private fun parseComparison(): Expr {
            var left = parseAdditive()
            while (peek().type in setOf(TokType.EQEQ, TokType.NEQ, TokType.LT, TokType.LTE, TokType.GT, TokType.GTE)) {
                val op = advance()
                val right = parseAdditive()
                left = Expr.Binary(op.line, op.text, left, right)
            }
            return left
        }

        private fun parseAdditive(): Expr {
            var left = parseMultiplicative()
            while (peek().type == TokType.PLUS || peek().type == TokType.MINUS) {
                val op = advance()
                val right = parseMultiplicative()
                left = Expr.Binary(op.line, op.text, left, right)
            }
            return left
        }

        private fun parseMultiplicative(): Expr {
            var left = parseUnary()
            while (peek().type in setOf(TokType.STAR, TokType.SLASH, TokType.PERCENT)) {
                val op = advance()
                val right = parseUnary()
                left = Expr.Binary(op.line, op.text, left, right)
            }
            return left
        }

        private fun parseUnary(): Expr {
            if (match(TokType.MINUS)) {
                val tok = previous()
                return Expr.Unary(tok.line, "-", parseUnary())
            }
            if (match(TokType.PLUS)) {
                return parseUnary()
            }
            return parsePostfix()
        }

        private fun parsePostfix(): Expr {
            var expr = parsePrimary()
            while (true) {
                when {
                    match(TokType.LPAREN) -> {
                        val lp = previous()
                        val args = mutableListOf<Expr>()
                        if (peek().type != TokType.RPAREN) {
                            do {
                                args += parseExpression()
                            } while (match(TokType.COMMA))
                        }
                        consume(TokType.RPAREN, "Expected ')' after arguments.")
                        expr = Expr.Call(lp.line, expr, args)
                    }
                    match(TokType.LBRACKET) -> {
                        val lb = previous()
                        val idxExpr = parseExpression()
                        consume(TokType.RBRACKET, "Expected ']' after index.")
                        expr = Expr.Index(lb.line, expr, idxExpr)
                    }
                    match(TokType.DOT) -> {
                        val dot = previous()
                        val member = consume(TokType.IDENT, "Expected attribute name after '.'.").text
                        expr = Expr.Member(dot.line, expr, member)
                    }
                    else -> break
                }
            }
            return expr
        }

        private fun parsePrimary(): Expr {
            val tok = peek()
            return when (tok.type) {
                TokType.NUMBER -> {
                    advance()
                    val num = tok.text.toDoubleOrNull()
                        ?: throw ScriptCompileException(tok.line, tok.column, "BAD_NUMBER", "Invalid number '${tok.text}'.")
                    Expr.NumberLit(tok.line, num)
                }
                TokType.STRING -> { advance(); Expr.StringLit(tok.line, tok.text) }
                TokType.TRUE -> { advance(); Expr.BoolLit(tok.line, true) }
                TokType.FALSE -> { advance(); Expr.BoolLit(tok.line, false) }
                TokType.NONE -> { advance(); Expr.NoneLit(tok.line) }
                TokType.IDENT -> { advance(); Expr.VarRef(tok.line, tok.text) }
                TokType.LPAREN -> {
                    advance()
                    val inner = parseExpression()
                    consume(TokType.RPAREN, "Expected ')'.")
                    inner
                }
                TokType.LBRACKET -> {
                    advance()
                    val items = mutableListOf<Expr>()
                    if (peek().type != TokType.RBRACKET) {
                        do {
                            if (peek().type == TokType.RBRACKET) break
                            items += parseExpression()
                        } while (match(TokType.COMMA))
                    }
                    consume(TokType.RBRACKET, "Expected ']'.")
                    Expr.ListLit(tok.line, items)
                }
                TokType.LBRACE -> {
                    advance()
                    val pairs = mutableListOf<Pair<Expr, Expr>>()
                    if (peek().type != TokType.RBRACE) {
                        do {
                            if (peek().type == TokType.RBRACE) break
                            val key = parseExpression()
                            consume(TokType.COLON, "Expected ':' in dict literal.")
                            val value = parseExpression()
                            pairs += key to value
                        } while (match(TokType.COMMA))
                    }
                    consume(TokType.RBRACE, "Expected '}'.")
                    Expr.DictLit(tok.line, pairs)
                }
                else -> throw ScriptCompileException(
                    tok.line,
                    tok.column,
                    "UNEXPECTED_TOKEN",
                    "Unexpected token '${tok.text.ifBlank { tok.type.name }}'."
                )
            }
        }

        private fun expectEndOfSimpleStmt() {
            if (peek().type == TokType.NEWLINE) {
                advance()
            } else if (peek().type != TokType.EOF && peek().type != TokType.DEDENT) {
                val t = peek()
                throw ScriptCompileException(t.line, t.column, "EXPECTED_NEWLINE", "Expected end of line near '${t.text}'.")
            }
        }

        private fun skipNewlines() {
            while (peek().type == TokType.NEWLINE) advance()
        }

        private fun match(type: TokType): Boolean {
            if (peek().type == type) {
                advance()
                return true
            }
            return false
        }

        private fun consume(type: TokType, msg: String): Token {
            if (peek().type == type) return advance()
            val t = peek()
            throw ScriptCompileException(t.line, t.column, "SYNTAX_ERROR", "$msg Found '${t.text.ifBlank { t.type.name }}'.")
        }

        private fun peek(): Token = tokens[pos]
        private fun previous(): Token = tokens[pos - 1]
        private fun advance(): Token = tokens[pos++]
        private fun isAtEnd(): Boolean = peek().type == TokType.EOF
    }

    // ==================== Runtime Values & Interpreter ====================

    private sealed class SVal {
        data class Num(val value: Double) : SVal()
        data class Str(val value: String) : SVal()
        data class Bool(val value: Boolean) : SVal()
        data object None : SVal()
        data class NumList(val values: List<Double>) : SVal()
        data class GenList(val items: List<SVal>) : SVal()
        data class Dict(val entries: Map<String, SVal>) : SVal()
        data class MarketDataObj(
            val symbol: String,
            val timeframe: String,
            val candles: List<OhlcvCandle>,
            val open: List<Double>,
            val high: List<Double>,
            val low: List<Double>,
            val close: List<Double>,
            val volume: List<Double>
        ) : SVal()
        data class StructObj(val fields: Map<String, SVal>) : SVal()
    }

    private class Interpreter(
        private val candles: List<OhlcvCandle>,
        private val symbol: String,
        private val timeframe: String,
        private val limits: SandboxExecutionLimits,
        private val deadlineMs: Long
    ) {
        var instructionsExecuted: Int = 0
            private set
        private var memoryUnitsUsed: Int = 0
        private var recursionDepth: Int = 0

        private val functions = mutableMapOf<String, Stmt.FuncDef>()
        private val globals = mutableMapOf<String, SVal>()

        private val marketDataVal: SVal.MarketDataObj by lazy {
            SVal.MarketDataObj(
                symbol = symbol,
                timeframe = timeframe,
                candles = candles,
                open = candles.map { it.open },
                high = candles.map { it.high },
                low = candles.map { it.low },
                close = candles.map { it.close },
                volume = candles.map { it.volume }
            )
        }

        fun runProgram(program: Program): SVal {
            for (stmt in program.statements) {
                step(stmt.line)
                if (stmt is Stmt.FuncDef) {
                    functions[stmt.name] = stmt
                } else {
                    execStmt(stmt, globals)
                }
            }
            val strategyFn = functions["strategy"]
                ?: throw ScriptRuntimeException(1, "MISSING_ENTRY", "Entry function 'def strategy(data):' not found.")
            return callUserFunction(strategyFn, listOf(marketDataVal), strategyFn.line)
        }

        private fun step(line: Int) {
            instructionsExecuted++
            if (instructionsExecuted > limits.maxInstructions) {
                throw SandboxLimitException(
                    code = "INSTRUCTION_LIMIT",
                    instructionsExecuted = instructionsExecuted,
                    message = "Execution aborted at line $line: exceeded max instruction budget (${limits.maxInstructions} ops). Possible infinite loop."
                )
            }
            if ((instructionsExecuted and 0xFF) == 0 && System.currentTimeMillis() > deadlineMs) {
                throw SandboxLimitException(
                    code = "TIMEOUT",
                    instructionsExecuted = instructionsExecuted,
                    message = "Execution timed out at line $line after ${limits.timeoutMs}ms."
                )
            }
        }

        private fun chargeMemory(units: Int) {
            memoryUnitsUsed += units.coerceAtLeast(1)
            if (memoryUnitsUsed > limits.maxMemoryUnits) {
                throw SandboxLimitException(
                    code = "MEMORY_LIMIT",
                    instructionsExecuted = instructionsExecuted,
                    message = "Execution aborted: exceeded sandbox memory budget (${limits.maxMemoryUnits} units)."
                )
            }
        }

        private fun callUserFunction(fn: Stmt.FuncDef, args: List<SVal>, callLine: Int): SVal {
            if (recursionDepth >= limits.maxRecursionDepth) {
                throw SandboxLimitException(
                    code = "RECURSION_LIMIT",
                    instructionsExecuted = instructionsExecuted,
                    message = "Execution aborted at line $callLine: exceeded max recursion depth (${limits.maxRecursionDepth})."
                )
            }
            if (args.size != fn.params.size) {
                throw ScriptRuntimeException(
                    callLine,
                    "ARG_COUNT",
                    "Function '${fn.name}' expects ${fn.params.size} argument(s), got ${args.size}."
                )
            }
            recursionDepth++
            val localEnv = mutableMapOf<String, SVal>()
            fn.params.forEachIndexed { idx, param -> localEnv[param] = args[idx] }
            return try {
                for (stmt in fn.body) {
                    execStmt(stmt, localEnv)
                }
                SVal.None
            } catch (ret: ReturnSignal) {
                ret.value
            } finally {
                recursionDepth--
            }
        }

        private fun execStmt(stmt: Stmt, env: MutableMap<String, SVal>) {
            step(stmt.line)
            when (stmt) {
                is Stmt.FuncDef -> functions[stmt.name] = stmt
                is Stmt.PassStmt -> Unit
                is Stmt.BreakStmt -> throw BreakSignal
                is Stmt.ContinueStmt -> throw ContinueSignal
                is Stmt.ReturnStmt -> {
                    val v = stmt.expr?.let { evalExpr(it, env) } ?: SVal.None
                    throw ReturnSignal(v)
                }
                is Stmt.ExprStmt -> evalExpr(stmt.expr, env)
                is Stmt.Assign -> {
                    val rhs = evalExpr(stmt.value, env)
                    when (stmt.op) {
                        "=" -> env[stmt.name] = rhs
                        "+=" -> {
                            val prev = lookupVar(stmt.name, env, stmt.line)
                            env[stmt.name] = applyBinary("+", prev, rhs, stmt.line)
                        }
                        "-=" -> {
                            val prev = lookupVar(stmt.name, env, stmt.line)
                            env[stmt.name] = applyBinary("-", prev, rhs, stmt.line)
                        }
                    }
                    chargeMemory(2)
                }
                is Stmt.IfStmt -> {
                    for ((cond, body) in stmt.branches) {
                        if (isTruthy(evalExpr(cond, env))) {
                            for (s in body) execStmt(s, env)
                            return
                        }
                    }
                    for (s in stmt.elseBody) execStmt(s, env)
                }
                is Stmt.WhileStmt -> {
                    while (isTruthy(evalExpr(stmt.condition, env))) {
                        step(stmt.line)
                        try {
                            for (s in stmt.body) execStmt(s, env)
                        } catch (_: BreakSignal) {
                            break
                        } catch (_: ContinueSignal) {
                            continue
                        }
                    }
                }
                is Stmt.ForRangeStmt -> {
                    val iterVal = evalExpr(stmt.iterable, env)
                    val elements: List<SVal> = when (iterVal) {
                        is SVal.GenList -> iterVal.items
                        is SVal.NumList -> iterVal.values.map { SVal.Num(it) }
                        else -> throw ScriptRuntimeException(stmt.line, "NOT_ITERABLE", "For-loop target is not iterable.")
                    }
                    for (el in elements) {
                        step(stmt.line)
                        env[stmt.varName] = el
                        try {
                            for (s in stmt.body) execStmt(s, env)
                        } catch (_: BreakSignal) {
                            break
                        } catch (_: ContinueSignal) {
                            continue
                        }
                    }
                }
            }
        }

        private fun evalExpr(expr: Expr, env: MutableMap<String, SVal>): SVal {
            step(expr.line)
            return when (expr) {
                is Expr.NumberLit -> SVal.Num(expr.value)
                is Expr.StringLit -> SVal.Str(expr.value)
                is Expr.BoolLit -> SVal.Bool(expr.value)
                is Expr.NoneLit -> SVal.None
                is Expr.VarRef -> lookupVar(expr.name, env, expr.line)
                is Expr.ListLit -> {
                    if (expr.elements.size > limits.maxCollectionSize) {
                        throw SandboxLimitException("COLLECTION_LIMIT", instructionsExecuted, "List exceeds max size (${limits.maxCollectionSize}).")
                    }
                    val evaluated = expr.elements.map { evalExpr(it, env) }
                    chargeMemory(evaluated.size + 4)
                    if (evaluated.all { it is SVal.Num }) {
                        SVal.NumList(evaluated.map { (it as SVal.Num).value })
                    } else {
                        SVal.GenList(evaluated)
                    }
                }
                is Expr.DictLit -> {
                    if (expr.pairs.size > limits.maxCollectionSize) {
                        throw SandboxLimitException("COLLECTION_LIMIT", instructionsExecuted, "Dict exceeds max size.")
                    }
                    val map = LinkedHashMap<String, SVal>(expr.pairs.size)
                    for ((kExpr, vExpr) in expr.pairs) {
                        val k = evalExpr(kExpr, env)
                        val keyStr = (k as? SVal.Str)?.value
                            ?: throw ScriptRuntimeException(expr.line, "DICT_KEY", "Dict keys must be strings.")
                        map[keyStr] = evalExpr(vExpr, env)
                    }
                    chargeMemory(map.size * 2 + 4)
                    SVal.Dict(map)
                }
                is Expr.Unary -> {
                    val v = evalExpr(expr.operand, env)
                    when (expr.op) {
                        "-" -> SVal.Num(-asNumber(v, expr.line))
                        "not" -> SVal.Bool(!isTruthy(v))
                        else -> throw ScriptRuntimeException(expr.line, "BAD_UNARY", "Unsupported unary op '${expr.op}'.")
                    }
                }
                is Expr.Binary -> {
                    when (expr.op) {
                        "and" -> {
                            val l = evalExpr(expr.left, env)
                            if (!isTruthy(l)) SVal.Bool(false) else SVal.Bool(isTruthy(evalExpr(expr.right, env)))
                        }
                        "or" -> {
                            val l = evalExpr(expr.left, env)
                            if (isTruthy(l)) SVal.Bool(true) else SVal.Bool(isTruthy(evalExpr(expr.right, env)))
                        }
                        else -> {
                            val l = evalExpr(expr.left, env)
                            val r = evalExpr(expr.right, env)
                            applyBinary(expr.op, l, r, expr.line)
                        }
                    }
                }
                is Expr.Member -> {
                    val target = evalExpr(expr.target, env)
                    resolveMember(target, expr.member, expr.line)
                }
                is Expr.Index -> {
                    val target = evalExpr(expr.target, env)
                    val idxNum = asNumber(evalExpr(expr.index, env), expr.line).toInt()
                    resolveIndex(target, idxNum, expr.line)
                }
                is Expr.Call -> {
                    val args = expr.args.map { evalExpr(it, env) }
                    val fnName = when (val t = expr.target) {
                        is Expr.VarRef -> t.name
                        else -> throw ScriptRuntimeException(expr.line, "CALL_TARGET", "Only named functions may be called.")
                    }
                    callBuiltInOrUser(fnName, args, expr.line)
                }
            }
        }

        private fun callBuiltInOrUser(name: String, args: List<SVal>, line: Int): SVal {
            functions[name]?.let { return callUserFunction(it, args, line) }

            return when (name) {
                "EMA" -> {
                    val series = asNumList(args.getOrNull(0), line, "EMA(series, period)")
                    val period = asInt(args.getOrNull(1), line, "EMA(series, period)")
                    chargeMemory(series.size)
                    SVal.NumList(TechnicalIndicators.ema(series, period))
                }
                "SMA" -> {
                    val series = asNumList(args.getOrNull(0), line, "SMA(series, period)")
                    val period = asInt(args.getOrNull(1), line, "SMA(series, period)")
                    chargeMemory(series.size)
                    SVal.NumList(TechnicalIndicators.sma(series, period))
                }
                "RSI" -> {
                    val series = asNumList(args.getOrNull(0), line, "RSI(series, period)")
                    val period = args.getOrNull(1)?.let { asInt(it, line, "RSI") } ?: 14
                    chargeMemory(series.size)
                    SVal.NumList(TechnicalIndicators.rsi(series, period))
                }
                "MACD" -> {
                    val series = asNumList(args.getOrNull(0), line, "MACD(series, fast, slow, signal)")
                    val fast = args.getOrNull(1)?.let { asInt(it, line, "MACD") } ?: 12
                    val slow = args.getOrNull(2)?.let { asInt(it, line, "MACD") } ?: 26
                    val sig = args.getOrNull(3)?.let { asInt(it, line, "MACD") } ?: 9
                    val res = TechnicalIndicators.macd(series, fast, slow, sig)
                    chargeMemory(series.size * 3)
                    SVal.StructObj(
                        mapOf(
                            "line" to SVal.NumList(res.line),
                            "signal" to SVal.NumList(res.signal),
                            "hist" to SVal.NumList(res.hist)
                        )
                    )
                }
                "ATR" -> {
                    val (barList, period) = when {
                        args.size == 1 && args[0] is SVal.Num -> candles to asInt(args[0], line, "ATR")
                        args.size >= 2 && args[0] is SVal.MarketDataObj ->
                            (args[0] as SVal.MarketDataObj).candles to asInt(args[1], line, "ATR")
                        args.size == 1 && args[0] is SVal.MarketDataObj ->
                            (args[0] as SVal.MarketDataObj).candles to 14
                        else -> candles to 14
                    }
                    chargeMemory(barList.size)
                    SVal.NumList(TechnicalIndicators.atr(barList, period))
                }
                "HIGHEST" -> {
                    val series = asNumList(args.getOrNull(0), line, "HIGHEST(series, period)")
                    val period = asInt(args.getOrNull(1), line, "HIGHEST(series, period)")
                    chargeMemory(series.size)
                    SVal.NumList(TechnicalIndicators.highest(series, period))
                }
                "LOWEST" -> {
                    val series = asNumList(args.getOrNull(0), line, "LOWEST(series, period)")
                    val period = asInt(args.getOrNull(1), line, "LOWEST(series, period)")
                    chargeMemory(series.size)
                    SVal.NumList(TechnicalIndicators.lowest(series, period))
                }
                "CROSSOVER" -> {
                    val a = asNumList(args.getOrNull(0), line, "CROSSOVER(seriesA, seriesB)")
                    val b = asNumList(args.getOrNull(1), line, "CROSSOVER(seriesA, seriesB)")
                    SVal.Bool(TechnicalIndicators.crossover(a, b))
                }
                "CROSSUNDER" -> {
                    val a = asNumList(args.getOrNull(0), line, "CROSSUNDER(seriesA, seriesB)")
                    val b = asNumList(args.getOrNull(1), line, "CROSSUNDER(seriesA, seriesB)")
                    SVal.Bool(TechnicalIndicators.crossunder(a, b))
                }
                "HEIKIN_ASHI" -> {
                    val barList = (args.firstOrNull() as? SVal.MarketDataObj)?.candles ?: candles
                    val ha = TechnicalIndicators.heikinAshi(barList)
                    chargeMemory(barList.size * 4)
                    SVal.StructObj(
                        mapOf(
                            "open" to SVal.NumList(ha.open),
                            "high" to SVal.NumList(ha.high),
                            "low" to SVal.NumList(ha.low),
                            "close" to SVal.NumList(ha.close)
                        )
                    )
                }
                "BOLLINGER" -> {
                    val series = asNumList(args.getOrNull(0), line, "BOLLINGER(series, period, mult)")
                    val period = args.getOrNull(1)?.let { asInt(it, line, "BOLLINGER") } ?: 20
                    val mult = args.getOrNull(2)?.let { asNumber(it, line) } ?: 2.0
                    val bb = TechnicalIndicators.bollingerBands(series, period, mult)
                    chargeMemory(series.size * 3)
                    SVal.StructObj(
                        mapOf(
                            "upper" to SVal.NumList(bb.upper),
                            "middle" to SVal.NumList(bb.middle),
                            "lower" to SVal.NumList(bb.lower)
                        )
                    )
                }
                "PREV_DAY_HIGH" -> {
                    val barList = (args.firstOrNull() as? SVal.MarketDataObj)?.candles ?: candles
                    SVal.Num(TechnicalIndicators.prevDayHigh(barList))
                }
                "PREV_DAY_LOW" -> {
                    val barList = (args.firstOrNull() as? SVal.MarketDataObj)?.candles ?: candles
                    SVal.Num(TechnicalIndicators.prevDayLow(barList))
                }
                "SUPPORT" -> {
                    val (barList, lookback) = extractBarsAndLookback(args, line, 20)
                    SVal.Num(TechnicalIndicators.supportLevel(barList, lookback))
                }
                "RESISTANCE" -> {
                    val (barList, lookback) = extractBarsAndLookback(args, line, 20)
                    SVal.Num(TechnicalIndicators.resistanceLevel(barList, lookback))
                }
                "LIQUIDITY_SWEEP" -> {
                    val (barList, lookback) = extractBarsAndLookback(args, line, 15)
                    SVal.Str(TechnicalIndicators.detectLiquiditySweep(barList, lookback))
                }
                "abs" -> SVal.Num(abs(asNumber(args.getOrNull(0) ?: throw ScriptRuntimeException(line, "ARG", "abs() expects 1 number"), line)))
                "min" -> {
                    if (args.isEmpty()) throw ScriptRuntimeException(line, "ARG", "min() expects at least 1 argument.")
                    if (args.size == 1 && args[0] is SVal.NumList) {
                        val list = (args[0] as SVal.NumList).values
                        if (list.isEmpty()) throw ScriptRuntimeException(line, "EMPTY", "min() called on empty series.")
                        SVal.Num(list.min())
                    } else {
                        SVal.Num(args.minOf { asNumber(it, line) })
                    }
                }
                "max" -> {
                    if (args.isEmpty()) throw ScriptRuntimeException(line, "ARG", "max() expects at least 1 argument.")
                    if (args.size == 1 && args[0] is SVal.NumList) {
                        val list = (args[0] as SVal.NumList).values
                        if (list.isEmpty()) throw ScriptRuntimeException(line, "EMPTY", "max() called on empty series.")
                        SVal.Num(list.max())
                    } else {
                        SVal.Num(args.maxOf { asNumber(it, line) })
                    }
                }
                "len" -> {
                    val v = args.firstOrNull() ?: throw ScriptRuntimeException(line, "ARG", "len() expects 1 argument.")
                    val count = when (v) {
                        is SVal.NumList -> v.values.size
                        is SVal.GenList -> v.items.size
                        is SVal.Str -> v.value.length
                        is SVal.Dict -> v.entries.size
                        is SVal.MarketDataObj -> v.candles.size
                        else -> throw ScriptRuntimeException(line, "TYPE", "len() not supported for this value.")
                    }
                    SVal.Num(count.toDouble())
                }
                "round" -> {
                    val num = asNumber(args.getOrNull(0) ?: throw ScriptRuntimeException(line, "ARG", "round() expects a number."), line)
                    val decimals = args.getOrNull(1)?.let { asInt(it, line, "round") }?.coerceIn(0, 8) ?: 0
                    val factor = 10.0.pow(decimals.toDouble())
                    SVal.Num(round(num * factor) / factor)
                }
                "range" -> {
                    val (start, stop) = when (args.size) {
                        1 -> 0 to asInt(args[0], line, "range")
                        2 -> asInt(args[0], line, "range") to asInt(args[1], line, "range")
                        else -> throw ScriptRuntimeException(line, "ARG", "range() expects 1 or 2 integer arguments.")
                    }
                    val count = (stop - start).coerceAtLeast(0)
                    if (count > limits.maxCollectionSize) {
                        throw SandboxLimitException("COLLECTION_LIMIT", instructionsExecuted, "range() size $count exceeds limit ${limits.maxCollectionSize}.")
                    }
                    chargeMemory(count + 2)
                    SVal.NumList(List(count) { (start + it).toDouble() })
                }
                else -> throw ScriptRuntimeException(line, "UNKNOWN_FUNCTION", "Unknown function '$name'.")
            }
        }

        private fun extractBarsAndLookback(args: List<SVal>, line: Int, defaultLookback: Int): Pair<List<OhlcvCandle>, Int> {
            return when {
                args.isEmpty() -> candles to defaultLookback
                args.size == 1 && args[0] is SVal.MarketDataObj -> (args[0] as SVal.MarketDataObj).candles to defaultLookback
                args.size == 1 && args[0] is SVal.Num -> candles to asInt(args[0], line, "lookback")
                args.size >= 2 && args[0] is SVal.MarketDataObj ->
                    (args[0] as SVal.MarketDataObj).candles to asInt(args[1], line, "lookback")
                else -> candles to defaultLookback
            }
        }

        private fun resolveMember(target: SVal, member: String, line: Int): SVal {
            return when (target) {
                is SVal.MarketDataObj -> when (member) {
                    "open" -> SVal.NumList(target.open)
                    "high" -> SVal.NumList(target.high)
                    "low" -> SVal.NumList(target.low)
                    "close" -> SVal.NumList(target.close)
                    "volume" -> SVal.NumList(target.volume)
                    "symbol" -> SVal.Str(target.symbol)
                    "timeframe" -> SVal.Str(target.timeframe)
                    "bars" -> SVal.Num(target.candles.size.toDouble())
                    else -> throw ScriptRuntimeException(line, "UNKNOWN_ATTR", "data has no attribute '$member'.")
                }
                is SVal.StructObj -> target.fields[member]
                    ?: throw ScriptRuntimeException(line, "UNKNOWN_ATTR", "Object has no attribute '$member'.")
                is SVal.Dict -> target.entries[member] ?: SVal.None
                else -> throw ScriptRuntimeException(line, "BAD_ATTR", "Cannot access attribute '.$member' on this value.")
            }
        }

        private fun resolveIndex(target: SVal, rawIndex: Int, line: Int): SVal {
            return when (target) {
                is SVal.NumList -> {
                    val size = target.values.size
                    if (size == 0) throw ScriptRuntimeException(line, "INDEX_EMPTY", "Cannot index empty series.")
                    val actual = if (rawIndex < 0) size + rawIndex else rawIndex
                    val clamped = actual.coerceIn(0, size - 1)
                    SVal.Num(target.values[clamped])
                }
                is SVal.GenList -> {
                    val size = target.items.size
                    if (size == 0) throw ScriptRuntimeException(line, "INDEX_EMPTY", "Cannot index empty list.")
                    val actual = if (rawIndex < 0) size + rawIndex else rawIndex
                    if (actual !in 0 until size) throw ScriptRuntimeException(line, "INDEX_OUT_OF_BOUNDS", "Index $rawIndex out of range (len=$size).")
                    target.items[actual]
                }
                else -> throw ScriptRuntimeException(line, "BAD_INDEX", "Value is not indexable.")
            }
        }

        private fun applyBinary(op: String, l: SVal, r: SVal, line: Int): SVal {
            return when (op) {
                "+" -> if (l is SVal.Str || r is SVal.Str) {
                    SVal.Str(asDisplayString(l) + asDisplayString(r))
                } else {
                    SVal.Num(asNumber(l, line) + asNumber(r, line))
                }
                "-" -> SVal.Num(asNumber(l, line) - asNumber(r, line))
                "*" -> SVal.Num(asNumber(l, line) * asNumber(r, line))
                "/" -> {
                    val denom = asNumber(r, line)
                    if (denom == 0.0) throw ScriptRuntimeException(line, "DIV_ZERO", "Division by zero.")
                    SVal.Num(asNumber(l, line) / denom)
                }
                "%" -> {
                    val denom = asNumber(r, line)
                    if (denom == 0.0) throw ScriptRuntimeException(line, "DIV_ZERO", "Modulo by zero.")
                    SVal.Num(asNumber(l, line) % denom)
                }
                "==" -> SVal.Bool(areEqual(l, r))
                "!=" -> SVal.Bool(!areEqual(l, r))
                "<" -> SVal.Bool(asNumber(l, line) < asNumber(r, line))
                "<=" -> SVal.Bool(asNumber(l, line) <= asNumber(r, line))
                ">" -> SVal.Bool(asNumber(l, line) > asNumber(r, line))
                ">=" -> SVal.Bool(asNumber(l, line) >= asNumber(r, line))
                else -> throw ScriptRuntimeException(line, "BAD_OP", "Unsupported operator '$op'.")
            }
        }

        private fun lookupVar(name: String, env: MutableMap<String, SVal>, line: Int): SVal {
            env[name]?.let { return it }
            globals[name]?.let { return it }
            throw ScriptRuntimeException(line, "UNDEFINED_VAR", "Undefined variable '$name'.")
        }

        private fun isTruthy(v: SVal): Boolean = when (v) {
            is SVal.Bool -> v.value
            is SVal.Num -> v.value != 0.0 && !v.value.isNaN()
            is SVal.Str -> v.value.isNotEmpty()
            is SVal.NumList -> v.values.isNotEmpty()
            is SVal.GenList -> v.items.isNotEmpty()
            is SVal.Dict -> v.entries.isNotEmpty()
            is SVal.None -> false
            else -> true
        }

        private fun areEqual(a: SVal, b: SVal): Boolean = when {
            a is SVal.Num && b is SVal.Num -> abs(a.value - b.value) < 1e-9
            a is SVal.Str && b is SVal.Str -> a.value == b.value
            a is SVal.Bool && b is SVal.Bool -> a.value == b.value
            a is SVal.None && b is SVal.None -> true
            else -> false
        }

        private fun asNumber(v: SVal, line: Int): Double = when (v) {
            is SVal.Num -> v.value
            is SVal.Bool -> if (v.value) 1.0 else 0.0
            else -> throw ScriptRuntimeException(line, "TYPE_ERROR", "Expected a numeric value.")
        }

        private fun asInt(v: SVal?, line: Int, fn: String): Int {
            if (v == null) throw ScriptRuntimeException(line, "ARG_MISSING", "$fn requires an integer parameter.")
            return asNumber(v, line).toInt()
        }

        private fun asNumList(v: SVal?, line: Int, fn: String): List<Double> {
            return when (v) {
                is SVal.NumList -> v.values
                else -> throw ScriptRuntimeException(line, "TYPE_ERROR", "$fn expects a numeric price series (e.g. data.close).")
            }
        }

        private fun asDisplayString(v: SVal): String = when (v) {
            is SVal.Str -> v.value
            is SVal.Num -> if (v.value % 1.0 == 0.0) v.value.toLong().toString() else String.format(Locale.US, "%.4f", v.value).trimEnd('0').trimEnd('.')
            is SVal.Bool -> if (v.value) "True" else "False"
            is SVal.None -> "None"
            else -> v.toString()
        }
    }
}
