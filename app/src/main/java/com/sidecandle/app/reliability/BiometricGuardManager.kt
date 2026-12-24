package com.sidecandle.app.reliability

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

sealed interface BiometricCheckResult {
    data object Authenticated : BiometricCheckResult
    data object NoCredentialEnrolled : BiometricCheckResult
    data class Cancelled(val message: String) : BiometricCheckResult
    data class Error(val message: String) : BiometricCheckResult
}

object BiometricGuardManager {
    private const val ALLOWED_AUTHENTICATORS =
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL

    fun Context?.findFragmentActivity(): FragmentActivity? {
        var ctx = this
        while (ctx is ContextWrapper) {
            if (ctx is FragmentActivity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    fun canAuthenticate(context: Context): Boolean {
        val manager = BiometricManager.from(context)
        return manager.canAuthenticate(ALLOWED_AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS
    }

    fun authenticate(
        context: Context,
        title: String,
        subtitle: String,
        onResult: (BiometricCheckResult) -> Unit
    ) {
        val activity = context.findFragmentActivity()
        if (activity == null) {
            onResult(BiometricCheckResult.Error("Unable to open security prompt."))
            return
        }

        val manager = BiometricManager.from(activity)
        when (manager.canAuthenticate(ALLOWED_AUTHENTICATORS)) {
            BiometricManager.BIOMETRIC_SUCCESS -> {
                val executor = ContextCompat.getMainExecutor(activity)
                val prompt = BiometricPrompt(
                    activity,
                    executor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                            onResult(BiometricCheckResult.Authenticated)
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                            if (errorCode == BiometricPrompt.ERROR_USER_CANCELED ||
                                errorCode == BiometricPrompt.ERROR_NEGATIVE_BUTTON ||
                                errorCode == BiometricPrompt.ERROR_CANCELED
                            ) {
                                onResult(BiometricCheckResult.Cancelled(errString.toString()))
                            } else {
                                onResult(BiometricCheckResult.Error(errString.toString()))
                            }
                        }

                        override fun onAuthenticationFailed() {
                            // BiometricPrompt handles retries automatically until lockout/cancel.
                        }
                    }
                )
                val info = BiometricPrompt.PromptInfo.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setAllowedAuthenticators(ALLOWED_AUTHENTICATORS)
                    .build()
                prompt.authenticate(info)
            }
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> {
                onResult(BiometricCheckResult.NoCredentialEnrolled)
            }
            else -> {
                onResult(BiometricCheckResult.NoCredentialEnrolled)
            }
        }
    }
}
