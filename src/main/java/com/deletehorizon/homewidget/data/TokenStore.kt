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

/** Outcome of reading the stored token; the three cases must not be conflated. */
sealed class TokenLoadResult {
    data class Loaded(val token: String) : TokenLoadResult()

    /** No ciphertext is stored. */
    object NoToken : TokenLoadResult()

    /**
     * A ciphertext is stored but could not be read right now (key missing or
     * transiently unavailable, wrong key, corrupt entry). The stored
     * ciphertext is left exactly as it was: a later attempt may succeed.
     */
    object Unreadable : TokenLoadResult()
}

/**
 * Stores the widget READ token in app-private preferences, encrypted with an
 * Android Keystore AES-GCM key. The token is never logged and never put in
 * backups (see backup/data-extraction rules). The settings field is masked
 * and never redisplays the saved value.
 *
 * Reading never creates a key and never deletes or modifies the ciphertext:
 * only [save] (which may create the key when none exists) and [clear] change
 * what is stored. A transient Keystore error while reading therefore cannot
 * destroy the token.
 */
class TokenStore(
    context: Context,
    // Read-path seam: returns the existing key, or null when none exists yet.
    // Must never create a key. Declared before [keyProvider] so the trailing
    // lambda form TokenStore(context) { key } (used by tests) binds to the
    // save provider below.
    private val readKeyProvider: (() -> SecretKey?)? = null,
    // Seam for JVM tests: production save uses get-or-create, production read
    // uses existing-only (see below). A single injected provider drives both
    // when only this parameter is given, as existing tests do.
    private val keyProvider: (() -> SecretKey)? = null,
) {

    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    private val saveKeyProvider: () -> SecretKey =
        keyProvider ?: { getOrCreateAndroidKeyStoreKey() }
    private val existingKeyProvider: () -> SecretKey? = readKeyProvider
        ?: keyProvider?.let { provider -> { provider() } }
        ?: { getExistingAndroidKeyStoreKey() }

    /**
     * Encrypts and stores [token] (a blank token clears the stored one).
     * Returns false when saving failed; the previous ciphertext is kept.
     */
    @Synchronized
    fun save(token: String): Boolean {
        if (token.isBlank()) {
            clear()
            return true
        }
        return try {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, saveKeyProvider())
            val iv = cipher.iv
            val data = cipher.doFinal(token.toByteArray(Charsets.UTF_8))
            val combined = iv + data
            prefs.edit()
                .putString(KEY_CIPHERTEXT, Base64.encodeToString(combined, Base64.NO_WRAP))
                .apply()
            true
        } catch (_: Exception) {
            // Encryption failed before anything was written: keep the old token.
            false
        }
    }

    /**
     * Reads the stored token without creating a key and without modifying
     * the stored ciphertext under any outcome.
     */
    @Synchronized
    fun load(): TokenLoadResult {
        val stored = prefs.getString(KEY_CIPHERTEXT, null) ?: return TokenLoadResult.NoToken
        if (stored.isEmpty()) return TokenLoadResult.Unreadable
        return try {
            val key = existingKeyProvider() ?: return TokenLoadResult.Unreadable
            val combined = Base64.decode(stored, Base64.NO_WRAP)
            val ivLength = 12
            if (combined.size <= ivLength) return TokenLoadResult.Unreadable
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(TAG_BITS, combined.copyOfRange(0, ivLength)),
            )
            TokenLoadResult.Loaded(
                String(cipher.doFinal(combined.copyOfRange(ivLength, combined.size)), Charsets.UTF_8),
            )
        } catch (_: Exception) {
            // Corrupt entry, wrong key, or a transient Keystore failure: the
            // ciphertext stays put so a later read can still succeed.
            TokenLoadResult.Unreadable
        }
    }

    @Synchronized
    fun hasToken(): Boolean = prefs.contains(KEY_CIPHERTEXT)

    @Synchronized
    fun clear() {
        prefs.edit().remove(KEY_CIPHERTEXT).apply()
    }

    companion object {
        /** The existing Keystore key, or null when none exists yet. Never creates one. */
        private fun getExistingAndroidKeyStoreKey(): SecretKey? {
            val ks = KeyStore.getInstance("AndroidKeyStore")
            ks.load(null)
            return (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey
        }

        /** Save path only: the existing key, creating it when none exists yet. */
        private fun getOrCreateAndroidKeyStoreKey(): SecretKey {
            getExistingAndroidKeyStoreKey()?.let { return it }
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
