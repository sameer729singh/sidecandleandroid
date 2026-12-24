package com.sidecandle.app.customstrategy

/**
 * Pure-Kotlin security scanner, indentation-aware lexer, and AST parser for
 * MT5-style Python bot classes (`class MyBot(Bot):`).
 *
 * Security Policy:
 * - Zero Dynamic Code Loading (.dex/.jar/.so) — Play Policy compliant.
 * - Allow-list imports ONLY: `math` (built-in math helpers).
 * - Blocks file I/O, networking, OS/process calls, reflection, and unsafe built-ins with line numbers.
 */
internal class BotCompileException(
    val line: Int,
    val column: Int = 1,
    val code: String = "SYNTAX_ERROR",
    override val message: String
) : RuntimeException(message)

internal sealed interface BotStmt {
    val line: Int
    data class ClassDef(
        val name: String,
        val baseName: String?,
        val methods: List<FuncDef>,
        override val line: Int
    ) : BotStmt

    data class FuncDef(
        val name: String,
        val params: List<Pair<String, BotExpr?>>,
        val body: List<BotStmt>,
        override val line: Int
    ) : BotStmt

    data class ImportStmt(
        val module: String,
        val importedNames: List<Pair<String, String>>, // orig -> alias
        val moduleAlias: String?,
        override val line: Int
    ) : BotStmt

    data class VarAssign(val name: String, val value: BotExpr, override val line: Int) : BotStmt
    data class AttrAssign(val target: BotExpr, val attr: String, val value: BotExpr, override val line: Int) : BotStmt
    data class IndexAssign(val target: BotExpr, val index: BotExpr, val value: BotExpr, override val line: Int) : BotStmt
    data class AugAssign(val target: BotExpr, val op: String, val value: BotExpr, override val line: Int) : BotStmt
    data class IfStmt(
        val branches: List<Pair<BotExpr, List<BotStmt>>>,
        val elseBody: List<BotStmt>,
        override val line: Int
    ) : BotStmt

    data class ForStmt(val varName: String, val iterable: BotExpr, val body: List<BotStmt>, override val line: Int) : BotStmt
    data class WhileStmt(val condition: BotExpr, val body: List<BotStmt>, override val line: Int) : BotStmt
    data class ReturnStmt(val value: BotExpr?, override val line: Int) : BotStmt
    data class BreakStmt(override val line: Int) : BotStmt
    data class ContinueStmt(override val line: Int) : BotStmt
    data class PassStmt(override val line: Int) : BotStmt
    data class ExprStmt(val expr: BotExpr, override val line: Int) : BotStmt
}

internal sealed interface BotExpr {
    val line: Int
    data class NumLit(val value: Double, override val line: Int) : BotExpr
    data class StrLit(val value: String, override val line: Int) : BotExpr
    data class FStrLit(val template: String, override val line: Int) : BotExpr
    data class BoolLit(val value: Boolean, override val line: Int) : BotExpr
    data class NoneLit(override val line: Int) : BotExpr
    data class Ident(val name: String, override val line: Int) : BotExpr
    data class ListLit(val items: List<BotExpr>, override val line: Int) : BotExpr
    data class DictLit(val entries: List<Pair<BotExpr, BotExpr>>, override val line: Int) : BotExpr
    data class Unary(val op: String, val expr: BotExpr, override val line: Int) : BotExpr
    data class Binary(val op: String, val left: BotExpr, val right: BotExpr, override val line: Int) : BotExpr
    data class Ternary(val condition: BotExpr, val ifTrue: BotExpr, val ifFalse: BotExpr, override val line: Int) : BotExpr
    data class Call(
        val callee: BotExpr,
        val args: List<BotExpr>,
        val kwargs: List<Pair<String, BotExpr>>,
        override val line: Int
    ) : BotExpr

    data class Attr(val target: BotExpr, val name: String, override val line: Int) : BotExpr
    data class Index(val target: BotExpr, val index: BotExpr, override val line: Int) : BotExpr
    data class Slice(val target: BotExpr, val start: BotExpr?, val end: BotExpr?, override val line: Int) : BotExpr
}

internal data class CompiledBotProgram(
    val statements: List<BotStmt>,
    val botClass: BotStmt.ClassDef
)

internal object Mt5BotSecurityScanner {
    private val ALLOWED_MODULES = setOf("math")

    private val IMPORT_REGEX = Regex("""^\s*import\s+([A-Za-z_][A-Za-z0-9_.]*)(?:\s+as\s+[A-Za-z_][A-Za-z0-9_]*)?\s*$""")
    private val FROM_IMPORT_REGEX = Regex("""^\s*from\s+([A-Za-z_][A-Za-z0-9_.]*)\s+import\s+.+$""")
    private val BANNED_CALLS = Regex(
        """\b(open|exec|eval|compile|__import__|getattr|setattr|delattr|globals|locals|vars|input|breakpoint|memoryview|type)\s*\("""
    )
    private val BANNED_NAMESPACES = Regex(
        """\b(os|sys|subprocess|socket|urllib|http|requests|shutil|pathlib|ctypes|pickle|io|threading|multiprocessing|java|android|Runtime|ProcessBuilder)\."""
    )
    private val DUNDER_ACCESS = Regex("""__[a-zA-Z0-9_]+__""")

    fun scan(code: String): List<CodeDiagnostic> {
        val diagnostics = mutableListOf<CodeDiagnostic>()
        val lines = code.replace("\r\n", "\n").split("\n")
        lines.forEachIndexed { idx, rawLine ->
            val lineNum = idx + 1
            val stripped = stripCommentOutsideQuotes(rawLine)
            if (stripped.isBlank()) return@forEachIndexed

            val trimmed = stripped.trim()
            if (trimmed.startsWith("import ") || trimmed.startsWith("from ")) {
                val modName = IMPORT_REGEX.matchEntire(trimmed)?.groupValues?.get(1)
                    ?: FROM_IMPORT_REGEX.matchEntire(trimmed)?.groupValues?.get(1)
                    ?: trimmed.removePrefix("import ").removePrefix("from ").substringBefore(" ").trim()
                val rootMod = modName.substringBefore(".")
                if (rootMod !in ALLOWED_MODULES) {
                    diagnostics += CodeDiagnostic(
                        line = lineNum,
                        column = 1,
                        severity = DiagnosticSeverity.ERROR,
                        code = "SECURITY_IMPORT_BLOCKED",
                        message = "Import '$modName' is blocked in sandbox. Only 'math' is allow-listed (indicators are built into self.indicators)."
                    )
                }
            }

            BANNED_CALLS.find(stripped)?.let { match ->
                diagnostics += CodeDiagnostic(
                    line = lineNum,
                    column = match.range.first + 1,
                    severity = DiagnosticSeverity.ERROR,
                    code = "SECURITY_BUILTIN_BLOCKED",
                    message = "Built-in '${match.groupValues[1]}()' is blocked for sandbox safety."
                )
            }

            BANNED_NAMESPACES.find(stripped)?.let { match ->
                diagnostics += CodeDiagnostic(
                    line = lineNum,
                    column = match.range.first + 1,
                    severity = DiagnosticSeverity.ERROR,
                    code = "SECURITY_NAMESPACE_BLOCKED",
                    message = "OS/network/file namespace '${match.groupValues[1]}' is prohibited in sandbox."
                )
            }

            DUNDER_ACCESS.find(stripped)?.let { match ->
                if (match.value != "__init__") {
                    diagnostics += CodeDiagnostic(
                        line = lineNum,
                        column = match.range.first + 1,
                        severity = DiagnosticSeverity.ERROR,
                        code = "SECURITY_DUNDER_BLOCKED",
                        message = "Internal dunder attribute '${match.value}' is prohibited in sandbox."
                    )
                }
            }
        }
        return diagnostics
    }

    internal fun stripCommentOutsideQuotes(line: String): String {
        var inSingle = false
        var inDouble = false
        var escaped = false
        for (i in line.indices) {
            val c = line[i]
            if (escaped) {
                escaped = false
                continue
            }
            if (c == '\\' && (inSingle || inDouble)) {
                escaped = true
                continue
            }
            if (c == '\'' && !inDouble) inSingle = !inSingle
            else if (c == '"' && !inSingle) inDouble = !inDouble
            else if (c == '#' && !inSingle && !inDouble) return line.substring(0, i)
        }
        return line
    }
}

internal enum class BotTokType {
    IDENT, NUMBER, STRING, FSTRING,
    CLASS, DEF, RETURN, IF, ELIF, ELSE, FOR, IN, WHILE, BREAK, CONTINUE, PASS,
    AND, OR, NOT, TRUE, FALSE, NONE, IMPORT, FROM, AS, IS,
    LPAREN, RPAREN, LBRACKET, RBRACKET, LBRACE, RBRACE,
    COLON, COMMA, DOT,
    PLUS, MINUS, STAR, SLASH, FLOOR_DIV, PERCENT, POWER,
    EQ, NEQ, LT, LTE, GT, GTE,
    ASSIGN, PLUS_EQ, MINUS_EQ, STAR_EQ, SLASH_EQ,
    NEWLINE, INDENT, DEDENT, EOF
}

internal data class BotToken(
    val type: BotTokType,
    val text: String,
    val line: Int,
    val col: Int
)

internal class Mt5BotLexer(private val source: String) {
    private val keywords = mapOf(
        "class" to BotTokType.CLASS,
        "def" to BotTokType.DEF,
        "return" to BotTokType.RETURN,
        "if" to BotTokType.IF,
        "elif" to BotTokType.ELIF,
        "else" to BotTokType.ELSE,
        "for" to BotTokType.FOR,
        "in" to BotTokType.IN,
        "while" to BotTokType.WHILE,
        "break" to BotTokType.BREAK,
        "continue" to BotTokType.CONTINUE,
        "pass" to BotTokType.PASS,
        "and" to BotTokType.AND,
        "or" to BotTokType.OR,
        "not" to BotTokType.NOT,
        "True" to BotTokType.TRUE,
        "False" to BotTokType.FALSE,
        "None" to BotTokType.NONE,
        "import" to BotTokType.IMPORT,
        "from" to BotTokType.FROM,
        "as" to BotTokType.AS,
        "is" to BotTokType.IS
    )

    fun tokenize(): List<BotToken> {
        val tokens = mutableListOf<BotToken>()
        val indentStack = ArrayDeque<Int>().apply { addLast(0) }
        val lines = source.replace("\r\n", "\n").replace("\t", "    ").split("\n")
        var bracketDepth = 0

        for (lineIdx in lines.indices) {
            val lineNum = lineIdx + 1
            val raw = lines[lineIdx]
            var i = 0
            while (i < raw.length && raw[i] == ' ') i++
            if (i >= raw.length || raw[i] == '#') continue

            if (bracketDepth == 0) {
                val indent = i
                val current = indentStack.last()
                if (indent > current) {
                    indentStack.addLast(indent)
                    tokens += BotToken(BotTokType.INDENT, "", lineNum, 1)
                } else if (indent < current) {
                    while (indentStack.size > 1 && indentStack.last() > indent) {
                        indentStack.removeLast()
                        tokens += BotToken(BotTokType.DEDENT, "", lineNum, 1)
                    }
                    if (indentStack.last() != indent) {
                        throw BotCompileException(lineNum, 1, "INDENT_ERROR", "Inconsistent indentation.")
                    }
                }
            }

            while (i < raw.length) {
                val c = raw[i]
                if (c == ' ') {
                    i++
                    continue
                }
                if (c == '#') break

                val col = i + 1
                // f-string: f"..." or f'...'
                if ((c == 'f' || c == 'F') && i + 1 < raw.length && (raw[i + 1] == '"' || raw[i + 1] == '\'')) {
                    val quote = raw[i + 1]
                    i += 2
                    val (content, nextIdx) = readQuotedString(raw, i, quote, lineNum, col)
                    i = nextIdx
                    tokens += BotToken(BotTokType.FSTRING, content, lineNum, col)
                    continue
                }

                // String literal (including triple quotes on single line)
                if (c == '"' || c == '\'') {
                    if (i + 2 < raw.length && raw[i + 1] == c && raw[i + 2] == c) {
                        val endTriple = raw.indexOf("$c$c$c", i + 3)
                        if (endTriple >= 0) {
                            tokens += BotToken(BotTokType.STRING, raw.substring(i + 3, endTriple), lineNum, col)
                            i = endTriple + 3
                            continue
                        }
                    }
                    i++
                    val (content, nextIdx) = readQuotedString(raw, i, c, lineNum, col)
                    i = nextIdx
                    tokens += BotToken(BotTokType.STRING, content, lineNum, col)
                    continue
                }

                // Number literal
                if (c.isDigit() || (c == '.' && i + 1 < raw.length && raw[i + 1].isDigit())) {
                    val start = i
                    var hasDot = false
                    while (i < raw.length && (raw[i].isDigit() || (!hasDot && raw[i] == '.'))) {
                        if (raw[i] == '.') hasDot = true
                        i++
                    }
                    if (i < raw.length && (raw[i] == 'e' || raw[i] == 'E')) {
                        i++
                        if (i < raw.length && (raw[i] == '+' || raw[i] == '-')) i++
                        while (i < raw.length && raw[i].isDigit()) i++
                    }
                    tokens += BotToken(BotTokType.NUMBER, raw.substring(start, i), lineNum, col)
                    continue
                }

                // Identifier / keyword
                if (c.isLetter() || c == '_') {
                    val start = i
                    while (i < raw.length && (raw[i].isLetterOrDigit() || raw[i] == '_')) i++
                    val word = raw.substring(start, i)
                    val type = keywords[word] ?: BotTokType.IDENT
                    tokens += BotToken(type, word, lineNum, col)
                    continue
                }

                // Two-character operators
                val two = if (i + 1 < raw.length) raw.substring(i, i + 2) else ""
                val twoTok = when (two) {
                    "==" -> BotTokType.EQ
                    "!=" -> BotTokType.NEQ
                    "<=" -> BotTokType.LTE
                    ">=" -> BotTokType.GTE
                    "+=" -> BotTokType.PLUS_EQ
                    "-=" -> BotTokType.MINUS_EQ
                    "*=" -> BotTokType.STAR_EQ
                    "/=" -> BotTokType.SLASH_EQ
                    "//" -> BotTokType.FLOOR_DIV
                    "**" -> BotTokType.POWER
                    else -> null
                }
                if (twoTok != null) {
                    tokens += BotToken(twoTok, two, lineNum, col)
                    i += 2
                    continue
                }

                val oneTok = when (c) {
                    '(' -> { bracketDepth++; BotTokType.LPAREN }
                    ')' -> { bracketDepth = (bracketDepth - 1).coerceAtLeast(0); BotTokType.RPAREN }
                    '[' -> { bracketDepth++; BotTokType.LBRACKET }
                    ']' -> { bracketDepth = (bracketDepth - 1).coerceAtLeast(0); BotTokType.RBRACKET }
                    '{' -> { bracketDepth++; BotTokType.LBRACE }
                    '}' -> { bracketDepth = (bracketDepth - 1).coerceAtLeast(0); BotTokType.RBRACE }
                    ':' -> BotTokType.COLON
                    ',' -> BotTokType.COMMA
                    '.' -> BotTokType.DOT
                    '+' -> BotTokType.PLUS
                    '-' -> BotTokType.MINUS
                    '*' -> BotTokType.STAR
                    '/' -> BotTokType.SLASH
                    '%' -> BotTokType.PERCENT
                    '<' -> BotTokType.LT
                    '>' -> BotTokType.GT
                    '=' -> BotTokType.ASSIGN
                    else -> throw BotCompileException(lineNum, col, "LEX_ERROR", "Unexpected character '$c'.")
                }
                tokens += BotToken(oneTok, c.toString(), lineNum, col)
                i++
            }

            if (bracketDepth == 0) {
                tokens += BotToken(BotTokType.NEWLINE, "\n", lineNum, raw.length + 1)
            }
        }

        val lastLine = lines.size.coerceAtLeast(1)
        while (indentStack.size > 1) {
            indentStack.removeLast()
            tokens += BotToken(BotTokType.DEDENT, "", lastLine, 1)
        }
        tokens += BotToken(BotTokType.EOF, "", lastLine, 1)
        return tokens
    }

    private fun readQuotedString(raw: String, startIdx: Int, quote: Char, lineNum: Int, col: Int): Pair<String, Int> {
        val sb = StringBuilder()
        var i = startIdx
        while (i < raw.length && raw[i] != quote) {
            if (raw[i] == '\\' && i + 1 < raw.length) {
                i++
                when (raw[i]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    '\\' -> sb.append('\\')
                    '"' -> sb.append('"')
                    '\'' -> sb.append('\'')
                    else -> sb.append(raw[i])
                }
            } else {
                sb.append(raw[i])
            }
            i++
        }
        if (i >= raw.length || raw[i] != quote) {
            throw BotCompileException(lineNum, col, "UNTERMINATED_STRING", "Unterminated string literal.")
        }
        return sb.toString() to (i + 1)
    }
}

internal class Mt5BotParser(private val tokens: List<BotToken>) {
    private var pos = 0

    private fun peek(offset: Int = 0): BotToken = tokens[(pos + offset).coerceAtMost(tokens.lastIndex)]
    private fun advance(): BotToken = tokens[pos++].also { if (pos > tokens.lastIndex) pos = tokens.lastIndex }
    private fun check(type: BotTokType): Boolean = peek().type == type
    private fun match(vararg types: BotTokType): Boolean {
        if (types.any { check(it) }) {
            advance()
            return true
        }
        return false
    }

    private fun expect(type: BotTokType, msg: String): BotToken {
        if (check(type)) return advance()
        val tok = peek()
        throw BotCompileException(tok.line, tok.col, "SYNTAX_ERROR", "$msg (found '${tok.text.ifBlank { tok.type.name }}')")
    }

    private fun skipNewlines() {
        while (match(BotTokType.NEWLINE)) { /* skip */ }
    }

    fun parseProgram(): List<BotStmt> {
        val stmts = mutableListOf<BotStmt>()
        skipNewlines()
        while (!check(BotTokType.EOF)) {
            stmts += parseStmt()
            skipNewlines()
        }
        return stmts
    }

    private fun parseStmt(): BotStmt {
        return when (peek().type) {
            BotTokType.CLASS -> parseClassDef()
            BotTokType.DEF -> parseFuncDef()
            BotTokType.IMPORT -> parseImport()
            BotTokType.FROM -> parseFromImport()
            BotTokType.IF -> parseIf()
            BotTokType.FOR -> parseFor()
            BotTokType.WHILE -> parseWhile()
            BotTokType.RETURN -> parseReturn()
            BotTokType.BREAK -> { val t = advance(); consumeLineEnd(); BotStmt.BreakStmt(t.line) }
            BotTokType.CONTINUE -> { val t = advance(); consumeLineEnd(); BotStmt.ContinueStmt(t.line) }
            BotTokType.PASS -> { val t = advance(); consumeLineEnd(); BotStmt.PassStmt(t.line) }
            else -> parseSimpleStmt()
        }
    }

    private fun parseClassDef(): BotStmt.ClassDef {
        val tok = expect(BotTokType.CLASS, "Expected 'class'")
        val name = expect(BotTokType.IDENT, "Expected class name").text
        var baseName: String? = null
        if (match(BotTokType.LPAREN)) {
            if (!check(BotTokType.RPAREN)) {
                baseName = expect(BotTokType.IDENT, "Expected base class name").text
            }
            expect(BotTokType.RPAREN, "Expected ')' after base class")
        }
        expect(BotTokType.COLON, "Expected ':' after class header")
        val body = parseBlock()
        val methods = mutableListOf<BotStmt.FuncDef>()
        body.forEach { s ->
            when (s) {
                is BotStmt.FuncDef -> methods += s
                is BotStmt.PassStmt -> Unit
                is BotStmt.ExprStmt -> Unit // docstring allowed
                else -> throw BotCompileException(s.line, 1, "SYNTAX_ERROR", "Only method definitions (def ...) are supported directly inside a Bot class.")
            }
        }
        return BotStmt.ClassDef(name, baseName, methods, tok.line)
    }

    private fun parseFuncDef(): BotStmt.FuncDef {
        val tok = expect(BotTokType.DEF, "Expected 'def'")
        val name = expect(BotTokType.IDENT, "Expected function name").text
        expect(BotTokType.LPAREN, "Expected '('")
        val params = mutableListOf<Pair<String, BotExpr?>>()
        if (!check(BotTokType.RPAREN)) {
            do {
                val pName = expect(BotTokType.IDENT, "Expected parameter name").text
                // Optional type annotation `: float` ignored gracefully
                if (match(BotTokType.COLON)) {
                    parseExpr()
                }
                val defVal = if (match(BotTokType.ASSIGN)) parseExpr() else null
                params += pName to defVal
            } while (match(BotTokType.COMMA))
        }
        expect(BotTokType.RPAREN, "Expected ')'")
        expect(BotTokType.COLON, "Expected ':' after def signature")
        val body = parseBlock()
        return BotStmt.FuncDef(name, params, body, tok.line)
    }

    private fun parseImport(): BotStmt.ImportStmt {
        val tok = expect(BotTokType.IMPORT, "Expected 'import'")
        val mod = expect(BotTokType.IDENT, "Expected module name").text
        val alias = if (match(BotTokType.AS)) expect(BotTokType.IDENT, "Expected module alias").text else null
        consumeLineEnd()
        return BotStmt.ImportStmt(mod, emptyList(), alias, tok.line)
    }

    private fun parseFromImport(): BotStmt.ImportStmt {
        val tok = expect(BotTokType.FROM, "Expected 'from'")
        val mod = expect(BotTokType.IDENT, "Expected module name").text
        expect(BotTokType.IMPORT, "Expected 'import'")
        val names = mutableListOf<Pair<String, String>>()
        do {
            val orig = expect(BotTokType.IDENT, "Expected imported symbol").text
            val alias = if (match(BotTokType.AS)) expect(BotTokType.IDENT, "Expected alias").text else orig
            names += orig to alias
        } while (match(BotTokType.COMMA))
        consumeLineEnd()
        return BotStmt.ImportStmt(mod, names, null, tok.line)
    }

    private fun parseIf(): BotStmt.IfStmt {
        val tok = expect(BotTokType.IF, "Expected 'if'")
        val branches = mutableListOf<Pair<BotExpr, List<BotStmt>>>()
        val firstCond = parseExpr()
        expect(BotTokType.COLON, "Expected ':' after if condition")
        branches += firstCond to parseBlock()
        skipNewlines()
        while (match(BotTokType.ELIF)) {
            val cond = parseExpr()
            expect(BotTokType.COLON, "Expected ':' after elif condition")
            branches += cond to parseBlock()
            skipNewlines()
        }
        val elseBody = if (match(BotTokType.ELSE)) {
            expect(BotTokType.COLON, "Expected ':' after else")
            parseBlock()
        } else {
            emptyList()
        }
        return BotStmt.IfStmt(branches, elseBody, tok.line)
    }

    private fun parseFor(): BotStmt.ForStmt {
        val tok = expect(BotTokType.FOR, "Expected 'for'")
        val varName = expect(BotTokType.IDENT, "Expected loop variable").text
        expect(BotTokType.IN, "Expected 'in'")
        val iter = parseExpr()
        expect(BotTokType.COLON, "Expected ':' after for header")
        val body = parseBlock()
        return BotStmt.ForStmt(varName, iter, body, tok.line)
    }

    private fun parseWhile(): BotStmt.WhileStmt {
        val tok = expect(BotTokType.WHILE, "Expected 'while'")
        val cond = parseExpr()
        expect(BotTokType.COLON, "Expected ':' after while condition")
        val body = parseBlock()
        return BotStmt.WhileStmt(cond, body, tok.line)
    }

    private fun parseReturn(): BotStmt.ReturnStmt {
        val tok = expect(BotTokType.RETURN, "Expected 'return'")
        val value = if (check(BotTokType.NEWLINE) || check(BotTokType.DEDENT) || check(BotTokType.EOF)) null else parseExpr()
        consumeLineEnd()
        return BotStmt.ReturnStmt(value, tok.line)
    }

    private fun parseSimpleStmt(): BotStmt {
        val expr = parseExpr()
        val line = expr.line
        return when (peek().type) {
            BotTokType.ASSIGN -> {
                advance()
                val rhs = parseExpr()
                consumeLineEnd()
                when (expr) {
                    is BotExpr.Ident -> BotStmt.VarAssign(expr.name, rhs, line)
                    is BotExpr.Attr -> BotStmt.AttrAssign(expr.target, expr.name, rhs, line)
                    is BotExpr.Index -> BotStmt.IndexAssign(expr.target, expr.index, rhs, line)
                    else -> throw BotCompileException(line, 1, "SYNTAX_ERROR", "Invalid assignment target.")
                }
            }
            BotTokType.PLUS_EQ, BotTokType.MINUS_EQ, BotTokType.STAR_EQ, BotTokType.SLASH_EQ -> {
                val op = advance().text
                val rhs = parseExpr()
                consumeLineEnd()
                BotStmt.AugAssign(expr, op, rhs, line)
            }
            else -> {
                consumeLineEnd()
                BotStmt.ExprStmt(expr, line)
            }
        }
    }

    private fun parseBlock(): List<BotStmt> {
        expect(BotTokType.NEWLINE, "Expected newline before indented block")
        skipNewlines()
        expect(BotTokType.INDENT, "Expected indented block")
        val stmts = mutableListOf<BotStmt>()
        skipNewlines()
        while (!check(BotTokType.DEDENT) && !check(BotTokType.EOF)) {
            stmts += parseStmt()
            skipNewlines()
        }
        if (check(BotTokType.DEDENT)) advance()
        return stmts
    }

    private fun consumeLineEnd() {
        if (check(BotTokType.NEWLINE)) advance()
    }

    private fun parseExpr(): BotExpr = parseTernary()

    private fun parseTernary(): BotExpr {
        val expr = parseOr()
        if (match(BotTokType.IF)) {
            val cond = parseOr()
            expect(BotTokType.ELSE, "Expected 'else' in conditional expression")
            val ifFalse = parseTernary()
            return BotExpr.Ternary(cond, expr, ifFalse, expr.line)
        }
        return expr
    }

    private fun parseOr(): BotExpr {
        var left = parseAnd()
        while (match(BotTokType.OR)) {
            val right = parseAnd()
            left = BotExpr.Binary("or", left, right, left.line)
        }
        return left
    }

    private fun parseAnd(): BotExpr {
        var left = parseNot()
        while (match(BotTokType.AND)) {
            val right = parseNot()
            left = BotExpr.Binary("and", left, right, left.line)
        }
        return left
    }

    private fun parseNot(): BotExpr {
        if (check(BotTokType.NOT)) {
            val tok = advance()
            return BotExpr.Unary("not", parseNot(), tok.line)
        }
        return parseComparison()
    }

    private fun parseComparison(): BotExpr {
        var left = parseAdditive()
        while (true) {
            val op = when {
                match(BotTokType.EQ) -> "=="
                match(BotTokType.NEQ) -> "!="
                match(BotTokType.LT) -> "<"
                match(BotTokType.LTE) -> "<="
                match(BotTokType.GT) -> ">"
                match(BotTokType.GTE) -> ">="
                match(BotTokType.IN) -> "in"
                check(BotTokType.NOT) && peek(1).type == BotTokType.IN -> { advance(); advance(); "not in" }
                check(BotTokType.IS) && peek(1).type == BotTokType.NOT -> { advance(); advance(); "is not" }
                match(BotTokType.IS) -> "is"
                else -> break
            }
            val right = parseAdditive()
            left = BotExpr.Binary(op, left, right, left.line)
        }
        return left
    }

    private fun parseAdditive(): BotExpr {
        var left = parseMultiplicative()
        while (true) {
            val op = when {
                match(BotTokType.PLUS) -> "+"
                match(BotTokType.MINUS) -> "-"
                else -> break
            }
            left = BotExpr.Binary(op, left, parseMultiplicative(), left.line)
        }
        return left
    }

    private fun parseMultiplicative(): BotExpr {
        var left = parseUnary()
        while (true) {
            val op = when {
                match(BotTokType.STAR) -> "*"
                match(BotTokType.SLASH) -> "/"
                match(BotTokType.FLOOR_DIV) -> "//"
                match(BotTokType.PERCENT) -> "%"
                else -> break
            }
            left = BotExpr.Binary(op, left, parseUnary(), left.line)
        }
        return left
    }

    private fun parseUnary(): BotExpr {
        return when {
            check(BotTokType.MINUS) -> { val t = advance(); BotExpr.Unary("-", parseUnary(), t.line) }
            check(BotTokType.PLUS) -> { val t = advance(); BotExpr.Unary("+", parseUnary(), t.line) }
            else -> parsePower()
        }
    }

    private fun parsePower(): BotExpr {
        val base = parsePostfix()
        if (match(BotTokType.POWER)) {
            return BotExpr.Binary("**", base, parseUnary(), base.line)
        }
        return base
    }

    private fun parsePostfix(): BotExpr {
        var expr = parsePrimary()
        while (true) {
            when {
                match(BotTokType.DOT) -> {
                    val name = expect(BotTokType.IDENT, "Expected attribute name after '.'").text
                    expr = BotExpr.Attr(expr, name, expr.line)
                }
                match(BotTokType.LPAREN) -> {
                    val args = mutableListOf<BotExpr>()
                    val kwargs = mutableListOf<Pair<String, BotExpr>>()
                    if (!check(BotTokType.RPAREN)) {
                        do {
                            if (check(BotTokType.RPAREN)) break // trailing comma
                            if (check(BotTokType.IDENT) && peek(1).type == BotTokType.ASSIGN) {
                                val kName = advance().text
                                advance() // '='
                                kwargs += kName to parseExpr()
                            } else {
                                args += parseExpr()
                            }
                        } while (match(BotTokType.COMMA))
                    }
                    expect(BotTokType.RPAREN, "Expected ')' after arguments")
                    expr = BotExpr.Call(expr, args, kwargs, expr.line)
                }
                match(BotTokType.LBRACKET) -> {
                    if (check(BotTokType.COLON)) {
                        advance()
                        val endExpr = if (check(BotTokType.RBRACKET)) null else parseExpr()
                        expect(BotTokType.RBRACKET, "Expected ']'")
                        expr = BotExpr.Slice(expr, null, endExpr, expr.line)
                    } else {
                        val first = parseExpr()
                        if (match(BotTokType.COLON)) {
                            val endExpr = if (check(BotTokType.RBRACKET)) null else parseExpr()
                            expect(BotTokType.RBRACKET, "Expected ']'")
                            expr = BotExpr.Slice(expr, first, endExpr, expr.line)
                        } else {
                            expect(BotTokType.RBRACKET, "Expected ']'")
                            expr = BotExpr.Index(expr, first, expr.line)
                        }
                    }
                }
                else -> break
            }
        }
        return expr
    }

    private fun parsePrimary(): BotExpr {
        val tok = peek()
        return when (tok.type) {
            BotTokType.NUMBER -> {
                advance()
                val num = tok.text.toDoubleOrNull()
                    ?: throw BotCompileException(tok.line, tok.col, "NUMBER_ERROR", "Invalid number '${tok.text}'.")
                BotExpr.NumLit(num, tok.line)
            }
            BotTokType.STRING -> { advance(); BotExpr.StrLit(tok.text, tok.line) }
            BotTokType.FSTRING -> { advance(); BotExpr.FStrLit(tok.text, tok.line) }
            BotTokType.TRUE -> { advance(); BotExpr.BoolLit(true, tok.line) }
            BotTokType.FALSE -> { advance(); BotExpr.BoolLit(false, tok.line) }
            BotTokType.NONE -> { advance(); BotExpr.NoneLit(tok.line) }
            BotTokType.IDENT -> { advance(); BotExpr.Ident(tok.text, tok.line) }
            BotTokType.LPAREN -> {
                advance()
                if (match(BotTokType.RPAREN)) return BotExpr.ListLit(emptyList(), tok.line)
                val first = parseExpr()
                if (match(BotTokType.COMMA)) {
                    val items = mutableListOf(first)
                    if (!check(BotTokType.RPAREN)) {
                        do {
                            if (check(BotTokType.RPAREN)) break
                            items += parseExpr()
                        } while (match(BotTokType.COMMA))
                    }
                    expect(BotTokType.RPAREN, "Expected ')'")
                    BotExpr.ListLit(items, tok.line)
                } else {
                    expect(BotTokType.RPAREN, "Expected ')'")
                    first
                }
            }
            BotTokType.LBRACKET -> {
                advance()
                val items = mutableListOf<BotExpr>()
                if (!check(BotTokType.RBRACKET)) {
                    do {
                        if (check(BotTokType.RBRACKET)) break
                        items += parseExpr()
                    } while (match(BotTokType.COMMA))
                }
                expect(BotTokType.RBRACKET, "Expected ']'")
                BotExpr.ListLit(items, tok.line)
            }
            BotTokType.LBRACE -> {
                advance()
                val entries = mutableListOf<Pair<BotExpr, BotExpr>>()
                if (!check(BotTokType.RBRACE)) {
                    do {
                        if (check(BotTokType.RBRACE)) break
                        val k = parseExpr()
                        expect(BotTokType.COLON, "Expected ':' in dictionary literal")
                        val v = parseExpr()
                        entries += k to v
                    } while (match(BotTokType.COMMA))
                }
                expect(BotTokType.RBRACE, "Expected '}'")
                BotExpr.DictLit(entries, tok.line)
            }
            else -> throw BotCompileException(
                tok.line,
                tok.col,
                "SYNTAX_ERROR",
                "Unexpected token '${tok.text.ifBlank { tok.type.name }}'."
            )
        }
    }
}
