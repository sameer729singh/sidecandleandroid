package com.sidecandle.app.ui.settings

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.HealthAndSafety
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.OnBullishEmerald
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.exnessapi.ExnessCredentials
import com.sidecandle.app.exnessapi.ExnessEd25519Signer
import com.sidecandle.app.exnessapi.ExnessTradingRepository
import com.sidecandle.app.ui.components.KeyValueRow
import com.sidecandle.app.ui.components.StatusBadge
import com.sidecandle.app.ui.components.TerminalCard
import kotlinx.coroutines.launch

/**
 * Hosted Exness API Server & Encrypted Vault Configuration Card.
 *
 * All keys/secrets entered here are encrypted on-device with Android Keystore AES-256-GCM
 * (`sidecandle_exness_vault_encrypted_v1`) and never logged, backed up, or hardcoded.
 */
@Composable
fun ExnessConnectionSettingsSection(
    repository: ExnessTradingRepository,
    modifier: Modifier = Modifier
) {
    val palette = SideCandleTheme.palette
    val state by repository.state.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var accountId by rememberSaveable { mutableStateOf("") }
    var apiKey by remember { mutableStateOf("") }
    var secretHex by remember { mutableStateOf("") }
    var primaryHost by rememberSaveable { mutableStateOf(ExnessEd25519Signer.DEFAULT_PRIMARY_GATEWAY) }
    var fallbackHost by rememberSaveable { mutableStateOf(ExnessEd25519Signer.DEFAULT_FALLBACK_GATEWAY) }
    var showApiKey by remember { mutableStateOf(false) }
    var showSecret by remember { mutableStateOf(false) }
    var showCredentialsForm by rememberSaveable { mutableStateOf(false) }
    var localError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(repository) {
        val loaded = repository.loadCredentials()
        if (accountId.isBlank() && loaded.accountId.isNotBlank()) accountId = loaded.accountId
        if (loaded.primaryGatewayHost.isNotBlank()) primaryHost = loaded.primaryGatewayHost
        if (loaded.fallbackGatewayHost.isNotBlank()) fallbackHost = loaded.fallbackGatewayHost
        if (!loaded.isConfigured) showCredentialsForm = true
    }

    TerminalCard(modifier = modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        Icons.Filled.Dns,
                        contentDescription = null,
                        tint = if (state.embeddedServerRunning) BullishEmerald else GoldAmber,
                        modifier = Modifier.size(20.dp)
                    )
                    Column {
                        Text(
                            text = "Hosted Exness API Server",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "${state.embeddedServerUrl} · On-device Ktor host",
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            color = palette.textSecondary
                        )
                    }
                }
                StatusBadge(
                    label = when {
                        state.isConnected && state.exnessAuthenticated -> state.accountMode.badgeLabel
                        state.embeddedServerRunning -> "HOST LIVE"
                        else -> "STOPPED"
                    },
                    containerColor = when {
                        state.isConnected && state.exnessAuthenticated -> BullishEmeraldContainer
                        state.embeddedServerRunning -> DiagnosticCyan.copy(alpha = 0.16f)
                        else -> BearishCrimsonContainer
                    },
                    contentColor = when {
                        state.isConnected && state.exnessAuthenticated -> BullishEmerald
                        state.embeddedServerRunning -> DiagnosticCyan
                        else -> BearishCrimson
                    },
                    showDot = true,
                    pulseDot = state.isConnecting
                )
            }

            // Status Banner
            if (state.statusBanner.isNotBlank()) {
                val isErr = state.statusIsError || localError != null
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isErr) BearishCrimsonContainer else BullishEmeraldContainer.copy(alpha = 0.35f),
                    border = BorderStroke(
                        0.8.dp,
                        if (isErr) BearishCrimson.copy(alpha = 0.45f) else BullishEmerald.copy(alpha = 0.4f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = localError ?: state.statusBanner,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isErr) BearishCrimson else palette.textPrimary,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            // Live Account & Server Summary
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                KeyValueRow(
                    label = "Server Loopback",
                    value = if (state.embeddedServerRunning) "Running (${state.embeddedServerUrl})" else "Stopped"
                )
                KeyValueRow(
                    label = "Stored Key",
                    value = if (state.credentialsConfigured) "${state.maskedApiKey} · #${state.accountId}" else "Not configured"
                )
                KeyValueRow(
                    label = "DNS Gateway",
                    value = state.gatewayHost.ifBlank { ExnessEd25519Signer.DEFAULT_PRIMARY_GATEWAY.removePrefix("https://") }
                )
                if (state.accessPointHost.isNotBlank()) {
                    KeyValueRow(label = "Access Point", value = state.accessPointHost)
                }
                if (state.isConnected) {
                    KeyValueRow(
                        label = "Balance / Equity",
                        value = "${state.accountState.balance} / ${state.accountState.equity} ${state.accountInfo?.currency.orEmpty()}".trim()
                    )
                    KeyValueRow(
                        label = "Instruments / Latency",
                        value = "${state.availableInstruments.size} · ${state.latencyMs}ms"
                    )
                }
                KeyValueRow(
                    label = "Auto-Trade Engine",
                    value = if (state.autoTradingRunning) "RUNNING (accepting bot signals)" else "STOPPED (bot signals paused)"
                )
            }

            // Exness Auto-Trading Engine Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = {
                        localError = null
                        if (state.autoTradingRunning) {
                            repository.stopAutoTrading("Stopped by user in Exness Settings.", notifyAlert = false)
                        } else {
                            scope.launch {
                                repository.startAutoTrading().onFailure { err ->
                                    localError = err.message ?: "Failed to start Exness auto-trading engine."
                                }
                            }
                        }
                    },
                    enabled = state.credentialsConfigured && !state.isConnecting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (state.autoTradingRunning) BearishCrimson else BullishEmerald,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .testTag("exness_auto_trade_toggle_button")
                ) {
                    Icon(
                        if (state.autoTradingRunning) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        if (state.autoTradingRunning) "Stop Bot Auto-Execution" else "Start Bot Auto-Execution",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }

            // Host Lifecycle & Action Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        localError = null
                        if (state.embeddedServerRunning) {
                            repository.stopEmbeddedServer()
                        } else {
                            repository.startEmbeddedServer()
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .testTag("exness_server_toggle_button")
                ) {
                    Icon(
                        if (state.embeddedServerRunning) Icons.Filled.Stop else Icons.Filled.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (state.embeddedServerRunning) "Stop Host" else "Start Host", maxLines = 1)
                }
                OutlinedButton(
                    onClick = {
                        localError = null
                        scope.launch { repository.runDiagnostics() }
                    },
                    enabled = !state.isRunningDiagnostics,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .testTag("exness_diagnostics_button")
                ) {
                    Icon(Icons.Filled.HealthAndSafety, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (state.isRunningDiagnostics) "Checking..." else "Diagnostics", maxLines = 1)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { showCredentialsForm = !showCredentialsForm },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .testTag("exness_toggle_credentials_button")
                ) {
                    Icon(Icons.Filled.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (showCredentialsForm) "Hide Keys" else "Configure Keys", maxLines = 1)
                }
                Button(
                    onClick = {
                        localError = null
                        scope.launch {
                            if (state.isConnected) {
                                repository.refreshAll()
                            } else {
                                repository.connect()
                            }
                        }
                    },
                    enabled = state.credentialsConfigured && !state.isConnecting,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BullishEmerald,
                        contentColor = OnBullishEmerald
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .testTag("exness_connect_refresh_button")
                ) {
                    if (state.isConnecting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = OnBullishEmerald
                        )
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(if (state.isConnected) "Sync Now" else "Connect", fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }

            // Encrypted Credentials Form
            if (showCredentialsForm) {
                HorizontalDivider(color = palette.hairline.copy(alpha = 0.6f))
                Text(
                    text = "Credentials are encrypted on-device with Android Keystore AES-256-GCM and excluded from backups.",
                    style = MaterialTheme.typography.bodySmall,
                    color = palette.textSecondary
                )

                OutlinedTextField(
                    value = accountId,
                    onValueChange = { accountId = it.filter { ch -> ch.isDigit() } },
                    label = { Text("Exness Account ID") },
                    placeholder = { Text("e.g. 21000216242") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth().testTag("exness_account_id_input")
                )

                OutlinedTextField(
                    value = apiKey,
                    onValueChange = { apiKey = it },
                    label = { Text("Exness API Key (exnsk-...)") },
                    placeholder = {
                        Text(if (state.credentialsConfigured) "Leave blank to keep ${state.maskedApiKey}" else "exnsk-...")
                    },
                    singleLine = true,
                    visualTransformation = if (showApiKey) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showApiKey = !showApiKey }) {
                            Icon(
                                if (showApiKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showApiKey) "Hide API Key" else "Show API Key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("exness_api_key_input")
                )

                OutlinedTextField(
                    value = secretHex,
                    onValueChange = { secretHex = it },
                    label = { Text("Ed25519 Secret Key (128 hex chars)") },
                    placeholder = {
                        Text(if (state.credentialsConfigured) "Leave blank to keep saved secret" else "128-character hex signing key")
                    },
                    singleLine = true,
                    visualTransformation = if (showSecret) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showSecret = !showSecret }) {
                            Icon(
                                if (showSecret) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showSecret) "Hide Secret Key" else "Show Secret Key"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth().testTag("exness_secret_key_input")
                )

                OutlinedTextField(
                    value = primaryHost,
                    onValueChange = { primaryHost = it },
                    label = { Text("Main DNS Hostname") },
                    placeholder = { Text(ExnessEd25519Signer.DEFAULT_PRIMARY_GATEWAY) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("exness_primary_host_input")
                )

                OutlinedTextField(
                    value = fallbackHost,
                    onValueChange = { fallbackHost = it },
                    label = { Text("Alternative DNS Hostname") },
                    placeholder = { Text(ExnessEd25519Signer.DEFAULT_FALLBACK_GATEWAY) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("exness_fallback_host_input")
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            localError = null
                            val existing = repository.loadCredentials()
                            val creds = ExnessCredentials(
                                apiKey = apiKey.trim().ifBlank { existing.apiKey },
                                secretHex = secretHex.trim().ifBlank { existing.secretHex },
                                accountId = accountId.trim().ifBlank { existing.accountId },
                                primaryGatewayHost = primaryHost.trim(),
                                fallbackGatewayHost = fallbackHost.trim()
                            )
                            scope.launch {
                                val res = repository.saveCredentialsAndConnect(creds)
                                res.onSuccess {
                                    apiKey = ""
                                    secretHex = ""
                                    showCredentialsForm = false
                                }.onFailure { err ->
                                    localError = err.message ?: "Failed to save or connect."
                                }
                            }
                        },
                        enabled = !state.isConnecting,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = BullishEmerald,
                            contentColor = OnBullishEmerald
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 46.dp)
                            .testTag("exness_save_connect_button")
                    ) {
                        Text("Save & Connect", fontWeight = FontWeight.Bold)
                    }
                    if (state.credentialsConfigured) {
                        OutlinedButton(
                            onClick = {
                                repository.clearCredentials()
                                apiKey = ""
                                secretHex = ""
                                accountId = ""
                                localError = null
                            },
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.9.dp, BearishCrimson.copy(alpha = 0.5f)),
                            modifier = Modifier
                                .heightIn(min = 46.dp)
                                .testTag("exness_clear_keys_button")
                        ) {
                            Icon(
                                Icons.Filled.DeleteOutline,
                                contentDescription = "Clear Keys",
                                tint = BearishCrimson,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }

            // Diagnostics Details
            state.diagnostics?.let { diag ->
                HorizontalDivider(color = palette.hairline.copy(alpha = 0.6f))
                Text(
                    text = "Diagnostics (${diag.latencyMs}ms)",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = palette.textPrimary
                )
                diag.checks.forEach { check ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            if (check.ok) Icons.Filled.CheckCircle else Icons.Filled.ErrorOutline,
                            contentDescription = null,
                            tint = if (check.ok) BullishEmerald else BearishCrimson,
                            modifier = Modifier.size(16.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = check.name,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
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
            }
        }
    }
}
