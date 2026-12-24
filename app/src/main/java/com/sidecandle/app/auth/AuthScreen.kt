package com.sidecandle.app.auth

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DarkPrimary
import com.example.ui.theme.SideCandleTheme
import com.example.ui.theme.TextSecondary
import com.sidecandle.app.ui.components.SideCandleBrandLogoIcon
import com.sidecandle.app.ui.components.obsidianAmbientGlow
import kotlinx.coroutines.launch

@Composable
fun FastApiAuthScreen(
    sessionManager: AuthSessionManager,
    signedOutState: AuthSessionState.SignedOut
) {
    val palette = SideCandleTheme.palette
    val scope = rememberCoroutineScope()
    var isRegisterMode by rememberSaveable { mutableStateOf(false) }
    var backendUrl by rememberSaveable(signedOutState.backendUrl) { mutableStateOf(signedOutState.backendUrl) }
    var fullName by rememberSaveable { mutableStateOf("") }
    var email by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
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

    fun submitAuth() {
        if (isSubmitting) return
        errorMessage = null
        infoMessage = null
        val urlErr = runCatching { AuthValidation.validateHttpsBackendUrl(backendUrl) }.exceptionOrNull()?.message
        if (urlErr != null) {
            errorMessage = urlErr
            return
        }
        val emailErr = AuthValidation.validateEmail(email)
        if (emailErr != null) {
            errorMessage = emailErr
            return
        }
        val passErr = if (isRegisterMode) {
            AuthValidation.validatePasswordForRegister(password)
        } else {
            AuthValidation.validatePasswordForLogin(password)
        }
        if (passErr != null) {
            errorMessage = passErr
            return
        }
        isSubmitting = true
        val submittedPassword = password
        scope.launch {
            val result = if (isRegisterMode) {
                sessionManager.register(
                    backendUrl = backendUrl,
                    email = email,
                    password = submittedPassword,
                    fullName = fullName
                )
            } else {
                sessionManager.login(
                    backendUrl = backendUrl,
                    email = email,
                    password = submittedPassword
                )
            }
            isSubmitting = false
            result.onSuccess {
                password = ""
            }.onFailure { err ->
                errorMessage = AuthValidation.scrubSensitive(
                    err.message ?: "Authentication failed. Check your URL and credentials.",
                    submittedPassword
                )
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
                .widthIn(max = 480.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SideCandleBrandLogoIcon(modifier = Modifier.size(56.dp))
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Side Candle",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Native FastAPI JWT authentication · Keys encrypted in Android Keystore",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(20.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                color = palette.cardSurface,
                border = BorderStroke(1.dp, palette.hairline)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // Sign In / Create Account segmented toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(palette.inputSurface, RoundedCornerShape(12.dp))
                            .padding(4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        val signInSelected = !isRegisterMode
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("auth_tab_sign_in"),
                            onClick = {
                                isRegisterMode = false
                                errorMessage = null
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (signInSelected) DarkPrimary else Color.Transparent
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Sign In",
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (signInSelected) Color.Black else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("auth_tab_register"),
                            onClick = {
                                isRegisterMode = true
                                errorMessage = null
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (isRegisterMode) DarkPrimary else Color.Transparent
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Create Account",
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (isRegisterMode) Color.Black else TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Backend URL + Health check row
                    OutlinedTextField(
                        value = backendUrl,
                        onValueChange = {
                            backendUrl = it
                            healthStatus = null
                        },
                        label = { Text("FastAPI Backend HTTPS URL") },
                        placeholder = { Text("https://your-service.onrender.com") },
                        singleLine = true,
                        isError = urlInlineError != null,
                        supportingText = urlInlineError?.let { msg -> { Text(msg, color = palette.coral) } },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Next
                        ),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_backend_url_input")
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val health = healthStatus
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
                                    health == null -> "Tap Test Health to wake server"
                                    health.isHealthy -> "Online · ${health.latencyMs}ms"
                                    else -> "Server degraded"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = if (health?.isHealthy == true) BullishEmerald else TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        TextButton(
                            onClick = ::checkBackendHealth,
                            enabled = !isCheckingHealth && backendUrl.isNotBlank(),
                            modifier = Modifier.testTag("auth_check_health_button")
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

                    if (isRegisterMode) {
                        OutlinedTextField(
                            value = fullName,
                            onValueChange = { fullName = it },
                            label = { Text("Full Name (optional)") },
                            leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Text,
                                imeAction = ImeAction.Next
                            ),
                            colors = fieldColors,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("auth_full_name_input")
                        )
                    }

                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Email") },
                        leadingIcon = { Icon(Icons.Rounded.Email, contentDescription = null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Email,
                            imeAction = ImeAction.Next
                        ),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_email_input")
                    )

                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text(if (isRegisterMode) "Password (10+ chars, Aa1)" else "Password") },
                        leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                        trailingIcon = {
                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(
                                    imageVector = if (passwordVisible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = if (passwordVisible) "Hide password" else "Show password"
                                )
                            }
                        },
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Password,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = { submitAuth() }),
                        colors = fieldColors,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("auth_password_input")
                    )

                    if (!errorMessage.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = palette.coral.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, palette.coral.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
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
                        onClick = ::submitAuth,
                        enabled = !isSubmitting,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = DarkPrimary,
                            contentColor = Color.Black
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp)
                            .testTag("auth_submit_button")
                    ) {
                        if (isSubmitting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = Color.Black
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                        }
                        Text(
                            text = if (isRegisterMode) "Create Account" else "Sign In",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold
                        )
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
                        text = "Exness API keys remain strictly on your backend server. JWT login is required for /api/v1/exness/* calls.",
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
