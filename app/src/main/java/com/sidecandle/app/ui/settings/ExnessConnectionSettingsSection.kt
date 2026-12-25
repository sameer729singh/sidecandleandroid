package com.sidecandle.app.ui.settings

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.exnessapi.ExnessAccountMode
import com.sidecandle.app.exnessapi.ExnessBackendClient
import com.sidecandle.app.exnessapi.ExnessSecretScrubber
import com.sidecandle.app.exnessapi.ExnessTradingRepository
import com.sidecandle.app.ui.components.FintechCard
import com.sidecandle.app.ui.components.tabular
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Consolidated Exness API Connection / Credentials / Account Status / Health & Diagnostics section
 * embedded directly inside Settings (replaces the standalone Exness trading page).
 * Zero Exness API keys or signing secrets ever touch Android.
 */
@Composable
fun ExnessConnectionSettingsSection(
    repository: ExnessTradingRepository,
    modifier: Modifier = Modifier
) {
    val palette = SideCandleTheme.palette
    val scope = rememberCoroutineScope()
    val state by repository.state.collectAsStateWithLifecycle()
    val saved = state.settings

    var backendUrlInput by remember { mutableStateOf(saved.backendBaseUrl) }
    var lotText by remember { mutableStateOf(formatNum(saved.defaultLotSize)) }
    var maxTradesText by remember { mutableStateOf(saved.maxTradesPerDay.toString()) }
    var maxLossText by remember { mutableStateOf(saved.maxLossPerDayUsd.toInt().toString()) }
    var allowedSymbolsText by remember { mutableStateOf(saved.allowedSymbolsCsv) }
    var oneOpenPerSymbol by remember { mutableStateOf(saved.oneOpenPerSymbol) }
    var showDiagnostics by rememberSaveable { mutableStateOf(false) }
    var showRiskDefaults by rememberSaveable { mutableStateOf(false) }

    val backendUrlError = remember(backendUrlInput) {
        ExnessBackendClient.validateBackendUrlInputOrNull(backendUrlInput)
    }

    LaunchedEffect(Unit) {
        repository.refreshAuthState()
    }

    LaunchedEffect(saved) {
        if (backendUrlInput.isBlank() && saved.backendBaseUrl.isNotBlank()) backendUrlInput = saved.backendBaseUrl
        lotText = formatNum(saved.defaultLotSize)
        maxTradesText = saved.maxTradesPerDay.toString()
        maxLossText = saved.maxLossPerDayUsd.toInt().toString()
        allowedSymbolsText = saved.allowedSymbolsCsv
        oneOpenPerSymbol = saved.oneOpenPerSymbol
    }

    fun persistSettings() {
        val raw = backendUrlInput.trim()
        val safeUrl = if (ExnessSecretScrubber.looksLikeExnessCredential(raw)) {
            backendUrlInput = ""
            ""
        } else {
            raw
        }
        repository.updateSettings(
            saved.copy(
                backendBaseUrl = safeUrl,
                defaultLotSize = lotText.toDoubleOrNull()?.coerceIn(0.01, 100.0) ?: 0.01,
                maxTradesPerDay = maxTradesText.toIntOrNull()?.coerceIn(1, 500) ?: 10,
                maxLossPerDayUsd = maxLossText.toDoubleOrNull()?.coerceAtLeast(0.0) ?: 100.0,
                oneOpenPerSymbol = oneOpenPerSymbol,
                allowedSymbolsCsv = allowedSymbolsText.trim()
            )
        )
    }

    val mode = state.accountMode
    val verifiedConnected = mode.isConnected
    val (badgeBg, badgeFg) = when (mode) {
        ExnessAccountMode.DEMO -> palette.emeraldSoft to palette.emerald
        ExnessAccountMode.LIVE -> palette.royalBlue.copy(alpha = 0.16f) to palette.royalBlue
        ExnessAccountMode.DISCONNECTED -> palette.coralSoft to palette.coral
    }

    FintechCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            // Header + Mode Pill + Refresh
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = if (verifiedConnected) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                    contentDescription = "Exness connection status",
                    tint = badgeFg,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Exness API Connection",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val acctLine = if (verifiedConnected && state.accountId.isNotBlank()) {
                        buildString {
                            append("#${state.accountId}")
                            state.accountInfo?.currency?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                            state.accountInfo?.leverage?.takeIf { it.isNotBlank() }?.let { append(" · 1:$it") }
                        }
                    } else {
                        "Unified Demo & Live trading engine"
                    }
                    Text(
                        text = acctLine,
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = palette.textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Surface(shape = CircleShape, color = badgeBg) {
                    Text(
                        text = "• ${mode.badgeLabel}",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                        color = badgeFg,
                        maxLines = 1,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            // Live Account Telemetry Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                CompactMetric("Balance", if (verifiedConnected) "$${formatNum(state.accountState.balanceDouble)}" else "--", Modifier.weight(1f))
                CompactMetric("Equity", if (verifiedConnected) "$${formatNum(state.accountState.equityDouble)}" else "--", Modifier.weight(1f))
                CompactMetric("Free Margin", if (verifiedConnected) "$${formatNum(state.accountState.freeMarginDouble)}" else "--", Modifier.weight(1f))
            }

            // Status Banner
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = when {
                    state.statusIsError -> palette.coralSoft
                    verifiedConnected -> palette.emeraldSoft
                    else -> palette.inputSurface
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = state.statusBanner,
                    style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                    color = when {
                        state.statusIsError -> palette.coral
                        verifiedConnected -> palette.emerald
                        else -> palette.textSecondary
                    },
                    modifier = Modifier
                        .padding(horizontal = 10.dp, vertical = 8.dp)
                        .testTag("exness_backend_status_banner")
                )
            }

            // Auth & Health Indicators
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Filled.Lock, contentDescription = null, tint = palette.royalBlue, modifier = Modifier.size(16.dp))
                Text(
                    text = if (state.isBackendSignedIn) {
                        "FastAPI JWT ready · ${state.signedInEmail.ifBlank { "Signed in" }}"
                    } else {
                        "Sign in with your Side Candle account to connect Exness."
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = if (state.isBackendSignedIn) palette.emerald else palette.coral,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { scope.launch { repository.refreshAll() } },
                    enabled = verifiedConnected && !state.isConnecting,
                    modifier = Modifier.testTag("exness_backend_refresh_btn")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = "Refresh Exness account and quotes",
                        tint = if (verifiedConnected) palette.royalBlue else palette.textMuted
                    )
                }
            }

            if (state.isBackendHealthy != null && state.backendHealthMessage.isNotBlank()) {
                val hHealthy = state.isBackendHealthy == true
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (hHealthy) palette.emeraldSoft else palette.coralSoft,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("exness_health_status_badge")
                ) {
                    Text(
                        text = state.backendHealthMessage,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (hHealthy) palette.emerald else palette.coral,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }

            // FastAPI HTTPS URL Input (zero Exness API keys on Android)
            OutlinedTextField(
                value = backendUrlInput,
                onValueChange = { backendUrlInput = it },
                label = { Text("Supabase Edge Function URL") },
                placeholder = { Text("https://your-project-ref.supabase.co/functions/v1/api") },
                isError = backendUrlError != null,
                supportingText = {
                    Text(
                        text = backendUrlError ?: "Exness API keys remain strictly in your Supabase Secrets.",
                        color = if (backendUrlError != null) palette.coral else palette.textMuted
                    )
                },
                trailingIcon = {
                    if (backendUrlInput.isNotEmpty()) {
                        IconButton(
                            onClick = { backendUrlInput = "" },
                            modifier = Modifier.testTag("exness_clear_url_btn")
                        ) {
                            Icon(Icons.Filled.Clear, contentDescription = "Clear URL", tint = palette.textSecondary)
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("exness_backend_url_input")
            )

            // Connect & Check Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        val rawInput = backendUrlInput.trim()
                        if (ExnessSecretScrubber.looksLikeExnessCredential(rawInput)) {
                            backendUrlInput = ""
                            repository.updateSettings(saved.copy(backendBaseUrl = ""))
                            return@Button
                        }
                        persistSettings()
                        scope.launch { repository.connect(rawInput) }
                    },
                    enabled = !state.isConnecting,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.royalBlue),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1.2f)
                        .heightIn(min = 48.dp)
                        .testTag("exness_connect_account_btn")
                ) {
                    if (state.isConnecting) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text("Verifying…", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1)
                    } else {
                        Icon(Icons.Filled.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text("Connect", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
                OutlinedButton(
                    onClick = {
                        val rawInput = backendUrlInput.trim()
                        if (ExnessSecretScrubber.looksLikeExnessCredential(rawInput)) {
                            backendUrlInput = ""
                            repository.updateSettings(saved.copy(backendBaseUrl = ""))
                            return@OutlinedButton
                        }
                        persistSettings()
                        showDiagnostics = true
                        scope.launch { repository.runDiagnostics(rawInput) }
                    },
                    enabled = !state.isRunningDiagnostics,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("exness_run_diagnostics_btn")
                ) {
                    if (state.isRunningDiagnostics) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.HealthAndSafety, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Check", fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }

            // Auto-Trading Sync Engine Start/Stop
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        persistSettings()
                        scope.launch { repository.startAutoTrading() }
                    },
                    enabled = !state.autoTradingRunning && !state.isConnecting,
                    colors = ButtonDefaults.buttonColors(containerColor = palette.emerald),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("exness_start_btn")
                ) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                    Spacer(Modifier.width(4.dp))
                    Text("Start Sync", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { repository.stopAutoTrading("Stopped manually from Settings.", notifyAlert = false) },
                    border = BorderStroke(1.dp, palette.coral.copy(alpha = 0.6f)),
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .testTag("exness_stop_btn")
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp), tint = palette.coral)
                    Spacer(Modifier.width(4.dp))
                    Text("Stop", color = palette.coral, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }

            // Diagnostics Expandable
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Diagnostics (${state.diagnostics?.checks?.size ?: 0})",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary
                )
                IconButton(
                    onClick = { showDiagnostics = !showDiagnostics },
                    modifier = Modifier.testTag("exness_toggle_diag_btn")
                ) {
                    Icon(
                        imageVector = if (showDiagnostics) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (showDiagnostics) "Hide diagnostics" else "Show diagnostics"
                    )
                }
            }
            AnimatedVisibility(visible = showDiagnostics) {
                val diag = state.diagnostics
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (diag == null) {
                        Text(
                            text = "Tap Check above to verify /health first, then Exness credentials & account auth.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    } else {
                        diag.checks.forEach { check ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = if (check.ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                                    contentDescription = null,
                                    tint = if (check.ok) palette.emerald else palette.coral,
                                    modifier = Modifier.size(16.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(check.name, style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold), color = palette.textPrimary)
                                    Text(check.detail, style = MaterialTheme.typography.bodySmall, color = palette.textSecondary)
                                }
                            }
                        }
                    }
                }
            }

            // Risk & Lot Defaults Expandable
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Exness Order & Risk Defaults",
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = palette.textPrimary
                )
                IconButton(
                    onClick = { showRiskDefaults = !showRiskDefaults },
                    modifier = Modifier.testTag("exness_toggle_risk_btn")
                ) {
                    Icon(
                        imageVector = if (showRiskDefaults) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (showRiskDefaults) "Hide risk defaults" else "Show risk defaults"
                    )
                }
            }
            AnimatedVisibility(visible = showRiskDefaults) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = lotText,
                            onValueChange = { lotText = it },
                            label = { Text("Default Lot") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f).testTag("exness_lot_input")
                        )
                        OutlinedTextField(
                            value = maxTradesText,
                            onValueChange = { maxTradesText = it },
                            label = { Text("Max/Day") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.weight(1f).testTag("exness_max_trades_input")
                        )
                        OutlinedTextField(
                            value = maxLossText,
                            onValueChange = { maxLossText = it },
                            label = { Text("Max Loss") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.weight(1f).testTag("exness_max_loss_input")
                        )
                    }
                    OutlinedTextField(
                        value = allowedSymbolsText,
                        onValueChange = { allowedSymbolsText = it },
                        label = { Text("Allowed Symbols (blank = all)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("exness_allowed_symbols_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "One open position per symbol",
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = palette.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        Switch(
                            checked = oneOpenPerSymbol,
                            onCheckedChange = { oneOpenPerSymbol = it },
                            colors = SwitchDefaults.colors(checkedTrackColor = palette.emerald),
                            modifier = Modifier.testTag("exness_one_open_toggle")
                        )
                    }
                    Button(
                        onClick = { persistSettings() },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.royalBlue),
                        shape = CircleShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .testTag("exness_save_settings_btn")
                    ) {
                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text("Save Exness Defaults", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}

@Composable
private fun CompactMetric(label: String, value: String, modifier: Modifier = Modifier) {
    val palette = SideCandleTheme.palette
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = palette.inputSurface,
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = palette.textMuted, maxLines = 1)
            Text(
                value,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold).tabular(),
                color = palette.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatNum(value: Double): String = String.format(Locale.US, "%,.2f", value)
