package com.deletehorizon.homewidget.robolectric

import android.content.Context
import com.deletehorizon.homewidget.data.TokenLoadResult
import com.deletehorizon.homewidget.data.TokenStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35])
class TokenStoreTest {

    private val context: Context get() = RuntimeEnvironment.getApplication()

    // Robolectric has no AndroidKeyStore JCA provider, so inject a plain JVM AES key.
    // This exercises the real AES-GCM encrypt/decrypt paths; the Keystore key
    // extraction itself is device-only (production default).
    private fun store(): TokenStore = TokenStore(context) { testKey }

    @Before
    fun setUp() {
        context.getSharedPreferences("secure_token", Context.MODE_PRIVATE)
            .edit().clear().commit()
    }

    private fun rawCiphertext(): String? =
        context.getSharedPreferences("secure_token", Context.MODE_PRIVATE)
            .getString("token_ciphertext", null)

    @Test
    fun savesLoadsAndClearsToken() {
        val store = store()
        store.clear()
        assertFalse(store.hasToken())
        assertEquals(TokenLoadResult.NoToken, store.load())
        assertTrue(store.save("hwr_test_token_value"))
        assertTrue(store.hasToken())
        assertEquals(TokenLoadResult.Loaded("hwr_test_token_value"), store.load())
        store.clear()
        assertFalse(store.hasToken())
        assertEquals(TokenLoadResult.NoToken, store.load())
    }

    @Test
    fun plaintextTokenIsNotStoredVerbatim() {
        val store = store()
        assertTrue(store.save("hwr_secret_do_not_store_plain"))
        val raw = rawCiphertext() ?: ""
        assertFalse(raw.contains("hwr_secret"))
        assertFalse(raw.contains("do_not_store"))
        store.clear()
    }

    @Test
    fun transientKeyFailureOnceThenWorkingStillLoadsTokenAndKeepsCiphertext() {
        assertTrue(store().save("hwr_transient_token"))
        val before = rawCiphertext()
        var attempts = 0
        val flaky = TokenStore(
            context,
            readKeyProvider = {
                attempts++
                if (attempts == 1) throw IllegalStateException("keystore busy") else testKey
            },
        )
        // First read fails transiently: unreadable now, but nothing is deleted.
        assertEquals(TokenLoadResult.Unreadable, flaky.load())
        assertEquals(before, rawCiphertext())
        assertTrue(flaky.hasToken())
        // Once the key works again the same ciphertext loads.
        assertEquals(TokenLoadResult.Loaded("hwr_transient_token"), flaky.load())
        assertEquals(before, rawCiphertext())
    }

    @Test
    fun missingKeyOnReadLeavesCiphertextUnchangedAndCreatesNoKey() {
        assertTrue(store().save("hwr_keep_me"))
        val before = rawCiphertext()
        var saveKeyCalls = 0
        val missingKey = TokenStore(
            context,
            keyProvider = { saveKeyCalls++; testKey },
            readKeyProvider = { null },
        )
        assertEquals(TokenLoadResult.Unreadable, missingKey.load())
        // Reading must never reach the get-or-create (save) key provider.
        assertEquals(0, saveKeyCalls)
        assertEquals(before, rawCiphertext())
        assertEquals(TokenLoadResult.Loaded("hwr_keep_me"), store().load())
    }

    @Test
    fun wrongKeyOnReadLeavesCiphertextUnchanged() {
        assertTrue(store().save("hwr_wrong_key_token"))
        val before = rawCiphertext()
        val wrongKey = TokenStore(context, readKeyProvider = { otherKey })
        assertEquals(TokenLoadResult.Unreadable, wrongKey.load())
        assertEquals(before, rawCiphertext())
        assertEquals(TokenLoadResult.Loaded("hwr_wrong_key_token"), store().load())
    }

    @Test
    fun failedSaveKeepsOldCiphertext() {
        assertTrue(store().save("hwr_old_token"))
        val before = rawCiphertext()
        val failing = TokenStore(context, keyProvider = { throw IllegalStateException("no key") })
        assertFalse(failing.save("hwr_new_token"))
        assertEquals(before, rawCiphertext())
        assertEquals(TokenLoadResult.Loaded("hwr_old_token"), store().load())
    }

    companion object {
        private val testKey: SecretKey by lazy {
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        }
        private val otherKey: SecretKey by lazy {
            KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        }
    }
}
