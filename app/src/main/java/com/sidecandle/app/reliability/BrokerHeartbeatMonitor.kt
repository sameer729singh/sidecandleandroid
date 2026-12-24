package com.sidecandle.app.reliability

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

enum class BrokerHeartbeatStatus {
    LOCAL_PAPER,
    CONNECTED,
    HIGH_LATENCY,
    DISCONNECTED
}

data class BrokerHeartbeatState(
    val status: BrokerHeartbeatStatus = BrokerHeartbeatStatus.LOCAL_PAPER,
    val latencyMs: Long? = null,
    val consecutiveFailures: Int = 0,
    val lastSuccessEpochMs: Long? = null,
    val lastError: String? = null,
    val endpointLabel: String = "Exness Offline"
) {
    val isHighLatency: Boolean get() = status == BrokerHeartbeatStatus.HIGH_LATENCY
    val isDisconnected: Boolean get() = status == BrokerHeartbeatStatus.DISCONNECTED
}

/**
 * Monitors real HTTP round-trip latency to the configured broker bridge
 * every 7 seconds. After 3 consecutive failures, invokes [onBridgeDisconnected] once per
 * outage window so the app can safely pause auto-trading, push a high-priority alert,
 * and log diagnostics.
 */
class BrokerHeartbeatMonitor(
    private val scope: CoroutineScope,
    private val backendUrlProvider: () -> String,
    private val onBridgeDisconnected: suspend (reason: String, consecutiveFailures: Int) -> Unit,
    private val onBridgeRecovered: suspend (latencyMs: Long) -> Unit = {}
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()

    private val _state = MutableStateFlow(BrokerHeartbeatState())
    val state: StateFlow<BrokerHeartbeatState> = _state.asStateFlow()

    private var monitorJob: Job? = null
    private var outageAlertDispatched = false

    fun start() {
        if (monitorJob?.isActive == true) return
        monitorJob = scope.launch(Dispatchers.IO) {
            while (isActive) {
                pingOnceInternal()
                delay(PING_INTERVAL_MS)
            }
        }
    }

    fun stop() {
        monitorJob?.cancel()
        monitorJob = null
    }

    suspend fun pingNow() {
        pingOnceInternal()
    }

    private suspend fun pingOnceInternal() {
        val rawUrl = backendUrlProvider().trim().trimEnd('/')
        if (rawUrl.isBlank()) {
            outageAlertDispatched = false
            _state.value = BrokerHeartbeatState(
                status = BrokerHeartbeatStatus.LOCAL_PAPER,
                latencyMs = null,
                consecutiveFailures = 0,
                lastError = null,
                endpointLabel = "Exness Offline"
            )
            return
        }

        val targetUrl = "$rawUrl/health"
        val startNanos = System.nanoTime()
        val result = runCatching {
            val req = Request.Builder()
                .url(targetUrl)
                .get()
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { response ->
                val elapsedMs = ((System.nanoTime() - startNanos) / 1_000_000L).coerceAtLeast(1L)
                if (response.isSuccessful || response.code == 401 || response.code == 403) {
                    // 401/403 still proves the bridge server is reachable and responsive.
                    elapsedMs
                } else {
                    throw IllegalStateException("HTTP ${response.code} ${response.message}".trim())
                }
            }
        }

        result.fold(
            onSuccess = { latencyMs ->
                val wasOutage = outageAlertDispatched || _state.value.status == BrokerHeartbeatStatus.DISCONNECTED
                outageAlertDispatched = false
                val nextStatus = if (latencyMs > HIGH_LATENCY_THRESHOLD_MS) {
                    BrokerHeartbeatStatus.HIGH_LATENCY
                } else {
                    BrokerHeartbeatStatus.CONNECTED
                }
                _state.value = BrokerHeartbeatState(
                    status = nextStatus,
                    latencyMs = latencyMs,
                    consecutiveFailures = 0,
                    lastSuccessEpochMs = System.currentTimeMillis(),
                    lastError = null,
                    endpointLabel = "Broker Bridge"
                )
                if (wasOutage) {
                    onBridgeRecovered(latencyMs)
                }
            },
            onFailure = { err ->
                val prev = _state.value
                val failures = prev.consecutiveFailures + 1
                val reason = err.localizedMessage?.take(140) ?: err.javaClass.simpleName
                _state.value = BrokerHeartbeatState(
                    status = BrokerHeartbeatStatus.DISCONNECTED,
                    latencyMs = null,
                    consecutiveFailures = failures,
                    lastSuccessEpochMs = prev.lastSuccessEpochMs,
                    lastError = reason,
                    endpointLabel = "Broker Bridge"
                )
                if (failures >= FAILURE_THRESHOLD && !outageAlertDispatched) {
                    outageAlertDispatched = true
                    onBridgeDisconnected(reason, failures)
                }
            }
        )
    }

    companion object {
        const val PING_INTERVAL_MS = 7_000L
        const val HIGH_LATENCY_THRESHOLD_MS = 300L
        const val FAILURE_THRESHOLD = 3
    }
}
