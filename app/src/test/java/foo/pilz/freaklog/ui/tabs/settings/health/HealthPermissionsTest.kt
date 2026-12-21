package foo.pilz.freaklog.ui.tabs.settings.health

import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.records.BloodGlucoseRecord
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import foo.pilz.freaklog.data.health.BloodGlucoseHealthConnect
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.VitalKind
import org.junit.Test

class HealthPermissionsTest {

  @Test
  fun noPermissionsGrantedReportsEmptyAndMissing() {
    val status = computeAiVitalsPermissionStatus(emptySet(), VitalKind.entries)
    assertThat(status.grantedLabels).isEmpty()
    assertThat(status.hasMissingPermissions).isTrue()
  }

  @Test
  fun coreTimelinePermissionsOnlyStillReportsMissingGlucose() {
    val status = computeAiVitalsPermissionStatus(coreHealthConnectPermissions, emptyList())
    assertThat(status.grantedLabels).containsExactly("heart rate", "blood pressure", "sleep")
    assertThat(status.hasMissingPermissions).isTrue()
  }

  @Test
  fun corePlusBloodGlucoseReportsNoMissingPermissions() {
    val status = computeAiVitalsPermissionStatus(aiHealthConnectPermissions, emptyList())
    assertThat(status.grantedLabels)
        .containsExactly("heart rate", "blood pressure", "blood glucose", "sleep")
    assertThat(status.hasMissingPermissions).isFalse()
  }

  @Test
  fun bloodGlucoseWithoutHistoryPermissionIsNotCountedAsGranted() {
    val withoutHistory = setOf(HealthPermission.getReadPermission(BloodGlucoseRecord::class))
    val status = computeAiVitalsPermissionStatus(withoutHistory, emptyList())
    assertThat(status.grantedLabels).isEmpty()
    assertThat(status.hasMissingPermissions).isTrue()
  }

  @Test
  fun extraSupportedVitalKindPermissionsAreIncluded() {
    val granted =
        aiHealthConnectPermissions +
            VitalKind.OXYGEN_SATURATION.permissions +
            VitalKind.BODY_TEMPERATURE.permissions
    val status =
        computeAiVitalsPermissionStatus(
            grantedPermissions = granted,
            supportedExtraKinds = listOf(VitalKind.OXYGEN_SATURATION),
        )
    assertThat(status.grantedLabels)
        .containsExactly("heart rate", "blood pressure", "blood glucose", "sleep", "SpO₂")
    assertThat(status.hasMissingPermissions).isFalse()
  }

  @Test
  fun bloodGlucoseOnlyIncludesHistoryRequirement() {
    val status = computeAiVitalsPermissionStatus(BloodGlucoseHealthConnect.permissions, emptyList())
    assertThat(status.grantedLabels).containsExactly("blood glucose")
    assertThat(status.hasMissingPermissions).isTrue()
  }
}
