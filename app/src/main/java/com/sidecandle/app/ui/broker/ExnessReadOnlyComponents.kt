package com.sidecandle.app.ui.broker

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.exnessreadonly.ExnessJsonUiState
import com.sidecandle.app.ui.components.FintechCard
import com.sidecandle.app.ui.components.tabular
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ExnessEndpointStateView(
    state: ExnessJsonUiState,
    endpointLabel: String,
    emptyHint: String,
    onLoad: () -> Unit,
    modifier: Modifier = Modifier,
    displayJsonOverride: String? = null,
    copyTag: String = "readonly_copy_json_btn",
    retryTag: String = "readonly_retry_btn"
) {
    val palette = SideCandleTheme.palette
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        when (state) {
            is ExnessJsonUiState.Idle -> {
                FintechCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = emptyHint,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                        Button(
                            onClick = onLoad,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.royalBlue),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag(retryTag)
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                            Spacer(Modifier.width(6.dp))
                            Text("Load $endpointLabel", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            is ExnessJsonUiState.Loading -> {
                FintechCard(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            strokeWidth = 2.5.dp,
                            color = palette.royalBlue
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Loading $endpointLabel…",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.textPrimary
                            )
                            Text(
                                text = "Timeout is 60 seconds to tolerate Supabase Edge Function cold starts.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        }
                    }
                }
            }

            is ExnessJsonUiState.Error -> {
                FintechCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = "Request error",
                                tint = palette.coral,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (state.httpStatus != null) "Error (HTTP ${state.httpStatus})" else "Request Error",
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.coral
                            )
                        }
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textPrimary
                        )
                        if (state.detailJson.isNotBlank()) {
                            RawJsonBox(
                                title = "Server Error Detail (JSON)",
                                jsonText = state.detailJson,
                                copyTag = "${copyTag}_err"
                            )
                        }
                        Button(
                            onClick = onLoad,
                            colors = ButtonDefaults.buttonColors(containerColor = palette.royalBlue),
                            shape = RoundedCornerShape(999.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .testTag(retryTag)
                        ) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp), tint = Color.White)
                            Spacer(Modifier.width(6.dp))
                            Text("Retry", color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }

            is ExnessJsonUiState.Success -> {
                FintechCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = "Loaded", tint = palette.emerald, modifier = Modifier.size(18.dp))
                                Text(
                                    text = "HTTP ${state.httpStatus} · ${state.latencyMs}ms",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold).tabular(),
                                    color = palette.emerald,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            OutlinedButton(
                                onClick = onLoad,
                                shape = RoundedCornerShape(999.dp),
                                modifier = Modifier.heightIn(min = 48.dp).testTag(retryTag)
                            ) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Refresh", maxLines = 1, softWrap = false)
                            }
                        }

                        val shown = displayJsonOverride ?: state.prettyJson
                        if (shown.isBlank()) {
                            Text(
                                text = "No JSON lines matched your filter. Clear the search box to see the full response.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.textSecondary
                            )
                        } else {
                            RawJsonBox(
                                title = "Raw JSON — $endpointLabel (paste back to map exact fields)",
                                jsonText = shown,
                                copyTag = copyTag
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun RawJsonBox(
    title: String,
    jsonText: String,
    copyTag: String
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val palette = SideCandleTheme.palette
    var copied by remember(jsonText) { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = palette.textSecondary
        )
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = palette.inputSurface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = jsonText.take(24_000) + if (jsonText.length > 24_000) "\n… (truncated on screen — Copy copies full JSON)" else "",
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = palette.textPrimary,
                modifier = Modifier
                    .horizontalScroll(rememberScrollState())
                    .padding(10.dp)
            )
        }
        OutlinedButton(
            onClick = {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Exness Raw JSON", jsonText))
                copied = true
                scope.launch {
                    delay(2_000L)
                    copied = false
                }
            },
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag(copyTag)
        ) {
            Icon(
                imageVector = if (copied) Icons.Filled.CheckCircle else Icons.Filled.ContentCopy,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                tint = if (copied) palette.emerald else palette.royalBlue
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (copied) "Copied Full JSON" else "Copy JSON",
                color = if (copied) palette.emerald else palette.textPrimary,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

@Composable
fun SupabaseSetupEnvRow(label: String, value: String) {
    val palette = SideCandleTheme.palette
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold),
            color = palette.royalBlue
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodySmall,
            color = palette.textSecondary,
            modifier = Modifier.weight(1f)
        )
    }
}
