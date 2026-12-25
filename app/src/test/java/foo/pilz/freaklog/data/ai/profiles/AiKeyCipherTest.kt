package foo.pilz.freaklog.data.ai.profiles

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isTrue
import java.security.InvalidKeyException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.SecretKeySpec
import org.junit.Test

class AiKeyCipherTest {
  private val key = SecretKeySpec(ByteArray(32) { 1 }, "AES")

  private fun seal(key: SecretKey): ByteArray {
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key)
    return cipher.iv + cipher.doFinal("[]".toByteArray())
  }

  private fun encode(bytes: ByteArray) = Base64.getEncoder().encodeToString(bytes)

  @Test
  fun onlyDamagedDataOrAnotherKeyFailsAuthentication() {
    val sealed = seal(key)
    val otherKey = SecretKeySpec(ByteArray(32) { 2 }, "AES")

    assertThat(failsAuthentication(key, encode(sealed))).isFalse()
    assertThat(failsAuthentication(otherKey, encode(sealed))).isTrue()
    assertThat(failsAuthentication(key, encode(sealed.copyOf(sealed.size - 1)))).isTrue()
    assertThat(failsAuthentication(key, encode(sealed.copyOf(5)))).isTrue()
    assertThat(failsAuthentication(key, "not base64")).isTrue()
  }

  @Test
  fun anUnusableKeyIsNotReportedAsDamagedData() {
    val unusable = SecretKeySpec(ByteArray(5), "AES")

    assertFailure { failsAuthentication(unusable, encode(seal(key))) }
        .isInstanceOf<InvalidKeyException>()
  }
}
