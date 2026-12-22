package foo.pilz.freaklog.data.crypto

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.GeneralSecurityException
import java.security.InvalidKeyException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-GCM cipher backed by a non-exportable symmetric key in AndroidKeyStore. Wire format is
 * `Base64(iv(12) || ciphertext+tag, NO_WRAP)` with UTF-8 plaintext.
 */
class KeystoreAesGcmCipher(private val keyAlias: String) {

  @Volatile private var cachedKey: SecretKey? = null

  private fun getOrCreateKey(): SecretKey {
    cachedKey?.let {
      return it
    }
    return synchronized(this) {
      cachedKey?.let {
        return@synchronized it
      }
      val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
      val key =
          (keyStore.getEntry(keyAlias, null) as? KeyStore.SecretKeyEntry)?.secretKey
              ?: run {
                val generator =
                    KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
                generator.init(
                    KeyGenParameterSpec.Builder(
                            keyAlias,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        )
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build()
                )
                generator.generateKey()
              }
      cachedKey = key
      key
    }
  }

  private fun invalidateKey() {
    synchronized(this) { cachedKey = null }
  }

  private fun deleteAndInvalidateKey() {
    synchronized(this) {
      runCatching {
        KeyStore.getInstance(ANDROID_KEYSTORE).apply {
          load(null)
          deleteEntry(keyAlias)
        }
      }
      cachedKey = null
    }
  }

  fun encrypt(plain: String): String {
    val plaintextBytes = plain.toByteArray(Charsets.UTF_8)
    val cipher = Cipher.getInstance(TRANSFORMATION)
    try {
      cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
    } catch (_: InvalidKeyException) {
      invalidateKey()
      try {
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
      } catch (_: InvalidKeyException) {
        deleteAndInvalidateKey()
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
      }
    }
    val ciphertext = cipher.doFinal(plaintextBytes)
    return Base64.encodeToString(cipher.iv + ciphertext, Base64.NO_WRAP)
  }

  /** Returns null when [sealed] is malformed or can no longer be decrypted. */
  fun decrypt(sealed: String): String? =
      try {
        val bytes = Base64.decode(sealed, Base64.NO_WRAP)
        if (bytes.size <= IV_LENGTH) return null
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(TAG_BITS, bytes, 0, IV_LENGTH)
        try {
          cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
        } catch (_: InvalidKeyException) {
          invalidateKey()
          cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), spec)
        }
        cipher.doFinal(bytes, IV_LENGTH, bytes.size - IV_LENGTH).decodeToString()
      } catch (_: InvalidKeyException) {
        invalidateKey()
        null
      } catch (_: GeneralSecurityException) {
        null
      } catch (_: IllegalArgumentException) {
        null
      }

  private companion object {
    const val ANDROID_KEYSTORE = "AndroidKeyStore"
    const val TRANSFORMATION = "AES/GCM/NoPadding"
    const val IV_LENGTH = 12
    const val TAG_BITS = 128
  }
}
