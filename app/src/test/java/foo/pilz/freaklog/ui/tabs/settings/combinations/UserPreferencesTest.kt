package foo.pilz.freaklog.ui.tabs.settings.combinations

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import app.cash.turbine.test
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isTrue
import foo.pilz.freaklog.data.health.FhirPatientDetails
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UserPreferencesTest {

  @get:Rule val tempFolder = TemporaryFolder()

  private fun createPreferences(): UserPreferences {
    val file = File(tempFolder.root, "test_prefs.preferences_pb")
    val dataStore = PreferenceDataStoreFactory.create { file }
    return UserPreferences(dataStore)
  }

  @Test
  fun `distinctUntilChanged prevents re-emission on unrelated key changes`() = runTest {
    val prefs = createPreferences()

    prefs.areDosageDotsHiddenFlow.test {
      assertThat(awaitItem()).isFalse()

      prefs.saveIsTimelineHidden(true)
      prefs.saveActivateSafer(true)
      expectNoEvents()

      prefs.saveDosageDotsAreHidden(true)
      assertThat(awaitItem()).isTrue()

      prefs.saveDosageDotsAreHidden(true)
      expectNoEvents()

      cancelAndIgnoreRemainingEvents()
    }
  }

  @Test
  fun `patient details round-trip and clear`() = runTest {
    val prefs = createPreferences()
    val details = FhirPatientDetails(name = "Alex", birthDate = LocalDate.of(1990, 2, 3))
    assertThat(prefs.fhirPatientDetailsFlow.first()).isEqualTo(FhirPatientDetails())

    prefs.saveFhirPatientDetails(details)
    assertThat(prefs.fhirPatientDetailsFlow.first()).isEqualTo(details)

    prefs.saveFhirPatientDetails(FhirPatientDetails())
    assertThat(prefs.fhirPatientDetailsFlow.first()).isEqualTo(FhirPatientDetails())
  }
}
