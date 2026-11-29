package foo.pilz.freaklog.data.ai.profiles

import foo.pilz.freaklog.data.crypto.KeystoreAesGcmCipher
import javax.inject.Inject
import javax.inject.Singleton

/** Encrypts API keys before they are written to preferences. */
interface AiKeyCipher {
  fun encrypt(plain: String): String

  /** Returns null when the value can't be decrypted (e.g. the Keystore key was reset). */
  fun decrypt(sealed: String): String?
}

/** AES-GCM with a non-exportable key in the Android Keystore, like `BackupPasswordStore`. */
@Singleton
class KeystoreAiKeyCipher @Inject constructor() : AiKeyCipher {

  private val delegate = KeystoreAesGcmCipher(KEY_ALIAS)

  override fun encrypt(plain: String): String = delegate.encrypt(plain)

  override fun decrypt(sealed: String): String? = delegate.decrypt(sealed)

  companion object {
    private const val KEY_ALIAS = "ai_api_keys"
  }
}
