package foo.pilz.freaklog.ui.tabs.journal.addingestion.interactions

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.substances.classes.InteractionType
import foo.pilz.freaklog.data.substances.classes.Interactions
import foo.pilz.freaklog.data.substances.classes.Substance
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.tabs.settings.combinations.CombinationSettingsStorage
import foo.pilz.freaklog.ui.utils.JUST_NOW_TEXT
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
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
class CheckInteractionsViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val substanceRepo = mockk<SubstanceRepository>()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val combinationStorage = mockk<CombinationSettingsStorage>()
  private val interactionChecker = mockk<InteractionChecker>()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    every { combinationStorage.enabledInteractionsFlow } returns flowOf(emptySet())
    every { interactionChecker.getInteractionBetween(any(), any()) } returns null
    coEvery { experienceRepo.getLatestIngestionOfEverySubstanceSinceDate(any()) } returns
        emptyList()
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun substance(
      name: String,
      dangerous: List<String> = emptyList(),
      unsafe: List<String> = emptyList(),
      uncertain: List<String> = emptyList(),
  ) =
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
          interactions = Interactions(dangerous, unsafe, uncertain),
          roas = emptyList(),
      )

  private fun createVm(name: String) =
      CheckInteractionsViewModel(
          substanceRepo = substanceRepo,
          experienceRepo = experienceRepo,
          combinationSettingsStorage = combinationStorage,
          interactionChecker = interactionChecker,
          state = SavedStateHandle(mapOf("substanceName" to name)),
      )

  @Test
  fun `no recent or extra interactions leaves alert hidden`() =
      runTest(testDispatcher) {
        every { substanceRepo.getSubstance("LSD") } returns substance("LSD")
        val vm = createVm("LSD")
        try {
          advanceUntilIdle()
          assertFalse(vm.isSearchingForInteractions)
          assertFalse(vm.isShowingAlert)
          assertNull(vm.alertInteractionType)
          assertEquals("", vm.alertText)
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `recent ingestions pick highest severity and sort descending by time`() =
      runTest(testDispatcher) {
        val older = Instant.now().minusSeconds(7200)
        val newer = Instant.now().minusSeconds(600)
        val ingUncertain =
            EntityBuilders.ingestion(id = 1, substanceName = "Cannabis", time = newer)
        val ingDangerousOlder =
            EntityBuilders.ingestion(id = 2, substanceName = "Tramadol", time = older)
        val ingDangerousNewer =
            EntityBuilders.ingestion(id = 3, substanceName = "Lithium", time = newer)
        every { substanceRepo.getSubstance("MDMA") } returns
            substance("MDMA", dangerous = listOf("MAOI"))
        coEvery { experienceRepo.getLatestIngestionOfEverySubstanceSinceDate(any()) } returns
            listOf(ingDangerousOlder, ingUncertain, ingDangerousNewer)
        every { interactionChecker.getInteractionBetween("MDMA", "Cannabis") } returns
            Interaction("MDMA", "Cannabis", InteractionType.UNCERTAIN)
        every { interactionChecker.getInteractionBetween("MDMA", "Tramadol") } returns
            Interaction("MDMA", "Tramadol", InteractionType.DANGEROUS)
        every { interactionChecker.getInteractionBetween("MDMA", "Lithium") } returns
            Interaction("MDMA", "Lithium", InteractionType.DANGEROUS)

        val vm = createVm("MDMA")
        try {
          advanceUntilIdle()
          assertTrue(vm.isShowingAlert)
          assertEquals(InteractionType.DANGEROUS, vm.alertInteractionType)
          val lines = vm.alertText.lines()
          assertEquals(3, lines.size)
          assertTrue(lines[0].contains("Lithium"))
          assertTrue(lines[1].contains("Tramadol"))
          assertTrue(lines[2].contains("Cannabis"))
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `enabled combination settings extras trigger alert and deduplicate messages`() =
      runTest(testDispatcher) {
        every { substanceRepo.getSubstance("Ketamine") } returns
            substance(
                "Ketamine",
                unsafe = listOf("Alcohol", "Opioids"),
                uncertain = listOf("Caffeine"),
            )
        every { combinationStorage.enabledInteractionsFlow } returns
            flowOf(setOf("Alcohol", "Caffeine"))

        val vm = createVm("Ketamine")
        try {
          advanceUntilIdle()
          assertTrue(vm.isShowingAlert)
          assertEquals(InteractionType.UNSAFE, vm.alertInteractionType)
          assertTrue(vm.alertText.contains("Unsafe interaction with Alcohol."))
          assertTrue(vm.alertText.contains("Uncertain interaction with Caffeine."))
          assertFalse(vm.alertText.contains("Opioids"))
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `getTimeAgoText formats just now without ago suffix`() {
    val t = Instant.parse("2026-01-01T12:00:00Z")
    assertEquals(JUST_NOW_TEXT, getTimeAgoText(t, t))
    assertEquals("0 minutes ago", getTimeAgoText(t, t.plusSeconds(10)))
    assertEquals("120 minutes ago", getTimeAgoText(t, t.plusSeconds(7200)))
    assertEquals("4 hours ago", getTimeAgoText(t, t.plusSeconds(14400)))
  }
}
