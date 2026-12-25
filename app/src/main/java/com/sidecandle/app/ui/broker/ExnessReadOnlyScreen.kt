package com.sidecandle.app.ui.broker

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBalanceWallet
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.exnessreadonly.ExnessJsonUiState
import com.sidecandle.app.exnessreadonly.ExnessReadOnlyClient
import com.sidecandle.app.exnessreadonly.ExnessReadOnlySecurity
import com.sidecandle.app.exnessreadonly.ExnessReadOnlyTab
import com.sidecandle.app.exnessreadonly.ExnessReadOnlyTimeframe
import com.sidecandle.app.exnessreadonly.ExnessReadOnlyUiState
import com.sidecandle.app.exnessreadonly.ExnessReadOnlyViewModel
import com.sidecandle.app.ui.components.FintechCard

/**
 * Strictly read-only Exness Demo data flow wired to the user's Supabase Edge Function.
 * Shows raw JSON first for /account, /instruments, and /candles so zero response fields are guessed.
 * Contains zero buy, sell, transfer, deposit, or Exness API key inputs.
 */
@Composable
fun ExnessReadOnlyScreen(
    viewModel: ExnessReadOnlyViewModel
) {
    val palette = SideCandleTheme.palette
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Read-Only Header Badge
        FintechCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = "Read-only encrypted mode",
                    tint = palette.emerald,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Exness Demo · Supabase (Read-Only)",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "GET only · No trading, transfer, deposit, or Exness keys on phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
                Surface(shape = RoundedCornerShape(999.dp), color = palette.emeraldSoft) {
                    Text(
                        text = "READ ONLY",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.emerald,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        // 4-Tab Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ExnessReadOnlyTab.entries.forEach { tab ->
                FilterChip(
                    selected = state.selectedTab == tab,
                    onClick = { viewModel.selectTab(tab) },
                    label = {
                        Text(
                            text = tab.label,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            softWrap = false
                        )
                    },
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("readonly_tab_${tab.name.lowercase()}")
                )
            }
        }

        // Status Banner
        if (state.statusMessage.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = if (state.statusIsError) palette.coralSoft else palette.inputSurface,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = state.statusMessage,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = if (state.statusIsError) palette.coral else palette.textSecondary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
                )
            }
        }

        when (state.selectedTab) {
            ExnessReadOnlyTab.SETTINGS -> ReadOnlySettingsTab(state, viewModel)
            ExnessReadOnlyTab.ACCOUNT -> ReadOnlyAccountTab(state, viewModel)
            ExnessReadOnlyTab.INSTRUMENTS -> ReadOnlyInstrumentsTab(state, viewModel)
            ExnessReadOnlyTab.CHART -> ReadOnlyChartTab(state, viewModel)
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun ReadOnlySettingsTab(
    state: ExnessReadOnlyUiState,
    viewModel: ExnessReadOnlyViewModel
) {
    val palette = SideCandleTheme.palette
    var urlInput by remember { mutableStateOf(state.savedBackendUrl) }
    var tokenInput by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }

    LaunchedEffect(state.savedBackendUrl) {
        if (urlInput.isBlank() && state.savedBackendUrl.isNotBlank()) {
            urlInput = state.savedBackendUrl
        }
    }

    val urlError = remember(urlInput) { ExnessReadOnlyClient.validateBackendUrlInputOrNull(urlInput) }
    val tokenError = remember(tokenInput) { ExnessReadOnlyClient.validateAppTokenInputOrNull(tokenInput) }

    FintechCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Supabase Backend Credentials (Encrypted)",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.textPrimary
            )
            Text(
                text = "Stored strictly on this phone with Android Keystore AES-256-GCM encryption. Never enter your Exness API key or secret here.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )

            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                label = { Text("Supabase Edge Function URL") },
                placeholder = { Text("https://your-project-ref.supabase.co/functions/v1/api") },
                isError = urlError != null,
                supportingText = {
                    Text(
                        text = urlError ?: "Your deployed Supabase Edge Function URL.",
                        color = if (urlError != null) palette.coral else palette.textMuted
                    )
                },
                trailingIcon = {
                    if (urlInput.isNotEmpty()) {
                        IconButton(onClick = { urlInput = "" }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear URL")
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.fillMaxWidth().testTag("readonly_url_input")
            )

            OutlinedTextField(
                value = tokenInput,
                onValueChange = { tokenInput = it },
                label = { Text("APP_TOKEN (24+ chars)") },
                placeholder = {
                    Text(
                        if (state.hasSavedToken) "Saved: ${state.savedTokenHint} (leave blank to keep)"
                        else "Same APP_TOKEN set in Supabase Secrets"
                    )
                },
                isError = tokenError != null,
                supportingText = {
                    Text(
                        text = tokenError ?: if (state.hasSavedToken) {
                            "Encrypted token saved (${state.savedTokenHint}). Enter a new one to replace."
                        } else {
                            "Sent as Authorization: Bearer <APP_TOKEN>."
                        },
                        color = if (tokenError != null) palette.coral else palette.textMuted
                    )
                },
                visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showToken = !showToken }) {
                        Icon(
                            imageVector = if (showToken) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showToken) "Hide APP_TOKEN" else "Show APP_TOKEN"
                        )
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("readonly_token_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val savedOk = viewModel.saveSettings(urlInput, tokenInput)
                        if (savedOk) {
                            tokenInput = ""
                        } else if (ExnessReadOnlySecurity.looksLikeExnessCredential(urlInput)) {
                            urlInput = ""
                        } else if (ExnessReadOnlySecurity.looksLikeExnessCredential(tokenInput)) {
                            tokenInput = ""
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = palette.royalBlue),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .heightIn(min = 48.dp)
                        .testTag("readonly_save_btn")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text("Save Encrypted", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }

                OutlinedButton(
                    onClick = {
                        viewModel.clearSettings()
                        urlInput = ""
                        tokenInput = ""
                    },
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .weight(0.9f)
                        .heightIn(min = 48.dp)
                        .testTag("readonly_clear_btn")
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp), tint = palette.coral)
                    Spacer(Modifier.width(4.dp))
                    Text("Clear", color = palette.coral, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
        }
    }

    FintechCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Supabase Edge Function Setup (supabase/config.toml)",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.textPrimary
            )
            Text(
                text = "Deploy supabase/functions/api with supabase functions deploy api --no-verify-jwt, then add these secrets in Supabase Project Settings → Edge Functions → Secrets:",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
            SupabaseSetupEnvRow("EXNESS_API_KEY", "Your rotated Exness API key")
            SupabaseSetupEnvRow("EXNESS_SECRET", "Your rotated 128-char hex secret")
            SupabaseSetupEnvRow("EXNESS_ACCOUNT_ID", "Your numeric Exness demo account ID")
            SupabaseSetupEnvRow("APP_TOKEN", "Random secret (24+ chars) shared with this app")
            SupabaseSetupEnvRow("EXNESS_GATEWAY_HOST", "api.exness.com (optional default)")
            Text(
                text = "Note: Supabase Edge Functions are short-lived HTTPS endpoints. Requests use a 60-second timeout for cold starts and quote streams fall back to REST polling.",
                style = MaterialTheme.typography.labelSmall,
                color = palette.textMuted
            )
        }
    }
}

@Composable
private fun ReadOnlyAccountTab(
    state: ExnessReadOnlyUiState,
    viewModel: ExnessReadOnlyViewModel
) {
    val palette = SideCandleTheme.palette
    FintechCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Filled.AccountBalanceWallet, contentDescription = null, tint = palette.royalBlue, modifier = Modifier.size(20.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Account Details (GET /account)",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.textPrimary
                )
                Text(
                    text = "Raw JSON is shown first so we map the exact Exness fields you send back.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
            }
        }
    }
    ExnessEndpointStateView(
        state = state.accountState,
        endpointLabel = "/account",
        emptyHint = "Tap Load /account to fetch your demo account JSON from Supabase.",
        onLoad = viewModel::loadAccount,
        copyTag = "readonly_copy_account_json_btn",
        retryTag = "readonly_load_account_btn"
    )
}

@Composable
private fun ReadOnlyInstrumentsTab(
    state: ExnessReadOnlyUiState,
    viewModel: ExnessReadOnlyViewModel
) {
    val palette = SideCandleTheme.palette
    var manualSymbol by remember(state.selectedInstrument) { mutableStateOf(state.selectedInstrument) }

    FintechCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.List, contentDescription = null, tint = palette.royalBlue, modifier = Modifier.size(20.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Instruments (GET /instruments)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary
                    )
                    Text(
                        text = "Search inside the raw JSON below, or enter any symbol to test its Chart immediately.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }

            OutlinedTextField(
                value = state.instrumentSearchQuery,
                onValueChange = viewModel::updateInstrumentSearch,
                label = { Text("Search raw JSON") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.instrumentSearchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateInstrumentSearch("") }) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("readonly_instruments_search_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = manualSymbol,
                    onValueChange = { manualSymbol = it },
                    label = { Text("Symbol for Chart") },
                    placeholder = { Text("e.g., XAUUSDm") },
                    singleLine = true,
                    modifier = Modifier.weight(1f).testTag("readonly_open_symbol_input")
                )
                Button(
                    onClick = { viewModel.openInstrumentInChart(manualSymbol) },
                    enabled = manualSymbol.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = palette.emerald),
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier.heightIn(min = 48.dp).testTag("readonly_open_chart_btn")
                ) {
                    Icon(Icons.Filled.CandlestickChart, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                    Spacer(Modifier.width(4.dp))
                    Text("Chart", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                }
            }
        }
    }

    val filteredJson = remember(state.instrumentsState, state.instrumentSearchQuery) {
        val ok = state.instrumentsState as? ExnessJsonUiState.Success ?: return@remember null
        ExnessReadOnlySecurity.filterRawJsonLines(ok.prettyJson, state.instrumentSearchQuery)
    }

    ExnessEndpointStateView(
        state = state.instrumentsState,
        endpointLabel = "/instruments",
        emptyHint = "Tap Load /instruments to fetch the raw instruments JSON from Supabase.",
        onLoad = viewModel::loadInstruments,
        displayJsonOverride = filteredJson,
        copyTag = "readonly_copy_instruments_json_btn",
        retryTag = "readonly_load_instruments_btn"
    )
}

@Composable
private fun ReadOnlyChartTab(
    state: ExnessReadOnlyUiState,
    viewModel: ExnessReadOnlyViewModel
) {
    val palette = SideCandleTheme.palette

    FintechCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = "Candlestick Chart (GET /candles)",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.textPrimary
            )
            OutlinedTextField(
                value = state.selectedInstrument,
                onValueChange = viewModel::updateSelectedInstrument,
                label = { Text("Instrument Symbol") },
                placeholder = { Text("e.g., XAUUSDm or EURUSD") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("readonly_chart_symbol_input")
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ExnessReadOnlyTimeframe.entries.forEach { tf ->
                    FilterChip(
                        selected = state.selectedTimeframe == tf,
                        onClick = { viewModel.selectTimeframe(tf) },
                        label = { Text(tf.apiValue, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false) },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("readonly_tf_${tf.apiValue.lowercase()}")
                    )
                }
            }
            Button(
                onClick = { viewModel.loadCandles() },
                colors = ButtonDefaults.buttonColors(containerColor = palette.royalBlue),
                shape = RoundedCornerShape(999.dp),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("readonly_load_candles_btn")
            ) {
                Icon(Icons.Filled.CandlestickChart, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                Spacer(Modifier.width(6.dp))
                Text("Load Candles (${state.selectedTimeframe.apiValue})", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
            }
        }
    }

    FintechCard(modifier = Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = "Candlestick Plot (Awaiting Verified JSON Fields)",
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.textPrimary
            )
            Text(
                text = "Per your rule, no OHLC field names are guessed. Load candles below and copy the raw JSON back here so we can wire the exact candlestick chart and timeframe rendering accurately.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
        }
    }

    ExnessEndpointStateView(
        state = state.candlesState,
        endpointLabel = "/candles (${state.selectedTimeframe.apiValue})",
        emptyHint = "Enter a symbol above, pick M1 / M5 / M15 / H1 / D1, and tap Load Candles.",
        onLoad = { viewModel.loadCandles() },
        copyTag = "readonly_copy_candles_json_btn",
        retryTag = "readonly_retry_candles_btn"
    )
}
