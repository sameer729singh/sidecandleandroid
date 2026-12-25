package com.sidecandle.app.auth

import com.sidecandle.app.exnessapi.ExnessSecretScrubber
import java.util.Locale

data class AuthUser(
    val userId: String,
    val email: String,
    val fullName: String = "",
    val isActive: Boolean = true
) {
    val displayLabel: String
        get() = fullName.trim().ifBlank { email.substringBefore('@').ifBlank { "Trader" } }
}

data class AuthTokens(
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String = "bearer",
    val accessExpiresAtMs: Long,
    val refreshExpiresAtMs: Long,
    val user: AuthUser
) {
    fun isAccessExpiringSoon(nowMs: Long = System.currentTimeMillis(), bufferMs: Long = 60_000L): Boolean =
        accessToken.isBlank() || nowMs + bufferMs >= accessExpiresAtMs

    fun isRefreshExpired(nowMs: Long = System.currentTimeMillis()): Boolean =
        refreshToken.isBlank() || nowMs >= refreshExpiresAtMs
}

data class BackendHealth(
    val reachable: Boolean = false,
    val status: String = "unknown",
    val service: String = "",
    val databaseStatus: String = "",
    val databaseOk: Boolean = false,
    val authMode: String = "",
    val exnessConfigured: Boolean = false,
    val accountIdMasked: String = "",
    val version: String = "",
    val latencyMs: Int = 0,
    val message: String = ""
) {
    val isHealthy: Boolean
        get() = reachable && databaseOk && status.equals("ok", ignoreCase = true)

    fun summaryLine(): String = buildString {
        val dbLabel = databaseStatus.ifBlank { if (databaseOk) "connected" else "disconnected" }
        append(if (isHealthy) "Backend online" else "Backend degraded")
        append(" · DB: $dbLabel")
        if (authMode.isNotBlank()) append(" · Auth: ${authMode.uppercase(Locale.US)}")
        append(
            if (exnessConfigured) {
                " · Exness configured${if (accountIdMasked.isNotBlank()) " ($accountIdMasked)" else ""}"
            } else {
                " · Exness env vars not set"
            }
        )
        if (latencyMs > 0) append(" · ${latencyMs}ms")
    }
}

sealed interface AuthSessionState {
    data object Loading : AuthSessionState

    data class SignedOut(
        val backendUrl: String = "",
        val lastMessage: String? = null,
        val isError: Boolean = false
    ) : AuthSessionState

    data class Authenticated(
        val user: AuthUser,
        val backendUrl: String = "",
        val isLocalOfflineMode: Boolean = false
    ) : AuthSessionState {
        val uid: String get() = user.userId
        val email: String get() = user.email
        val displayName: String get() = user.displayLabel
    }
}

class AuthApiException(
    val httpStatus: Int,
    override val message: String
) : Exception(message)

object AuthValidation {
    private val emailRegex = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")
    private val jwtLikeRegex = Regex("eyJ[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}\\.[A-Za-z0-9_-]{10,}")

    fun normalizeEmail(raw: String): String = raw.trim().lowercase(Locale.US)

    fun validateEmail(raw: String): String? {
        val clean = normalizeEmail(raw)
        return when {
            clean.isEmpty() -> "Enter your email address."
            clean.length > 254 || !emailRegex.matches(clean) -> "Enter a valid email address."
            else -> null
        }
    }

    fun validatePasswordForLogin(password: String): String? =
        if (password.isEmpty()) "Enter your password." else null

    fun validatePasswordForRegister(password: String): String? = when {
        password.length < 10 -> "Password must be at least 10 characters."
        password.length > 128 -> "Password must be 128 characters or fewer."
        password.none { it.isUpperCase() } -> "Include at least one uppercase letter."
        password.none { it.isLowerCase() } -> "Include at least one lowercase letter."
        password.none { it.isDigit() } -> "Include at least one number."
        else -> null
    }

    fun validateFullName(raw: String): String? =
        if (raw.trim().length > 80) "Name must be 80 characters or fewer." else null

    fun validateHttpsBackendUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isBlank()) {
            throw IllegalArgumentException("Enter your deployed FastAPI HTTPS URL first.")
        }
        if (ExnessSecretScrubber.looksLikeExnessCredential(trimmed)) {
            throw IllegalArgumentException(
                "That looks like an Exness API key or secret, not a server URL. Keep Exness keys strictly on your FastAPI backend."
            )
        }
        if (trimmed.contains("YOUR_CLOUD_RUN_BACKEND", ignoreCase = true) ||
            trimmed.contains("YOUR_SUPABASE_PROJECT", ignoreCase = true) ||
            trimmed.contains("your-project-ref.supabase.co", ignoreCase = true)
        ) {
            throw IllegalArgumentException("Replace the placeholder with your real HTTPS backend URL.")
        }
        val withSchemeCheck = if (!trimmed.contains("://") && trimmed.contains('.') && !trimmed.contains(' ')) {
            throw IllegalArgumentException(
                "Start the URL with https:// (for example, https://<project-ref>.supabase.co/functions/v1/api)."
            )
        } else {
            trimmed
        }
        val lower = withSchemeCheck.lowercase(Locale.US)
        if (!lower.startsWith("https://")) {
            throw IllegalArgumentException("Backend URL must use HTTPS (https://...).")
        }
        val afterScheme = withSchemeCheck.substringAfter("://")
        val authority = afterScheme.substringBefore('/').substringBefore('?').substringBefore('#')
        val hostPart = authority.substringBefore(':').lowercase(Locale.US)
        if (hostPart.isBlank() || hostPart.contains(' ') || !hostPart.contains('.')) {
            throw IllegalArgumentException("Invalid backend URL. Use https://<project-ref>.supabase.co/functions/v1/api")
        }
        if (hostPart == "localhost" || hostPart.endsWith(".local") || hostPart.endsWith(".localhost")) {
            throw IllegalArgumentException("Use a deployed HTTPS backend URL (localhost is blocked).")
        }
        if (isPrivateOrLoopbackIpv4(hostPart) || hostPart == "::1") {
            throw IllegalArgumentException("Private or loopback IPs are blocked. Use your public HTTPS URL.")
        }
        val portSuffix = if (authority.contains(':')) {
            val portStr = authority.substringAfter(':')
            val port = portStr.toIntOrNull()
                ?: throw IllegalArgumentException("Invalid port in backend URL.")
            if (port !in 1..65535) throw IllegalArgumentException("Invalid port in backend URL.")
            if (port == 443) "" else ":$port"
        } else {
            ""
        }
        val rawPath = if (afterScheme.contains('/')) {
            "/" + afterScheme.substringAfter('/').substringBefore('?').substringBefore('#').trimEnd('/')
        } else {
            ""
        }
        val normalizedPath = rawPath.removeSuffix("/health").trimEnd('/')
        val preservedPath = if (normalizedPath.startsWith("/functions/v1/", ignoreCase = true)) {
            normalizedPath
        } else {
            ""
        }
        return "https://$hostPart$portSuffix$preservedPath"
    }

    private fun isPrivateOrLoopbackIpv4(host: String): Boolean {
        val parts = host.split('.')
        if (parts.size != 4) return false
        val octets = parts.map { it.toIntOrNull() ?: return false }
        if (octets.any { it !in 0..255 }) return false
        val (a, b) = octets[0] to octets[1]
        return a == 0 || a == 127 || a == 10 ||
            (a == 169 && b == 254) ||
            (a == 172 && b in 16..31) ||
            (a == 192 && b == 168)
    }

    fun scrubSensitive(raw: String, password: String? = null): String {
        var cleaned = ExnessSecretScrubber.scrub(raw)
        cleaned = cleaned.replace(jwtLikeRegex, "[TOKEN_REDACTED]")
        if (!password.isNullOrEmpty() && password.length >= 4) {
            cleaned = cleaned.replace(password, "[PASSWORD_REDACTED]")
        }
        return cleaned
    }
}
