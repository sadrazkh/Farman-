package app.farman.home

import androidx.test.ext.junit.runners.AndroidJUnit4
import java.security.KeyStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Needs a device or emulator: Robolectric has no Android Keystore. */
@RunWith(AndroidJUnit4::class)
class KeystoreTokenCipherTest {
    private val cipher = KeystoreTokenCipher()

    @Test
    fun roundTripAndLostKey() {
        val encrypted = cipher.encrypt("token")!!
        assertNotEquals(encrypted, cipher.encrypt("token"))
        assertEquals("token", cipher.decrypt(encrypted))
        assertNull(cipher.decrypt("broken"))
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry("farman_home_token")
        assertNull(cipher.decrypt(encrypted))
        assertEquals("new", cipher.decrypt(cipher.encrypt("new")!!))
    }
}
