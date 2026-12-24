package com.sidecandle.app.reliability

import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.data.prefs.WebhookPreferences
import com.sidecandle.app.db.BrokerPositionEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit

data class WebhookDispatchReport(
    val succeededChannels: List<String>,
    val failedChannels: Map<String, String>
) {
    val isSuccess: Boolean get() = succeededChannels.isNotEmpty() && failedChannels.isEmpty()
    val hasAnySuccess: Boolean get() = succeededChannels.isNotEmpty()
    fun summaryMessage(): String = when {
        succeededChannels.isEmpty() && failedChannels.isEmpty() ->
            "Enable Telegram or Custom Webhook first."
        failedChannels.isEmpty() ->
            "Sent via ${succeededChannels.joinToString(", ")}."
        else ->
            failedChannels.entries.joinToString(" • ") { "${it.key}: ${it.value}" }
    }
}

/**
 * Sends direct HTTPS trade & system notifications to Telegram Bot API and/or a custom
 * WhatsApp Cloud API / Zapier / Make JSON webhook directly from the device.
 */
class WebhookAlertDispatcher(
    private val prefsProvider: suspend () -> WebhookPreferences
) {
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .writeTimeout(8, TimeUnit.SECONDS)
        .build()

    suspend fun dispatchTradeOpened(pos: BrokerPositionEntity): WebhookDispatchReport? {
        val prefs = prefsProvider()
        if (!prefs.notifyTradeOpened) return null
        val dirEmoji = if (pos.direction.equals("BUY", ignoreCase = true)) "🟢" else "🔴"
        val slTxt = pos.stopLoss?.let { SmartAlertEngine.formatPrice(it) } ?: "--"
        val tpTxt = pos.takeProfit?.let { SmartAlertEngine.formatPrice(it) } ?: "--"
        val message = buildString {
            append("$dirEmoji ${pos.direction.uppercase(Locale.US)} ${pos.symbol}")
            append(" | ${String.format(Locale.US, "%.2f", pos.lotSize)} lot")
            append(" | Entry: ${SmartAlertEngine.formatPrice(pos.entryPrice)}")
            append(" | SL: $slTxt | TP: $tpTxt")
            if (pos.strategyName.isNotBlank()) {
                append(" | Bot: ${pos.strategyName}")
            }
        }
        val payload = JSONObject()
            .put("event", "TRADE_OPENED")
            .put("symbol", pos.symbol)
            .put("direction", pos.direction.uppercase(Locale.US))
            .put("lotSize", pos.lotSize)
            .put("entryPrice", pos.entryPrice)
            .put("stopLoss", pos.stopLoss ?: JSONObject.NULL)
            .put("takeProfit", pos.takeProfit ?: JSONObject.NULL)
            .put("strategy", pos.strategyName)
            .put("accountMode", pos.accountMode)
            .put("text", message)
            .put("timestamp", Instant.now().toString())
        return sendToConfiguredChannels(prefs, message, payload)
    }

    suspend fun dispatchTradeClosed(pos: BrokerPositionEntity): WebhookDispatchReport? {
        val prefs = prefsProvider()
        if (!prefs.notifyTradeClosed) return null
        val pnl = pos.realizedPnlUsd ?: 0.0
        val pnlEmoji = if (pnl >= 0.0) "✅" else "🔻"
        val exitStr = (pos.exitPrice ?: pos.currentPrice).let { SmartAlertEngine.formatPrice(it) }
        val pnlStr = if (pnl >= 0.0) String.format(Locale.US, "+$%.2f", pnl)
        else String.format(Locale.US, "-$%.2f", kotlin.math.abs(pnl))
        val message = buildString {
            append("$pnlEmoji CLOSED ${pos.direction.uppercase(Locale.US)} ${pos.symbol}")
            append(" | Exit: $exitStr")
            append(" | Net P&L: $pnlStr")
            if (pos.strategyName.isNotBlank()) {
                append(" | Bot: ${pos.strategyName}")
            }
        }
        val payload = JSONObject()
            .put("event", "TRADE_CLOSED")
            .put("symbol", pos.symbol)
            .put("direction", pos.direction.uppercase(Locale.US))
            .put("lotSize", pos.lotSize)
            .put("entryPrice", pos.entryPrice)
            .put("exitPrice", pos.exitPrice ?: pos.currentPrice)
            .put("netPnlUsd", pnl)
            .put("strategy", pos.strategyName)
            .put("text", message)
            .put("timestamp", Instant.now().toString())
        return sendToConfiguredChannels(prefs, message, payload)
    }

    suspend fun dispatchErrorAlert(title: String, detail: String): WebhookDispatchReport? {
        val prefs = prefsProvider()
        if (!prefs.notifyErrors) return null
        val message = "⚠️ $title\n$detail"
        val payload = JSONObject()
            .put("event", "CONNECTION_ERROR")
            .put("title", title)
            .put("detail", detail)
            .put("text", message)
            .put("timestamp", Instant.now().toString())
        return sendToConfiguredChannels(prefs, message, payload)
    }

    suspend fun dispatchDailySummary(
        dateLabel: String,
        closedCount: Int,
        winRatePercent: Double,
        netPnlUsd: Double,
        equityUsd: Double
    ): WebhookDispatchReport? {
        val prefs = prefsProvider()
        if (!prefs.notifyDailySummary) return null
        val pnlEmoji = if (netPnlUsd >= 0.0) "📈" else "📉"
        val pnlStr = if (netPnlUsd >= 0.0) String.format(Locale.US, "+$%.2f", netPnlUsd)
        else String.format(Locale.US, "-$%.2f", kotlin.math.abs(netPnlUsd))
        val message = "$pnlEmoji Side Candle Daily Summary ($dateLabel)\n" +
            "Trades: $closedCount | Win Rate: ${String.format(Locale.US, "%.1f%%", winRatePercent)} | " +
            "Net P&L: $pnlStr | Equity: $${String.format(Locale.US, "%,.2f", equityUsd)}"
        val payload = JSONObject()
            .put("event", "DAILY_SUMMARY")
            .put("date", dateLabel)
            .put("trades", closedCount)
            .put("winRatePercent", winRatePercent)
            .put("netPnlUsd", netPnlUsd)
            .put("equityUsd", equityUsd)
            .put("text", message)
            .put("timestamp", Instant.now().toString())
        return sendToConfiguredChannels(prefs, message, payload)
    }

    suspend fun sendTestAlert(prefs: WebhookPreferences): WebhookDispatchReport {
        val message = "🟢 Side Candle Test Alert | Webhooks connected and ready to broadcast trade updates."
        val payload = JSONObject()
            .put("event", "TEST_ALERT")
            .put("text", message)
            .put("timestamp", Instant.now().toString())
        return sendToConfiguredChannels(prefs, message, payload)
    }

    private suspend fun sendToConfiguredChannels(
        prefs: WebhookPreferences,
        text: String,
        jsonPayload: JSONObject
    ): WebhookDispatchReport = withContext(Dispatchers.IO) {
        val succeeded = mutableListOf<String>()
        val failed = linkedMapOf<String, String>()

        if (prefs.telegramEnabled && prefs.telegramBotToken.isNotBlank() && prefs.telegramChatId.isNotBlank()) {
            val tgRes = sendTelegram(prefs.telegramBotToken.trim(), prefs.telegramChatId.trim(), text)
            if (tgRes.isSuccess) {
                succeeded.add("Telegram")
            } else {
                failed["Telegram"] = tgRes.exceptionOrNull()?.localizedMessage?.take(90) ?: "Request failed"
            }
        }

        if (prefs.customWebhookEnabled && prefs.customWebhookUrl.isNotBlank()) {
            val url = prefs.customWebhookUrl.trim()
            if (!url.startsWith("https://", ignoreCase = true) && !url.startsWith("http://", ignoreCase = true)) {
                failed["Webhook"] = "URL must start with https://"
            } else {
                val whRes = sendCustomWebhook(url, jsonPayload.toString())
                if (whRes.isSuccess) {
                    succeeded.add("Custom Webhook")
                } else {
                    failed["Webhook"] = whRes.exceptionOrNull()?.localizedMessage?.take(90) ?: "Request failed"
                }
            }
        }

        WebhookDispatchReport(succeeded, failed)
    }

    private fun sendTelegram(botToken: String, chatId: String, text: String): Result<Unit> = runCatching {
        val url = "https://api.telegram.org/bot$botToken/sendMessage"
        val bodyJson = JSONObject()
            .put("chat_id", chatId)
            .put("text", text)
            .put("disable_web_page_preview", true)
            .toString()
        val req = Request.Builder()
            .url(url)
            .post(bodyJson.toRequestBody(jsonMediaType))
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                val errBody = res.body?.string()?.take(120).orEmpty()
                throw IllegalStateException("HTTP ${res.code} ${if (errBody.isNotBlank()) errBody else res.message}")
            }
        }
    }

    private fun sendCustomWebhook(url: String, jsonBody: String): Result<Unit> = runCatching {
        val req = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody(jsonMediaType))
            .header("Content-Type", "application/json")
            .build()
        client.newCall(req).execute().use { res ->
            if (!res.isSuccessful) {
                throw IllegalStateException("HTTP ${res.code} ${res.message}".trim())
            }
        }
    }
}
