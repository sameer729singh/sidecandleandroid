package com.sidecandle.app.auth

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Single source of truth for Side Candle's native FastAPI JWT authentication session.
 * Persists encrypted tokens in Android Keystore AES-256-GCM storage and serializes
 * refresh-token rotation with a Mutex so concurrent requests never trigger replay errors.
 */
class AuthSessionManager(
    private val tokenStore: AuthTokenStore,
    private val apiClient: AuthApiClient = AuthApiClient()
) {
    private val refreshMutex = Mutex()
    private val _sessionState = MutableStateFlow<AuthSessionState>(AuthSessionState.Loading)
    val sessionState: StateFlow<AuthSessionState> = _sessionState.asStateFlow()

    @Volatile
    private var cachedTokens: AuthTokens? = null

    @Volatile
    private var cachedBackendUrl: String = ""

    init {
        val storedUrl = tokenStore.loadBackendUrl().ifBlank { defaultEnvBackendUrl() }
        cachedBackendUrl = storedUrl
        val storedTokens = tokenStore.loadTokens()
        if (storedTokens != null && !storedTokens.isRefreshExpired()) {
            cachedTokens = storedTokens
            _sessionState.value = AuthSessionState.Authenticated(
                user = storedTokens.user,
                backendUrl = storedUrl,
                isLocalOfflineMode = false
            )
        } else {
            if (storedTokens != null) {
                tokenStore.clearTokens()
            }
            _sessionState.value = AuthSessionState.Authenticated(
                user = AuthUser(
                    userId = "standalone_local_user",
                    email = "local@sidecandle.app",
                    fullName = "Side Candle Standalone"
                ),
                backendUrl = "http://127.0.0.1:8765",
                isLocalOfflineMode = true
            )
        }
    }

    fun currentBackendUrl(): String = cachedBackendUrl

    fun currentUserOrNull(): AuthUser? =
        (_sessionState.value as? AuthSessionState.Authenticated)?.user

    fun isFastApiAuthenticated(): Boolean {
        val state = _sessionState.value
        return state is AuthSessionState.Authenticated && !state.isLocalOfflineMode && cachedTokens != null
    }

    fun saveBackendUrl(rawUrl: String): Result<String> = runCatching {
        val safeUrl = AuthValidation.validateHttpsBackendUrl(rawUrl)
        tokenStore.saveBackendUrl(safeUrl)
        cachedBackendUrl = safeUrl
        val curr = _sessionState.value
        if (curr is AuthSessionState.SignedOut) {
            _sessionState.value = curr.copy(backendUrl = safeUrl)
        } else if (curr is AuthSessionState.Authenticated) {
            _sessionState.value = curr.copy(backendUrl = safeUrl)
        }
        safeUrl
    }

    suspend fun checkHealth(urlOverride: String? = null): Result<BackendHealth> {
        val target = (urlOverride ?: cachedBackendUrl).trim()
        val res = apiClient.checkHealth(target)
        res.onSuccess {
            runCatching {
                val safe = AuthValidation.validateHttpsBackendUrl(target)
                tokenStore.saveBackendUrl(safe)
                cachedBackendUrl = safe
            }
        }
        return res
    }

    suspend fun register(
        backendUrl: String,
        email: String,
        password: String,
        fullName: String
    ): Result<AuthUser> {
        val safeUrl = runCatching { AuthValidation.validateHttpsBackendUrl(backendUrl) }
            .getOrElse { return Result.failure(it) }
        AuthValidation.validateEmail(email)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        AuthValidation.validatePasswordForRegister(password)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        AuthValidation.validateFullName(fullName)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        return apiClient.register(safeUrl, email, password, fullName).map { tokens ->
            persistAndActivate(safeUrl, tokens)
            tokens.user
        }
    }

    suspend fun login(
        backendUrl: String,
        email: String,
        password: String
    ): Result<AuthUser> {
        val safeUrl = runCatching { AuthValidation.validateHttpsBackendUrl(backendUrl) }
            .getOrElse { return Result.failure(it) }
        AuthValidation.validateEmail(email)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        AuthValidation.validatePasswordForLogin(password)?.let {
            return Result.failure(IllegalArgumentException(it))
        }
        return apiClient.login(safeUrl, email, password).map { tokens ->
            persistAndActivate(safeUrl, tokens)
            tokens.user
        }
    }

    suspend fun exchangeFirebaseIdToken(
        backendUrl: String,
        firebaseIdToken: String
    ): Result<AuthUser> {
        val safeUrl = runCatching { AuthValidation.validateHttpsBackendUrl(backendUrl) }
            .getOrElse { return Result.failure(it) }
        val trimmedToken = firebaseIdToken.trim()
        if (trimmedToken.isBlank()) {
            return Result.failure(IllegalArgumentException("Missing Google/Firebase ID token."))
        }
        return apiClient.exchangeFirebaseToken(safeUrl, trimmedToken).map { tokens ->
            persistAndActivate(safeUrl, tokens)
            tokens.user
        }
    }

    fun continueInLocalOfflineMode(preferredUrl: String = cachedBackendUrl) {
        val cleaned = preferredUrl.trim().trimEnd('/')
        if (cleaned.isNotBlank()) {
            runCatching {
                val safe = AuthValidation.validateHttpsBackendUrl(cleaned)
                tokenStore.saveBackendUrl(safe)
                cachedBackendUrl = safe
            }
        }
        cachedTokens = null
        _sessionState.value = AuthSessionState.Authenticated(
            user = AuthUser(
                userId = "local_offline_user",
                email = "local@sidecandle.app",
                fullName = "Offline Chart Viewer"
            ),
            backendUrl = cachedBackendUrl,
            isLocalOfflineMode = true
        )
    }

    suspend fun logout(logoutAll: Boolean = false) {
        val tokens = cachedTokens
        val url = cachedBackendUrl
        if (tokens != null && url.isNotBlank()) {
            // Best-effort server revocation; always wipe local Keystore tokens afterward.
            runCatching {
                apiClient.logout(
                    baseUrl = url,
                    accessToken = tokens.accessToken,
                    refreshToken = tokens.refreshToken,
                    logoutAll = logoutAll
                )
            }
        }
        clearLocalSession(message = "Signed out securely.", isError = false)
    }

    suspend fun getValidAccessToken(): String {
        val active = cachedTokens
            ?: throw AuthApiException(401, "Sign in with your Side Candle account to connect to the FastAPI backend.")
        if (!active.isAccessExpiringSoon()) {
            return active.accessToken
        }
        return forceRefreshToken(previousAccessToken = active.accessToken)
    }

    suspend fun forceRefreshToken(previousAccessToken: String? = null): String = refreshMutex.withLock {
        val current = cachedTokens
            ?: throw AuthApiException(401, "Session expired. Please sign in again.")

        // If another coroutine already rotated the token while we waited for the lock, reuse it.
        if (previousAccessToken != null &&
            current.accessToken != previousAccessToken &&
            !current.isAccessExpiringSoon()
        ) {
            return@withLock current.accessToken
        }

        if (current.isRefreshExpired()) {
            clearLocalSession("Session expired. Please sign in again.", isError = true)
            throw AuthApiException(401, "Session expired. Please sign in again.")
        }
        val baseUrl = cachedBackendUrl.ifBlank {
            clearLocalSession("Backend URL not configured.", isError = true)
            throw AuthApiException(401, "Backend URL not configured. Please sign in again.")
        }

        val refreshResult = apiClient.refresh(baseUrl, current.refreshToken)
        refreshResult.fold(
            onSuccess = { freshTokens ->
                persistAndActivate(baseUrl, freshTokens)
                freshTokens.accessToken
            },
            onFailure = { err ->
                if (err is AuthApiException && (err.httpStatus == 401 || err.httpStatus == 403)) {
                    clearLocalSession("Session expired or revoked. Please sign in again.", isError = true)
                }
                throw err
            }
        )
    }

    private fun persistAndActivate(safeUrl: String, tokens: AuthTokens) {
        tokenStore.saveBackendUrl(safeUrl)
        tokenStore.saveTokens(tokens)
        cachedBackendUrl = safeUrl
        cachedTokens = tokens
        _sessionState.value = AuthSessionState.Authenticated(
            user = tokens.user,
            backendUrl = safeUrl,
            isLocalOfflineMode = false
        )
    }

    private fun clearLocalSession(message: String? = null, isError: Boolean = false) {
        cachedTokens = null
        tokenStore.clearTokens()
        _sessionState.value = AuthSessionState.SignedOut(
            backendUrl = cachedBackendUrl,
            lastMessage = message,
            isError = isError
        )
    }

    companion object {
        private fun defaultEnvBackendUrl(): String = ""
    }
}
