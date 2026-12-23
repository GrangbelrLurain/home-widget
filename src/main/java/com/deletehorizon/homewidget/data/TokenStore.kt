package com.deletehorizon.homewidget.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Stores the widget READ token in app-private preferences, encrypted with an
 * Android Keystore AES-GCM key. The token is never logged and never put in
 * backups (see backup/data-extraction rules). The settings field is masked
 * and never redisplays the saved value.
 */
class TokenStore(
    context: Context,
    // Seam for JVM tests: production always uses the AndroidKeyStore key below.
    private val keyProvider: () -> SecretKey = { getOrCreateAndroidKeyStoreKey() },
) {

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    @Synchronized
    fun save(token: String) {
        if (token.isBlank()) {
            clear()
            return
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        val iv = cipher.iv
        val data = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        val combined = iv + data
        prefs.edit()
            .putString(KEY_CIPHERTEXT, Base64.encodeToString(combined, Base64.NO_WRAP))
            .apply()
    }

    @Synchronized
    fun load(): String? {
        val stored = prefs.getString(KEY_CIPHERTEXT, null) ?: return null
        return try {
            val combined = Base64.decode(stored, Base64.NO_WRAP)
            val ivLength = 12
            if (combined.size <= ivLength) return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                keyProvider(),
                GCMParameterSpec(TAG_BITS, combined.copyOfRange(0, ivLength)),
            )
            String(cipher.doFinal(combined.copyOfRange(ivLength, combined.size)), Charsets.UTF_8)
        } catch (_: Exception) {
            // Corrupt entry or lost key (e.g. after reinstall): treat as no token.
            prefs.edit().remove(KEY_CIPHERTEXT).apply()
            null
        }
    }

    @Synchronized
    fun hasToken(): Boolean = prefs.contains(KEY_CIPHERTEXT)

    @Synchronized
    fun clear() {
        prefs.edit().remove(KEY_CIPHERTEXT).apply()
    }

    companion object {
        private fun getOrCreateAndroidKeyStoreKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore")
        ks.load(null)
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
        }

        private const val FILE = "secure_token"
        private const val KEY_CIPHERTEXT = "token_ciphertext"
        private const val ALIAS = "home_widget_token_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val TAG_BITS = 128
    }
}
