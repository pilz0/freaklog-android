package foo.pilz.freaklog.ui.tabs.search.custom

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceRepository
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.experiences.relations.CustomSubstanceWithEverything
import foo.pilz.freaklog.data.substances.classes.IngestionCategory
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class EditCustomSubstanceViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val customRepo = mockk<CustomSubstanceRepository>()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    coEvery { experienceRepo.update(any<CustomSubstance>()) } returns Unit
    coEvery { experienceRepo.delete(any<CustomSubstance>()) } returns Unit
    coEvery { experienceRepo.upsert(any<SubstanceCompanion>()) } returns Unit
    coEvery { customRepo.setAllRoaDoseUnits(any(), any()) } returns Unit
    every { experienceRepo.getSortedIngestionsFlow(any(), any()) } returns
        kotlinx.coroutines.flow.flowOf(emptyList())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun createViewModel(externalScope: CoroutineScope) =
      EditCustomSubstanceViewModel(
          experienceRepo = experienceRepo,
          customRepo = customRepo,
          state = SavedStateHandle(mapOf("customSubstanceId" to 4)),
          healthConnectIngestionSync = mockk(relaxed = true),
          externalScope = externalScope,
      )

  @Test
  fun `hydrates once falls back to description and persists rename units summary and category`() =
      runTest(testDispatcher) {
        val initial =
            CustomSubstance(id = 4, name = "Old", units = "mg", description = "legacy text")
        val flow =
            MutableStateFlow<CustomSubstanceWithEverything?>(CustomSubstanceWithEverything(initial))
        var stored = initial
        every { customRepo.getWithEverythingFlow(4) } returns flow
        coEvery { customRepo.getWithEverything(4) } answers
            {
              CustomSubstanceWithEverything(stored)
            }
        coEvery { experienceRepo.update(any<CustomSubstance>()) } answers
            {
              stored = firstArg()
            }
        coEvery { experienceRepo.getSubstanceCompanion("Old") } returns null
        coEvery { experienceRepo.getSubstanceCompanion("NewFree") } returns
            SubstanceCompanion("NewFree", AdaptiveColor.BLUE)
        coEvery { customRepo.renameCustom("Old", "Taken") } returns false
        coEvery { customRepo.renameCustom("Old", "NewFree") } answers
            {
              stored = stored.copy(name = "NewFree")
              true
            }

        val vm = createViewModel(externalScope = this)
        try {
          advanceUntilIdle()
          assertEquals("Old", vm.nameFlow.value)
          assertEquals("mg", vm.unitsFlow.value)
          assertEquals("legacy text", vm.summaryFlow.value)

          // Second DB emission should not clobber in-progress user edits.
          vm.onSummaryChange("edited")
          flow.value = CustomSubstanceWithEverything(initial.copy(summary = "db value"))
          advanceUntilIdle()
          assertEquals("edited", vm.summaryFlow.value)

          // Collision keeps current name.
          vm.onNameChange("Taken")
          vm.commitName()
          advanceUntilIdle()
          assertEquals("Old", stored.name)
          coVerify {
            experienceRepo.update(
                match<CustomSubstance> { it.name == "Old" && it.description == "" }
            )
          }

          // Free name renames + units update propagates + blank summary stores null.
          vm.onNameChange("NewFree")
          vm.commitName()
          advanceUntilIdle()
          vm.onUnitsChange("g")
          advanceUntilIdle()
          vm.onSummaryChange("   ")
          vm.onCategoryChange(IngestionCategory.MEDICINAL)
          advanceUntilIdle()

          coVerify(exactly = 1) { customRepo.renameCustom("Old", "NewFree") }
          coVerify(exactly = 1) { customRepo.setAllRoaDoseUnits(4, "g") }
          coVerify {
            experienceRepo.update(
                match<CustomSubstance> {
                  it.name == "NewFree" && it.units == "g" && it.summary == null
                }
            )
          }
          coVerify(exactly = 1) {
            experienceRepo.upsert(
                match<SubstanceCompanion> {
                  it.substanceName == "NewFree" && it.defaultCategory == IngestionCategory.MEDICINAL
                }
            )
          }

          var deletedDone = false
          vm.deleteCustomSubstance { deletedDone = true }
          advanceUntilIdle()
          assertTrue(deletedDone)
          coVerify(exactly = 1) {
            experienceRepo.delete(match<CustomSubstance> { it.id == 4 && it.name == "NewFree" })
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
