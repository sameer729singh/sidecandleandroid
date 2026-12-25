package com.sidecandle.app.auth

import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FirebaseAuthExchangeTest {

    @Test
    fun exchangeFirebaseToken_postsIdTokenAndParsesJwtPair() = runTest {
        var capturedPath = ""
        var capturedBody = ""
        val mockJson = """
            {
              "access_token": "jwt-access-123",
              "refresh_token": "jwt-refresh-456",
              "token_type": "bearer",
              "expires_in_seconds": 900,
              "refresh_expires_in_seconds": 2592000,
              "user": {
                "id": "u-1",
                "email": "trader@gmail.com",
                "full_name": "Google Trader"
              }
            }
        """.trimIndent()

        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                capturedPath = req.url.encodedPath
                val buffer = okio.Buffer()
                req.body?.writeTo(buffer)
                capturedBody = buffer.readUtf8()
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(mockJson.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val apiClient = AuthApiClient(httpClient = client)
        val result = apiClient.exchangeFirebaseToken(
            baseUrl = "https://sidecandleandroid.supabase.co/functions/v1/api",
            idToken = "fake-firebase-id-token"
        )

        assertTrue(result.isSuccess)
        assertEquals("/functions/v1/api/api/v1/auth/firebase", capturedPath)
        assertTrue(capturedBody.contains("\"id_token\":\"fake-firebase-id-token\""))
        val tokens = result.getOrThrow()
        assertEquals("jwt-access-123", tokens.accessToken)
        assertEquals("jwt-refresh-456", tokens.refreshToken)
        assertEquals("trader@gmail.com", tokens.user.email)
        assertEquals("Google Trader", tokens.user.fullName)
    }

    @Test
    fun exchangeFirebaseToken_rejectsHttpBackendUrl() = runTest {
        val apiClient = AuthApiClient()
        val result = apiClient.exchangeFirebaseToken(
            baseUrl = "http://insecure.example.com",
            idToken = "fake-firebase-id-token"
        )
        assertTrue(result.isFailure)
    }

    @Test
    fun exchangeFirebaseToken_surfacesServerErrorAndRedactsJwt() = runTest {
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val errBody = """{"detail":"Rejected eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signature123"}"""
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(403)
                    .message("Forbidden")
                    .body(errBody.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val apiClient = AuthApiClient(httpClient = client)
        val result = apiClient.exchangeFirebaseToken(
            baseUrl = "https://sidecandleandroid.supabase.co/functions/v1/api",
            idToken = "eyJhbGciOiJSUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signature123"
        )

        assertTrue(result.isFailure)
        val msg = result.exceptionOrNull()?.message.orEmpty()
        assertTrue(msg.contains("[TOKEN_REDACTED]"))
        assertTrue(!msg.contains("signature123"))
    }
}
