package com.sidecandle.app.exnessreadonly

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM encrypted store for the user's
 * Supabase HTTPS URL and APP_TOKEN. Never stores Exness API keys or secrets.
 */
class ExnessReadOnlySecureStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadConfig(): ExnessReadOnlyConfig {
        val url = decrypt(KEY_URL_ENC, KEY_URL_IV)
        val token = decrypt(KEY_TOKEN_ENC, KEY_TOKEN_IV)
        if (ExnessReadOnlySecurity.looksLikeExnessCredential(url) ||
            ExnessReadOnlySecurity.looksLikeExnessCredential(token)
        ) {
            clearConfig()
            return ExnessReadOnlyConfig()
        }
        return ExnessReadOnlyConfig(backendUrl = url, appToken = token)
    }

    fun saveConfig(backendUrl: String, appToken: String) {
        val safeUrl = backendUrl.trim().trimEnd('/')
        val safeToken = appToken.trim()
        require(!ExnessReadOnlySecurity.looksLikeExnessCredential(safeUrl)) {
            "Do not enter an Exness API key or secret in the Backend URL field."
        }
        require(!ExnessReadOnlySecurity.looksLikeExnessCredential(safeToken)) {
            "Do not enter an Exness API key or secret in the APP_TOKEN field."
        }
        val (urlCipher, urlIv) = encrypt(safeUrl)
        val (tokCipher, tokIv) = encrypt(safeToken)
        prefs.edit()
            .putString(KEY_URL_ENC, urlCipher)
            .putString(KEY_URL_IV, urlIv)
            .putString(KEY_TOKEN_ENC, tokCipher)
            .putString(KEY_TOKEN_IV, tokIv)
            .apply()
    }

    fun clearConfig() {
        prefs.edit()
            .remove(KEY_URL_ENC)
            .remove(KEY_URL_IV)
            .remove(KEY_TOKEN_ENC)
            .remove(KEY_TOKEN_IV)
            .apply()
    }

    private fun encrypt(plainText: String): Pair<String, String> {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val encrypted = cipher.doFinal(plainText.toByteArray(StandardCharsets.UTF_8))
        val cipherB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        return cipherB64 to ivB64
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
        private const val KEY_ALIAS = "sidecandle_exness_readonly_aes256_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_BITS = 128

        private const val PREFS_NAME = "sidecandle_exness_readonly_encrypted_v1"
        private const val KEY_URL_ENC = "url_cipher"
        private const val KEY_URL_IV = "url_iv"
        private const val KEY_TOKEN_ENC = "token_cipher"
        private const val KEY_TOKEN_IV = "token_iv"
    }
}
