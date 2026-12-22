package foo.pilz.freaklog.ui.tabs.settings.appicon

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AppIconManagerTest {

  private lateinit var context: Context
  private lateinit var packageManager: PackageManager

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    packageManager = context.packageManager
  }

  @Suppress("DEPRECATION")
  private fun getActivityInfoCompat(component: ComponentName) =
      packageManager.getActivityInfo(component, PackageManager.MATCH_DISABLED_COMPONENTS)

  @Test
  fun `manifest declares all launcher aliases targeting MainActivity with only DEFAULT enabled`() {
    val mainInfo = getActivityInfoCompat(ComponentName(context, MainActivity::class.java))
    assertTrue(mainInfo.enabled)
    assertTrue(mainInfo.exported)

    val enabledByDefaultIcons = AppIcon.entries.filter { it.enabledByDefault }
    assertEquals(listOf(AppIcon.DEFAULT), enabledByDefaultIcons)

    for (icon in AppIcon.entries) {
      val info = getActivityInfoCompat(ComponentName(context.packageName, icon.aliasClassName))
      assertEquals(MainActivity::class.java.name, info.targetActivity)
      assertEquals(icon.enabledByDefault, info.enabled)
      assertTrue(info.exported)
    }
  }

  @Test
  fun `fresh install reports DEFAULT as current icon`() {
    val manager = AppIconManager(context)
    assertEquals(AppIcon.DEFAULT, manager.currentIcon.value)
    assertEquals(AppIcon.DEFAULT, manager.readCurrentIcon())
  }

  @Test
  fun `selectIcon switches between DEFAULT, ANODYNE, and ANODYNE_YINYANG and persists state`() {
    val manager = AppIconManager(context)

    assertTrue(manager.selectIcon(AppIcon.ANODYNE))
    assertEquals(AppIcon.ANODYNE, manager.currentIcon.value)
    assertEquals(AppIcon.ANODYNE, manager.readCurrentIcon())
    assertEquals(
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
        packageManager.getComponentEnabledSetting(
            ComponentName(context.packageName, AppIcon.ANODYNE.aliasClassName)
        ),
    )
    assertEquals(
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        packageManager.getComponentEnabledSetting(
            ComponentName(context.packageName, AppIcon.DEFAULT.aliasClassName)
        ),
    )
    assertEquals(
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
        packageManager.getComponentEnabledSetting(
            ComponentName(context.packageName, AppIcon.ANODYNE_YINYANG.aliasClassName)
        ),
    )

    assertTrue(manager.selectIcon(AppIcon.ANODYNE_YINYANG))
    assertEquals(AppIcon.ANODYNE_YINYANG, manager.currentIcon.value)
    assertEquals(AppIcon.ANODYNE_YINYANG, AppIconManager(context).currentIcon.value)
    assertEquals(
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
        packageManager.getComponentEnabledSetting(
            ComponentName(context.packageName, AppIcon.ANODYNE_YINYANG.aliasClassName)
        ),
    )
    assertEquals(
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        packageManager.getComponentEnabledSetting(
            ComponentName(context.packageName, AppIcon.ANODYNE.aliasClassName)
        ),
    )

    assertTrue(manager.selectIcon(AppIcon.DEFAULT))
    assertEquals(AppIcon.DEFAULT, manager.currentIcon.value)
    assertEquals(AppIcon.DEFAULT, AppIconManager(context).currentIcon.value)
    assertEquals(
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
        packageManager.getComponentEnabledSetting(
            ComponentName(context.packageName, AppIcon.DEFAULT.aliasClassName)
        ),
    )
    assertEquals(
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        packageManager.getComponentEnabledSetting(
            ComponentName(context.packageName, AppIcon.ANODYNE_YINYANG.aliasClassName)
        ),
    )
  }

  @Test
  fun `selectIcon with currently active icon returns false without altering state`() {
    val manager = AppIconManager(context)

    assertFalse(manager.selectIcon(AppIcon.DEFAULT))
    assertEquals(AppIcon.DEFAULT, manager.currentIcon.value)
    assertEquals(
        PackageManager.COMPONENT_ENABLED_STATE_DEFAULT,
        packageManager.getComponentEnabledSetting(
            ComponentName(context.packageName, AppIcon.DEFAULT.aliasClassName)
        ),
    )

    assertTrue(manager.selectIcon(AppIcon.ANODYNE))
    assertFalse(manager.selectIcon(AppIcon.ANODYNE))
    assertEquals(AppIcon.ANODYNE, manager.currentIcon.value)
  }

  @Test
  fun `selectIcon repairs dual-enabled aliases and recovers when all aliases are disabled`() {
    val defaultComp = ComponentName(context.packageName, AppIcon.DEFAULT.aliasClassName)
    val anodyneComp = ComponentName(context.packageName, AppIcon.ANODYNE.aliasClassName)
    packageManager.setComponentEnabledSetting(
        defaultComp,
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
        PackageManager.DONT_KILL_APP,
    )
    packageManager.setComponentEnabledSetting(
        anodyneComp,
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
        PackageManager.DONT_KILL_APP,
    )
    val manager = AppIconManager(context)

    assertTrue(manager.selectIcon(AppIcon.DEFAULT))
    assertEquals(
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
        packageManager.getComponentEnabledSetting(defaultComp),
    )
    assertEquals(
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        packageManager.getComponentEnabledSetting(anodyneComp),
    )

    packageManager.setComponentEnabledSetting(
        defaultComp,
        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
        PackageManager.DONT_KILL_APP,
    )
    assertTrue(manager.selectIcon(AppIcon.DEFAULT))
    assertEquals(
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
        packageManager.getComponentEnabledSetting(defaultComp),
    )
  }
}
