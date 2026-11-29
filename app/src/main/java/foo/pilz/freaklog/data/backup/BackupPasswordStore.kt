package foo.pilz.freaklog.data.backup

import foo.pilz.freaklog.data.crypto.KeystoreAesGcmCipher
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupPasswordStore @Inject constructor() {

  private val delegate = KeystoreAesGcmCipher(KEY_ALIAS)

  fun seal(password: String): String = delegate.encrypt(password)

  fun unseal(sealed: String): String? = delegate.decrypt(sealed)

  companion object {
    private const val KEY_ALIAS = "backup_password"
  }
}
