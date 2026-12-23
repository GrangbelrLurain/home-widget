package com.deletehorizon.homewidget.robolectric

import com.deletehorizon.homewidget.data.TokenStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [35])
class TokenStoreTest {

    // Robolectric has no AndroidKeyStore JCA provider, so inject a plain JVM AES key.
    // This exercises the real AES-GCM encrypt/decrypt paths; the Keystore key
    // extraction itself is device-only (production default).
    private fun store(): TokenStore {
        val context = RuntimeEnvironment.getApplication()
        return TokenStore(context) { testKey }
    }

    @Test
    fun savesLoadsAndClearsToken() {
        val store = store()
        val context = RuntimeEnvironment.getApplication()
        store.clear()
        assertFalse(store.hasToken())
        store.save("hwr_test_token_value")
        assertTrue(store.hasToken())
        assertEquals("hwr_test_token_value", store.load())
        store.clear()
        assertFalse(store.hasToken())
        assertEquals(null, store.load())
    }

    @Test
    fun plaintextTokenIsNotStoredVerbatim() {
        val context = RuntimeEnvironment.getApplication()
        val store = store()
        store.save("hwr_secret_do_not_store_plain")
        val prefs = context.getSharedPreferences("secure_token", 0)
        val raw = prefs.getString("token_ciphertext", "") ?: ""
        assertFalse(raw.contains("hwr_secret"))
        assertFalse(raw.contains("do_not_store"))
        store.clear()
    }

    companion object {
        private val testKey: javax.crypto.SecretKey by lazy {
            javax.crypto.KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
        }
    }
}
