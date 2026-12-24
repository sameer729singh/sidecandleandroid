package com.sidecandle.app.ui.broker

import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.material.icons.filled.CheckCircle
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.bridge.BotSignalIdGenerator
import com.sidecandle.app.exnessapi.ExnessApiCoordinator
import com.sidecandle.app.exnessapi.ExnessApiSignal
import com.sidecandle.app.exnessapi.ExnessBackendClient
import com.sidecandle.app.exnessapi.ExnessPosition
import com.sidecandle.app.exnessapi.ExnessSecretScrubber
import com.sidecandle.app.ui.components.FintechCard
import com.sidecandle.app.ui.components.tabular
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val CLOUD_RUN_DEPLOY_SNIPPET = buildString {
    appendLine("printf '%s' \"$(openssl rand -hex 32)\" | gcloud secrets create JWT_SECRET_KEY --data-file=-")
    appendLine("printf '%s' \"YOUR_ROTATED_EXNESS_API_KEY\" | gcloud secrets create EXNESS_API_KEY --data-file=-")
    appendLine("printf '%s' \"YOUR_ROTATED_128_HEX_SECRET\" | gcloud secrets create EXNESS_SECRET_HEX --data-file=-")
    appendLine("cd backend && gcloud run deploy sidecandle-exness-api \\")
    appendLine("  --source . --region asia-east1 --allow-unauthenticated \\")
    appendLine("  --set-env-vars=\"EXNESS_ACCOUNT_ID=YOUR_ACCOUNT_ID,EXNESS_PRIMARY_GATEWAY=api.exness.com,EXNESS_FALLBACK_GATEWAY=api.exness-api.com,ALLOWED_USER_EMAILS=YOUR_EMAIL\" \\")
    append("  --set-secrets=\"JWT_SECRET_KEY=JWT_SECRET_KEY:latest,EXNESS_API_KEY=EXNESS_API_KEY:latest,EXNESS_SECRET_HEX=EXNESS_SECRET_HEX:latest\"")
}

private val BACKEND_HISTORY_FILTERS = listOf("ALL", "CONFIRMED", "PENDING", "REJECTED", "ERROR", "DEALS")

/**
 * Side Candle Exness API screen communicating strictly with the FastAPI HTTPS backend
 * using native FastAPI JWT access tokens. Zero Exness API keys or signing secrets exist in Android.
 */
@Composable
fun ExnessDemoBridgeScreen(
    activeSymbol: String,
    coordinator: ExnessApiCoordinator
) {
    val context = LocalContext.current
    val palette = SideCandleTheme.palette
    val scope = rememberCoroutineScope()
    val state by coordinator.uiState.collectAsStateWithLifecycle()
    val saved = state.settings

    var backendUrlInput by remember { mutableStateOf(saved.backendBaseUrl) }
    var lotText by remember { mutableStateOf(formatDecimal(saved.defaultLotSize)) }
    var maxTradesText by remember { mutableStateOf(saved.maxTradesPerDay.toString()) }
    var maxLossText by remember { mutableStateOf(formatPoints(saved.maxLossPerDayUsd)) }
    var allowedSymbolsText by remember { mutableStateOf(saved.allowedSymbolsCsv) }
    var oneOpenPerSymbol by remember { mutableStateOf(saved.oneOpenPerSymbol) }

    var showSetupGuide by remember { mutableStateOf(saved.backendBaseUrl.isBlank()) }
    var commandCopied by remember { mutableStateOf(false) }
    var showDiagnostics by remember { mutableStateOf(false) }
    var pendingClosePosition by remember { mutableStateOf<ExnessPosition?>(null) }
    var historyFilter by remember { mutableStateOf("ALL") }

    val backendUrlError = remember(backendUrlInput) {
        ExnessBackendClient.validateBackendUrlInputOrNull(backendUrlInput)
    }

    LaunchedEffect(Unit) {
        coordinator.refreshAuthState()
    }

    LaunchedEffect(saved) {
        if (backendUrlInput.isBlank() && saved.backendBaseUrl.isNotBlank()) backendUrlInput = saved.backendBaseUrl
        lotText = formatDecimal(saved.defaultLotSize)
        maxTradesText = saved.maxTradesPerDay.toString()
        maxLossText = formatPoints(saved.maxLossPerDayUsd)
        allowedSymbolsText = saved.allowedSymbolsCsv
        oneOpenPerSymbol = saved.oneOpenPerSymbol
    }

    fun persistSettings() {
        val candidateUrl = backendUrlInput.trim()
        val safeUrl = if (ExnessSecretScrubber.looksLikeExnessCredential(candidateUrl)) {
            backendUrlInput = ""
            ""
        } else {
            candidateUrl
        }
        coordinator.updateSettings(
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

    val filteredHistory = remember(state.history, historyFilter) {
        if (historyFilter == "ALL") state.history
        else state.history.filter { it.status.equals(historyFilter, ignoreCase = true) }
    }

    val verifiedConnected = state.isConnected && state.exnessAuthenticated

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Account Summary Card (NEVER shows Connected until Exness confirms auth)
        FintechCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = if (verifiedConnected) Icons.Filled.CloudDone else Icons.Filled.CloudOff,
                        contentDescription = "Exness Backend Status",
                        tint = if (verifiedConnected) palette.emerald else palette.textSecondary,
                        modifier = Modifier.size(24.dp)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Exness API (FastAPI Gateway)",
                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                            color = palette.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        val acctLine = buildString {
                            append(if (state.accountId.isNotBlank()) "#${state.accountId}" else "Not verified")
                            state.accountInfo?.currency?.takeIf { it.isNotBlank() }?.let { append(" · $it") }
                            state.accountInfo?.leverage?.takeIf { it.isNotBlank() }?.let { append(" · 1:$it") }
                        }
                        Text(
                            text = acctLine,
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    val (badgeBg, badgeFg, badgeText) = when {
                        state.autoTradingRunning && verifiedConnected -> Triple(palette.emeraldSoft, palette.emerald, "LIVE ON")
                        verifiedConnected -> Triple(palette.emeraldSoft, palette.emerald, "VERIFIED")
                        else -> Triple(palette.coralSoft, palette.coral, "OFFLINE")
                    }
                    Surface(shape = RoundedCornerShape(999.dp), color = badgeBg) {
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = badgeFg,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricPill("Balance", formatDecimal(state.accountState.balanceDouble), Modifier.weight(1f))
                    MetricPill("Equity", formatDecimal(state.accountState.equityDouble), Modifier.weight(1f))
                    MetricPill("Margin", formatDecimal(state.accountState.usedMarginDouble), Modifier.weight(1f))
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    val info = state.accountInfo
                    val metaText = if (verifiedConnected && info != null) {
                        "${info.accountStatus} · ${info.tradeMode} · ${state.gatewayHost.ifBlank { "HTTPS" }} (${state.latencyMs}ms)"
                    } else {
                        "Keys stay strictly on your FastAPI server"
                    }
                    Text(
                        text = metaText,
                        style = MaterialTheme.typography.labelSmall.tabular(),
                        color = palette.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(
                        onClick = { scope.launch { coordinator.refreshBalance() } },
                        enabled = verifiedConnected && !state.isConnecting,
                        modifier = Modifier.testTag("exness_backend_refresh_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Refresh balance",
                            tint = if (verifiedConnected) palette.royalBlue else palette.textMuted
                        )
                    }
                }
            }
        }

        // 2. Status Banner
        Surface(
            shape = RoundedCornerShape(14.dp),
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
                    .padding(horizontal = 12.dp, vertical = 10.dp)
                    .testTag("exness_backend_status_banner")
            )
        }

        // 3. Backend HTTPS Connection & FastAPI JWT Auth Card (NO Exness key inputs anywhere in APK)
        FintechCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = palette.royalBlue, modifier = Modifier.size(18.dp))
                    Text(
                        text = "Backend Connection (Zero Secrets on Phone)",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary,
                        modifier = Modifier.weight(1f)
                    )
                }

                val authColor = if (state.isBackendSignedIn) palette.emerald else palette.coral
                val authBg = if (state.isBackendSignedIn) palette.emeraldSoft else palette.coralSoft
                Surface(shape = RoundedCornerShape(10.dp), color = authBg, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (state.isBackendSignedIn) {
                            "FastAPI JWT ready · ${state.signedInEmail.ifBlank { "Account signed in" }}"
                        } else {
                            "Local / Paper mode — Check runs public /health; sign in to run Exness diagnostics."
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = authColor,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }

                if (state.isBackendHealthy != null && state.backendHealthMessage.isNotBlank()) {
                    val hHealthy = state.isBackendHealthy == true
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = if (hHealthy) palette.emeraldSoft else palette.coralSoft,
                        modifier = Modifier.fillMaxWidth().testTag("exness_health_status_badge")
                    ) {
                        Text(
                            text = state.backendHealthMessage,
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (hHealthy) palette.emerald else palette.coral,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                        )
                    }
                }

                OutlinedTextField(
                    value = backendUrlInput,
                    onValueChange = { backendUrlInput = it },
                    label = { Text("FastAPI Backend HTTPS URL") },
                    placeholder = { Text("https://your-service.onrender.com") },
                    isError = backendUrlError != null,
                    supportingText = {
                        Text(
                            text = backendUrlError
                                ?: "Paste your deployed HTTPS backend URL (not your Exness API key).",
                            color = if (backendUrlError != null) palette.coral else palette.textMuted
                        )
                    },
                    trailingIcon = {
                        if (backendUrlInput.isNotEmpty()) {
                            IconButton(
                                onClick = { backendUrlInput = "" },
                                modifier = Modifier.testTag("exness_clear_url_btn")
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Clear,
                                    contentDescription = "Clear backend URL",
                                    tint = palette.textSecondary
                                )
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth().testTag("exness_backend_url_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            val rawInput = backendUrlInput.trim()
                            if (ExnessSecretScrubber.looksLikeExnessCredential(rawInput)) {
                                showSetupGuide = true
                                backendUrlInput = ""
                                coordinator.updateSettings(saved.copy(backendBaseUrl = ""))
                                return@Button
                            }
                            persistSettings()
                            scope.launch {
                                val res = coordinator.connectAccount(rawInput)
                                if (res.isFailure) showSetupGuide = true
                            }
                        },
                        enabled = !state.isConnecting,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.royalBlue),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .weight(1.25f)
                            .heightIn(min = 48.dp)
                            .testTag("exness_connect_account_btn")
                    ) {
                        if (state.isConnecting) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = Color.White)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Verifying…",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        } else {
                            Icon(Icons.Filled.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "Connect",
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            val rawInput = backendUrlInput.trim()
                            if (ExnessSecretScrubber.looksLikeExnessCredential(rawInput)) {
                                showSetupGuide = true
                                backendUrlInput = ""
                                coordinator.updateSettings(saved.copy(backendBaseUrl = ""))
                                return@OutlinedButton
                            }
                            persistSettings()
                            showDiagnostics = true
                            scope.launch { coordinator.runDiagnostics(rawInput) }
                        },
                        enabled = !state.isRunningDiagnostics,
                        shape = RoundedCornerShape(999.dp),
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
                            Text(
                                text = "Check",
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        // 3b. Collapsible Cloud Run Setup Guide (auto-expanded until a backend URL is saved)
        FintechCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cloud Run Setup Guide",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary
                    )
                    IconButton(
                        onClick = { showSetupGuide = !showSetupGuide },
                        modifier = Modifier.testTag("exness_toggle_setup_guide_btn")
                    ) {
                        Icon(
                            imageVector = if (showSetupGuide) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (showSetupGuide) "Collapse setup guide" else "Expand setup guide"
                        )
                    }
                }
                AnimatedVisibility(visible = showSetupGuide) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Never paste your Exness API key into this app. Deploy the FastAPI backend folder first, then paste its https://...a.run.app URL above.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                        SetupStepRow("1", "Rotate any key shared in chat or screenshots inside Exness Personal Area → Key Management.")
                        SetupStepRow("2", "Store the rotated key & 128-hex secret in Google Cloud Secret Manager and deploy /backend to Cloud Run.")
                        SetupStepRow("3", "Run backend/scripts/smoke_test.py once to verify Demo authentication before trading.")
                        SetupStepRow("4", "Paste the generated https://...a.run.app URL above and tap Connect.")

                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = palette.inputSurface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = CLOUD_RUN_DEPLOY_SNIPPET,
                                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                                color = palette.textPrimary,
                                modifier = Modifier.padding(10.dp)
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                clipboard.setPrimaryClip(ClipData.newPlainText("Cloud Run deploy command", CLOUD_RUN_DEPLOY_SNIPPET))
                                commandCopied = true
                                scope.launch {
                                    delay(2_500L)
                                    commandCopied = false
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag("exness_copy_deploy_cmd_btn")
                        ) {
                            Icon(
                                imageVector = if (commandCopied) Icons.Filled.CheckCircle else Icons.Filled.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                                tint = if (commandCopied) palette.emerald else palette.royalBlue
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (commandCopied) "Copied Deploy Command" else "Copy Deploy Command",
                                color = if (commandCopied) palette.emerald else palette.textPrimary,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
            }
        }

        // 4. Connection Diagnostics Card
        FintechCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Connection Diagnostics",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = palette.textPrimary
                    )
                    IconButton(
                        onClick = { showDiagnostics = !showDiagnostics },
                        modifier = Modifier.testTag("exness_toggle_diag_btn")
                    ) {
                        Icon(
                            imageVector = if (showDiagnostics) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                            contentDescription = if (showDiagnostics) "Collapse diagnostics" else "Expand diagnostics"
                        )
                    }
                }
                AnimatedVisibility(visible = showDiagnostics) {
                    val diag = state.diagnostics
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (diag == null) {
                            Text(
                                text = "Tap Check above to verify backend env config, Ed25519 key pair, Exness Host Discovery, and live account auth.",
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
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = check.name,
                                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                                            color = palette.textPrimary
                                        )
                                        Text(
                                            text = check.detail,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = palette.textSecondary
                                        )
                                    }
                                }
                            }
                            if (diag.accessPointHost.isNotBlank()) {
                                Text(
                                    text = "Access Point: ${diag.accessPointHost} · Latency: ${diag.latencyMs}ms",
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = palette.textMuted
                                )
                            }
                        }
                    }
                }
            }
        }

        // 5. START / STOP Auto-Trading Controls
        FintechCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            persistSettings()
                            scope.launch { coordinator.startAutoTrading() }
                        },
                        enabled = !state.autoTradingRunning && !state.isConnecting,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.emerald),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("exness_start_btn")
                    ) {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp), tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text("START", color = Color.White, fontWeight = FontWeight.ExtraBold)
                    }
                    Button(
                        onClick = { coordinator.stopAutoTrading("Stopped manually by user.", notifyAlert = false) },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.coral),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                            .testTag("exness_stop_btn")
                    ) {
                        Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(20.dp), tint = Color.White)
                        Spacer(Modifier.width(6.dp))
                        Text("STOP", color = Color.White, fontWeight = FontWeight.ExtraBold)
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricPill("Trades Today", "${state.dailyTrades}/${saved.maxTradesPerDay}", Modifier.weight(1f))
                    MetricPill("Open Pos", state.openPositions.size.toString(), Modifier.weight(0.8f))
                    MetricPill("Latency", if (state.latencyMs > 0) "${state.latencyMs}ms" else "--", Modifier.weight(0.8f))
                }
            }
        }

        // 6. Order & Risk Settings
        FintechCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Order & Risk Settings",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.textPrimary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = lotText,
                        onValueChange = { lotText = it },
                        label = { Text("Lot") },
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
                    Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                        Text(
                            text = "One open trade per symbol",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Skips duplicate entries on symbols with an open position.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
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
                    shape = RoundedCornerShape(999.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("exness_save_settings_btn")
                ) {
                    Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text("Save Settings", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }

        // 7. Live Open Positions + Close Position
        FintechCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Open Positions (${state.openPositions.size})",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.textPrimary
                )
                if (state.openPositions.isEmpty()) {
                    Text(
                        text = if (verifiedConnected) "No open positions right now." else "Connect to view open Exness positions.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                } else {
                    state.openPositions.forEach { pos ->
                        val isBuy = pos.direction.equals("buy", ignoreCase = true)
                        val pnlVal = pos.profit.toDoubleOrNull() ?: 0.0
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.inputSurface,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                    Text(
                                        text = "${pos.instrument} · ${pos.direction.uppercase(Locale.US)} ${pos.volume}",
                                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold).tabular(),
                                        color = if (isBuy) palette.emerald else palette.coral
                                    )
                                    Text(
                                        text = "Open ${pos.openPrice.ifBlank { "--" }} · P/L ${String.format(Locale.US, "%.2f", pnlVal)}",
                                        style = MaterialTheme.typography.bodySmall.tabular(),
                                        color = palette.textSecondary
                                    )
                                }
                                OutlinedButton(
                                    onClick = { pendingClosePosition = pos },
                                    enabled = !state.isSubmittingOrder,
                                    shape = RoundedCornerShape(999.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("exness_close_pos_${pos.positionId}")
                                ) {
                                    Text("Close", color = palette.coral, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }

        // 8. Manual BUY / SELL Orders
        FintechCard(modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Buy / Sell ($activeSymbol)",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = palette.textPrimary
                )
                Text(
                    text = "Sends an authenticated order to your FastAPI backend, signed with Ed25519 on the server.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            val lot = lotText.toDoubleOrNull()?.coerceIn(0.01, 100.0) ?: saved.defaultLotSize
                            val ts = System.currentTimeMillis() / 1_000L * 1_000L
                            val sigId = BotSignalIdGenerator.computeSignalId("ManualBackend", activeSymbol, "BUY", ts)
                            coordinator.enqueueSignal(
                                ExnessApiSignal(sigId, "ManualBackend", activeSymbol, "BUY", ts, lot),
                                bypassAutoRunningCheck = true
                            )
                        },
                        enabled = verifiedConnected && !state.isSubmittingOrder,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.emerald),
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("exness_buy_btn")
                    ) {
                        Text("BUY", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    OutlinedButton(
                        onClick = {
                            val lot = lotText.toDoubleOrNull()?.coerceIn(0.01, 100.0) ?: saved.defaultLotSize
                            val ts = System.currentTimeMillis() / 1_000L * 1_000L
                            val sigId = BotSignalIdGenerator.computeSignalId("ManualBackend", activeSymbol, "SELL", ts)
                            coordinator.enqueueSignal(
                                ExnessApiSignal(sigId, "ManualBackend", activeSymbol, "SELL", ts, lot),
                                bypassAutoRunningCheck = true
                            )
                        },
                        enabled = verifiedConnected && !state.isSubmittingOrder,
                        shape = RoundedCornerShape(999.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("exness_sell_btn")
                    ) {
                        Text("SELL", color = palette.coral, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // 9. History & Deals
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (historyFilter == "DEALS") {
                    "Deals History (${state.dealsHistory.size})"
                } else {
                    "Signals, Orders & Errors (${filteredHistory.size})"
                },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.textPrimary
            )
            if (historyFilter == "DEALS") {
                TextButton(
                    onClick = { scope.launch { coordinator.refreshDealsHistory() } },
                    enabled = verifiedConnected && !state.isLoadingHistory,
                    modifier = Modifier.heightIn(min = 48.dp).testTag("exness_refresh_deals_btn")
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Sync")
                }
            } else if (state.history.isNotEmpty()) {
                TextButton(
                    onClick = { coordinator.clearHistory() },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("exness_clear_history_btn")
                ) {
                    Icon(Icons.Filled.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Clear")
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            BACKEND_HISTORY_FILTERS.forEach { chip ->
                FilterChip(
                    selected = historyFilter == chip,
                    onClick = {
                        historyFilter = chip
                        if (chip == "DEALS" && verifiedConnected && state.dealsHistory.isEmpty()) {
                            scope.launch { coordinator.refreshDealsHistory() }
                        }
                    },
                    label = { Text(chip, maxLines = 1) },
                    modifier = Modifier.heightIn(min = 48.dp)
                )
            }
        }

        if (historyFilter == "DEALS") {
            if (state.dealsHistory.isEmpty()) {
                FintechCard(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = if (state.isLoadingHistory) "Loading deals…" else "No deals loaded yet. Tap Sync after connecting.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.textSecondary
                    )
                }
            } else {
                state.dealsHistory.forEach { deal ->
                    val isBuy = deal.side.equals("buy", ignoreCase = true)
                    FintechCard(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${deal.instrument.ifBlank { "--" }} · ${deal.side.uppercase(Locale.US)} ${deal.volume}",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold).tabular(),
                                    color = if (isBuy) palette.emerald else palette.coral
                                )
                                Text(
                                    text = "Price ${deal.price} · ${deal.time}",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = palette.textSecondary
                                )
                            }
                            val pVal = deal.profit.toDoubleOrNull() ?: 0.0
                            Text(
                                text = String.format(Locale.US, "%+.2f", pVal),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold).tabular(),
                                color = if (pVal >= 0.0) palette.emerald else palette.coral
                            )
                        }
                    }
                }
            }
        } else if (filteredHistory.isEmpty()) {
            FintechCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "No entries recorded for $historyFilter yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
        } else {
            filteredHistory.forEach { entry ->
                val (chipBg, chipFg) = when (entry.status) {
                    "CONFIRMED" -> palette.emeraldSoft to palette.emerald
                    "ERROR", "REJECTED" -> palette.coralSoft to palette.coral
                    else -> palette.paperBlueSoft to palette.paperBlue
                }
                FintechCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            val titleLine = if (entry.symbol == "--") {
                                entry.strategyName
                            } else {
                                "${entry.symbol} · ${entry.side} ${if (entry.lotSize > 0.0) formatDecimal(entry.lotSize) else ""}".trim()
                            }
                            Text(
                                text = titleLine,
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold).tabular(),
                                color = when (entry.side) {
                                    "BUY" -> palette.emerald
                                    "SELL", "CLOSE" -> palette.coral
                                    else -> palette.textPrimary
                                }
                            )
                            Text(
                                text = entry.reason,
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary,
                                maxLines = 3,
                                overflow = TextOverflow.Ellipsis
                            )
                            val meta = buildString {
                                append(formatEntryTime(entry.timestampEpochMs))
                                if (entry.operationId.isNotBlank()) append(" · op ${entry.operationId}")
                            }
                            Text(
                                text = meta,
                                style = MaterialTheme.typography.labelSmall.tabular(),
                                color = palette.textMuted
                            )
                        }
                        Surface(shape = RoundedCornerShape(999.dp), color = chipBg) {
                            Text(
                                text = entry.status,
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = chipFg,
                                maxLines = 1,
                                softWrap = false,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }

    pendingClosePosition?.let { pos ->
        AlertDialog(
            onDismissRequest = { pendingClosePosition = null },
            title = { Text("Close ${pos.instrument}?") },
            text = { Text("Send a close request via FastAPI for ${pos.direction.uppercase(Locale.US)} ${pos.volume} (#${pos.positionId}).") },
            confirmButton = {
                TextButton(
                    onClick = {
                        coordinator.closePosition(pos)
                        pendingClosePosition = null
                    },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Close Position", color = palette.coral, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { pendingClosePosition = null },
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SetupStepRow(stepNumber: String, text: String) {
    val palette = SideCandleTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = palette.royalBlue.copy(alpha = 0.16f)
        ) {
            Text(
                text = stepNumber,
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = palette.royalBlue,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
            )
        }
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textPrimary,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun MetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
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
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = palette.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold).tabular(),
                color = palette.textPrimary,
                maxLines = 1
            )
        }
    }
}

private fun formatDecimal(value: Double): String =
    String.format(Locale.US, "%.2f", value)

private fun formatPoints(value: Double): String =
    if (value <= 0.0) "0" else String.format(Locale.US, "%.1f", value)

private fun formatEntryTime(epochMs: Long): String {
    if (epochMs <= 0L) return "--"
    return SimpleDateFormat("HH:mm:ss dd MMM", Locale.US).format(Date(epochMs))
}
