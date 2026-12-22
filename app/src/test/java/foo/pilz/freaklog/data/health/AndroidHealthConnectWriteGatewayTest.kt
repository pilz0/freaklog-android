package foo.pilz.freaklog.data.health

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.isFalse
import io.mockk.mockk
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31, 33])
class AndroidHealthConnectWriteGatewayTest {
  @Test
  fun constructingGatewayAndSyncDoesNotThrowWhenPersonalHealthRecordIsUnavailable() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val gateway = AndroidHealthConnectWriteGateway(context)
    HealthConnectIngestionSync(context, mockk(), mockk())
    assertThat(gateway.isPersonalHealthRecordSupported()).isFalse()
  }
}
