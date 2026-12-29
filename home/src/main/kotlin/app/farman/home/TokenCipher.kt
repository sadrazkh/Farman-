package app.farman.home

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface TokenCipher {
    /** Null if the phone cannot protect it; it must not be stored then. */
    fun encrypt(plain: String): String?

    /** Null if the key is gone, e.g. after moving to another phone. */
    fun decrypt(encrypted: String): String?
}

/** The key never leaves the Android Keystore. */
internal class KeystoreTokenCipher : TokenCipher {
    override fun encrypt(plain: String): String? = try {
        seal(plain)
    } catch (_: Exception) {
        // Some phones lose or damage keys; a new one is as good, since the old text cannot be read any more anyway.
        try {
            keyStore().deleteEntry(ALIAS)
            seal(plain)
        } catch (_: Exception) {
            null
        }
    }

    override fun decrypt(encrypted: String): String? = try {
        val bytes = Base64.decode(encrypted, Base64.NO_WRAP)
        val key = keyStore().getKey(ALIAS, null) as? SecretKey
        key?.let {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, it, GCMParameterSpec(TAG_BITS, bytes, 0, IV_BYTES))
            String(cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES), Charsets.UTF_8)
        }
    } catch (_: Exception) {
        null
    }

    private fun seal(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyStore().getKey(ALIAS, null) as? SecretKey ?: newKey())
        check(cipher.iv.size == IV_BYTES)
        return Base64.encodeToString(cipher.iv + cipher.doFinal(plain.toByteArray()), Base64.NO_WRAP)
    }

    private fun keyStore() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private fun newKey(): SecretKey = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER).apply {
        init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build(),
        )
    }.generateKey()

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val ALIAS = "farman_home_token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
