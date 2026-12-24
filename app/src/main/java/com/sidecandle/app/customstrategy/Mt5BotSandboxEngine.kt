package com.sidecandle.app.customstrategy

import com.sidecandle.app.alerts.SmartAlertEngine
import java.time.Instant
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Pure-Kotlin sandboxed execution engine for MT5-style Python bots (`class MyBot(Bot):`).
 *
 * Lifecycle Hooks:
 * - `on_init(self)`
 * - `on_tick(self, tick)`
 * - `on_bar(self, bar)`
 * - `on_stop(self)`
 *
 * Provided MT5 Bot API on `self`:
 * - Market data: `symbol_info`, `get_candles`, `get_tick`
 * - Indicators: `self.indicators.ema/sma/rsi/macd/atr/bollinger/crossover/crossunder`
 * - Trading: `buy`, `sell`, `close`, `close_all`
 * - Portfolio: `positions`, `orders`, `account`
 * - Utilities: `log`, `set_param`, `get_param`
 */
object Mt5BotSandboxEngine {

    private sealed interface BotVal {
        object NoneVal : BotVal
        data class BoolVal(val v: Boolean) : BotVal
        data class NumVal(val v: Double) : BotVal
        data class StrVal(val v: String) : BotVal
        data class ListVal(val items: MutableList<BotVal>) : BotVal
        data class DictVal(val entries: LinkedHashMap<String, BotVal>) : BotVal
        object SelfVal : BotVal
        object IndicatorsVal : BotVal
        object MathModVal : BotVal
    }

    private class BotRuntimeException(
        val line: Int,
        val code: String,
        override val message: String,
        val autoStop: Boolean = false
    ) : RuntimeException(message)

    private class ReturnSignal(val value: BotVal) : RuntimeException()
    private class BreakSignal : RuntimeException()
    private class ContinueSignal : RuntimeException()

    fun validate(code: String): StrategyValidationResult {
        if (code.isBlank()) {
            return StrategyValidationResult(
                isValid = false,
                language = StrategyLanguage.PYTHON_MT5_BOT,
                diagnostics = listOf(CodeDiagnostic(1, 1, DiagnosticSeverity.ERROR, "EMPTY", "Bot code cannot be empty.")),
                summary = "Validation failed: bot code is empty."
            )
        }

        val securityIssues = Mt5BotSecurityScanner.scan(code)
        if (securityIssues.isNotEmpty()) {
            val first = securityIssues.first()
            return StrategyValidationResult(
                isValid = false,
                language = StrategyLanguage.PYTHON_MT5_BOT,
                diagnostics = securityIssues,
                summary = "Line ${first.line}: ${first.message}"
            )
        }

        return try {
            val compiled = compileOrThrow(code)
            val methodNames = compiled.botClass.methods.map { it.name }.toSet()
            val warnings = mutableListOf<CodeDiagnostic>()
            if ("on_bar" !in methodNames && "on_tick" !in methodNames) {
                warnings += CodeDiagnostic(
                    line = compiled.botClass.line,
                    column = 1,
                    severity = DiagnosticSeverity.WARNING,
                    code = "NO_EVENT_HANDLER",
                    message = "Bot class '${compiled.botClass.name}' defines neither on_bar(self, bar) nor on_tick(self, tick)."
                )
            }
            StrategyValidationResult(
                isValid = true,
                language = StrategyLanguage.PYTHON_MT5_BOT,
                diagnostics = warnings,
                summary = if (warnings.isEmpty()) {
                    "Compiled '${compiled.botClass.name}(Bot)' cleanly. Ready to backtest or run."
                } else {
                    "Compiled with ${warnings.size} warning(s)."
                },
                effectivePythonCode = code
            )
        } catch (ex: BotCompileException) {
            StrategyValidationResult(
                isValid = false,
                language = StrategyLanguage.PYTHON_MT5_BOT,
                diagnostics = listOf(CodeDiagnostic(ex.line, ex.column, DiagnosticSeverity.ERROR, ex.code, ex.message)),
                summary = "Line ${ex.line}: ${ex.message}"
            )
        }
    }

    internal fun compileOrThrow(code: String): CompiledBotProgram {
        val tokens = Mt5BotLexer(code).tokenize()
        val stmts = Mt5BotParser(tokens).parseProgram()
        val botClass = stmts.filterIsInstance<BotStmt.ClassDef>().firstOrNull {
            it.baseName == null || it.baseName == "Bot"
        } ?: throw BotCompileException(
            line = 1,
            column = 1,
            code = "MISSING_BOT_CLASS",
            message = "Expected a bot class definition such as 'class MyBot(Bot):'."
        )
        return CompiledBotProgram(stmts, botClass)
    }

    fun executeEvent(
        code: String,
        event: BotLifecycleEvent,
        context: BotExecutionContext,
        limits: SandboxExecutionLimits = SandboxExecutionLimits()
    ): BotExecutionResult {
        val startMs = System.currentTimeMillis()
        val validation = validate(code)
        if (!validation.isValid) {
            val firstErr = validation.diagnostics.firstOrNull { it.severity == DiagnosticSeverity.ERROR }
            return BotExecutionResult(
                success = false,
                errorCode = firstErr?.code ?: "COMPILE_ERROR",
                errorLine = firstErr?.line ?: 1,
                errorMessage = validation.summary,
                diagnostics = validation.diagnostics,
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        }
        val compiled = compileOrThrow(code)
        return executeCompiledEvent(compiled, event, context, limits, startMs)
    }

    internal fun executeCompiledEvent(
        compiled: CompiledBotProgram,
        event: BotLifecycleEvent,
        context: BotExecutionContext,
        limits: SandboxExecutionLimits = SandboxExecutionLimits(),
        startMs: Long = System.currentTimeMillis()
    ): BotExecutionResult {
        val runner = BotInterpreter(compiled, context, limits, startMs)
        return try {
            runner.runEvent(event)
            BotExecutionResult(
                success = true,
                actions = runner.emittedActions.toList(),
                logs = runner.emittedLogs.toList(),
                updatedStateMap = runner.exportStateMap(),
                updatedParamsMap = runner.exportParamsMap(),
                instructionsExecuted = runner.instructions,
                durationMs = System.currentTimeMillis() - startMs
            )
        } catch (ex: BotRuntimeException) {
            BotExecutionResult(
                success = false,
                actions = runner.emittedActions.toList(),
                logs = runner.emittedLogs + BotLogLine("ERROR", "Line ${ex.line}: ${ex.message}", ex.line),
                updatedStateMap = runner.exportStateMap(),
                updatedParamsMap = runner.exportParamsMap(),
                errorCode = ex.code,
                errorLine = ex.line,
                errorMessage = "Line ${ex.line}: ${ex.message}",
                diagnostics = listOf(CodeDiagnostic(ex.line, 1, DiagnosticSeverity.ERROR, ex.code, ex.message)),
                instructionsExecuted = runner.instructions,
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = ex.autoStop
            )
        } catch (ex: Throwable) {
            BotExecutionResult(
                success = false,
                logs = runner.emittedLogs + BotLogLine("ERROR", ex.message ?: "Unexpected sandbox failure"),
                errorCode = "SANDBOX_CRASH",
                errorLine = 1,
                errorMessage = ex.message ?: "Unexpected sandbox failure",
                instructionsExecuted = runner.instructions,
                durationMs = System.currentTimeMillis() - startMs,
                autoStopRecommended = true
            )
        }
    }

    private class BotInterpreter(
        private val program: CompiledBotProgram,
        private val ctx: BotExecutionContext,
        private val limits: SandboxExecutionLimits,
        private val startMs: Long
    ) {
        var instructions = 0
            private set
        private var memoryUnits = 0
        private var recursionDepth = 0

        val emittedActions = mutableListOf<BotOrderAction>()
        val emittedLogs = mutableListOf<BotLogLine>()

        private val globals = LinkedHashMap<String, BotVal>()
        private val topFunctions = LinkedHashMap<String, BotStmt.FuncDef>()
        private val methods = LinkedHashMap<String, BotStmt.FuncDef>()
        private val selfAttrs = LinkedHashMap<String, BotVal>()
        private val params = LinkedHashMap<String, String>(ctx.paramsMap)
        private var orderSeq = 1

        init {
            // Hydrate persisted primitive state from previous tick/bar
            ctx.stateMap.forEach { (k, raw) -> selfAttrs[k] = decodeStateValue(raw) }
            selfAttrs["symbol"] = BotVal.StrVal(ctx.symbol)
            selfAttrs["timeframe"] = BotVal.StrVal(ctx.timeframe)
            program.botClass.methods.forEach { methods[it.name] = it }
        }

        fun runEvent(event: BotLifecycleEvent) {
            // Execute top-level declarations (imports, constants, helper defs)
            for (stmt in program.statements) {
                when (stmt) {
                    is BotStmt.ClassDef -> Unit
                    is BotStmt.FuncDef -> topFunctions[stmt.name] = stmt
                    else -> execStmt(stmt, globals)
                }
            }

            val methodName = when (event) {
                BotLifecycleEvent.ON_INIT -> "on_init"
                BotLifecycleEvent.ON_TICK -> "on_tick"
                BotLifecycleEvent.ON_BAR -> "on_bar"
                BotLifecycleEvent.ON_STOP -> "on_stop"
            }
            val method = methods[methodName] ?: return

            val argList = when (event) {
                BotLifecycleEvent.ON_INIT, BotLifecycleEvent.ON_STOP -> emptyList()
                BotLifecycleEvent.ON_TICK -> listOf(buildTickVal(ctx.symbol))
                BotLifecycleEvent.ON_BAR -> listOf(buildLatestBarVal())
            }
            invokeMethod(method, argList, emptyList(), method.line)
        }

        fun exportStateMap(): Map<String, String> {
            val out = LinkedHashMap<String, String>()
            for ((k, v) in selfAttrs) {
                if (k == "symbol" || k == "timeframe") continue
                val encoded = encodeStateValue(v) ?: continue
                out[k] = encoded
            }
            return out
        }

        fun exportParamsMap(): Map<String, String> = LinkedHashMap(params)

        private fun tickBudget(line: Int, cost: Int = 1) {
            instructions += cost
            if (instructions > limits.maxInstructions) {
                throw BotRuntimeException(
                    line,
                    "INSTRUCTION_LIMIT",
                    "Bot exceeded ${limits.maxInstructions} instruction budget (possible infinite loop). Auto-stopped.",
                    autoStop = true
                )
            }
            if ((instructions and 0xFF) == 0) {
                if (System.currentTimeMillis() - startMs > limits.timeoutMs) {
                    throw BotRuntimeException(
                        line,
                        "TIMEOUT_LIMIT",
                        "Bot exceeded ${limits.timeoutMs}ms execution timeout. Auto-stopped.",
                        autoStop = true
                    )
                }
            }
        }

        private fun chargeMemory(units: Int, line: Int) {
            memoryUnits += units
            if (memoryUnits > limits.maxMemoryUnits) {
                throw BotRuntimeException(
                    line,
                    "MEMORY_LIMIT",
                    "Bot exceeded sandbox memory budget (${limits.maxMemoryUnits} units). Auto-stopped.",
                    autoStop = true
                )
            }
        }

        private fun execBlock(stmts: List<BotStmt>, env: MutableMap<String, BotVal>) {
            for (s in stmts) execStmt(s, env)
        }

        private fun execStmt(stmt: BotStmt, env: MutableMap<String, BotVal>) {
            tickBudget(stmt.line)
            when (stmt) {
                is BotStmt.PassStmt, is BotStmt.ClassDef -> Unit
                is BotStmt.FuncDef -> topFunctions[stmt.name] = stmt
                is BotStmt.ImportStmt -> {
                    if (stmt.module != "math") {
                        throw BotRuntimeException(stmt.line, "SECURITY_IMPORT_BLOCKED", "Import '${stmt.module}' is not allowed.", true)
                    }
                    if (stmt.importedNames.isEmpty()) {
                        env[stmt.moduleAlias ?: "math"] = BotVal.MathModVal
                    } else {
                        for ((orig, alias) in stmt.importedNames) {
                            when (orig) {
                                "pi" -> env[alias] = BotVal.NumVal(Math.PI)
                                "e" -> env[alias] = BotVal.NumVal(Math.E)
                                else -> env[alias] = BotVal.StrVal("__math_fn:$orig")
                            }
                        }
                    }
                }
                is BotStmt.VarAssign -> env[stmt.name] = evalExpr(stmt.value, env)
                is BotStmt.AttrAssign -> {
                    val target = evalExpr(stmt.target, env)
                    val value = evalExpr(stmt.value, env)
                    when (target) {
                        is BotVal.SelfVal -> selfAttrs[stmt.attr] = value
                        is BotVal.DictVal -> {
                            if (target.entries.size >= limits.maxCollectionSize) {
                                throw BotRuntimeException(stmt.line, "COLLECTION_LIMIT", "Dictionary size limit exceeded.", true)
                            }
                            target.entries[stmt.attr] = value
                        }
                        else -> throw BotRuntimeException(stmt.line, "ATTR_ERROR", "Cannot assign attribute '${stmt.attr}'.")
                    }
                }
                is BotStmt.IndexAssign -> {
                    val target = evalExpr(stmt.target, env)
                    val key = evalExpr(stmt.index, env)
                    val value = evalExpr(stmt.value, env)
                    when (target) {
                        is BotVal.ListVal -> {
                            val idx = normalizeIndex(asNum(key, stmt.line).toInt(), target.items.size, stmt.line)
                            target.items[idx] = value
                        }
                        is BotVal.DictVal -> {
                            if (target.entries.size >= limits.maxCollectionSize) {
                                throw BotRuntimeException(stmt.line, "COLLECTION_LIMIT", "Dictionary size limit exceeded.", true)
                            }
                            target.entries[asStr(key)] = value
                        }
                        else -> throw BotRuntimeException(stmt.line, "TYPE_ERROR", "Object does not support index assignment.")
                    }
                }
                is BotStmt.AugAssign -> {
                    val current = evalExpr(stmt.target, env)
                    val rhs = evalExpr(stmt.value, env)
                    val binOp = stmt.op.removeSuffix("=")
                    val updated = evalBinaryOp(binOp, current, rhs, stmt.line)
                    when (val t = stmt.target) {
                        is BotExpr.Ident -> env[t.name] = updated
                        is BotExpr.Attr -> {
                            val obj = evalExpr(t.target, env)
                            if (obj is BotVal.SelfVal) selfAttrs[t.name] = updated
                            else if (obj is BotVal.DictVal) obj.entries[t.name] = updated
                        }
                        is BotExpr.Index -> {
                            val obj = evalExpr(t.target, env)
                            val idxVal = evalExpr(t.index, env)
                            if (obj is BotVal.DictVal) obj.entries[asStr(idxVal)] = updated
                            else if (obj is BotVal.ListVal) {
                                val idx = normalizeIndex(asNum(idxVal, stmt.line).toInt(), obj.items.size, stmt.line)
                                obj.items[idx] = updated
                            }
                        }
                        else -> throw BotRuntimeException(stmt.line, "SYNTAX_ERROR", "Invalid augmented assignment target.")
                    }
                }
                is BotStmt.IfStmt -> {
                    for ((cond, body) in stmt.branches) {
                        if (isTruthy(evalExpr(cond, env))) {
                            execBlock(body, env)
                            return
                        }
                    }
                    if (stmt.elseBody.isNotEmpty()) execBlock(stmt.elseBody, env)
                }
                is BotStmt.ForStmt -> {
                    val iterable = evalExpr(stmt.iterable, env)
                    val items = when (iterable) {
                        is BotVal.ListVal -> iterable.items.toList()
                        is BotVal.DictVal -> iterable.entries.keys.map { BotVal.StrVal(it) }
                        else -> throw BotRuntimeException(stmt.line, "TYPE_ERROR", "Object is not iterable in for loop.")
                    }
                    for (item in items) {
                        tickBudget(stmt.line)
                        env[stmt.varName] = item
                        try {
                            execBlock(stmt.body, env)
                        } catch (_: ContinueSignal) {
                            continue
                        } catch (_: BreakSignal) {
                            break
                        }
                    }
                }
                is BotStmt.WhileStmt -> {
                    while (isTruthy(evalExpr(stmt.condition, env))) {
                        tickBudget(stmt.line)
                        try {
                            execBlock(stmt.body, env)
                        } catch (_: ContinueSignal) {
                            continue
                        } catch (_: BreakSignal) {
                            break
                        }
                    }
                }
                is BotStmt.ReturnStmt -> throw ReturnSignal(stmt.value?.let { evalExpr(it, env) } ?: BotVal.NoneVal)
                is BotStmt.BreakStmt -> throw BreakSignal()
                is BotStmt.ContinueStmt -> throw ContinueSignal()
                is BotStmt.ExprStmt -> evalExpr(stmt.expr, env)
            }
        }

        private fun evalExpr(expr: BotExpr, env: MutableMap<String, BotVal>): BotVal {
            tickBudget(expr.line)
            return when (expr) {
                is BotExpr.NumLit -> BotVal.NumVal(expr.value)
                is BotExpr.StrLit -> BotVal.StrVal(expr.value)
                is BotExpr.FStrLit -> BotVal.StrVal(evalFString(expr.template, env, expr.line))
                is BotExpr.BoolLit -> BotVal.BoolVal(expr.value)
                is BotExpr.NoneLit -> BotVal.NoneVal
                is BotExpr.Ident -> env[expr.name]
                    ?: globals[expr.name]
                    ?: throw BotRuntimeException(expr.line, "NAME_ERROR", "Undefined identifier '${expr.name}'.")
                is BotExpr.ListLit -> {
                    if (expr.items.size > limits.maxCollectionSize) {
                        throw BotRuntimeException(expr.line, "COLLECTION_LIMIT", "List exceeds max size ${limits.maxCollectionSize}.", true)
                    }
                    chargeMemory(expr.items.size + 1, expr.line)
                    BotVal.ListVal(expr.items.mapTo(ArrayList(expr.items.size)) { evalExpr(it, env) })
                }
                is BotExpr.DictLit -> {
                    if (expr.entries.size > limits.maxCollectionSize) {
                        throw BotRuntimeException(expr.line, "COLLECTION_LIMIT", "Dict exceeds max size ${limits.maxCollectionSize}.", true)
                    }
                    chargeMemory(expr.entries.size * 2 + 1, expr.line)
                    val map = LinkedHashMap<String, BotVal>()
                    for ((k, v) in expr.entries) {
                        map[asStr(evalExpr(k, env))] = evalExpr(v, env)
                    }
                    BotVal.DictVal(map)
                }
                is BotExpr.Unary -> {
                    val v = evalExpr(expr.expr, env)
                    when (expr.op) {
                        "-" -> BotVal.NumVal(-asNum(v, expr.line))
                        "+" -> BotVal.NumVal(asNum(v, expr.line))
                        "not" -> BotVal.BoolVal(!isTruthy(v))
                        else -> throw BotRuntimeException(expr.line, "OP_ERROR", "Unknown unary operator '${expr.op}'.")
                    }
                }
                is BotExpr.Binary -> {
                    if (expr.op == "and") {
                        val l = evalExpr(expr.left, env)
                        return if (!isTruthy(l)) l else evalExpr(expr.right, env)
                    }
                    if (expr.op == "or") {
                        val l = evalExpr(expr.left, env)
                        return if (isTruthy(l)) l else evalExpr(expr.right, env)
                    }
                    evalBinaryOp(expr.op, evalExpr(expr.left, env), evalExpr(expr.right, env), expr.line)
                }
                is BotExpr.Ternary -> {
                    if (isTruthy(evalExpr(expr.condition, env))) evalExpr(expr.ifTrue, env)
                    else evalExpr(expr.ifFalse, env)
                }
                is BotExpr.Attr -> evalAttr(evalExpr(expr.target, env), expr.name, expr.line)
                is BotExpr.Index -> evalIndex(evalExpr(expr.target, env), evalExpr(expr.index, env), expr.line)
                is BotExpr.Slice -> evalSlice(
                    evalExpr(expr.target, env),
                    expr.start?.let { evalExpr(it, env) },
                    expr.end?.let { evalExpr(it, env) },
                    expr.line
                )
                is BotExpr.Call -> evalCall(expr, env)
            }
        }

        private fun evalFString(template: String, env: MutableMap<String, BotVal>, line: Int): String {
            val sb = StringBuilder()
            var i = 0
            while (i < template.length) {
                val c = template[i]
                if (c == '{') {
                    val end = template.indexOf('}', i + 1)
                    if (end > i) {
                        val inside = template.substring(i + 1, end)
                        val colonIdx = inside.lastIndexOf(':')
                        val exprSrc = if (colonIdx > 0) inside.substring(0, colonIdx).trim() else inside.trim()
                        val fmtSpec = if (colonIdx > 0) inside.substring(colonIdx + 1).trim() else null
                        val subTokens = Mt5BotLexer(exprSrc).tokenize()
                        val subStmts = Mt5BotParser(subTokens).parseProgram()
                        val exprVal = (subStmts.firstOrNull() as? BotStmt.ExprStmt)?.let { evalExpr(it.expr, env) }
                            ?: BotVal.NoneVal
                        if (fmtSpec != null && fmtSpec.endsWith("f") && exprVal is BotVal.NumVal) {
                            val decimals = fmtSpec.removePrefix(".").removeSuffix("f").toIntOrNull()?.coerceIn(0, 8) ?: 2
                            sb.append(String.format(Locale.US, "%.${decimals}f", exprVal.v))
                        } else {
                            sb.append(asStr(exprVal))
                        }
                        i = end + 1
                        continue
                    }
                }
                sb.append(c)
                i++
            }
            return sb.toString()
        }

        private fun evalAttr(target: BotVal, name: String, line: Int): BotVal {
            return when (target) {
                is BotVal.SelfVal -> when (name) {
                    "indicators" -> BotVal.IndicatorsVal
                    else -> selfAttrs[name] ?: throw BotRuntimeException(line, "ATTR_ERROR", "Bot has no attribute 'self.$name'.")
                }
                is BotVal.MathModVal -> when (name) {
                    "pi" -> BotVal.NumVal(Math.PI)
                    "e" -> BotVal.NumVal(Math.E)
                    else -> throw BotRuntimeException(line, "ATTR_ERROR", "Unknown math constant 'math.$name'.")
                }
                is BotVal.DictVal -> target.entries[name]
                    ?: throw BotRuntimeException(line, "KEY_ERROR", "Missing key/attribute '$name'.")
                else -> throw BotRuntimeException(line, "ATTR_ERROR", "Cannot read attribute '$name'.")
            }
        }

        private fun evalIndex(target: BotVal, idxVal: BotVal, line: Int): BotVal {
            return when (target) {
                is BotVal.ListVal -> {
                    val idx = normalizeIndex(asNum(idxVal, line).toInt(), target.items.size, line)
                    target.items[idx]
                }
                is BotVal.DictVal -> target.entries[asStr(idxVal)] ?: BotVal.NoneVal
                is BotVal.StrVal -> {
                    val idx = normalizeIndex(asNum(idxVal, line).toInt(), target.v.length, line)
                    BotVal.StrVal(target.v[idx].toString())
                }
                else -> throw BotRuntimeException(line, "TYPE_ERROR", "Object is not subscriptable.")
            }
        }

        private fun evalSlice(target: BotVal, startVal: BotVal?, endVal: BotVal?, line: Int): BotVal {
            if (target !is BotVal.ListVal) throw BotRuntimeException(line, "TYPE_ERROR", "Slicing is supported on lists.")
            val n = target.items.size
            val s = startVal?.let {
                val raw = asNum(it, line).toInt()
                (if (raw < 0) n + raw else raw).coerceIn(0, n)
            } ?: 0
            val e = endVal?.let {
                val raw = asNum(it, line).toInt()
                (if (raw < 0) n + raw else raw).coerceIn(0, n)
            } ?: n
            val sub = if (s <= e) target.items.subList(s, e).toMutableList() else mutableListOf()
            chargeMemory(sub.size + 1, line)
            return BotVal.ListVal(sub)
        }

        private fun evalCall(call: BotExpr.Call, env: MutableMap<String, BotVal>): BotVal {
            val posArgs = call.args.map { evalExpr(it, env) }
            val kwArgs = LinkedHashMap<String, BotVal>()
            call.kwargs.forEach { (k, v) -> kwArgs[k] = evalExpr(v, env) }

            // Method call: target.method(...)
            if (call.callee is BotExpr.Attr) {
                val recv = evalExpr(call.callee.target, env)
                val name = call.callee.name
                return when (recv) {
                    is BotVal.SelfVal -> callSelfMethod(name, posArgs, kwArgs, call.line)
                    is BotVal.IndicatorsVal -> callIndicator(name, posArgs, kwArgs, call.line)
                    is BotVal.MathModVal -> callMathFn(name, posArgs, call.line)
                    is BotVal.ListVal -> callListMethod(recv, name, posArgs, call.line)
                    is BotVal.DictVal -> callDictMethod(recv, name, posArgs, call.line)
                    is BotVal.StrVal -> callStrMethod(recv, name, posArgs, call.line)
                    else -> throw BotRuntimeException(call.line, "CALL_ERROR", "Cannot invoke method '$name'.")
                }
            }

            // Direct function call
            if (call.callee is BotExpr.Ident) {
                val fnName = call.callee.name
                // Imported `from math import sqrt`
                val importedRef = env[fnName] ?: globals[fnName]
                if (importedRef is BotVal.StrVal && importedRef.v.startsWith("__math_fn:")) {
                    return callMathFn(importedRef.v.removePrefix("__math_fn:"), posArgs, call.line)
                }
                topFunctions[fnName]?.let { return invokeFunc(it, posArgs, call.kwargs.map { (k, v) -> k to evalExpr(v, env) }, call.line) }
                return callBuiltin(fnName, posArgs, call.line)
            }

            throw BotRuntimeException(call.line, "CALL_ERROR", "Expression is not callable.")
        }

        private fun callSelfMethod(
            name: String,
            args: List<BotVal>,
            kwargs: Map<String, BotVal>,
            line: Int
        ): BotVal {
            // Custom helper method defined on the user's Bot class
            methods[name]?.let { return invokeMethod(it, args, kwargs.entries.map { it.key to it.value }, line) }

            return when (name) {
                "symbol_info" -> {
                    val sym = argStr(args, kwargs, 0, "symbol") ?: ctx.symbol
                    val tick = buildTickSnapshot(sym)
                    val point = SmartAlertEngine.inferPointSize(sym, tick.last)
                    val digits = if (point >= 0.01) 2 else if (point >= 0.001) 3 else 5
                    val contractSize = when {
                        sym.uppercase(Locale.US).startsWith("XAU") -> 100.0
                        sym.uppercase(Locale.US).startsWith("BTC") || sym.uppercase(Locale.US).startsWith("ETH") -> 1.0
                        else -> 100_000.0
                    }
                    dictOf(
                        "symbol" to BotVal.StrVal(sym),
                        "point" to BotVal.NumVal(point),
                        "digits" to BotVal.NumVal(digits.toDouble()),
                        "spread" to BotVal.NumVal(tick.spreadPoints),
                        "bid" to BotVal.NumVal(tick.bid),
                        "ask" to BotVal.NumVal(tick.ask),
                        "min_lot" to BotVal.NumVal(0.01),
                        "max_lot" to BotVal.NumVal(10.0),
                        "lot_step" to BotVal.NumVal(0.01),
                        "contract_size" to BotVal.NumVal(contractSize)
                    )
                }
                "get_tick" -> {
                    val sym = argStr(args, kwargs, 0, "symbol") ?: ctx.symbol
                    buildTickVal(sym)
                }
                "get_candles" -> {
                    val count = (argNum(args, kwargs, 2, "count")
                        ?: if (args.size == 1 && args[0] is BotVal.NumVal) (args[0] as BotVal.NumVal).v else 100.0)
                        .toInt().coerceIn(1, 500)
                    val slice = ctx.candles.takeLast(count)
                    chargeMemory(slice.size * 6, line)
                    BotVal.ListVal(slice.mapTo(ArrayList(slice.size)) { candleToDict(it) })
                }
                "buy" -> {
                    val sym = argStr(args, kwargs, 0, "symbol") ?: ctx.symbol
                    val lot = (argNum(args, kwargs, 1, "lot") ?: 0.01).coerceAtLeast(0.01)
                    val sl = argNum(args, kwargs, 2, "sl")?.takeIf { it > 0.0 }
                    val tp = argNum(args, kwargs, 3, "tp")?.takeIf { it > 0.0 }
                    val comment = argStr(args, kwargs, 4, "comment") ?: "Bot BUY"
                    if (emittedActions.size < 25) {
                        emittedActions += BotOrderAction(BotOrderActionType.BUY, sym, lot, sl, tp, null, comment)
                    }
                    BotVal.StrVal("ord_buy_${orderSeq++}")
                }
                "sell" -> {
                    val sym = argStr(args, kwargs, 0, "symbol") ?: ctx.symbol
                    val lot = (argNum(args, kwargs, 1, "lot") ?: 0.01).coerceAtLeast(0.01)
                    val sl = argNum(args, kwargs, 2, "sl")?.takeIf { it > 0.0 }
                    val tp = argNum(args, kwargs, 3, "tp")?.takeIf { it > 0.0 }
                    val comment = argStr(args, kwargs, 4, "comment") ?: "Bot SELL"
                    if (emittedActions.size < 25) {
                        emittedActions += BotOrderAction(BotOrderActionType.SELL, sym, lot, sl, tp, null, comment)
                    }
                    BotVal.StrVal("ord_sell_${orderSeq++}")
                }
                "close" -> {
                    val posId = argStr(args, kwargs, 0, "position_id")
                        ?: argStr(args, kwargs, 0, "id")
                        ?: throw BotRuntimeException(line, "ARG_ERROR", "self.close(position_id) requires a position_id.")
                    if (emittedActions.size < 25) {
                        emittedActions += BotOrderAction(BotOrderActionType.CLOSE, ctx.symbol, positionId = posId)
                    }
                    BotVal.BoolVal(true)
                }
                "close_all" -> {
                    val sym = argStr(args, kwargs, 0, "symbol") ?: ""
                    if (emittedActions.size < 25) {
                        emittedActions += BotOrderAction(BotOrderActionType.CLOSE_ALL, sym)
                    }
                    BotVal.BoolVal(true)
                }
                "positions" -> {
                    val filterSym = argStr(args, kwargs, 0, "symbol")?.uppercase(Locale.US)
                    val list = ctx.positions.filter { filterSym == null || it.symbol.uppercase(Locale.US) == filterSym }
                    BotVal.ListVal(list.mapTo(ArrayList(list.size)) { p ->
                        dictOf(
                            "id" to BotVal.StrVal(p.id),
                            "symbol" to BotVal.StrVal(p.symbol),
                            "direction" to BotVal.StrVal(p.direction),
                            "side" to BotVal.StrVal(p.direction),
                            "type" to BotVal.StrVal(p.direction),
                            "lot" to BotVal.NumVal(p.lotSize),
                            "entry_price" to BotVal.NumVal(p.entryPrice),
                            "sl" to (p.stopLoss?.let { BotVal.NumVal(it) } ?: BotVal.NoneVal),
                            "tp" to (p.takeProfit?.let { BotVal.NumVal(it) } ?: BotVal.NoneVal),
                            "profit" to BotVal.NumVal(p.floatingPnl),
                            "pnl" to BotVal.NumVal(p.floatingPnl)
                        )
                    })
                }
                "orders" -> {
                    val filterSym = argStr(args, kwargs, 0, "symbol")?.uppercase(Locale.US)
                    val list = ctx.orders.filter { filterSym == null || it.symbol.uppercase(Locale.US) == filterSym }
                    BotVal.ListVal(list.mapTo(ArrayList(list.size)) { o ->
                        dictOf(
                            "id" to BotVal.StrVal(o.id),
                            "symbol" to BotVal.StrVal(o.symbol),
                            "type" to BotVal.StrVal(o.orderType),
                            "lot" to BotVal.NumVal(o.lotSize),
                            "price" to BotVal.NumVal(o.entryPrice),
                            "sl" to (o.stopLoss?.let { BotVal.NumVal(it) } ?: BotVal.NoneVal),
                            "tp" to (o.takeProfit?.let { BotVal.NumVal(it) } ?: BotVal.NoneVal)
                        )
                    })
                }
                "account" -> dictOf(
                    "balance" to BotVal.NumVal(ctx.account.balance),
                    "equity" to BotVal.NumVal(ctx.account.equity),
                    "margin" to BotVal.NumVal(ctx.account.margin),
                    "free_margin" to BotVal.NumVal(ctx.account.freeMargin),
                    "profit" to BotVal.NumVal(ctx.account.floatingPnl)
                )
                "log" -> {
                    val msg = args.joinToString(" ") { asStr(it) }.ifBlank { kwargs["message"]?.let { asStr(it) } ?: "" }
                    if (emittedLogs.size < 40 && msg.isNotBlank()) {
                        emittedLogs += BotLogLine("INFO", msg.take(300), line)
                    }
                    BotVal.NoneVal
                }
                "set_param" -> {
                    val key = argStr(args, kwargs, 0, "name")
                        ?: throw BotRuntimeException(line, "ARG_ERROR", "self.set_param(name, value) requires a name.")
                    val v = args.getOrNull(1) ?: kwargs["value"] ?: BotVal.NoneVal
                    params[key] = asStr(v)
                    selfAttrs[key] = v
                    BotVal.NoneVal
                }
                "get_param" -> {
                    val key = argStr(args, kwargs, 0, "name") ?: return BotVal.NoneVal
                    val defVal = args.getOrNull(1) ?: kwargs["default"] ?: BotVal.NoneVal
                    val raw = params[key] ?: return defVal
                    raw.toDoubleOrNull()?.let { BotVal.NumVal(it) } ?: BotVal.StrVal(raw)
                }
                else -> throw BotRuntimeException(line, "ATTR_ERROR", "Unknown Bot API method 'self.$name()'.")
            }
        }

        private fun callIndicator(
            name: String,
            args: List<BotVal>,
            kwargs: Map<String, BotVal>,
            line: Int
        ): BotVal {
            fun extractSeries(arg: BotVal?): List<Double> {
                if (arg == null) return ctx.candles.map { it.close }
                if (arg is BotVal.ListVal) {
                    return arg.items.mapNotNull { item ->
                        when (item) {
                            is BotVal.NumVal -> item.v
                            is BotVal.DictVal -> (item.entries["close"] as? BotVal.NumVal)?.v
                            else -> null
                        }
                    }
                }
                return ctx.candles.map { it.close }
            }

            fun extractCandles(arg: BotVal?): List<OhlcvCandle> {
                if (arg !is BotVal.ListVal || arg.items.isEmpty()) return ctx.candles
                val parsed = arg.items.mapNotNull { item ->
                    if (item !is BotVal.DictVal) return@mapNotNull null
                    val o = (item.entries["open"] as? BotVal.NumVal)?.v ?: return@mapNotNull null
                    val h = (item.entries["high"] as? BotVal.NumVal)?.v ?: o
                    val l = (item.entries["low"] as? BotVal.NumVal)?.v ?: o
                    val c = (item.entries["close"] as? BotVal.NumVal)?.v ?: o
                    val v = (item.entries["volume"] as? BotVal.NumVal)?.v ?: 0.0
                    val t = (item.entries["time"] as? BotVal.NumVal)?.v?.toLong() ?: 0L
                    OhlcvCandle(t, o, h, l, c, v)
                }
                return parsed.ifEmpty { ctx.candles }
            }

            fun toNumList(values: List<Double>): BotVal.ListVal {
                chargeMemory(values.size + 1, line)
                return BotVal.ListVal(values.mapTo(ArrayList(values.size)) { BotVal.NumVal(it) })
            }

            return when (name.lowercase(Locale.US)) {
                "ema" -> {
                    val (series, period) = if (args.size == 1 && args[0] is BotVal.NumVal) {
                        ctx.candles.map { it.close } to (args[0] as BotVal.NumVal).v.toInt()
                    } else {
                        extractSeries(args.getOrNull(0) ?: kwargs["series"]) to
                            (argNum(args, kwargs, 1, "period")?.toInt() ?: 20)
                    }
                    toNumList(TechnicalIndicators.ema(series, period))
                }
                "sma" -> {
                    val (series, period) = if (args.size == 1 && args[0] is BotVal.NumVal) {
                        ctx.candles.map { it.close } to (args[0] as BotVal.NumVal).v.toInt()
                    } else {
                        extractSeries(args.getOrNull(0) ?: kwargs["series"]) to
                            (argNum(args, kwargs, 1, "period")?.toInt() ?: 20)
                    }
                    toNumList(TechnicalIndicators.sma(series, period))
                }
                "rsi" -> {
                    val (series, period) = if (args.size == 1 && args[0] is BotVal.NumVal) {
                        ctx.candles.map { it.close } to (args[0] as BotVal.NumVal).v.toInt()
                    } else {
                        extractSeries(args.getOrNull(0) ?: kwargs["series"]) to
                            (argNum(args, kwargs, 1, "period")?.toInt() ?: 14)
                    }
                    toNumList(TechnicalIndicators.rsi(series, period))
                }
                "macd" -> {
                    val firstIsSeries = args.firstOrNull() is BotVal.ListVal
                    val series = if (firstIsSeries) extractSeries(args[0]) else ctx.candles.map { it.close }
                    val offset = if (firstIsSeries) 1 else 0
                    val fast = argNum(args, kwargs, offset, "fast")?.toInt() ?: 12
                    val slow = argNum(args, kwargs, offset + 1, "slow")?.toInt() ?: 26
                    val sig = argNum(args, kwargs, offset + 2, "signal")?.toInt() ?: 9
                    val res = TechnicalIndicators.macd(series, fast, slow, sig)
                    val lineList = toNumList(res.line)
                    val sigList = toNumList(res.signal)
                    val histList = toNumList(res.hist)
                    dictOf(
                        "line" to lineList,
                        "macd" to lineList,
                        "signal" to sigList,
                        "hist" to histList,
                        "histogram" to histList
                    )
                }
                "atr" -> {
                    val (candles, period) = if (args.size == 1 && args[0] is BotVal.NumVal) {
                        ctx.candles to (args[0] as BotVal.NumVal).v.toInt()
                    } else {
                        extractCandles(args.getOrNull(0) ?: kwargs["candles"]) to
                            (argNum(args, kwargs, 1, "period")?.toInt() ?: 14)
                    }
                    toNumList(TechnicalIndicators.atr(candles, period))
                }
                "bollinger", "bb", "bands" -> {
                    val firstIsSeries = args.firstOrNull() is BotVal.ListVal
                    val series = if (firstIsSeries) extractSeries(args[0]) else ctx.candles.map { it.close }
                    val offset = if (firstIsSeries) 1 else 0
                    val period = argNum(args, kwargs, offset, "period")?.toInt() ?: 20
                    val mult = argNum(args, kwargs, offset + 1, "std_dev")
                        ?: argNum(args, kwargs, offset + 1, "mult")
                        ?: 2.0
                    val res = TechnicalIndicators.bollingerBands(series, period, mult)
                    dictOf(
                        "upper" to toNumList(res.upper),
                        "middle" to toNumList(res.middle),
                        "lower" to toNumList(res.lower)
                    )
                }
                "heikin_ashi", "ha" -> {
                    val candles = if (args.isEmpty() && "candles" !in kwargs) {
                        ctx.candles
                    } else {
                        extractCandles(args.getOrNull(0) ?: kwargs["candles"])
                    }
                    val res = TechnicalIndicators.heikinAshi(candles)
                    dictOf(
                        "open" to toNumList(res.open),
                        "high" to toNumList(res.high),
                        "low" to toNumList(res.low),
                        "close" to toNumList(res.close)
                    )
                }
                "crossover" -> {
                    val a = extractSeries(args.getOrNull(0))
                    val b = extractSeries(args.getOrNull(1))
                    BotVal.BoolVal(TechnicalIndicators.crossover(a, b))
                }
                "crossunder" -> {
                    val a = extractSeries(args.getOrNull(0))
                    val b = extractSeries(args.getOrNull(1))
                    BotVal.BoolVal(TechnicalIndicators.crossunder(a, b))
                }
                else -> throw BotRuntimeException(line, "INDICATOR_ERROR", "Unknown indicator 'self.indicators.$name()'.")
            }
        }

        private fun callMathFn(name: String, args: List<BotVal>, line: Int): BotVal {
            fun n0() = asNum(args.getOrElse(0) { throw BotRuntimeException(line, "ARG_ERROR", "math.$name() requires an argument.") }, line)
            return when (name) {
                "sqrt" -> BotVal.NumVal(sqrt(n0().coerceAtLeast(0.0)))
                "fabs", "abs" -> BotVal.NumVal(abs(n0()))
                "floor" -> BotVal.NumVal(floor(n0()))
                "ceil" -> BotVal.NumVal(ceil(n0()))
                "log" -> BotVal.NumVal(ln(n0().coerceAtLeast(1e-12)))
                "log10" -> BotVal.NumVal(log10(n0().coerceAtLeast(1e-12)))
                "exp" -> BotVal.NumVal(exp(n0().coerceIn(-50.0, 50.0)))
                "pow" -> BotVal.NumVal(n0().pow(asNum(args.getOrElse(1) { BotVal.NumVal(1.0) }, line)))
                "sin" -> BotVal.NumVal(sin(n0()))
                "cos" -> BotVal.NumVal(cos(n0()))
                "tan" -> BotVal.NumVal(tan(n0()))
                "isnan" -> BotVal.BoolVal(n0().isNaN())
                "isfinite" -> BotVal.BoolVal(n0().isFinite())
                else -> throw BotRuntimeException(line, "ATTR_ERROR", "Unsupported math function 'math.$name()'.")
            }
        }

        private fun callBuiltin(name: String, args: List<BotVal>, line: Int): BotVal {
            return when (name) {
                "len" -> when (val v = args.firstOrNull()) {
                    is BotVal.ListVal -> BotVal.NumVal(v.items.size.toDouble())
                    is BotVal.DictVal -> BotVal.NumVal(v.entries.size.toDouble())
                    is BotVal.StrVal -> BotVal.NumVal(v.v.length.toDouble())
                    else -> BotVal.NumVal(0.0)
                }
                "abs" -> BotVal.NumVal(abs(asNum(args.firstOrNull() ?: BotVal.NumVal(0.0), line)))
                "min" -> {
                    val vals = if (args.size == 1 && args[0] is BotVal.ListVal) (args[0] as BotVal.ListVal).items else args
                    BotVal.NumVal(vals.minOfOrNull { asNum(it, line) } ?: 0.0)
                }
                "max" -> {
                    val vals = if (args.size == 1 && args[0] is BotVal.ListVal) (args[0] as BotVal.ListVal).items else args
                    BotVal.NumVal(vals.maxOfOrNull { asNum(it, line) } ?: 0.0)
                }
                "sum" -> {
                    val vals = if (args.size == 1 && args[0] is BotVal.ListVal) (args[0] as BotVal.ListVal).items else args
                    BotVal.NumVal(vals.sumOf { asNum(it, line) })
                }
                "round" -> {
                    val x = asNum(args.firstOrNull() ?: BotVal.NumVal(0.0), line)
                    val digits = args.getOrNull(1)?.let { asNum(it, line).toInt().coerceIn(0, 8) } ?: 0
                    val factor = 10.0.pow(digits)
                    BotVal.NumVal(round(x * factor) / factor)
                }
                "range" -> {
                    val (start, stop, step) = when (args.size) {
                        1 -> Triple(0, asNum(args[0], line).toInt(), 1)
                        2 -> Triple(asNum(args[0], line).toInt(), asNum(args[1], line).toInt(), 1)
                        3 -> Triple(asNum(args[0], line).toInt(), asNum(args[1], line).toInt(), asNum(args[2], line).toInt().takeIf { it != 0 } ?: 1)
                        else -> Triple(0, 0, 1)
                    }
                    val out = ArrayList<BotVal>()
                    var cur = start
                    while ((step > 0 && cur < stop) || (step < 0 && cur > stop)) {
                        if (out.size >= limits.maxCollectionSize) {
                            throw BotRuntimeException(line, "COLLECTION_LIMIT", "range() exceeded max size ${limits.maxCollectionSize}.", true)
                        }
                        out.add(BotVal.NumVal(cur.toDouble()))
                        cur += step
                    }
                    chargeMemory(out.size + 1, line)
                    BotVal.ListVal(out)
                }
                "int" -> BotVal.NumVal(asNum(args.firstOrNull() ?: BotVal.NumVal(0.0), line).toLong().toDouble())
                "float" -> BotVal.NumVal(asNum(args.firstOrNull() ?: BotVal.NumVal(0.0), line))
                "str" -> BotVal.StrVal(asStr(args.firstOrNull() ?: BotVal.StrVal("")))
                "bool" -> BotVal.BoolVal(isTruthy(args.firstOrNull() ?: BotVal.BoolVal(false)))
                "print" -> {
                    val msg = args.joinToString(" ") { asStr(it) }
                    if (emittedLogs.size < 40 && msg.isNotBlank()) emittedLogs += BotLogLine("INFO", msg.take(300), line)
                    BotVal.NoneVal
                }
                else -> throw BotRuntimeException(line, "NAME_ERROR", "Unknown function '$name()'.")
            }
        }

        private fun callListMethod(list: BotVal.ListVal, name: String, args: List<BotVal>, line: Int): BotVal = when (name) {
            "append" -> {
                if (list.items.size >= limits.maxCollectionSize) {
                    throw BotRuntimeException(line, "COLLECTION_LIMIT", "List exceeded max size.", true)
                }
                list.items.add(args.firstOrNull() ?: BotVal.NoneVal)
                BotVal.NoneVal
            }
            "pop" -> if (list.items.isNotEmpty()) list.items.removeAt(list.items.lastIndex) else BotVal.NoneVal
            "clear" -> { list.items.clear(); BotVal.NoneVal }
            else -> throw BotRuntimeException(line, "ATTR_ERROR", "Unknown list method '$name()'.")
        }

        private fun callDictMethod(dict: BotVal.DictVal, name: String, args: List<BotVal>, line: Int): BotVal = when (name) {
            "get" -> {
                val key = asStr(args.firstOrNull() ?: BotVal.StrVal(""))
                dict.entries[key] ?: args.getOrNull(1) ?: BotVal.NoneVal
            }
            "keys" -> BotVal.ListVal(dict.entries.keys.mapTo(ArrayList()) { BotVal.StrVal(it) })
            "values" -> BotVal.ListVal(dict.entries.values.toMutableList())
            else -> throw BotRuntimeException(line, "ATTR_ERROR", "Unknown dict method '$name()'.")
        }

        private fun callStrMethod(str: BotVal.StrVal, name: String, args: List<BotVal>, line: Int): BotVal = when (name) {
            "upper" -> BotVal.StrVal(str.v.uppercase(Locale.US))
            "lower" -> BotVal.StrVal(str.v.lowercase(Locale.US))
            "strip" -> BotVal.StrVal(str.v.trim())
            "startswith" -> BotVal.BoolVal(str.v.startsWith(asStr(args.firstOrNull() ?: BotVal.StrVal(""))))
            "endswith" -> BotVal.BoolVal(str.v.endsWith(asStr(args.firstOrNull() ?: BotVal.StrVal(""))))
            else -> throw BotRuntimeException(line, "ATTR_ERROR", "Unknown string method '$name()'.")
        }

        private fun invokeMethod(
            fn: BotStmt.FuncDef,
            args: List<BotVal>,
            kwargs: List<Pair<String, BotVal>>,
            line: Int
        ): BotVal {
            val withSelf = listOf(BotVal.SelfVal) + args
            return invokeFunc(fn, withSelf, kwargs, line)
        }

        private fun invokeFunc(
            fn: BotStmt.FuncDef,
            args: List<BotVal>,
            kwargs: List<Pair<String, BotVal>>,
            line: Int
        ): BotVal {
            recursionDepth++
            if (recursionDepth > limits.maxRecursionDepth) {
                throw BotRuntimeException(line, "RECURSION_LIMIT", "Max recursion depth (${limits.maxRecursionDepth}) exceeded.", true)
            }
            val localEnv = LinkedHashMap<String, BotVal>(globals)
            val kwMap = kwargs.toMap()
            fn.params.forEachIndexed { idx, (pName, defaultExpr) ->
                val bound = when {
                    idx < args.size -> args[idx]
                    pName in kwMap -> kwMap[pName]!!
                    defaultExpr != null -> evalExpr(defaultExpr, localEnv)
                    else -> BotVal.NoneVal
                }
                localEnv[pName] = bound
            }
            return try {
                execBlock(fn.body, localEnv)
                BotVal.NoneVal
            } catch (ret: ReturnSignal) {
                ret.value
            } finally {
                recursionDepth--
            }
        }

        private fun evalBinaryOp(op: String, l: BotVal, r: BotVal, line: Int): BotVal = when (op) {
            "+" -> if (l is BotVal.StrVal || r is BotVal.StrVal) BotVal.StrVal(asStr(l) + asStr(r))
            else if (l is BotVal.ListVal && r is BotVal.ListVal) BotVal.ListVal((l.items + r.items).toMutableList())
            else BotVal.NumVal(asNum(l, line) + asNum(r, line))
            "-" -> BotVal.NumVal(asNum(l, line) - asNum(r, line))
            "*" -> BotVal.NumVal(asNum(l, line) * asNum(r, line))
            "/" -> {
                val denom = asNum(r, line)
                if (denom == 0.0) throw BotRuntimeException(line, "ZERO_DIVISION", "Division by zero.")
                BotVal.NumVal(asNum(l, line) / denom)
            }
            "//" -> {
                val denom = asNum(r, line)
                if (denom == 0.0) throw BotRuntimeException(line, "ZERO_DIVISION", "Floor division by zero.")
                BotVal.NumVal(floor(asNum(l, line) / denom))
            }
            "%" -> {
                val denom = asNum(r, line)
                if (denom == 0.0) throw BotRuntimeException(line, "ZERO_DIVISION", "Modulo by zero.")
                BotVal.NumVal(asNum(l, line) % denom)
            }
            "**" -> BotVal.NumVal(asNum(l, line).pow(asNum(r, line)))
            "==" -> BotVal.BoolVal(valuesEqual(l, r))
            "!=" -> BotVal.BoolVal(!valuesEqual(l, r))
            "<" -> BotVal.BoolVal(asNum(l, line) < asNum(r, line))
            "<=" -> BotVal.BoolVal(asNum(l, line) <= asNum(r, line))
            ">" -> BotVal.BoolVal(asNum(l, line) > asNum(r, line))
            ">=" -> BotVal.BoolVal(asNum(l, line) >= asNum(r, line))
            "is" -> BotVal.BoolVal(l === r || (l is BotVal.NoneVal && r is BotVal.NoneVal))
            "is not" -> BotVal.BoolVal(!(l === r || (l is BotVal.NoneVal && r is BotVal.NoneVal)))
            "in" -> BotVal.BoolVal(containsVal(r, l))
            "not in" -> BotVal.BoolVal(!containsVal(r, l))
            else -> throw BotRuntimeException(line, "OP_ERROR", "Unsupported operator '$op'.")
        }

        private fun buildTickSnapshot(sym: String): BotTickSnapshot {
            ctx.tick?.let { if (it.symbol.equals(sym, ignoreCase = true) || sym == ctx.symbol) return it }
            val lastClose = ctx.candles.lastOrNull()?.close ?: 0.0
            val pt = SmartAlertEngine.inferPointSize(sym, lastClose)
            val spread = pt * 12.0
            return BotTickSnapshot(
                symbol = sym,
                bid = lastClose,
                ask = lastClose + spread,
                last = lastClose,
                spreadPoints = 12.0,
                timestampMs = ctx.candles.lastOrNull()?.timestampMs ?: System.currentTimeMillis()
            )
        }

        private fun buildTickVal(sym: String): BotVal.DictVal {
            val t = buildTickSnapshot(sym)
            val hour = Instant.ofEpochMilli(t.timestampMs).atOffset(ZoneOffset.UTC).hour.toDouble()
            return dictOf(
                "symbol" to BotVal.StrVal(t.symbol),
                "bid" to BotVal.NumVal(t.bid),
                "ask" to BotVal.NumVal(t.ask),
                "last" to BotVal.NumVal(t.last),
                "price" to BotVal.NumVal(t.last),
                "spread" to BotVal.NumVal(t.spreadPoints),
                "time" to BotVal.NumVal(t.timestampMs.toDouble()),
                "hour" to BotVal.NumVal(hour)
            )
        }

        private fun buildLatestBarVal(): BotVal.DictVal {
            val c = ctx.candles.lastOrNull() ?: OhlcvCandle(System.currentTimeMillis(), 0.0, 0.0, 0.0, 0.0, 0.0)
            return candleToDict(c)
        }

        private fun candleToDict(c: OhlcvCandle): BotVal.DictVal {
            val hour = Instant.ofEpochMilli(c.timestampMs).atOffset(ZoneOffset.UTC).hour.toDouble()
            return dictOf(
                "symbol" to BotVal.StrVal(ctx.symbol),
                "timeframe" to BotVal.StrVal(ctx.timeframe),
                "time" to BotVal.NumVal(c.timestampMs.toDouble()),
                "hour" to BotVal.NumVal(hour),
                "open" to BotVal.NumVal(c.open),
                "high" to BotVal.NumVal(c.high),
                "low" to BotVal.NumVal(c.low),
                "close" to BotVal.NumVal(c.close),
                "volume" to BotVal.NumVal(c.volume)
            )
        }

        private fun dictOf(vararg pairs: Pair<String, BotVal>): BotVal.DictVal {
            val map = LinkedHashMap<String, BotVal>(pairs.size)
            pairs.forEach { (k, v) -> map[k] = v }
            return BotVal.DictVal(map)
        }

        private fun argStr(args: List<BotVal>, kwargs: Map<String, BotVal>, pos: Int, key: String): String? {
            val v = kwargs[key] ?: args.getOrNull(pos) ?: return null
            return if (v is BotVal.NoneVal) null else asStr(v)
        }

        private fun argNum(args: List<BotVal>, kwargs: Map<String, BotVal>, pos: Int, key: String): Double? {
            val v = kwargs[key] ?: args.getOrNull(pos) ?: return null
            return when (v) {
                is BotVal.NumVal -> v.v
                is BotVal.StrVal -> v.v.toDoubleOrNull()
                else -> null
            }
        }

        private fun normalizeIndex(idx: Int, size: Int, line: Int): Int {
            val actual = if (idx < 0) size + idx else idx
            if (actual !in 0 until size) {
                throw BotRuntimeException(line, "INDEX_ERROR", "Index $idx out of bounds for size $size.")
            }
            return actual
        }

        private fun isTruthy(v: BotVal): Boolean = when (v) {
            is BotVal.NoneVal -> false
            is BotVal.BoolVal -> v.v
            is BotVal.NumVal -> v.v != 0.0 && !v.v.isNaN()
            is BotVal.StrVal -> v.v.isNotEmpty()
            is BotVal.ListVal -> v.items.isNotEmpty()
            is BotVal.DictVal -> v.entries.isNotEmpty()
            else -> true
        }

        private fun asNum(v: BotVal, line: Int): Double = when (v) {
            is BotVal.NumVal -> v.v
            is BotVal.BoolVal -> if (v.v) 1.0 else 0.0
            is BotVal.StrVal -> v.v.toDoubleOrNull() ?: throw BotRuntimeException(line, "TYPE_ERROR", "Cannot convert '${v.v}' to number.")
            else -> throw BotRuntimeException(line, "TYPE_ERROR", "Expected numeric value.")
        }

        private fun asStr(v: BotVal): String = when (v) {
            is BotVal.NoneVal -> "None"
            is BotVal.BoolVal -> if (v.v) "True" else "False"
            is BotVal.NumVal -> if (v.v == floor(v.v) && abs(v.v) < 1e12) v.v.toLong().toString() else String.format(Locale.US, "%.5f", v.v).trimEnd('0').trimEnd('.')
            is BotVal.StrVal -> v.v
            is BotVal.ListVal -> "[${v.items.joinToString(", ") { asStr(it) }}]"
            is BotVal.DictVal -> "{${v.entries.entries.joinToString(", ") { "${it.key}: ${asStr(it.value)}" }}}"
            else -> v.toString()
        }

        private fun valuesEqual(a: BotVal, b: BotVal): Boolean = when {
            a is BotVal.NoneVal && b is BotVal.NoneVal -> true
            a is BotVal.NumVal && b is BotVal.NumVal -> abs(a.v - b.v) < 1e-9
            a is BotVal.BoolVal && b is BotVal.BoolVal -> a.v == b.v
            a is BotVal.StrVal && b is BotVal.StrVal -> a.v == b.v
            else -> false
        }

        private fun containsVal(container: BotVal, needle: BotVal): Boolean = when (container) {
            is BotVal.ListVal -> container.items.any { valuesEqual(it, needle) }
            is BotVal.DictVal -> asStr(needle) in container.entries
            is BotVal.StrVal -> container.v.contains(asStr(needle))
            else -> false
        }

        private fun encodeStateValue(v: BotVal): String? = when (v) {
            is BotVal.NoneVal -> "N:"
            is BotVal.BoolVal -> "B:${v.v}"
            is BotVal.NumVal -> "D:${v.v}"
            is BotVal.StrVal -> "S:${v.v.replace("\n", " ").take(200)}"
            else -> null
        }

        private fun decodeStateValue(raw: String): BotVal = when {
            raw.startsWith("N:") -> BotVal.NoneVal
            raw.startsWith("B:") -> BotVal.BoolVal(raw.removePrefix("B:").toBoolean())
            raw.startsWith("D:") -> BotVal.NumVal(raw.removePrefix("D:").toDoubleOrNull() ?: 0.0)
            raw.startsWith("S:") -> BotVal.StrVal(raw.removePrefix("S:"))
            else -> BotVal.StrVal(raw)
        }
    }
}
