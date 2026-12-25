package foo.pilz.freaklog.data.ai.profiles

import foo.pilz.freaklog.data.crypto.KeystoreAesGcmCipher
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.Base64
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/** Encrypts API keys before they are written to preferences. */
interface AiKeyCipher {
  fun encrypt(plain: String): String

  /** Returns null when the value can't be decrypted (e.g. the Keystore key was reset). */
  fun decrypt(sealed: String): String?

  /**
   * True only when [sealed] is certain never to decrypt again. A null from [decrypt] doesn't say
   * that: it can also be a Keystore that is failing for the moment.
   */
  fun isPermanentlyUnreadable(sealed: String): Boolean = false
}

/** AES-GCM with a non-exportable key in the Android Keystore, like `BackupPasswordStore`. */
@Singleton
class KeystoreAiKeyCipher @Inject constructor() : AiKeyCipher {

  private val delegate = KeystoreAesGcmCipher(KEY_ALIAS)

  override fun encrypt(plain: String): String = delegate.encrypt(plain)

  override fun decrypt(sealed: String): String? = delegate.decrypt(sealed)

  override fun isPermanentlyUnreadable(sealed: String): Boolean =
      try {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val key = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        key != null && failsAuthentication(key, sealed)
      } catch (_: GeneralSecurityException) {
        false
      }

  companion object {
    private const val KEY_ALIAS = "ai_api_keys"
  }
}

private const val IV_BYTES = 12
private const val TAG_BYTES = 16

/**
 * Whether [key] works but [sealed] (the format of [KeystoreAesGcmCipher]) is damaged or was sealed
 * with another key. Any other failure is thrown.
 */
internal fun failsAuthentication(key: SecretKey, sealed: String): Boolean {
  val bytes =
      try {
        Base64.getDecoder().decode(sealed)
      } catch (_: IllegalArgumentException) {
        return true
      }
  if (bytes.size < IV_BYTES + TAG_BYTES) return true
  val cipher = Cipher.getInstance("AES/GCM/NoPadding")
  cipher.init(
      Cipher.DECRYPT_MODE,
      key,
      GCMParameterSpec(TAG_BYTES * Byte.SIZE_BITS, bytes, 0, IV_BYTES),
  )
  return try {
    cipher.doFinal(bytes, IV_BYTES, bytes.size - IV_BYTES)
    false
  } catch (_: AEADBadTagException) {
    true
  }
}
