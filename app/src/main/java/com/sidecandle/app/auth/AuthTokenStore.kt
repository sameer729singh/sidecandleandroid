package com.sidecandle.app.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.sidecandle.app.exnessapi.ExnessSecretScrubber
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM encrypted store for FastAPI JWT
 * access/refresh tokens, user profile metadata, and backend HTTPS URL.
 *
 * Uses a fresh random 12-byte GCM IV on every write. Never stores passwords
 * or Exness API keys/secrets.
 */
class AuthTokenStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadBackendUrl(): String {
        val url = decrypt(KEY_BACKEND_URL_ENC, KEY_BACKEND_URL_IV).trim().trimEnd('/')
        if (ExnessSecretScrubber.looksLikeExnessCredential(url)) {
            clearBackendUrl()
            return ""
        }
        return url
    }

    fun saveBackendUrl(rawUrl: String) {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) {
            clearBackendUrl()
            return
        }
        require(!ExnessSecretScrubber.looksLikeExnessCredential(trimmed)) {
            "Do not enter an Exness API key or secret in the Backend URL field."
        }
        val (cipher, iv) = encrypt(trimmed)
        prefs.edit()
            .putString(KEY_BACKEND_URL_ENC, cipher)
            .putString(KEY_BACKEND_URL_IV, iv)
            .apply()
    }

    fun clearBackendUrl() {
        prefs.edit()
            .remove(KEY_BACKEND_URL_ENC)
            .remove(KEY_BACKEND_URL_IV)
            .apply()
    }

    fun loadTokens(): AuthTokens? {
        val access = decrypt(KEY_ACCESS_ENC, KEY_ACCESS_IV)
        val refresh = decrypt(KEY_REFRESH_ENC, KEY_REFRESH_IV)
        val userId = decrypt(KEY_USER_ID_ENC, KEY_USER_ID_IV)
        val email = decrypt(KEY_USER_EMAIL_ENC, KEY_USER_EMAIL_IV)
        val fullName = decrypt(KEY_USER_NAME_ENC, KEY_USER_NAME_IV)
        val accessExp = prefs.getLong(KEY_ACCESS_EXP_MS, 0L)
        val refreshExp = prefs.getLong(KEY_REFRESH_EXP_MS, 0L)

        if (access.isBlank() || refresh.isBlank() || userId.isBlank() || email.isBlank()) {
            return null
        }
        if (ExnessSecretScrubber.looksLikeExnessCredential(access) ||
            ExnessSecretScrubber.looksLikeExnessCredential(refresh)
        ) {
            clearTokens()
            return null
        }
        return AuthTokens(
            accessToken = access,
            refreshToken = refresh,
            accessExpiresAtMs = accessExp,
            refreshExpiresAtMs = refreshExp,
            user = AuthUser(
                userId = userId,
                email = email,
                fullName = fullName
            )
        )
    }

    fun saveTokens(tokens: AuthTokens) {
        require(!ExnessSecretScrubber.looksLikeExnessCredential(tokens.accessToken)) {
            "Refusing to store invalid token format."
        }
        require(!ExnessSecretScrubber.looksLikeExnessCredential(tokens.refreshToken)) {
            "Refusing to store invalid token format."
        }
        val (accessC, accessIv) = encrypt(tokens.accessToken)
        val (refreshC, refreshIv) = encrypt(tokens.refreshToken)
        val (uidC, uidIv) = encrypt(tokens.user.userId)
        val (emailC, emailIv) = encrypt(tokens.user.email)
        val (nameC, nameIv) = encrypt(tokens.user.fullName)
        prefs.edit()
            .putString(KEY_ACCESS_ENC, accessC)
            .putString(KEY_ACCESS_IV, accessIv)
            .putString(KEY_REFRESH_ENC, refreshC)
            .putString(KEY_REFRESH_IV, refreshIv)
            .putString(KEY_USER_ID_ENC, uidC)
            .putString(KEY_USER_ID_IV, uidIv)
            .putString(KEY_USER_EMAIL_ENC, emailC)
            .putString(KEY_USER_EMAIL_IV, emailIv)
            .putString(KEY_USER_NAME_ENC, nameC)
            .putString(KEY_USER_NAME_IV, nameIv)
            .putLong(KEY_ACCESS_EXP_MS, tokens.accessExpiresAtMs)
            .putLong(KEY_REFRESH_EXP_MS, tokens.refreshExpiresAtMs)
            .apply()
    }

    fun clearTokens() {
        prefs.edit()
            .remove(KEY_ACCESS_ENC)
            .remove(KEY_ACCESS_IV)
            .remove(KEY_REFRESH_ENC)
            .remove(KEY_REFRESH_IV)
            .remove(KEY_USER_ID_ENC)
            .remove(KEY_USER_ID_IV)
            .remove(KEY_USER_EMAIL_ENC)
            .remove(KEY_USER_EMAIL_IV)
            .remove(KEY_USER_NAME_ENC)
            .remove(KEY_USER_NAME_IV)
            .remove(KEY_ACCESS_EXP_MS)
            .remove(KEY_REFRESH_EXP_MS)
            .apply()
    }

    private fun encrypt(plainText: String): Pair<String, String> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        return Base64.encodeToString(encrypted, Base64.NO_WRAP) to
            Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
    }

    private fun decrypt(cipherKey: String, ivKey: String): String {
        val cipherB64 = prefs.getString(cipherKey, null) ?: return ""
        val ivB64 = prefs.getString(ivKey, null) ?: return ""
        return runCatching {
            val cipherBytes = Base64.decode(cipherB64, Base64.NO_WRAP)
            val ivBytes = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_BITS, ivBytes))
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        }.getOrDefault("")
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE).run {
            init(spec)
            generateKey()
        }
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "sidecandle_jwt_auth_aes256_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private const val PREFS_NAME = "sidecandle_jwt_auth_encrypted_v1"
        private const val KEY_BACKEND_URL_ENC = "backend_url_cipher"
        private const val KEY_BACKEND_URL_IV = "backend_url_iv"
        private const val KEY_ACCESS_ENC = "access_cipher"
        private const val KEY_ACCESS_IV = "access_iv"
        private const val KEY_REFRESH_ENC = "refresh_cipher"
        private const val KEY_REFRESH_IV = "refresh_iv"
        private const val KEY_USER_ID_ENC = "uid_cipher"
        private const val KEY_USER_ID_IV = "uid_iv"
        private const val KEY_USER_EMAIL_ENC = "email_cipher"
        private const val KEY_USER_EMAIL_IV = "email_iv"
        private const val KEY_USER_NAME_ENC = "name_cipher"
        private const val KEY_USER_NAME_IV = "name_iv"
        private const val KEY_ACCESS_EXP_MS = "access_exp_ms"
        private const val KEY_REFRESH_EXP_MS = "refresh_exp_ms"
    }
}
