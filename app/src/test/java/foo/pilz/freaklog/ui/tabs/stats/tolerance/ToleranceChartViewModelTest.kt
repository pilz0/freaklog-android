package foo.pilz.freaklog.ui.tabs.stats.tolerance

import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceProfiles
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.substances.classes.Substance
import foo.pilz.freaklog.data.substances.classes.Tolerance
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.testing.EntityBuilders
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ToleranceChartViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val substanceRepo = mockk<SubstanceRepository>()
  private val customProfiles = mockk<CustomSubstanceProfiles>()
  private val now = Instant.now()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    every { customProfiles.byNameFlow } returns MutableStateFlow(emptyMap())
    every { substanceRepo.getSubstance(any()) } returns null
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun substance(name: String, half: String?, zero: String?) =
      Substance(
          name = name,
          commonNames = emptyList(),
          url = "",
          isApproved = true,
          tolerance = Tolerance(full = null, half = half, zero = zero),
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
          roas = emptyList(),
      )

  @Test
  fun `filters by sinceDate sorts chart windows and tracks substances without windows`() =
      runTest(testDispatcher) {
        val recentL = now.minusSeconds(3600)
        val recentA = now.minusSeconds(7200)
        val oldTime = now.minusSeconds(86_400L * 120)
        val lsdComp = SubstanceCompanion("Psilocybin", AdaptiveColor.PURPLE)
        val alcComp = SubstanceCompanion("Alcohol", AdaptiveColor.BLUE)

        every { substanceRepo.getSubstance("Psilocybin") } returns
            substance("Psilocybin", "3 days", "7 days")
        every { substanceRepo.getSubstance("Alcohol") } returns
            substance("Alcohol", "2 days", "5 days")
        every { substanceRepo.getSubstance("Caffeine") } returns substance("Caffeine", null, null)

        every { experienceRepo.getSortedIngestionsWithSubstanceCompanionsFlow(1000) } returns
            flowOf(
                listOf(
                    IngestionWithCompanionAndCustomUnit(
                        EntityBuilders.ingestion(1, "Psilocybin", recentL),
                        lsdComp,
                        null,
                    ),
                    IngestionWithCompanionAndCustomUnit(
                        EntityBuilders.ingestion(2, "Alcohol", recentA),
                        alcComp,
                        null,
                    ),
                    IngestionWithCompanionAndCustomUnit(
                        EntityBuilders.ingestion(3, "Caffeine", recentL),
                        null,
                        null,
                    ),
                    IngestionWithCompanionAndCustomUnit(
                        EntityBuilders.ingestion(4, "MDMA", oldTime),
                        null,
                        null,
                    ),
                )
            )
        every { experienceRepo.getAllSubstanceCompanionsFlow() } returns
            flowOf(listOf(lsdComp, alcComp))

        val vm = ToleranceChartViewModel(experienceRepo, substanceRepo, customProfiles)
        try {
          val data =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                  vm.toleranceDataFlow.first { it.numberOfSubstancesInChart == 2 }
                }
              }
          assertEquals(
              listOf("Alcohol", "Psilocybin"),
              data.toleranceWindows.map { it.substanceName }.distinct(),
          )
          assertEquals(listOf("Caffeine"), data.substancesInIngestionsButNotChart)

          vm.setIsTimeRelative(true)
          assertTrue(vm.isTimeRelative.value)

          // Narrow window so only Psilocybin (1h ago) stays after cutoff.
          vm.setSinceDate(now.minusSeconds(5400))
          val narrowed =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                  vm.toleranceDataFlow.first { it.numberOfSubstancesInChart == 1 }
                }
              }
          assertEquals(
              listOf("Psilocybin"),
              narrowed.toleranceWindows.map { it.substanceName }.distinct(),
          )
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
