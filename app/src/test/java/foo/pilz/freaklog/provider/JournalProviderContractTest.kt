package foo.pilz.freaklog.provider

import android.app.Application
import android.content.ContentValues
import android.net.Uri
import androidx.core.net.toUri
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class JournalProviderContractTest {

  private val context = ApplicationProvider.getApplicationContext<Application>()
  private val provider = Robolectric.setupContentProvider(JournalProvider::class.java)
  private val ingestions = JournalContract.ingestionsUri(context)

  @Test
  fun `the provider can only be read`() {
    assertThrows(UnsupportedOperationException::class.java) {
      provider.insert(ingestions, ContentValues())
    }
    assertThrows(UnsupportedOperationException::class.java) {
      provider.update(ingestions, ContentValues(), null, null)
    }
    assertThrows(UnsupportedOperationException::class.java) {
      provider.delete(ingestions, null, null)
    }
  }

  @Test
  fun `lists and single ingestions have different types`() {
    val type = "vnd.${context.packageName}.ingestion"
    assertEquals("vnd.android.cursor.dir/$type", provider.getType(ingestions))
    assertEquals(
        "vnd.android.cursor.item/$type",
        provider.getType(Uri.withAppendedPath(ingestions, "7")),
    )
    assertEquals(
        "vnd.android.cursor.item/$type",
        provider.getType(Uri.withAppendedPath(JournalContract.ingestionsPublicUri(context), "7")),
    )
  }

  @Test
  fun `unknown paths are refused`() {
    val unknown = "content://${JournalContract.authority(context)}/webhooks".toUri()
    assertThrows(IllegalArgumentException::class.java) { provider.getType(unknown) }
  }
}
