package com.sidecandle.app.auth

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.util.Log
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.example.R
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential.Companion.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
import com.google.firebase.Firebase
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.auth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

private const val AUTH_TAG = "Auth"

/**
 * Unwraps nested ContextWrappers (e.g., Compose ContextThemeWrapper) to find the host Activity.
 */
internal tailrec fun Context?.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

sealed interface FirebaseGoogleSignInResult {
    data class Success(val firebaseIdToken: String, val email: String, val displayName: String) : FirebaseGoogleSignInResult
    data object Cancelled : FirebaseGoogleSignInResult
    data object NoAuthorizedAccount : FirebaseGoogleSignInResult
    data class Error(val message: String) : FirebaseGoogleSignInResult
}

/**
 * Firebase Authentication + Jetpack Credential Manager helper for Google Sign-In ONLY.
 * Uses separate single-option GetCredentialRequests to keep Android API 36 sheets responsive.
 */
object FirebaseGoogleAuthHelper {

    /**
     * Silent startup auto sign-in using GetGoogleIdOption (authorized accounts only).
     * Never shows an error banner when no authorized credential is available.
     */
    suspend fun attemptAutoSignIn(context: Context): FirebaseGoogleSignInResult {
        val existingUser = runCatching { Firebase.auth.currentUser }.getOrNull()
        if (existingUser != null) {
            return try {
                val idToken = existingUser.getIdToken(false).await().token
                if (!idToken.isNullOrBlank()) {
                    FirebaseGoogleSignInResult.Success(
                        firebaseIdToken = idToken,
                        email = existingUser.email.orEmpty(),
                        displayName = existingUser.displayName.orEmpty()
                    )
                } else {
                    FirebaseGoogleSignInResult.NoAuthorizedAccount
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Cached Firebase session token refresh failed: ${e.message}")
                FirebaseGoogleSignInResult.NoAuthorizedAccount
            }
        }

        val activity = context.findActivity() ?: return FirebaseGoogleSignInResult.NoAuthorizedAccount
        val clientId = resolveWebClientId(context) ?: return FirebaseGoogleSignInResult.NoAuthorizedAccount
        val credentialManager = CredentialManager.create(context)

        val googleIdOption = GetGoogleIdOption.Builder()
            .setFilterByAuthorizedAccounts(true)
            .setServerClientId(clientId)
            .setAutoSelectEnabled(true)
            .build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(googleIdOption)
            .build()

        return try {
            val credential = credentialManager.getCredential(activity, request).credential
            if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                exchangeWithFirebase(googleIdToken)
            } else {
                FirebaseGoogleSignInResult.NoAuthorizedAccount
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            FirebaseGoogleSignInResult.NoAuthorizedAccount
        }
    }

    /**
     * Interactive Google Sign-In using GetSignInWithGoogleOption (single option per request).
     */
    suspend fun signInInteractively(context: Context): FirebaseGoogleSignInResult {
        val activity = context.findActivity()
            ?: return FirebaseGoogleSignInResult.Error("Unable to launch Google Sign-In without an Activity context.")
        val clientId = resolveWebClientId(context)
            ?: return FirebaseGoogleSignInResult.Error("Google Sign-In configuration missing: default_web_client_id not found.")
        val credentialManager = CredentialManager.create(context)

        val signInOption = GetSignInWithGoogleOption.Builder(serverClientId = clientId).build()
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInOption)
            .build()

        return try {
            val credential = credentialManager.getCredential(activity, request).credential
            if (credential is CustomCredential && credential.type == TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) {
                val googleIdToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                exchangeWithFirebase(googleIdToken)
            } else {
                FirebaseGoogleSignInResult.Error("Unexpected credential type returned by Google Sign-In.")
            }
        } catch (e: GetCredentialCancellationException) {
            Log.w(AUTH_TAG, "Google Sign-In cancelled or dismissed: ${e.message}", e)
            FirebaseGoogleSignInResult.Cancelled
        } catch (e: CancellationException) {
            // Rethrow so LeftCompositionCancellationException on AuthScreen unmount never logs as failure.
            throw e
        } catch (e: Exception) {
            Log.e(AUTH_TAG, "Google Sign-In failed", e)
            FirebaseGoogleSignInResult.Error(
                AuthValidation.scrubSensitive(e.localizedMessage ?: "Google Sign-In failed. Please try again.")
            )
        }
    }

    /**
     * Clears Credential Manager state and signs out of Firebase Auth inside NonCancellable
     * so UI unmount never leaves stale auth state behind.
     */
    suspend fun signOutGoogleAndFirebase(context: Context) {
        val credentialManager = runCatching { CredentialManager.create(context) }.getOrNull()
        withContext(NonCancellable) {
            try {
                credentialManager?.clearCredentialState(ClearCredentialStateRequest())
            } catch (e: Exception) {
                Log.w(AUTH_TAG, "Failed to clear credential state: ${e.message}")
            } finally {
                runCatching { Firebase.auth.signOut() }
            }
        }
    }

    /**
     * Silently signs out only Firebase Auth if backend JWT exchange fails after Google auth succeeds,
     * preventing a half-authenticated local state.
     */
    fun signOutFirebaseOnly() {
        runCatching { Firebase.auth.signOut() }
    }

    private suspend fun exchangeWithFirebase(googleIdToken: String): FirebaseGoogleSignInResult {
        val authResult = Firebase.auth.signInWithCredential(
            GoogleAuthProvider.getCredential(googleIdToken, null)
        ).await()
        val firebaseUser = authResult.user
            ?: return FirebaseGoogleSignInResult.Error("Firebase returned no authenticated user.")
        val firebaseIdToken = firebaseUser.getIdToken(true).await().token
            ?: return FirebaseGoogleSignInResult.Error("Could not obtain a Firebase ID token.")
        return FirebaseGoogleSignInResult.Success(
            firebaseIdToken = firebaseIdToken,
            email = firebaseUser.email.orEmpty(),
            displayName = firebaseUser.displayName.orEmpty()
        )
    }

    private fun resolveWebClientId(context: Context): String? =
        runCatching {
            val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
            if (resId == 0) return@runCatching null
            context.getString(resId).takeIf { it.isNotBlank() }
        }.getOrNull()
}
