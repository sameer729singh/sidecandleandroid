package com.sidecandle.app.exnessapi

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class ExnessCredentials(
    val apiKey: String = "",
    val secretHex: String = "",
    val accountId: String = "",
    val primaryGatewayHost: String = ExnessEd25519Signer.DEFAULT_PRIMARY_GATEWAY,
    val fallbackGatewayHost: String = ExnessEd25519Signer.DEFAULT_FALLBACK_GATEWAY
) {
    val isConfigured: Boolean
        get() = apiKey.isNotBlank() && secretHex.isNotBlank() && accountId.isNotBlank()

    fun maskedApiKey(): String = ExnessEd25519Signer.maskApiKey(apiKey)
}

/**
 * Hardware-backed Android Keystore AES-256-GCM encrypted vault for Exness API credentials
 * and the embedded local Ktor server auth token.
 *
 * Uses `sidecandle_exness_vault_encrypted_v1`, which is already excluded from Android
 * Auto Backup and Device Transfer in `backup_rules.xml` and `data_extraction_rules.xml`.
 *
 * Zero credentials are ever hardcoded in source or written to plaintext logs/Room.
 */
class ExnessCredentialVault(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun loadCredentials(): ExnessCredentials = ExnessCredentials(
        apiKey = decrypt(KEY_API_KEY_ENC, KEY_API_KEY_IV).trim(),
        secretHex = decrypt(KEY_SECRET_ENC, KEY_SECRET_IV).trim(),
        accountId = decrypt(KEY_ACCOUNT_ID_ENC, KEY_ACCOUNT_ID_IV).trim(),
        primaryGatewayHost = prefs.getString(KEY_PRIMARY_HOST, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: ExnessEd25519Signer.DEFAULT_PRIMARY_GATEWAY,
        fallbackGatewayHost = prefs.getString(KEY_FALLBACK_HOST, null)
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: ExnessEd25519Signer.DEFAULT_FALLBACK_GATEWAY
    )

    fun saveCredentials(credentials: ExnessCredentials) {
        val cleanApiKey = credentials.apiKey.trim()
        val cleanSecret = credentials.secretHex.trim()
        val cleanAccountId = credentials.accountId.trim()
        val primary = credentials.primaryGatewayHost.trim()
            .ifBlank { ExnessEd25519Signer.DEFAULT_PRIMARY_GATEWAY }
        val fallback = credentials.fallbackGatewayHost.trim()
            .ifBlank { ExnessEd25519Signer.DEFAULT_FALLBACK_GATEWAY }

        val editor = prefs.edit()
        putEncrypted(editor, KEY_API_KEY_ENC, KEY_API_KEY_IV, cleanApiKey)
        putEncrypted(editor, KEY_SECRET_ENC, KEY_SECRET_IV, cleanSecret)
        putEncrypted(editor, KEY_ACCOUNT_ID_ENC, KEY_ACCOUNT_ID_IV, cleanAccountId)
        editor.putString(KEY_PRIMARY_HOST, primary)
        editor.putString(KEY_FALLBACK_HOST, fallback)
        editor.apply()
    }

    fun clearCredentials() {
        prefs.edit()
            .remove(KEY_API_KEY_ENC)
            .remove(KEY_API_KEY_IV)
            .remove(KEY_SECRET_ENC)
            .remove(KEY_SECRET_IV)
            .remove(KEY_ACCOUNT_ID_ENC)
            .remove(KEY_ACCOUNT_ID_IV)
            .apply()
    }

    fun hasCredentials(): Boolean = loadCredentials().isConfigured

    /**
     * Returns a persistent per-install loopback auth token protecting mutating endpoints on
     * the embedded `127.0.0.1` Ktor server.
     */
    @Synchronized
    fun getOrCreateLocalServerToken(): String {
        val existing = decrypt(KEY_LOCAL_TOKEN_ENC, KEY_LOCAL_TOKEN_IV).trim()
        if (existing.length >= 32) return existing
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        val token = ExnessEd25519Signer.b64UrlNoPad(bytes)
        val editor = prefs.edit()
        putEncrypted(editor, KEY_LOCAL_TOKEN_ENC, KEY_LOCAL_TOKEN_IV, token)
        editor.apply()
        return token
    }

    private fun putEncrypted(
        editor: SharedPreferences.Editor,
        cipherKey: String,
        ivKey: String,
        plaintext: String
    ) {
        if (plaintext.isEmpty()) {
            editor.remove(cipherKey).remove(ivKey)
            return
        }
        val (cipherText, iv) = encrypt(plaintext)
        editor.putString(cipherKey, cipherText).putString(ivKey, iv)
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        keyGenerator.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return keyGenerator.generateKey()
    }

    private fun encrypt(plaintext: String): Pair<String, String> {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val cipherB64 = Base64.encodeToString(encrypted, Base64.NO_WRAP)
        val ivB64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        return cipherB64 to ivB64
    }

    private fun decrypt(cipherKey: String, ivKey: String): String {
        val cipherB64 = prefs.getString(cipherKey, null) ?: return ""
        val ivB64 = prefs.getString(ivKey, null) ?: return ""
        return runCatching {
            val encrypted = Base64.decode(cipherB64, Base64.NO_WRAP)
            val iv = Base64.decode(ivB64, Base64.NO_WRAP)
            val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(encrypted), StandardCharsets.UTF_8)
        }.getOrDefault("")
    }

    companion object {
        const val PREFS_NAME = "sidecandle_exness_vault_encrypted_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEYSTORE_ALIAS = "sidecandle_exness_vault_aes256"
        private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"

        private const val KEY_API_KEY_ENC = "api_key_enc"
        private const val KEY_API_KEY_IV = "api_key_iv"
        private const val KEY_SECRET_ENC = "secret_enc"
        private const val KEY_SECRET_IV = "secret_iv"
        private const val KEY_ACCOUNT_ID_ENC = "account_id_enc"
        private const val KEY_ACCOUNT_ID_IV = "account_id_iv"
        private const val KEY_PRIMARY_HOST = "primary_gateway_host"
        private const val KEY_FALLBACK_HOST = "fallback_gateway_host"
        private const val KEY_LOCAL_TOKEN_ENC = "local_token_enc"
        private const val KEY_LOCAL_TOKEN_IV = "local_token_iv"
    }
}
