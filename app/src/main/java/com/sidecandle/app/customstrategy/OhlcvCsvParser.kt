package com.sidecandle.app.customstrategy

import com.sidecandle.app.db.CustomStrategyEntity
import com.sidecandle.app.db.RecordedCandleEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

data class CsvImportResult(
    val candles: List<RecordedCandleEntity>,
    val skippedRows: Int,
    val errorMessage: String? = null
)

data class ImportedStrategyDraft(
    val name: String,
    val description: String,
    val language: StrategyLanguage,
    val instrumentsCsv: String,
    val timeframe: String,
    val code: String
)

/**
 * Pure-Kotlin OHLCV CSV parser (TradingView export & standard CSV compatible) and
 * strategy file import/export serializer (.scstrat / .py / .pine).
 */
object OhlcvCsvParser {

    fun parseOhlcvCsv(
        csvContent: String,
        symbol: String,
        timeframe: String,
        datasetLabel: String
    ): CsvImportResult {
        val lines = csvContent.replace("\r\n", "\n").split("\n")
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        if (lines.isEmpty()) {
            return CsvImportResult(emptyList(), 0, "CSV file is empty.")
        }

        val firstCols = lines.first().split(",").map { it.trim().lowercase(Locale.US).removeSurrounding("\"") }
        val hasHeader = firstCols.any {
            it.contains("open") || it.contains("close") || it.contains("time") || it.contains("date")
        }

        var timeIdx = 0
        var openIdx = 1
        var highIdx = 2
        var lowIdx = 3
        var closeIdx = 4
        var volIdx = 5

        if (hasHeader) {
            firstCols.indexOfFirst { it == "time" || it == "timestamp" || it == "date" || it == "datetime" }
                .takeIf { it >= 0 }?.let { timeIdx = it }
            firstCols.indexOfFirst { it == "open" || it == "o" }
                .takeIf { it >= 0 }?.let { openIdx = it }
            firstCols.indexOfFirst { it == "high" || it == "h" }
                .takeIf { it >= 0 }?.let { highIdx = it }
            firstCols.indexOfFirst { it == "low" || it == "l" }
                .takeIf { it >= 0 }?.let { lowIdx = it }
            firstCols.indexOfFirst { it == "close" || it == "c" }
                .takeIf { it >= 0 }?.let { closeIdx = it }
            volIdx = firstCols.indexOfFirst { it == "volume" || it == "vol" || it == "v" }
        }

        val dataLines = if (hasHeader) lines.drop(1) else lines
        val candles = ArrayList<RecordedCandleEntity>(dataLines.size)
        var skipped = 0
        val tfMs = StrategyDefaults.timeframeDurationMs(timeframe)
        val fallbackBaseMs = System.currentTimeMillis() - (dataLines.size * tfMs)
        val normSymbol = symbol.trim().uppercase(Locale.US).ifBlank { "IMPORTED" }
        val normTf = StrategyDefaults.normalizeTimeframe(timeframe)

        dataLines.forEachIndexed { idx, line ->
            val cols = line.split(",").map { it.trim().removeSurrounding("\"") }
            val maxRequired = maxOf(openIdx, highIdx, lowIdx, closeIdx)
            if (cols.size <= maxRequired) {
                skipped++
                return@forEachIndexed
            }
            val open = cols.getOrNull(openIdx)?.toDoubleOrNull()
            val high = cols.getOrNull(highIdx)?.toDoubleOrNull()
            val low = cols.getOrNull(lowIdx)?.toDoubleOrNull()
            val close = cols.getOrNull(closeIdx)?.toDoubleOrNull()
            if (open == null || high == null || low == null || close == null ||
                !open.isFinite() || !high.isFinite() || !low.isFinite() || !close.isFinite()
            ) {
                skipped++
                return@forEachIndexed
            }

            val ts = cols.getOrNull(timeIdx)?.let { parseTimestamp(it) } ?: (fallbackBaseMs + idx * tfMs)
            val vol = if (volIdx in cols.indices) cols[volIdx].toDoubleOrNull()?.takeIf { it.isFinite() } ?: 0.0 else 0.0
            val fixedHigh = maxOf(high, open, close)
            val fixedLow = minOf(low, open, close)

            candles += RecordedCandleEntity(
                symbol = normSymbol,
                timeframe = normTf,
                openTimeEpochMs = ts,
                open = open,
                high = fixedHigh,
                low = fixedLow,
                close = close,
                volume = vol,
                source = "CSV_IMPORT",
                datasetLabel = datasetLabel.ifBlank { "Imported CSV" }
            )
        }

        if (candles.isEmpty()) {
            return CsvImportResult(
                candles = emptyList(),
                skippedRows = skipped,
                errorMessage = "No valid OHLCV rows parsed. Expected columns: time,open,high,low,close[,volume]."
            )
        }

        val sorted = candles.sortedBy { it.openTimeEpochMs }.takeLast(3_000)
        return CsvImportResult(candles = sorted, skippedRows = skipped)
    }

    private fun parseTimestamp(raw: String): Long? {
        val cleaned = raw.trim()
        if (cleaned.isEmpty()) return null
        cleaned.toLongOrNull()?.let { numeric ->
            return if (numeric < 10_000_000_000L) numeric * 1000L else numeric
        }
        cleaned.toDoubleOrNull()?.toLong()?.let { numeric ->
            return if (numeric < 10_000_000_000L) numeric * 1000L else numeric
        }
        runCatching { return Instant.parse(cleaned).toEpochMilli() }
        runCatching { return OffsetDateTime.parse(cleaned).toInstant().toEpochMilli() }
        val spaceIso = cleaned.replace(" ", "T")
        runCatching { return LocalDateTime.parse(spaceIso).toInstant(ZoneOffset.UTC).toEpochMilli() }
        runCatching {
            val fmt = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm:ss")
            return LocalDateTime.parse(cleaned, fmt).toInstant(ZoneOffset.UTC).toEpochMilli()
        }
        runCatching { return LocalDate.parse(cleaned).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() }
        return null
    }

    // ==================== Strategy File Import / Export ====================

    private const val HEADER_MAGIC = "# SIDECANDLE_STRATEGY_V1"

    fun exportStrategyText(strategy: CustomStrategyEntity): String {
        return buildString {
            appendLine(HEADER_MAGIC)
            appendLine("# NAME: ${strategy.name.replace("\n", " ")}")
            appendLine("# DESCRIPTION: ${strategy.description.replace("\n", " ")}")
            appendLine("# LANGUAGE: ${strategy.language}")
            appendLine("# INSTRUMENTS: ${strategy.instrumentsCsv}")
            appendLine("# TIMEFRAME: ${strategy.timeframe}")
            appendLine("# --- CODE ---")
            append(strategy.code)
        }
    }

    fun importStrategyText(rawText: String, fallbackFileName: String = "Imported Strategy"): ImportedStrategyDraft {
        val normalized = rawText.replace("\r\n", "\n")
        val lines = normalized.split("\n")
        if (lines.firstOrNull()?.trim() == HEADER_MAGIC) {
            var name = fallbackFileName.substringBeforeLast(".")
            var desc = ""
            var lang = StrategyLanguage.PYTHON_API
            var instruments = "XAUUSD"
            var timeframe = "5m"
            var codeStartIdx = 0

            for (i in 1 until lines.size) {
                val line = lines[i]
                when {
                    line.startsWith("# NAME:") -> name = line.removePrefix("# NAME:").trim().ifBlank { name }
                    line.startsWith("# DESCRIPTION:") -> desc = line.removePrefix("# DESCRIPTION:").trim()
                    line.startsWith("# LANGUAGE:") -> lang = StrategyLanguage.fromRaw(line.removePrefix("# LANGUAGE:").trim())
                    line.startsWith("# INSTRUMENTS:") -> instruments = line.removePrefix("# INSTRUMENTS:").trim().ifBlank { "XAUUSD" }
                    line.startsWith("# TIMEFRAME:") -> timeframe = StrategyDefaults.normalizeTimeframe(line.removePrefix("# TIMEFRAME:").trim())
                    line.trim() == "# --- CODE ---" -> {
                        codeStartIdx = i + 1
                        break
                    }
                }
            }
            val code = if (codeStartIdx in lines.indices) lines.drop(codeStartIdx).joinToString("\n") else normalized
            return ImportedStrategyDraft(
                name = name,
                description = desc,
                language = lang,
                instrumentsCsv = instruments,
                timeframe = timeframe,
                code = code
            )
        }

        // Auto-detect MT5 Bot class, Pine Script, or Python-style API
        val isMt5Bot = Regex("""\bclass\s+\w+\s*\(\s*Bot\s*\)\s*:""").containsMatchIn(normalized) ||
            normalized.contains("def on_bar(") ||
            normalized.contains("def on_tick(")
        val isPine = !isMt5Bot && (normalized.contains("//@version=") ||
            normalized.contains("ta.ema(") ||
            normalized.contains("ta.rsi(") ||
            normalized.contains("strategy.entry(") ||
            normalized.contains("alertcondition(") ||
            fallbackFileName.endsWith(".pine", ignoreCase = true))

        val detectedLang = when {
            isMt5Bot -> StrategyLanguage.PYTHON_MT5_BOT
            isPine -> StrategyLanguage.PINE_COMPAT
            else -> StrategyLanguage.PYTHON_API
        }

        return ImportedStrategyDraft(
            name = fallbackFileName.substringBeforeLast(".").ifBlank { "Imported Bot" },
            description = "Imported from $fallbackFileName",
            language = detectedLang,
            instrumentsCsv = "XAUUSD",
            timeframe = "5m",
            code = normalized
        )
    }

    // ==================== Lightweight Pure-JVM Serialization for Backtest & IPC ====================

    fun serializeCandles(candles: List<OhlcvCandle>): String {
        val sb = StringBuilder(candles.size * 48)
        candles.forEachIndexed { idx, c ->
            if (idx > 0) sb.append('\n')
            sb.append(c.timestampMs).append(',')
                .append(c.open).append(',')
                .append(c.high).append(',')
                .append(c.low).append(',')
                .append(c.close).append(',')
                .append(c.volume)
        }
        return sb.toString()
    }

    fun deserializeCandles(raw: String): List<OhlcvCandle> {
        if (raw.isBlank()) return emptyList()
        val out = ArrayList<OhlcvCandle>()
        raw.split("\n").forEach { line ->
            val p = line.split(",")
            if (p.size >= 5) {
                val ts = p[0].toLongOrNull() ?: return@forEach
                val o = p[1].toDoubleOrNull() ?: return@forEach
                val h = p[2].toDoubleOrNull() ?: return@forEach
                val l = p[3].toDoubleOrNull() ?: return@forEach
                val c = p[4].toDoubleOrNull() ?: return@forEach
                val v = p.getOrNull(5)?.toDoubleOrNull() ?: 0.0
                out += OhlcvCandle(ts, o, h, l, c, v)
            }
        }
        return out
    }

    fun serializeBacktestTrades(trades: List<BacktestTradeRecord>): String {
        return trades.joinToString("\n") { t ->
            listOf(
                t.barIndex.toString(),
                t.entryTimeMs.toString(),
                t.exitTimeMs.toString(),
                t.direction,
                t.entryPrice.toString(),
                t.exitPrice.toString(),
                t.profitLoss.toString(),
                escapeField(t.reason),
                escapeField(t.exitReason)
            ).joinToString("|")
        }
    }

    fun deserializeBacktestTrades(raw: String): List<BacktestTradeRecord> {
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 9) return@mapNotNull null
            BacktestTradeRecord(
                barIndex = p[0].toIntOrNull() ?: 0,
                entryTimeMs = p[1].toLongOrNull() ?: 0L,
                exitTimeMs = p[2].toLongOrNull() ?: 0L,
                direction = p[3],
                entryPrice = p[4].toDoubleOrNull() ?: 0.0,
                exitPrice = p[5].toDoubleOrNull() ?: 0.0,
                profitLoss = p[6].toDoubleOrNull() ?: 0.0,
                reason = unescapeField(p[7]),
                exitReason = unescapeField(p[8])
            )
        }
    }

    fun serializeEquityCurve(equity: List<Double>): String =
        equity.joinToString(",") { String.format(Locale.US, "%.2f", it) }

    fun deserializeEquityCurve(raw: String): List<Double> {
        if (raw.isBlank()) return emptyList()
        return raw.split(",").mapNotNull { it.trim().toDoubleOrNull() }
    }

    // ==================== MT5 Bot Sandbox IPC Serializers ====================

    fun serializePositions(positions: List<BotPositionSnapshot>): String =
        positions.joinToString("\n") { p ->
            listOf(
                escapeField(p.id),
                escapeField(p.symbol),
                p.direction,
                p.lotSize.toString(),
                p.entryPrice.toString(),
                p.stopLoss?.toString().orEmpty(),
                p.takeProfit?.toString().orEmpty(),
                p.floatingPnl.toString()
            ).joinToString("|")
        }

    fun deserializePositions(raw: String): List<BotPositionSnapshot> {
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 8) return@mapNotNull null
            BotPositionSnapshot(
                id = p[0],
                symbol = p[1],
                direction = p[2],
                lotSize = p[3].toDoubleOrNull() ?: 0.01,
                entryPrice = p[4].toDoubleOrNull() ?: 0.0,
                stopLoss = p[5].toDoubleOrNull(),
                takeProfit = p[6].toDoubleOrNull(),
                floatingPnl = p[7].toDoubleOrNull() ?: 0.0
            )
        }
    }

    fun serializeOrders(orders: List<BotOrderSnapshot>): String =
        orders.joinToString("\n") { o ->
            listOf(
                escapeField(o.id),
                escapeField(o.symbol),
                o.orderType,
                o.lotSize.toString(),
                o.entryPrice.toString(),
                o.stopLoss?.toString().orEmpty(),
                o.takeProfit?.toString().orEmpty()
            ).joinToString("|")
        }

    fun deserializeOrders(raw: String): List<BotOrderSnapshot> {
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 7) return@mapNotNull null
            BotOrderSnapshot(
                id = p[0],
                symbol = p[1],
                orderType = p[2],
                lotSize = p[3].toDoubleOrNull() ?: 0.01,
                entryPrice = p[4].toDoubleOrNull() ?: 0.0,
                stopLoss = p[5].toDoubleOrNull(),
                takeProfit = p[6].toDoubleOrNull()
            )
        }
    }

    fun serializeBotActions(actions: List<BotOrderAction>): String =
        actions.joinToString("\n") { a ->
            listOf(
                a.type.name,
                escapeField(a.symbol),
                a.lot.toString(),
                a.sl?.toString().orEmpty(),
                a.tp?.toString().orEmpty(),
                escapeField(a.positionId.orEmpty()),
                escapeField(a.comment)
            ).joinToString("|")
        }

    fun deserializeBotActions(raw: String): List<BotOrderAction> {
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 7) return@mapNotNull null
            BotOrderAction(
                type = BotOrderActionType.fromRaw(p[0]),
                symbol = p[1],
                lot = p[2].toDoubleOrNull() ?: 0.01,
                sl = p[3].toDoubleOrNull(),
                tp = p[4].toDoubleOrNull(),
                positionId = p[5].ifBlank { null },
                comment = p[6]
            )
        }
    }

    fun serializeBotLogs(logs: List<BotLogLine>): String =
        logs.joinToString("\n") { l ->
            listOf(l.level, l.line?.toString().orEmpty(), escapeField(l.message)).joinToString("|")
        }

    fun deserializeBotLogs(raw: String): List<BotLogLine> {
        if (raw.isBlank()) return emptyList()
        return raw.split("\n").mapNotNull { line ->
            val p = line.split("|")
            if (p.size < 3) return@mapNotNull null
            BotLogLine(level = p[0], line = p[1].toIntOrNull(), message = p[2])
        }
    }

    fun serializeStringMap(map: Map<String, String>): String =
        map.entries.joinToString("\n") { (k, v) -> "${escapeField(k)}=${escapeField(v)}" }

    fun deserializeStringMap(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        raw.split("\n").forEach { line ->
            val idx = line.indexOf('=')
            if (idx > 0) out[line.substring(0, idx)] = line.substring(idx + 1)
        }
        return out
    }

    private fun escapeField(text: String): String =
        text.replace("|", "/").replace("\n", " ").replace("\r", " ")

    private fun unescapeField(text: String): String = text
}
