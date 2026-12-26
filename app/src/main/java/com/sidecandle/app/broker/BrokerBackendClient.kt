package com.sidecandle.app.broker

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Optional HTTP client for syncing Side Candle's native BrokerEngine with an external
 * companion server if explicitly configured.
 *
 * Completely optional — Side Candle's embedded localhost backend (`127.0.0.1:8765`)
 * runs 100% natively on-device with zero external server required.
 */
class BrokerBackendClient {

    suspend fun checkHealth(baseUrl: String, bearerToken: String = ""): BrokerBackendStatus = withContext(Dispatchers.IO) {
        val clean = baseUrl.trim().trimEnd('/')
        if (clean.isBlank()) {
            return@withContext BrokerBackendStatus(
                configured = false,
                connected = false,
                serverUrl = "http://127.0.0.1:8765",
                statusMessage = "Running on embedded on-device backend (127.0.0.1:8765)"
            )
        }
        runCatching {
            val url = URL("$clean/health")
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5_000
                readTimeout = 5_000
                if (bearerToken.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer ${bearerToken.trim()}")
                }
            }
            val code = conn.responseCode
            val body = runCatching {
                BufferedReader(InputStreamReader(if (code in 200..299) conn.inputStream else conn.errorStream)).use {
                    it.readText()
                }
            }.getOrDefault("")
            conn.disconnect()
            if (code in 200..299) {
                val json = runCatching { JSONObject(body) }.getOrNull()
                val brokerName = json?.optString("broker", "Side Candle Broker Server") ?: "Side Candle Broker Server"
                BrokerBackendStatus(
                    configured = true,
                    connected = true,
                    serverUrl = clean,
                    statusMessage = "Connected to $brokerName"
                )
            } else {
                BrokerBackendStatus(
                    configured = true,
                    connected = false,
                    serverUrl = clean,
                    statusMessage = "Server returned HTTP $code — continuing with on-device Broker Engine."
                )
            }
        }.getOrElse { ex ->
            BrokerBackendStatus(
                configured = true,
                connected = false,
                serverUrl = clean,
                statusMessage = "Server unreachable (${ex.message ?: "offline"}) — running natively on-device."
            )
        }
    }

    suspend fun pushPriceTick(
        baseUrl: String,
        bearerToken: String,
        symbol: String,
        bid: Double,
        ask: Double,
        lastPrice: Double
    ) = withContext(Dispatchers.IO) {
        val clean = baseUrl.trim().trimEnd('/')
        if (clean.isBlank()) return@withContext
        runCatching {
            val payload = JSONObject()
                .put("symbol", symbol)
                .put("bid", bid)
                .put("ask", ask)
                .put("lastPrice", lastPrice)
                .toString()
            postJson("$clean/api/broker/price-tick", bearerToken, payload)
        }
    }

    private fun postJson(endpoint: String, bearerToken: String, jsonBody: String): Int {
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 4_000
            readTimeout = 4_000
            setRequestProperty("Content-Type", "application/json")
            if (bearerToken.isNotBlank()) {
                setRequestProperty("Authorization", "Bearer ${bearerToken.trim()}")
            }
        }
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(jsonBody) }
        val code = conn.responseCode
        conn.disconnect()
        return code
    }
}
