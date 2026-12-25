package com.sidecandle.app.auth

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DarkPrimary
import com.example.ui.theme.SideCandleTheme
import com.example.ui.theme.TextSecondary
import com.sidecandle.app.ui.components.SideCandleBrandLogoIcon
import com.sidecandle.app.ui.components.obsidianAmbientGlow
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun GoogleSignInAuthScreen(
    sessionManager: AuthSessionManager,
    signedOutState: AuthSessionState.SignedOut
) {
    val palette = SideCandleTheme.palette
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var backendUrl by rememberSaveable(signedOutState.backendUrl) { mutableStateOf(signedOutState.backendUrl) }
    var serverExpanded by rememberSaveable { mutableStateOf(signedOutState.backendUrl.isBlank()) }
    var isSubmitting by remember { mutableStateOf(false) }
    var statusLabel by remember { mutableStateOf<String?>(null) }
    var isCheckingHealth by remember { mutableStateOf(false) }
    var healthStatus by remember { mutableStateOf<BackendHealth?>(null) }
    var errorMessage by remember(signedOutState.lastMessage, signedOutState.isError) {
        mutableStateOf(if (signedOutState.isError) signedOutState.lastMessage else null)
    }
    var infoMessage by remember(signedOutState.lastMessage, signedOutState.isError) {
        mutableStateOf(if (!signedOutState.isError) signedOutState.lastMessage else null)
    }

    val urlInlineError = remember(backendUrl) {
        if (backendUrl.isBlank()) null else runCatching { AuthValidation.validateHttpsBackendUrl(backendUrl) }.exceptionOrNull()?.message
    }

    suspend fun completeBackendExchange(firebaseIdToken: String) {
        statusLabel = "Verifying with backend..."
        val exchangeResult = sessionManager.exchangeFirebaseIdToken(
            backendUrl = backendUrl,
            firebaseIdToken = firebaseIdToken
        )
        exchangeResult.onFailure { err ->
            // Prevent a half-authenticated Firebase session when backend exchange fails.
            FirebaseGoogleAuthHelper.signOutFirebaseOnly()
            val detail = when {
                err is AuthApiException && err.httpStatus == 404 ->
                    "Backend /api/v1/auth/firebase returned 404. Deploy supabase/functions/api with --no-verify-jwt."
                else -> err.message ?: "Backend verification failed. Please retry."
            }
            errorMessage = AuthValidation.scrubSensitive(detail)
        }
    }

    // Attempt silent auto sign-in once on cold start (skipped right after explicit sign-out).
    LaunchedEffect(Unit) {
        if (signedOutState.lastMessage != null) return@LaunchedEffect
        val validUrl = runCatching { AuthValidation.validateHttpsBackendUrl(backendUrl) }.getOrNull() ?: return@LaunchedEffect
        if (validUrl.isBlank()) return@LaunchedEffect
        isSubmitting = true
        try {
            when (val auto = FirebaseGoogleAuthHelper.attemptAutoSignIn(context)) {
                is FirebaseGoogleSignInResult.Success -> completeBackendExchange(auto.firebaseIdToken)
                else -> Unit
            }
        } catch (e: CancellationException) {
            throw e
        } finally {
            isSubmitting = false
            statusLabel = null
        }
    }

    fun startGoogleSignIn() {
        if (isSubmitting) return
        errorMessage = null
        infoMessage = null
        val urlErr = runCatching { AuthValidation.validateHttpsBackendUrl(backendUrl) }.exceptionOrNull()?.message
        if (urlErr != null) {
            serverExpanded = true
            errorMessage = urlErr
            return
        }
        isSubmitting = true
        statusLabel = "Opening Google Sign-In..."
        scope.launch {
            try {
                when (val result = FirebaseGoogleAuthHelper.signInInteractively(context)) {
                    is FirebaseGoogleSignInResult.Success -> completeBackendExchange(result.firebaseIdToken)
                    FirebaseGoogleSignInResult.Cancelled -> Unit
                    FirebaseGoogleSignInResult.NoAuthorizedAccount -> Unit
                    is FirebaseGoogleSignInResult.Error -> errorMessage = result.message
                }
            } catch (e: CancellationException) {
                throw e
            } finally {
                isSubmitting = false
                statusLabel = null
            }
        }
    }

    fun checkBackendHealth() {
        if (isCheckingHealth) return
        errorMessage = null
        infoMessage = null
        isCheckingHealth = true
        scope.launch {
            val result = sessionManager.checkHealth(backendUrl)
            isCheckingHealth = false
            result.onSuccess { health ->
                healthStatus = health
                infoMessage = health.message
            }.onFailure { err ->
                healthStatus = null
                errorMessage = AuthValidation.scrubSensitive(
                    err.message ?: "Could not reach backend /health endpoint."
                )
            }
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = DarkPrimary,
        unfocusedBorderColor = palette.hairline,
        focusedContainerColor = palette.inputSurface,
        unfocusedContainerColor = palette.inputSurface,
        focusedTextColor = MaterialTheme.colorScheme.onBackground,
        unfocusedTextColor = MaterialTheme.colorScheme.onBackground,
        focusedLabelColor = DarkPrimary,
        unfocusedLabelColor = TextSecondary
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .obsidianAmbientGlow()
            .safeDrawingPadding()
            .imePadding(),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SideCandleBrandLogoIcon(modifier = Modifier.size(64.dp))
            Spacer(modifier = Modifier.height(14.dp))
            Text(
                text = "Side Candle",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Sign in with Google to access your Exness trading workspace",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(24.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.hairline)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // Security assurance row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.inputSurface, RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .background(DarkPrimary.copy(alpha = 0.14f), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shield,
                                contentDescription = null,
                                tint = DarkPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Firebase Sign-In · Server-Side Keys",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Verified Google token exchanges for an encrypted session JWT. Exness keys never leave your server.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }

                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.coral.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, palette.coral.copy(alpha = 0.35f)),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_error_banner")
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = palette.coral,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.coral
                                )
                            }
                        }
                    }

                    if (!infoMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = BullishEmerald.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, BullishEmerald.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = BullishEmerald,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = infoMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BullishEmerald
                                )
                            }
                        }
                    }

                    Button(
                        onClick = ::startGoogleSignIn,
                        enabled = !isSubmitting,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DarkPrimary,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("auth_google_sign_in_button")
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.2.dp,
                                color = Color.Black
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = statusLabel ?: "Signing in...",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.AccountCircle,
                                contentDescription = null,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Sign in with Google",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // Collapsible backend URL & wake-up health check
                    Surface(
                        onClick = { serverExpanded = !serverExpanded },
                        shape = RoundedCornerShape(12.dp),
                        color = Color.Transparent,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("auth_server_toggle")
                    ) {
                        val health = healthStatus
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = when {
                                        health == null -> Icons.Rounded.Shield
                                        health.isHealthy -> Icons.Rounded.CloudDone
                                        else -> Icons.Rounded.CloudOff
                                    },
                                    contentDescription = null,
                                    tint = when {
                                        health == null -> TextSecondary
                                        health.isHealthy -> BullishEmerald
                                        else -> palette.coral
                                    },
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = when {
                                        health?.isHealthy == true -> "Server online · ${health.latencyMs}ms"
                                        backendUrl.isBlank() -> "Configure Backend URL"
                                        else -> backendUrl.removePrefix("https://")
                                    },
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (health?.isHealthy == true) BullishEmerald else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = if (serverExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                                contentDescription = if (serverExpanded) "Collapse server settings" else "Expand server settings",
                                tint = TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }

                    AnimatedVisibility(visible = serverExpanded) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = backendUrl,
                                onValueChange = {
                                    backendUrl = it
                                    healthStatus = null
                                },
                                label = { Text("Supabase Edge Function URL") },
                                placeholder = { Text("https://your-project-ref.supabase.co/functions/v1/api") },
                                singleLine = true,
                                isError = urlInlineError != null,
                                supportingText = urlInlineError?.let { msg -> { Text(msg, color = palette.coral) } },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Uri,
                                    imeAction = ImeAction.Done
                                ),
                                colors = fieldColors,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("auth_backend_url_input")
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = ::checkBackendHealth,
                                    enabled = !isCheckingHealth && backendUrl.isNotBlank(),
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("auth_check_health_button")
                                ) {
                                    if (isCheckingHealth) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                            color = DarkPrimary
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                    }
                                    Text("Test Health", maxLines = 1)
                                }
                            }
                        }
                    }

                    HorizontalDivider(color = palette.hairline)

                    OutlinedButton(
                        onClick = { sessionManager.continueInLocalOfflineMode(backendUrl) },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, palette.hairline),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("auth_continue_local_button")
                    ) {
                        Text(
                            text = "Continue Offline (Charts Only)",
                            color = MaterialTheme.colorScheme.onBackground,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Text(
                        text = "Firebase is used for Sign-In only. Trading data and Exness quotes sync through your FastAPI backend.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
