package com.sidecandle.app.exnessreadonly

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * ViewModel for the strictly read-only Exness Demo screens backed by the user's Supabase Edge Function.
 * Zero buy/sell/transfer/deposit logic and zero Exness API key storage.
 */
class ExnessReadOnlyViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val store = ExnessReadOnlySecureStore(application.applicationContext)
    private val client = ExnessReadOnlyClient()

    private var config: ExnessReadOnlyConfig = store.loadConfig()
    private var accountJob: Job? = null
    private var instrumentsJob: Job? = null
    private var candlesJob: Job? = null

    private val _uiState = MutableStateFlow(
        ExnessReadOnlyUiState(
            savedBackendUrl = config.backendUrl,
            hasSavedToken = config.appToken.isNotBlank(),
            savedTokenHint = if (config.appToken.isNotBlank()) {
                ExnessReadOnlySecurity.maskTokenHint(config.appToken)
            } else {
                ""
            },
            isConfigured = config.isConfigured,
            selectedTab = if (config.isConfigured) ExnessReadOnlyTab.ACCOUNT else ExnessReadOnlyTab.SETTINGS,
            statusMessage = if (config.isConfigured) {
                "Encrypted credentials loaded for ${config.backendUrl}. Read-only mode active."
            } else {
                "Enter your Supabase Edge Function URL and APP_TOKEN to store them encrypted on this device."
            }
        )
    )
    val uiState: StateFlow<ExnessReadOnlyUiState> = _uiState.asStateFlow()

    fun selectTab(tab: ExnessReadOnlyTab) {
        _uiState.update { it.copy(selectedTab = tab) }
    }

    fun saveSettings(rawUrl: String, rawToken: String): Boolean {
        val urlResult = runCatching { ExnessReadOnlyClient.validateBackendHttpsUrl(rawUrl) }
        val tokenCandidate = rawToken.trim().ifBlank { config.appToken }
        val tokenResult = runCatching { ExnessReadOnlyClient.validateAppToken(tokenCandidate) }

        if (urlResult.isFailure) {
            _uiState.update {
                it.copy(
                    statusMessage = urlResult.exceptionOrNull()?.message ?: "Invalid Supabase HTTPS URL.",
                    statusIsError = true
                )
            }
            return false
        }
        if (tokenResult.isFailure) {
            _uiState.update {
                it.copy(
                    statusMessage = tokenResult.exceptionOrNull()?.message ?: "Invalid APP_TOKEN.",
                    statusIsError = true
                )
            }
            return false
        }

        val safeUrl = urlResult.getOrThrow()
        val safeToken = tokenResult.getOrThrow()
        return runCatching {
            store.saveConfig(safeUrl, safeToken)
            config = ExnessReadOnlyConfig(backendUrl = safeUrl, appToken = safeToken)
            _uiState.update {
                it.copy(
                    savedBackendUrl = safeUrl,
                    hasSavedToken = true,
                    savedTokenHint = ExnessReadOnlySecurity.maskTokenHint(safeToken),
                    isConfigured = true,
                    statusMessage = "Saved encrypted with Android Keystore AES-256-GCM.",
                    statusIsError = false
                )
            }
            true
        }.getOrElse { err ->
            _uiState.update {
                it.copy(
                    statusMessage = ExnessReadOnlySecurity.scrub(err.message ?: "Failed to save encrypted settings.", safeToken),
                    statusIsError = true
                )
            }
            false
        }
    }

    fun clearSettings() {
        accountJob?.cancel()
        instrumentsJob?.cancel()
        candlesJob?.cancel()
        store.clearConfig()
        config = ExnessReadOnlyConfig()
        _uiState.value = ExnessReadOnlyUiState(
            selectedTab = ExnessReadOnlyTab.SETTINGS,
            statusMessage = "Encrypted URL and APP_TOKEN removed from this device.",
            statusIsError = false
        )
    }

    fun loadAccount() {
        if (!ensureConfiguredOrRedirect()) return
        accountJob?.cancel()
        _uiState.update { it.copy(accountState = ExnessJsonUiState.Loading()) }
        accountJob = viewModelScope.launch {
            val res = client.fetchAccount(config)
            _uiState.update { st ->
                st.copy(
                    accountState = res.fold(
                        onSuccess = { it },
                        onFailure = { toErrorState(it) }
                    )
                )
            }
        }
    }

    fun loadInstruments() {
        if (!ensureConfiguredOrRedirect()) return
        instrumentsJob?.cancel()
        _uiState.update { it.copy(instrumentsState = ExnessJsonUiState.Loading()) }
        instrumentsJob = viewModelScope.launch {
            val res = client.fetchInstruments(config)
            _uiState.update { st ->
                st.copy(
                    instrumentsState = res.fold(
                        onSuccess = { it },
                        onFailure = { toErrorState(it) }
                    )
                )
            }
        }
    }

    fun updateInstrumentSearch(query: String) {
        _uiState.update { it.copy(instrumentSearchQuery = query) }
    }

    fun updateSelectedInstrument(symbol: String) {
        _uiState.update { it.copy(selectedInstrument = symbol) }
    }

    fun openInstrumentInChart(symbol: String) {
        val clean = symbol.trim()
        _uiState.update {
            it.copy(
                selectedInstrument = clean,
                selectedTab = ExnessReadOnlyTab.CHART
            )
        }
        if (clean.isNotBlank() && config.isConfigured) {
            loadCandles(clean, _uiState.value.selectedTimeframe)
        }
    }

    fun selectTimeframe(timeframe: ExnessReadOnlyTimeframe) {
        _uiState.update { it.copy(selectedTimeframe = timeframe) }
        val symbol = _uiState.value.selectedInstrument.trim()
        if (symbol.isNotBlank() && config.isConfigured) {
            loadCandles(symbol, timeframe)
        }
    }

    fun loadCandles(
        symbolOverride: String = _uiState.value.selectedInstrument,
        timeframeOverride: ExnessReadOnlyTimeframe = _uiState.value.selectedTimeframe
    ) {
        if (!ensureConfiguredOrRedirect()) return
        val sym = symbolOverride.trim()
        if (sym.isBlank()) {
            _uiState.update {
                it.copy(
                    candlesState = ExnessJsonUiState.Error(
                        httpStatus = null,
                        message = "Enter an instrument symbol first (for example: XAUUSDm or EURUSD)."
                    )
                )
            }
            return
        }
        candlesJob?.cancel()
        _uiState.update {
            it.copy(
                selectedInstrument = sym,
                selectedTimeframe = timeframeOverride,
                candlesState = ExnessJsonUiState.Loading()
            )
        }
        candlesJob = viewModelScope.launch {
            val res = client.fetchCandles(config, sym, timeframeOverride)
            _uiState.update { st ->
                st.copy(
                    candlesState = res.fold(
                        onSuccess = { it },
                        onFailure = { toErrorState(it) }
                    )
                )
            }
        }
    }

    private fun ensureConfiguredOrRedirect(): Boolean {
        if (config.isConfigured) return true
        _uiState.update {
            it.copy(
                selectedTab = ExnessReadOnlyTab.SETTINGS,
                statusMessage = "Save your Supabase Edge Function URL and APP_TOKEN in Settings first.",
                statusIsError = true
            )
        }
        return false
    }

    private fun toErrorState(err: Throwable): ExnessJsonUiState.Error {
        val ex = err as? ExnessReadOnlyException
        val msg = ExnessReadOnlySecurity.scrub(err.message ?: "Request failed.", config.appToken)
        return ExnessJsonUiState.Error(
            httpStatus = ex?.httpStatus,
            message = msg,
            detailJson = ex?.detailJson.orEmpty()
        )
    }
}
