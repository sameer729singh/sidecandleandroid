package com.sidecandle.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.reliability.BrokerHeartbeatState
import com.sidecandle.app.reliability.BrokerHeartbeatStatus

val PaperModeBlue = Color(0xFF3B82F6)
val PaperModeBlueContainer = Color(0xFF10203A)

@Composable
fun BrokerLatencyPill(
    heartbeat: BrokerHeartbeatState,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val (label, dotColor, bgColor, borderColor) = when (heartbeat.status) {
        BrokerHeartbeatStatus.CONNECTED -> Quadruple(
            "${heartbeat.endpointLabel} · ${heartbeat.latencyMs ?: 0}ms",
            BullishEmerald,
            BullishEmeraldContainer,
            BullishEmerald.copy(alpha = 0.45f)
        )
        BrokerHeartbeatStatus.HIGH_LATENCY -> Quadruple(
            "${heartbeat.endpointLabel} · ${heartbeat.latencyMs ?: 0}ms",
            GoldAmber,
            GoldAmberContainer,
            GoldAmber.copy(alpha = 0.5f)
        )
        BrokerHeartbeatStatus.DISCONNECTED -> Quadruple(
            "Disconnected · Reconnecting...",
            BearishCrimson,
            BearishCrimsonContainer,
            BearishCrimson.copy(alpha = 0.55f)
        )
        BrokerHeartbeatStatus.LOCAL_PAPER -> Quadruple(
            "Paper Engine · Local",
            PaperModeBlue,
            PaperModeBlueContainer,
            PaperModeBlue.copy(alpha = 0.45f)
        )
    }

    val clickMod = if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier
    Surface(
        shape = CircleShape,
        color = bgColor,
        border = BorderStroke(0.85.dp, borderColor),
        modifier = modifier
            .then(clickMod)
            .testTag("broker_latency_pill")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        ) {
            RadarPulseDot(
                color = dotColor,
                dotSize = 7.dp,
                active = heartbeat.status == BrokerHeartbeatStatus.DISCONNECTED ||
                    heartbeat.status == BrokerHeartbeatStatus.CONNECTED
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.tabular(),
                fontWeight = FontWeight.SemiBold,
                color = dotColor,
                maxLines = 1
            )
        }
    }
}

private data class Quadruple<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
fun LiveModeConfirmDialog(
    title: String = "Switch to LIVE Trading?",
    message: String = "Real funds will be used for manual and automated trades. Confirm with your fingerprint, Face ID, or device PIN.",
    confirmLabel: String = "Authenticate & Enable",
    onConfirm: () -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = com.example.ui.theme.SideCandleTheme.palette.cardSurface,
        icon = {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = null,
                tint = BearishCrimson,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        },
        confirmButton = {
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BullishEmerald,
                    contentColor = OnBullishEmerald
                ),
                modifier = Modifier.testTag("live_mode_confirm_button")
            ) {
                Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(confirmLabel, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Stay in Paper")
            }
        }
    )
}

@Composable
fun BiometricAppLockOverlay(
    errorMessage: String?,
    onUnlockClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .background(com.example.ui.theme.SideCandleTheme.palette.background.copy(alpha = 0.96f))
            .clickable(enabled = true) {}
            .padding(24.dp)
            .testTag("biometric_lock_overlay")
    ) {
        Surface(
            color = com.example.ui.theme.SideCandleTheme.palette.cardSurface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, com.example.ui.theme.SideCandleTheme.palette.hairline),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp),
                modifier = Modifier.padding(28.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = PaperModeBlueContainer,
                    border = BorderStroke(1.dp, PaperModeBlue.copy(alpha = 0.45f)),
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Lock,
                            contentDescription = "App locked",
                            tint = PaperModeBlue,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
                Text(
                    text = "Side Candle Locked",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "Verify with fingerprint, Face ID, or device PIN to access your trading terminal.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                errorMessage?.takeIf { it.isNotBlank() }?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = BearishCrimson,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onUnlockClick,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = BullishEmerald,
                        contentColor = OnBullishEmerald
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .testTag("biometric_unlock_button")
                ) {
                    Icon(Icons.Filled.Fingerprint, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Unlock Terminal", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
