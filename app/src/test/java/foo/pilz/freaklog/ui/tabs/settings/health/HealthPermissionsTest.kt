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
    val status = computeAiVitalsPermissionStatus(coreHealthConnectReadPermissions, emptyList())
    assertThat(status.grantedLabels).containsExactly("heart rate", "blood pressure", "sleep")
    assertThat(status.hasMissingPermissions).isTrue()
  }

  @Test
  fun corePlusBloodGlucoseReportsNoMissingPermissionsEvenWithoutHistory() {
    val status = computeAiVitalsPermissionStatus(aiHealthConnectReadPermissions, emptyList())
    assertThat(status.grantedLabels)
        .containsExactly("heart rate", "blood pressure", "blood glucose", "sleep")
    assertThat(status.hasMissingPermissions).isFalse()
  }

  @Test
  fun corePlusBloodGlucoseWithHistoryReportsNoMissingPermissions() {
    val status = computeAiVitalsPermissionStatus(aiHealthConnectPermissions, emptyList())
    assertThat(status.grantedLabels)
        .containsExactly("heart rate", "blood pressure", "blood glucose", "sleep")
    assertThat(status.hasMissingPermissions).isFalse()
  }

  @Test
  fun bloodGlucoseWithoutHistoryPermissionStillCountsAsGranted() {
    val withoutHistory = setOf(HealthPermission.getReadPermission(BloodGlucoseRecord::class))
    val status = computeAiVitalsPermissionStatus(withoutHistory, emptyList())
    assertThat(status.grantedLabels).containsExactly("blood glucose")
    assertThat(status.hasMissingPermissions).isTrue()
  }

  @Test
  fun extraSupportedVitalKindPermissionsAreIncludedWithoutHistory() {
    val granted =
        aiHealthConnectReadPermissions +
            VitalKind.OXYGEN_SATURATION.readPermission +
            VitalKind.BODY_TEMPERATURE.readPermission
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
  fun bloodGlucoseOnlyReportsMissingOtherCorePermissions() {
    val status = computeAiVitalsPermissionStatus(BloodGlucoseHealthConnect.permissions, emptyList())
    assertThat(status.grantedLabels).containsExactly("blood glucose")
    assertThat(status.hasMissingPermissions).isTrue()
  }
}
