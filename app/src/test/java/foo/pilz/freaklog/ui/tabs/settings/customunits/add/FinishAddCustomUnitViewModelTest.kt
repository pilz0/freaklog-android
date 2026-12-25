package foo.pilz.freaklog.ui.tabs.settings.customunits.add

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.room.experiences.entities.CustomUnit
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.Substance
import foo.pilz.freaklog.data.substances.classes.roa.DoseClass
import foo.pilz.freaklog.data.substances.classes.roa.Roa
import foo.pilz.freaklog.data.substances.classes.roa.RoaDose
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class FinishAddCustomUnitViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val substanceRepo = mockk<SubstanceRepository>()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    coEvery { experienceRepo.getCustomSubstance(any()) } returns null
    coEvery { experienceRepo.insert(any<CustomUnit>()) } returns 19
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun substance(name: String, roaDose: RoaDose?) =
      Substance(
          name = name,
          commonNames = emptyList(),
          url = "",
          isApproved = true,
          tolerance = null,
          crossTolerances = emptyList(),
          addictionPotential = null,
          toxicities = emptyList(),
          categories = emptyList(),
          summary = null,
          effectsSummary = null,
          dosageRemark = null,
          generalRisks = null,
          longtermRisks = null,
          saferUse = emptyList(),
          interactions = null,
          roas =
              listOf(
                  Roa(
                      route = AdministrationRoute.ORAL,
                      roaDose = roaDose,
                      roaDuration = null,
                      bioavailability = null,
                  )
              ),
      )

  @Test
  fun `bundled substance hydrates units pluralizes unit names and saves evaluated custom unit`() =
      runTest(testDispatcher) {
        val roaDose =
            RoaDose(
                units = "mg",
                lightMin = 10.0,
                commonMin = 20.0,
                strongMin = 50.0,
                heavyMin = 80.0,
            )
        every { substanceRepo.getSubstance("Ketamine") } returns substance("Ketamine", roaDose)
        val vm =
            FinishAddCustomUnitViewModel(
                experienceRepo = experienceRepo,
                substanceRepository = substanceRepo,
                state =
                    SavedStateHandle(
                        mapOf(
                            "administrationRoute" to AdministrationRoute.ORAL,
                            "substanceName" to "Ketamine",
                        )
                    ),
            )
        try {
          advanceUntilIdle()
          assertEquals("mg", vm.originalUnit)
          assertFalse(vm.isUnitsFieldShown)

          vm.onChangeOfName("Capsule")
          vm.onChangeOfUnit("pill")
          assertEquals("pills", vm.unitPlural)
          vm.onChangeOfUnit("mL")
          assertEquals("mL", vm.unitPlural)
          vm.onChangeOfUnit("caps")
          assertEquals("caps", vm.unitPlural)
          vm.onChangeOfUnit("cap")
          assertEquals("caps", vm.unitPlural)

          vm.onChangeOfDose("15 + 10")
          vm.onChangeOfEstimatedDoseDeviation("5")
          vm.onChangeOfIsEstimate(false)
          vm.onChangeOfNote("batch 1")
          assertEquals(DoseClass.COMMON, vm.currentDoseClass)

          var createdId = -1
          vm.createSaveAndDismissAfter { createdId = it }
          vm.createSaveAndDismissAfter { createdId = it }
          advanceUntilIdle()

          assertEquals(19, createdId)
          // A double tap creates the unit only once.
          coVerify(exactly = 1) {
            experienceRepo.insert(
                match<CustomUnit> {
                  it.substanceName == "Ketamine" &&
                      it.dose == 25.0 &&
                      it.estimatedDoseStandardDeviation == null &&
                      it.unit == "cap" &&
                      it.unitPlural == "caps" &&
                      it.note == "batch 1"
                }
            )
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `custom substance overrides original unit and hides manual units field`() =
      runTest(testDispatcher) {
        every { substanceRepo.getSubstance("MyHerb") } returns null
        coEvery { experienceRepo.getCustomSubstance("MyHerb") } returns
            CustomSubstance(id = 3, name = "MyHerb", units = "g", description = "")
        val vm =
            FinishAddCustomUnitViewModel(
                experienceRepo = experienceRepo,
                substanceRepository = substanceRepo,
                state =
                    SavedStateHandle(
                        mapOf(
                            "administrationRoute" to AdministrationRoute.ORAL,
                            "substanceName" to "MyHerb",
                        )
                    ),
            )
        try {
          advanceUntilIdle()
          assertEquals("g", vm.originalUnit)
          assertFalse(vm.isUnitsFieldShown)

          vm.onChangeOfIsEstimate(true)
          vm.onChangeOfDose("2")
          vm.onChangeOfEstimatedDoseDeviation("0.5")
          vm.onChangeOfIsArchived(true)
          vm.createSaveAndDismissAfter {}
          advanceUntilIdle()

          coVerify(exactly = 1) {
            experienceRepo.insert(
                match<CustomUnit> {
                  it.isEstimate && it.estimatedDoseStandardDeviation == 0.5 && it.isArchived
                }
            )
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
