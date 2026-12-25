package com.sidecandle.app.exnessreadonly

import java.util.Locale

enum class ExnessReadOnlyTab(val label: String) {
    SETTINGS("Settings"),
    ACCOUNT("Account"),
    INSTRUMENTS("Instruments"),
    CHART("Chart")
}

enum class ExnessReadOnlyTimeframe(val apiValue: String) {
    M1("M1"),
    M5("M5"),
    M15("M15"),
    H1("H1"),
    D1("D1");

    companion object {
        fun fromValueOrDefault(raw: String): ExnessReadOnlyTimeframe =
            entries.firstOrNull { it.apiValue.equals(raw.trim(), ignoreCase = true) } ?: M5
    }
}

data class ExnessReadOnlyConfig(
    val backendUrl: String = "",
    val appToken: String = ""
) {
    val isConfigured: Boolean
        get() = backendUrl.isNotBlank() && appToken.length >= MIN_APP_TOKEN_LENGTH

    companion object {
        const val MIN_APP_TOKEN_LENGTH = 24
    }
}

sealed interface ExnessJsonUiState {
    data object Idle : ExnessJsonUiState
    data class Loading(val startedAtMs: Long = System.currentTimeMillis()) : ExnessJsonUiState
    data class Success(
        val rawJson: String,
        val prettyJson: String,
        val httpStatus: Int,
        val latencyMs: Int,
        val fetchedAtMs: Long = System.currentTimeMillis()
    ) : ExnessJsonUiState
    data class Error(
        val httpStatus: Int?,
        val message: String,
        val detailJson: String = ""
    ) : ExnessJsonUiState
}

data class ExnessReadOnlyUiState(
    val selectedTab: ExnessReadOnlyTab = ExnessReadOnlyTab.SETTINGS,
    val savedBackendUrl: String = "",
    val hasSavedToken: Boolean = false,
    val savedTokenHint: String = "",
    val isConfigured: Boolean = false,
    val accountState: ExnessJsonUiState = ExnessJsonUiState.Idle,
    val instrumentsState: ExnessJsonUiState = ExnessJsonUiState.Idle,
    val candlesState: ExnessJsonUiState = ExnessJsonUiState.Idle,
    val instrumentSearchQuery: String = "",
    val selectedInstrument: String = "",
    val selectedTimeframe: ExnessReadOnlyTimeframe = ExnessReadOnlyTimeframe.M5,
    val statusMessage: String = "Enter your Supabase Edge Function URL and APP_TOKEN to store them encrypted on this device.",
    val statusIsError: Boolean = false
)

class ExnessReadOnlyException(
    val httpStatus: Int?,
    override val message: String,
    val detailJson: String = ""
) : Exception(message)

object ExnessReadOnlySecurity {
    private val exnessKeyPrefixRegex = Regex("^exnsk-", RegexOption.IGNORE_CASE)
    private val exnessKeyRegex = Regex("exnsk-[A-Za-z0-9_-]{6,}", RegexOption.IGNORE_CASE)
    private val hexSecretOnlyRegex = Regex("^[0-9a-fA-F]{64,128}$")
    private val hexSecretRegex = Regex("\\b[0-9a-fA-F]{64,128}\\b")
    private val bearerRegex = Regex("(?i)(Authorization)\\s*[:=]\\s*Bearer\\s+[^\\s,;]+")

    fun looksLikeExnessCredential(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return false
        return exnessKeyPrefixRegex.containsMatchIn(trimmed) ||
            exnessKeyRegex.containsMatchIn(trimmed) ||
            hexSecretOnlyRegex.matches(trimmed) ||
            hexSecretRegex.containsMatchIn(trimmed)
    }

    fun maskTokenHint(token: String): String {
        val clean = token.trim()
        if (clean.length < 8) return "Saved"
        return "••••${clean.takeLast(4)} (${clean.length} chars)"
    }

    fun scrub(raw: String, appToken: String = ""): String {
        if (raw.isBlank()) return raw
        var cleaned = raw
            .replace(exnessKeyRegex, "exnsk-[REDACTED]")
            .replace(hexSecretRegex, "[SECRET_REDACTED]")
            .replace(bearerRegex, "Authorization=[REDACTED]")
        val tok = appToken.trim()
        if (tok.length >= 8) {
            cleaned = cleaned.replace(tok, "[APP_TOKEN_REDACTED]")
        }
        return cleaned
    }

    /**
     * Pure-Kotlin JSON formatter that preserves exact field ordering and numeric literals
     * without guessing schema keys or relying on Android org.json stubs.
     */
    fun prettyPrintJson(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "{}"
        if (!trimmed.startsWith("{") && !trimmed.startsWith("[")) return trimmed

        val out = StringBuilder(trimmed.length + 32)
        var indent = 0
        var inString = false
        var escaped = false

        fun appendIndent() {
            repeat(indent) { out.append("  ") }
        }

        for (i in trimmed.indices) {
            val ch = trimmed[i]
            if (inString) {
                out.append(ch)
                if (escaped) {
                    escaped = false
                } else if (ch == '\\') {
                    escaped = true
                } else if (ch == '"') {
                    inString = false
                }
                continue
            }
            when (ch) {
                '"' -> {
                    inString = true
                    out.append(ch)
                }
                '{', '[' -> {
                    out.append(ch)
                    val next = trimmed.getOrNull(i + 1)
                    if (next != null && next != '}' && next != ']') {
                        indent++
                        out.append('\n')
                        appendIndent()
                    }
                }
                '}', ']' -> {
                    val prev = out.lastOrNull()
                    if (prev != '{' && prev != '[') {
                        indent = (indent - 1).coerceAtLeast(0)
                        out.append('\n')
                        appendIndent()
                    }
                    out.append(ch)
                }
                ',' -> {
                    out.append(",\n")
                    appendIndent()
                }
                ':' -> out.append(": ")
                ' ', '\n', '\r', '\t' -> Unit
                else -> out.append(ch)
            }
        }
        return out.toString()
    }

    /**
     * Filters raw JSON lines locally for quick inspection without guessing Exness schema keys.
     * Always falls back to the full pretty JSON when query is blank.
     */
    fun filterRawJsonLines(prettyJson: String, query: String): String {
        val q = query.trim().lowercase(Locale.US)
        if (q.isEmpty()) return prettyJson
        val lines = prettyJson.lines()
        val matchedIndices = mutableSetOf<Int>()
        lines.forEachIndexed { idx, line ->
            if (line.lowercase(Locale.US).contains(q)) {
                val start = (idx - 1).coerceAtLeast(0)
                val end = (idx + 2).coerceAtMost(lines.lastIndex)
                for (i in start..end) matchedIndices.add(i)
            }
        }
        if (matchedIndices.isEmpty()) return ""
        return matchedIndices.sorted().joinToString("\n") { lines[it] }
    }
}
