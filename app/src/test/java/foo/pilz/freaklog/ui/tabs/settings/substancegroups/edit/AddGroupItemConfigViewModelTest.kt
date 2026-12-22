package foo.pilz.freaklog.ui.tabs.settings.substancegroups.edit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.SubstanceGroupRepository
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceGroup
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceGroupItem
import foo.pilz.freaklog.data.room.experiences.relations.SubstanceGroupWithItems
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.Substance
import foo.pilz.freaklog.data.substances.classes.roa.Roa
import foo.pilz.freaklog.data.substances.classes.roa.RoaDose
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.testing.EntityBuilders
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class AddGroupItemConfigViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val substanceRepo = mockk<SubstanceRepository>()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val groupRepo = mockk<SubstanceGroupRepository>()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    coEvery { groupRepo.appendItem(any(), any()) } returns Unit
    coEvery { groupRepo.updateItem(any()) } returns Unit
    every { experienceRepo.getSortedIngestionsFlow(any(), any()) } returns flowOf(emptyList())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun lsdSubstance(): Substance =
      Substance(
          name = "LSD",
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
                      AdministrationRoute.SUBLINGUAL,
                      RoaDose("ug", 25.0, 75.0, 150.0, 300.0),
                      null,
                      null,
                  ),
                  Roa(
                      AdministrationRoute.ORAL,
                      RoaDose("ug-oral", 25.0, 75.0, 150.0, 300.0),
                      null,
                      null,
                  ),
              ),
      )

  @Test
  fun `bundled substance sets routes updates route units validates stdDev and appends next sortOrder`() =
      runTest(testDispatcher) {
        every { substanceRepo.getSubstance("LSD") } returns lsdSubstance()
        val existingItem =
            SubstanceGroupItem(
                sortOrder = 4,
                substanceName = "Caffeine",
                administrationRoute = AdministrationRoute.ORAL,
            )
        coEvery { groupRepo.getWithItems(3) } returns
            SubstanceGroupWithItems(SubstanceGroup(id = 3, name = "Mix"), listOf(existingItem))

        val vm =
            AddGroupItemConfigViewModel(
                substanceRepo = substanceRepo,
                experienceRepo = experienceRepo,
                groupRepo = groupRepo,
                state =
                    SavedStateHandle(
                        mapOf(
                            "groupId" to 3,
                            "substanceName" to "LSD",
                            "isCustomSubstance" to false,
                        )
                    ),
            )
        try {
          advanceUntilIdle()
          assertEquals(
              listOf(AdministrationRoute.SUBLINGUAL, AdministrationRoute.ORAL),
              vm.availableRoutes,
          )
          assertEquals(AdministrationRoute.SUBLINGUAL, vm.administrationRoute)
          assertEquals("ug", vm.unitsText)

          vm.onRouteChange(AdministrationRoute.ORAL)
          assertEquals("ug-oral", vm.unitsText)

          assertFalse(vm.canSave)
          vm.onDoseChange("100")
          assertTrue(vm.canSave)

          vm.onEstimateChange(true)
          vm.onEstimatedStdDevChange("bad")
          assertFalse(vm.canSave)

          vm.onEstimatedStdDevChange("10")
          assertTrue(vm.canSave)

          vm.onEstimateChange(false)
          assertEquals("", vm.estimatedStdDevText)

          var dismissed = false
          vm.saveAndDismiss { dismissed = true }
          advanceUntilIdle()

          assertTrue(dismissed)
          coVerify(exactly = 1) {
            groupRepo.appendItem(
                3,
                match {
                  it.sortOrder == 5 &&
                      it.substanceName == "LSD" &&
                      it.administrationRoute == AdministrationRoute.ORAL &&
                      it.dose == 100.0 &&
                      it.units == "ug-oral" &&
                      it.estimatedDoseStandardDeviation == null
                },
            )
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `custom substance uses stored units and defaults to oral route`() =
      runTest(testDispatcher) {
        coEvery { experienceRepo.getCustomSubstance("Tea") } returns
            CustomSubstance(id = 2, name = "Tea", units = "ml", description = "")
        val vm =
            AddGroupItemConfigViewModel(
                substanceRepo = substanceRepo,
                experienceRepo = experienceRepo,
                groupRepo = groupRepo,
                state =
                    SavedStateHandle(
                        mapOf(
                            "groupId" to 9,
                            "substanceName" to "Tea",
                            "isCustomSubstance" to true,
                        )
                    ),
            )
        try {
          advanceUntilIdle()
          assertEquals("ml", vm.unitsText)
          assertEquals(AdministrationRoute.ORAL, vm.administrationRoute)
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `adding item trims salt form and converts blank salt form to null`() =
      runTest(testDispatcher) {
        every { substanceRepo.getSubstance("Ketamine") } returns null
        coEvery { groupRepo.getWithItems(4) } returns
            SubstanceGroupWithItems(SubstanceGroup(id = 4, name = "K"), emptyList())

        val vm =
            AddGroupItemConfigViewModel(
                substanceRepo = substanceRepo,
                experienceRepo = experienceRepo,
                groupRepo = groupRepo,
                state =
                    SavedStateHandle(
                        mapOf(
                            "groupId" to 4,
                            "substanceName" to "Ketamine",
                            "isCustomSubstance" to false,
                        )
                    ),
            )
        try {
          advanceUntilIdle()
          vm.onDoseChange("30")
          vm.onSaltFormChange("  HCl  ")
          var dismissed = false
          vm.saveAndDismiss { dismissed = true }
          advanceUntilIdle()

          assertTrue(dismissed)
          coVerify(exactly = 1) {
            groupRepo.appendItem(
                4,
                match { it.saltForm == "HCl" && it.dose == 30.0 },
            )
          }

          vm.onSaltFormChange("   ")
          vm.saveAndDismiss {}
          advanceUntilIdle()
          coVerify(exactly = 1) {
            groupRepo.appendItem(4, match { it.saltForm == null })
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `previousSaltFormsFlow emits distinct non-blank salt forms from past ingestions`() =
      runTest(testDispatcher) {
        every { substanceRepo.getSubstance("Ketamine") } returns null
        every { experienceRepo.getSortedIngestionsFlow("Ketamine", 10) } returns
            flowOf(
                listOf(
                    EntityBuilders.ingestion(substanceName = "Ketamine").copy(saltForm = "HCl"),
                    EntityBuilders.ingestion(substanceName = "Ketamine").copy(saltForm = "  "),
                    EntityBuilders.ingestion(substanceName = "Ketamine").copy(saltForm = null),
                    EntityBuilders.ingestion(substanceName = "Ketamine").copy(saltForm = "HCl"),
                    EntityBuilders.ingestion(substanceName = "Ketamine")
                        .copy(saltForm = "Freebase"),
                )
            )
        val vm =
            AddGroupItemConfigViewModel(
                substanceRepo = substanceRepo,
                experienceRepo = experienceRepo,
                groupRepo = groupRepo,
                state =
                    SavedStateHandle(
                        mapOf(
                            "groupId" to 4,
                            "substanceName" to "Ketamine",
                            "isCustomSubstance" to false,
                        )
                    ),
            )
        try {
          backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) {
            vm.previousSaltFormsFlow.collect {}
          }
          advanceUntilIdle()
          assertEquals(listOf("HCl", "Freebase"), vm.previousSaltFormsFlow.value)
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `editing existing item hydrates fields preserves customUnitId on same route and clears on route change`() =
      runTest(testDispatcher) {
        every { substanceRepo.getSubstance("LSD") } returns lsdSubstance()
        val existingItem =
            SubstanceGroupItem(
                id = 15,
                groupId = 3,
                sortOrder = 2,
                substanceName = "LSD",
                isCustomSubstance = false,
                administrationRoute = AdministrationRoute.SUBLINGUAL,
                dose = 1.5,
                units = "tab",
                isEstimate = true,
                estimatedDoseStandardDeviation = 0.25,
                customUnitId = 42,
                saltForm = "Tartrate",
            )
        coEvery { groupRepo.getItem(15) } returns existingItem

        val vm =
            AddGroupItemConfigViewModel(
                substanceRepo = substanceRepo,
                experienceRepo = experienceRepo,
                groupRepo = groupRepo,
                state =
                    SavedStateHandle(
                        mapOf(
                            "groupId" to 3,
                            "substanceName" to "LSD",
                            "isCustomSubstance" to false,
                            "itemId" to 15,
                        )
                    ),
            )
        try {
          advanceUntilIdle()
          assertTrue(vm.isEditing)
          assertEquals(AdministrationRoute.SUBLINGUAL, vm.administrationRoute)
          assertEquals("1.5", vm.doseText)
          assertEquals("tab", vm.unitsText)
          assertTrue(vm.isEstimate)
          assertEquals("0.25", vm.estimatedStdDevText)
          assertEquals("Tartrate", vm.saltForm)
          assertTrue(vm.canSave)

          vm.onSaltFormChange("  HCl ")
          var savedCount = 0
          vm.saveAndDismiss { savedCount++ }
          advanceUntilIdle()

          assertEquals(1, savedCount)
          coVerify(exactly = 1) {
            groupRepo.updateItem(
                match {
                  it.id == 15 &&
                      it.groupId == 3 &&
                      it.sortOrder == 2 &&
                      it.customUnitId == 42 &&
                      it.saltForm == "HCl"
                }
            )
          }

          vm.onRouteChange(AdministrationRoute.ORAL)
          vm.saveAndDismiss { savedCount++ }
          advanceUntilIdle()

          assertEquals(2, savedCount)
          coVerify(exactly = 1) {
            groupRepo.updateItem(
                match {
                  it.id == 15 &&
                      it.administrationRoute == AdministrationRoute.ORAL &&
                      it.customUnitId == null
                }
            )
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `editing existing unknown dose item allows saving without entering a dose`() =
      runTest(testDispatcher) {
        every { substanceRepo.getSubstance("MDMA") } returns null
        val unknownDoseItem =
            SubstanceGroupItem(
                id = 21,
                groupId = 5,
                sortOrder = 0,
                substanceName = "MDMA",
                administrationRoute = AdministrationRoute.ORAL,
                dose = null,
                units = null,
                saltForm = null,
            )
        coEvery { groupRepo.getItem(21) } returns unknownDoseItem

        val vm =
            AddGroupItemConfigViewModel(
                substanceRepo = substanceRepo,
                experienceRepo = experienceRepo,
                groupRepo = groupRepo,
                state =
                    SavedStateHandle(
                        mapOf(
                            "groupId" to 5,
                            "substanceName" to "MDMA",
                            "isCustomSubstance" to false,
                            "itemId" to 21,
                        )
                    ),
            )
        try {
          advanceUntilIdle()
          assertEquals("", vm.doseText)
          assertTrue(vm.canSave)

          vm.onSaltFormChange("HCl")
          var dismissed = false
          vm.saveAndDismiss { dismissed = true }
          advanceUntilIdle()

          assertTrue(dismissed)
          coVerify(exactly = 1) {
            groupRepo.updateItem(match { it.id == 21 && it.dose == null && it.saltForm == "HCl" })
          }

          vm.onDoseChange("invalid")
          assertFalse(vm.canSave)
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `formatItemDose includes non-blank trimmed salt form and omits blank or null`() {
    val withSalt =
        SubstanceGroupItem(
            sortOrder = 0,
            substanceName = "MDMA",
            administrationRoute = AdministrationRoute.ORAL,
            dose = 100.0,
            units = "mg",
            saltForm = "  HCl  ",
        )
    assertEquals("Oral · 100 mg · HCl", formatItemDose(withSalt))

    val withBlankSalt = withSalt.copy(saltForm = "   ")
    assertEquals("Oral · 100 mg", formatItemDose(withBlankSalt))

    val withoutSalt = withSalt.copy(saltForm = null)
    assertEquals("Oral · 100 mg", formatItemDose(withoutSalt))
    assertNull(withoutSalt.saltForm)
  }

  @Test
  fun `re-selecting same route keeps custom units and changing units clears customUnitId`() =
      runTest(testDispatcher) {
        every { substanceRepo.getSubstance("LSD") } returns lsdSubstance()
        val existingItem =
            SubstanceGroupItem(
                id = 16,
                groupId = 3,
                sortOrder = 0,
                substanceName = "LSD",
                isCustomSubstance = false,
                administrationRoute = AdministrationRoute.SUBLINGUAL,
                dose = 1.0,
                units = "tab",
                customUnitId = 42,
            )
        coEvery { groupRepo.getItem(16) } returns existingItem

        val vm =
            AddGroupItemConfigViewModel(
                substanceRepo = substanceRepo,
                experienceRepo = experienceRepo,
                groupRepo = groupRepo,
                state =
                    SavedStateHandle(
                        mapOf(
                            "groupId" to 3,
                            "substanceName" to "LSD",
                            "isCustomSubstance" to false,
                            "itemId" to 16,
                        )
                    ),
            )
        try {
          advanceUntilIdle()
          vm.onRouteChange(AdministrationRoute.SUBLINGUAL)
          assertEquals("tab", vm.unitsText)

          vm.onUnitsChange("ug")
          vm.saveAndDismiss {}
          advanceUntilIdle()

          coVerify(exactly = 1) {
            groupRepo.updateItem(
                match { it.id == 16 && it.units == "ug" && it.customUnitId == null }
            )
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
