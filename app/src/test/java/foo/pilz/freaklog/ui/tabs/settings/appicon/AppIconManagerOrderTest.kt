package foo.pilz.freaklog.ui.tabs.settings.appicon

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import io.mockk.confirmVerified
import io.mockk.every
import io.mockk.excludeRecords
import io.mockk.mockk
import io.mockk.verifyOrder
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppIconManagerOrderTest {

  @Test
  fun `selectIcon enables target before disabling previously active alias and skips inactive defaults`() {
    val pkg = "foo.pilz.freaklog"
    val defaultComponent = ComponentName(pkg, AppIcon.DEFAULT.aliasClassName)
    val anodyneComponent = ComponentName(pkg, AppIcon.ANODYNE.aliasClassName)

    val pm = mockk<PackageManager>(relaxed = true)
    every { pm.getComponentEnabledSetting(any()) } returns
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
    excludeRecords { pm.getComponentEnabledSetting(any()) }

    val context = mockk<Context>()
    every { context.packageName } returns pkg
    every { context.packageManager } returns pm

    val manager = AppIconManager(context)
    assertTrue(manager.selectIcon(AppIcon.ANODYNE))

    verifyOrder {
      pm.setComponentEnabledSetting(
          anodyneComponent,
          PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
          PackageManager.DONT_KILL_APP,
      )
      pm.setComponentEnabledSetting(
          defaultComponent,
          PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
          PackageManager.DONT_KILL_APP,
      )
    }
    confirmVerified(pm)
  }
}
