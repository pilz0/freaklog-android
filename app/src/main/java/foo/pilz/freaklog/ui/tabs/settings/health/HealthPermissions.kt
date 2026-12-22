package foo.pilz.freaklog.ui.tabs.settings.health

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.feature.ExperimentalPersonalHealthRecordApi
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.NutritionRecord
import foo.pilz.freaklog.data.ai.vitals.VitalsTypes
import foo.pilz.freaklog.data.health.BloodGlucoseHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.BloodPressureHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.HeartRateHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.SleepHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.VitalKind
import foo.pilz.freaklog.ui.utils.withOptionalHistoryPermission
import kotlinx.coroutines.CancellationException

internal val coreHealthConnectReadPermissions: Set<String> =
    setOf(
        HeartRateHealthConnect.readPermission,
        SleepHealthConnect.readPermission,
        BloodPressureHealthConnect.readPermission,
    )

internal val coreHealthConnectPermissions: Set<String> =
    coreHealthConnectReadPermissions + HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

internal val aiHealthConnectReadPermissions: Set<String> =
    coreHealthConnectReadPermissions + BloodGlucoseHealthConnect.readPermission

internal val aiHealthConnectPermissions: Set<String> =
    aiHealthConnectReadPermissions + HealthPermission.PERMISSION_READ_HEALTH_DATA_HISTORY

internal val nutritionWritePermissions: Set<String> =
    setOf(HealthPermission.getWritePermission(NutritionRecord::class))

@OptIn(ExperimentalPersonalHealthRecordApi::class)
internal val medicalDataWritePermissions: Set<String> =
    setOf(HealthPermission.PERMISSION_WRITE_MEDICAL_DATA)

@Immutable
internal data class AiVitalsPermissionStatus(
    val grantedLabels: List<String> = emptyList(),
    val hasMissingPermissions: Boolean = false,
)

internal fun computeAiVitalsPermissionStatus(
    grantedPermissions: Set<String>,
    supportedExtraKinds: List<VitalKind>,
): AiVitalsPermissionStatus {
  val grantedLabels = buildList {
    if (HeartRateHealthConnect.readPermission in grantedPermissions) {
      add(VitalsTypes.labelFor(VitalsTypes.HEART_RATE))
    }
    if (BloodPressureHealthConnect.readPermission in grantedPermissions) {
      add(VitalsTypes.labelFor(VitalsTypes.BLOOD_PRESSURE))
    }
    if (BloodGlucoseHealthConnect.readPermission in grantedPermissions) {
      add(VitalsTypes.labelFor(VitalsTypes.BLOOD_GLUCOSE))
    }
    if (SleepHealthConnect.readPermission in grantedPermissions) {
      add(VitalsTypes.labelFor(VitalsTypes.SLEEP))
    }
    supportedExtraKinds.forEach { kind ->
      if (kind.readPermission in grantedPermissions) {
        add(VitalsTypes.labelFor(VitalsTypes.keyFor(kind)))
      }
    }
  }
  return AiVitalsPermissionStatus(
      grantedLabels = grantedLabels,
      hasMissingPermissions = !grantedPermissions.containsAll(aiHealthConnectReadPermissions),
  )
}

internal suspend fun readAiVitalsPermissionStatus(context: Context): AiVitalsPermissionStatus =
    try {
      val granted =
          HealthConnectClient.getOrCreate(context).permissionController.getGrantedPermissions()
      val supportedExtraKinds = VitalKind.entries.filter { it.isSupported(context) }
      computeAiVitalsPermissionStatus(granted, supportedExtraKinds)
    } catch (ce: CancellationException) {
      throw ce
    } catch (_: Exception) {
      AiVitalsPermissionStatus(grantedLabels = emptyList(), hasMissingPermissions = true)
    }

@Composable
internal fun rememberVitalsToggle(
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onDenied: () -> Unit,
    onPermissionsChanged: () -> Unit,
): (Boolean) -> Unit {
  val context = LocalContext.current
  val launcher =
      rememberLauncherForActivityResult(
          PermissionController.createRequestPermissionResultContract()
      ) { granted ->
        onPermissionsChanged()
        if (
            HeartRateHealthConnect.readPermission in granted ||
                SleepHealthConnect.readPermission in granted ||
                BloodPressureHealthConnect.readPermission in granted
        ) {
          onEnable()
        } else {
          onDenied()
        }
      }
  return { enable ->
    if (enable) {
      launcher.launch(withOptionalHistoryPermission(context, coreHealthConnectPermissions))
    } else {
      onDisable()
    }
  }
}

/** Turning an extra vital on first asks Health Connect for its read permission. */
@Composable
internal fun rememberExtraVitalToggle(
    onSave: (VitalKind, Boolean) -> Unit,
    onDenied: () -> Unit,
    onPermissionsChanged: () -> Unit,
): (VitalKind, Boolean) -> Unit {
  val context = LocalContext.current
  var pendingKind by rememberSaveable { mutableStateOf<VitalKind?>(null) }
  val launcher =
      rememberLauncherForActivityResult(
          PermissionController.createRequestPermissionResultContract()
      ) { granted ->
        val kind = pendingKind ?: return@rememberLauncherForActivityResult
        pendingKind = null
        onPermissionsChanged()
        if (kind.readPermission in granted) {
          onSave(kind, true)
        } else {
          onDenied()
        }
      }
  return { kind, enable ->
    if (enable) {
      pendingKind = kind
      launcher.launch(withOptionalHistoryPermission(context, kind.permissions))
    } else {
      onSave(kind, false)
    }
  }
}

/** Turning an opt-in Health Connect write toggle on requests [permissions] first. */
@Composable
internal fun rememberPermissionToggle(
    permissions: Set<String>,
    onEnable: () -> Unit,
    onDisable: () -> Unit,
    onDenied: () -> Unit,
    onPermissionsChanged: () -> Unit,
): (Boolean) -> Unit {
  val launcher =
      rememberLauncherForActivityResult(
          PermissionController.createRequestPermissionResultContract()
      ) { granted ->
        onPermissionsChanged()
        if (granted.containsAll(permissions)) {
          onEnable()
        } else {
          onDenied()
        }
      }
  return { enable -> if (enable) launcher.launch(permissions) else onDisable() }
}
