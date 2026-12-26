package com.sidecandle.app.exnessapi

import android.content.Context
import com.sidecandle.app.auth.AuthSessionManager
import com.sidecandle.app.auth.BackendHealth
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.util.Locale

/**
 * Local disconnected placeholder coordinator after removing all Exness server integrations
 * (external FastAPI, Supabase Edge Function, desktop runner, embedded Ktor server, and direct Exness API).
 * Performs zero network calls and stores zero broker credentials.
 */
class ExnessApiCoordinator(
    @Suppress("UNUSED_PARAMETER") appContext: Context,
    private val settingsStore: ExnessSettingsStore,
    @Suppress("UNUSED_PARAMETER") authSessionManager: AuthSessionManager? = null
) {
    private val _uiState = MutableStateFlow(
        ExnessApiUiState(
            settings = settingsStore.loadSettingsWithSanitization().first.copy(backendBaseUrl = ""),
            isBackendSignedIn = false,
            isConnected = false,
            exnessAuthenticated = false,
            statusBanner = "Exness server integration has been removed.",
            statusIsError = false
        )
    )
    val uiState: StateFlow<ExnessApiUiState> = _uiState.asStateFlow()

    private val _liveQuotes = MutableStateFlow<Map<String, ExnessQuote>>(emptyMap())
    val liveQuotes: StateFlow<Map<String, ExnessQuote>> = _liveQuotes.asStateFlow()

    private val _isQuoteStreaming = MutableStateFlow(false)
    val isQuoteStreaming: StateFlow<Boolean> = _isQuoteStreaming.asStateFlow()

    fun refreshAuthState() {
        _uiState.update {
            it.copy(
                isBackendSignedIn = false,
                isConnected = false,
                exnessAuthenticated = false,
                statusBanner = REMOVED_MESSAGE
            )
        }
    }

    suspend fun autoConnectIfConfigured() = Unit

    fun updateSettings(updated: ExnessApiSettings) {
        val cleaned = updated.copy(backendBaseUrl = "")
        settingsStore.saveSettings(cleaned)
        _uiState.update { it.copy(settings = cleaned) }
    }

    fun updateTrackedOpenSymbols(symbols: Collection<String>) = Unit

    fun updateActiveChartSymbol(symbol: String) = Unit

    suspend fun checkBackendHealth(urlOverride: String? = null): Result<BackendHealth> =
        Result.failure(IllegalStateException(REMOVED_MESSAGE))

    suspend fun connectAccount(urlOverride: String? = null): Result<ExnessConnectionResult> =
        Result.failure(IllegalStateException(REMOVED_MESSAGE))

    suspend fun refreshBalance(): Result<Unit> =
        Result.failure(IllegalStateException(REMOVED_MESSAGE))

    suspend fun refreshDealsHistory(): Result<List<ExnessDealItem>> =
        Result.success(emptyList())

    suspend fun refreshQuotes(symbols: List<String> = DEFAULT_QUOTE_SYMBOLS): Result<List<ExnessQuote>> =
        Result.success(emptyList())

    suspend fun refreshAll(symbols: List<String> = DEFAULT_QUOTE_SYMBOLS): Result<Unit> =
        Result.success(Unit)

    suspend fun runDiagnostics(urlOverride: String? = null): Result<ExnessDiagnostics> =
        Result.failure(IllegalStateException(REMOVED_MESSAGE))

    suspend fun startAutoTrading(): Result<Unit> =
        Result.failure(IllegalStateException(REMOVED_MESSAGE))

    fun stopAutoTrading(reason: String, notifyAlert: Boolean = false) {
        _uiState.update {
            it.copy(
                autoTradingRunning = false,
                statusBanner = reason.ifBlank { REMOVED_MESSAGE }
            )
        }
    }

    suspend fun placeMarketOrder(
        side: String,
        symbol: String,
        lotSize: Double,
        stopLossPrice: Double? = null,
        takeProfitPrice: Double? = null,
        comment: String = "SideCandle"
    ): Result<ExnessOrderResult> = Result.failure(IllegalStateException(REMOVED_MESSAGE))

    fun enqueueSignal(signal: ExnessApiSignal, bypassAutoRunningCheck: Boolean = false) = Unit

    suspend fun closePositionSuspend(
        positionId: String,
        volume: Double? = null,
        instrumentLabel: String = ""
    ): Result<ExnessOrderResult> = Result.failure(IllegalStateException(REMOVED_MESSAGE))

    suspend fun modifyPositionSlTp(
        positionId: String,
        stopLossPrice: Double?,
        takeProfitPrice: Double?,
        instrumentLabel: String = ""
    ): Result<ExnessOrderResult> = Result.failure(IllegalStateException(REMOVED_MESSAGE))

    fun clearHistory() {
        settingsStore.saveHistory(emptyList())
        _uiState.update { it.copy(history = emptyList()) }
    }

    companion object {
        const val REMOVED_MESSAGE = "Exness server integration has been removed."
        val DEFAULT_QUOTE_SYMBOLS = listOf("XAUUSD", "BTCUSD", "ETHUSD", "EURUSD", "GBPUSD", "USDJPY")

        fun normalizeBaseSymbol(raw: String): String =
            raw.trim().uppercase(Locale.US).replace(Regex("[MCZ]$"), "")
    }
}
