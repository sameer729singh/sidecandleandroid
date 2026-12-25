package com.sidecandle.app.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit

/**
 * Strict HTTPS OkHttp client for Side Candle's native FastAPI authentication endpoints.
 * Uses 60s read timeout to tolerate Supabase Edge Function cold starts.
 */
class AuthApiClient(
    private val httpClient: OkHttpClient = defaultOkHttpClient()
) {
    suspend fun checkHealth(baseUrl: String): Result<BackendHealth> = withContext(Dispatchers.IO) {
        runCatching {
            val safeBase = AuthValidation.validateHttpsBackendUrl(baseUrl)
            val start = System.currentTimeMillis()
            val req = Request.Builder()
                .url("$safeBase/health")
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { res ->
                val latency = (System.currentTimeMillis() - start).toInt().coerceAtLeast(0)
                val raw = res.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                val hasHealthContract = json != null && (json.has("status") || json.has("database"))
                if (res.code == 404) {
                    throw AuthApiException(
                        404,
                        "GET /health returned HTTP 404 (Not Found). Deploy supabase/functions/api with --no-verify-jwt and use https://<project-ref>.supabase.co/functions/v1/api."
                    )
                }
                if ((!res.isSuccessful && !(res.code == 503 && hasHealthContract)) || json == null) {
                    val detail = extractErrorMessage(json, res.code, null)
                    throw AuthApiException(res.code, detail)
                }
                val parsed = parseHealthJson(json, latencyMs = latency)
                parsed
            }
        }
    }

    suspend fun register(
        baseUrl: String,
        email: String,
        password: String,
        fullName: String
    ): Result<AuthTokens> = withContext(Dispatchers.IO) {
        runCatching {
            val safeBase = AuthValidation.validateHttpsBackendUrl(baseUrl)
            val payload = JSONObject()
                .put("email", AuthValidation.normalizeEmail(email))
                .put("password", password)
                .put("full_name", fullName.trim().take(80))
            val raw = executeJsonPost(
                url = "$safeBase/api/v1/auth/register",
                payload = payload,
                bearerToken = null,
                scrubPassword = password
            )
            parseAuthTokens(JSONObject(raw))
        }
    }

    suspend fun login(
        baseUrl: String,
        email: String,
        password: String
    ): Result<AuthTokens> = withContext(Dispatchers.IO) {
        runCatching {
            val safeBase = AuthValidation.validateHttpsBackendUrl(baseUrl)
            val payload = JSONObject()
                .put("email", AuthValidation.normalizeEmail(email))
                .put("password", password)
            val raw = executeJsonPost(
                url = "$safeBase/api/v1/auth/login",
                payload = payload,
                bearerToken = null,
                scrubPassword = password
            )
            parseAuthTokens(JSONObject(raw))
        }
    }

    suspend fun exchangeFirebaseToken(
        baseUrl: String,
        idToken: String
    ): Result<AuthTokens> = withContext(Dispatchers.IO) {
        runCatching {
            val safeBase = AuthValidation.validateHttpsBackendUrl(baseUrl)
            val payload = JSONObject().put("id_token", idToken.trim())
            val raw = executeJsonPost(
                url = "$safeBase/api/v1/auth/firebase",
                payload = payload,
                bearerToken = null,
                scrubPassword = null
            )
            parseAuthTokens(JSONObject(raw))
        }
    }

    suspend fun refresh(
        baseUrl: String,
        refreshToken: String
    ): Result<AuthTokens> = withContext(Dispatchers.IO) {
        runCatching {
            val safeBase = AuthValidation.validateHttpsBackendUrl(baseUrl)
            val payload = JSONObject().put("refresh_token", refreshToken)
            val raw = executeJsonPost(
                url = "$safeBase/api/v1/auth/refresh",
                payload = payload,
                bearerToken = null,
                scrubPassword = null
            )
            parseAuthTokens(JSONObject(raw))
        }
    }

    suspend fun logout(
        baseUrl: String,
        accessToken: String?,
        refreshToken: String?,
        logoutAll: Boolean = false
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val safeBase = AuthValidation.validateHttpsBackendUrl(baseUrl)
            val payload = JSONObject().put("logout_all_devices", logoutAll)
            if (!refreshToken.isNullOrBlank()) {
                payload.put("refresh_token", refreshToken)
            }
            executeJsonPost(
                url = "$safeBase/api/v1/auth/logout",
                payload = payload,
                bearerToken = accessToken,
                scrubPassword = null
            )
            Unit
        }
    }

    suspend fun getMe(
        baseUrl: String,
        accessToken: String
    ): Result<AuthUser> = withContext(Dispatchers.IO) {
        runCatching {
            val safeBase = AuthValidation.validateHttpsBackendUrl(baseUrl)
            val req = Request.Builder()
                .url("$safeBase/api/v1/auth/me")
                .header("Authorization", "Bearer $accessToken")
                .header("Accept", "application/json")
                .get()
                .build()
            httpClient.newCall(req).execute().use { res ->
                val raw = res.body?.string().orEmpty()
                val json = runCatching { JSONObject(raw) }.getOrNull()
                if (!res.isSuccessful || json == null) {
                    throw AuthApiException(res.code, extractErrorMessage(json, res.code, null))
                }
                parseUser(json)
            }
        }
    }

    private fun executeJsonPost(
        url: String,
        payload: JSONObject,
        bearerToken: String?,
        scrubPassword: String?
    ): String {
        val body = payload.toString().toByteArray(StandardCharsets.UTF_8).toRequestBody(JSON_MEDIA_TYPE)
        val reqBuilder = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .post(body)
        if (!bearerToken.isNullOrBlank()) {
            reqBuilder.header("Authorization", "Bearer $bearerToken")
        }
        httpClient.newCall(reqBuilder.build()).execute().use { res ->
            val raw = res.body?.string().orEmpty()
            if (!res.isSuccessful) {
                val parsed = runCatching { JSONObject(raw) }.getOrNull()
                throw AuthApiException(res.code, extractErrorMessage(parsed, res.code, scrubPassword))
            }
            return raw
        }
    }

    private fun parseHealthJson(json: JSONObject, latencyMs: Int): BackendHealth {
        val status = json.optString("status", "unknown")
        val dbString = json.optString("database", "")
        val dbOk = if (json.has("database_ok")) {
            json.optBoolean("database_ok", false)
        } else {
            dbString.equals("connected", ignoreCase = true)
        }
        val resolvedDbStatus = dbString.ifBlank { if (dbOk) "connected" else "disconnected" }
        val base = BackendHealth(
            reachable = true,
            status = status,
            service = json.optString("service", ""),
            databaseStatus = resolvedDbStatus,
            databaseOk = dbOk,
            authMode = json.optString("auth_mode", ""),
            exnessConfigured = json.optBoolean("exness_configured", false),
            accountIdMasked = json.optString("account_id_masked", ""),
            version = json.optString("version", ""),
            latencyMs = latencyMs
        )
        return base.copy(message = base.summaryLine())
    }

    private fun parseAuthTokens(j: JSONObject): AuthTokens {
        val now = System.currentTimeMillis()
        val accessToken = j.getString("access_token")
        val refreshToken = j.getString("refresh_token")
        val accessExpiresInSec = when {
            j.has("expires_in_seconds") -> j.optLong("expires_in_seconds", 900L)
            else -> j.optLong("expires_in", 900L)
        }.coerceAtLeast(60L)
        val refreshExpiresInSec = when {
            j.has("refresh_expires_in_seconds") -> j.optLong("refresh_expires_in_seconds", 30L * 24L * 3600L)
            else -> j.optLong("refresh_expires_in", 30L * 24L * 3600L)
        }.coerceAtLeast(60L)
        val user = parseUser(j.getJSONObject("user"))
        return AuthTokens(
            accessToken = accessToken,
            refreshToken = refreshToken,
            tokenType = j.optString("token_type", "bearer"),
            accessExpiresAtMs = now + accessExpiresInSec * 1000L,
            refreshExpiresAtMs = now + refreshExpiresInSec * 1000L,
            user = user
        )
    }

    private fun parseUser(j: JSONObject): AuthUser {
        val uid = j.optString("id").ifBlank { j.getString("user_id") }
        return AuthUser(
            userId = uid,
            email = j.getString("email"),
            fullName = j.optString("full_name", ""),
            isActive = j.optBoolean("is_active", true)
        )
    }

    private fun extractErrorMessage(json: JSONObject?, statusCode: Int, scrubPassword: String?): String {
        val raw = when {
            json == null -> "Server returned HTTP $statusCode."
            json.has("detail") -> {
                val detailObj = json.opt("detail")
                when (detailObj) {
                    is String -> detailObj.ifBlank { "Server returned HTTP $statusCode." }
                    else -> json.optString("message").ifBlank { "Server returned HTTP $statusCode." }
                }
            }
            else -> json.optString("message").ifBlank { "Server returned HTTP $statusCode." }
        }
        return AuthValidation.scrubSensitive(raw, scrubPassword)
    }

    companion object {
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()

        fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()
    }
}
