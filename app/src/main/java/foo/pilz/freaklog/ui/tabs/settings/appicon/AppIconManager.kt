package foo.pilz.freaklog.ui.tabs.settings.appicon

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Switches the visible launcher icon by toggling the `<activity-alias>` components in the manifest.
 * Always enables the target alias before disabling the active one so the launcher never sees zero
 * enabled launcher activities.
 */
@Singleton
class AppIconManager
@Inject
constructor(
    @param:ApplicationContext private val appContext: Context,
) {

  private val _currentIcon = MutableStateFlow(readCurrentIcon())
  val currentIcon: StateFlow<AppIcon> = _currentIcon.asStateFlow()

  private fun isAliasEnabled(pm: PackageManager, pkg: String, icon: AppIcon): Boolean {
    val state = pm.getComponentEnabledSetting(ComponentName(pkg, icon.aliasClassName))
    return state == PackageManager.COMPONENT_ENABLED_STATE_ENABLED ||
        (icon.enabledByDefault && state == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
  }

  fun readCurrentIcon(): AppIcon {
    val pm = appContext.packageManager
    val pkg = appContext.packageName
    return AppIcon.entries.firstOrNull { icon ->
      pm.getComponentEnabledSetting(ComponentName(pkg, icon.aliasClassName)) ==
          PackageManager.COMPONENT_ENABLED_STATE_ENABLED
    } ?: AppIcon.entries.firstOrNull { icon -> isAliasEnabled(pm, pkg, icon) } ?: AppIcon.DEFAULT
  }

  fun selectIcon(target: AppIcon): Boolean {
    val pm = appContext.packageManager
    val pkg = appContext.packageName
    val alreadySoleEnabled =
        isAliasEnabled(pm, pkg, target) &&
            AppIcon.entries.all { it == target || !isAliasEnabled(pm, pkg, it) }
    if (alreadySoleEnabled) {
      _currentIcon.value = target
      return false
    }
    pm.setComponentEnabledSetting(
        ComponentName(pkg, target.aliasClassName),
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
        PackageManager.DONT_KILL_APP,
    )
    for (other in AppIcon.entries) {
      if (other == target) continue
      if (isAliasEnabled(pm, pkg, other)) {
        pm.setComponentEnabledSetting(
            ComponentName(pkg, other.aliasClassName),
            PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP,
        )
      }
    }
    _currentIcon.value = target
    return true
  }
}
