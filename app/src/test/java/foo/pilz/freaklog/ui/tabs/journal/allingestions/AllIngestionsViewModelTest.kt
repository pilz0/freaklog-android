package foo.pilz.freaklog.ui.tabs.journal.allingestions

import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.webhook.IngestionWebhookSender
import foo.pilz.freaklog.testing.EntityBuilders
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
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
class AllIngestionsViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val experienceRepository = mockk<ExperienceRepository>()
  private val webhookSender = mockk<IngestionWebhookSender>()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    coEvery { webhookSender.deleteWithMessages(any()) } returns Unit
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `groups ingestions by date descending filters by query toggles relative time and deletes`() =
      runTest(testDispatcher) {
        val day1Morning =
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(
                    id = 1,
                    substanceName = "Caffeine",
                    time = Instant.parse("2026-04-01T08:00:00Z"),
                ),
                SubstanceCompanion("Caffeine", AdaptiveColor.GREEN),
                null,
            )
        val day1Evening =
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(
                    id = 2,
                    substanceName = "LSD",
                    time = Instant.parse("2026-04-01T20:00:00Z"),
                ),
                null,
                null,
            )
        val day2Noon =
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(
                    id = 3,
                    substanceName = "Caffeine",
                    time = Instant.parse("2026-04-02T12:00:00Z"),
                ),
                null,
                null,
            )
        every { experienceRepository.getSortedIngestionsWithSubstanceCompanionsFlow(500) } returns
            flowOf(listOf(day1Morning, day1Evening, day2Noon))

        val vm = AllIngestionsViewModel(experienceRepository, webhookSender)
        try {
          val sections =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) { vm.ingestionSectionsFlow.first { it != null } }
              }
          assertEquals(2, sections?.size)
          assertEquals(LocalDate.of(2026, 4, 2), sections?.get(0)?.date)
          assertEquals(LocalDate.of(2026, 4, 1), sections?.get(1)?.date)
          // Within the same day, evening appears before morning.
          assertEquals(listOf(2, 1), sections?.get(1)?.ingestions?.map { it.ingestion.id })

          vm.setSearchText("caff")
          val filtered =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                  vm.ingestionSectionsFlow.first { list ->
                    list != null && list.sumOf { it.ingestions.size } == 2
                  }
                }
              }
          assertEquals(2, filtered?.size)

          vm.setIsTimeRelative(true)
          assertTrue(vm.isTimeRelative.value)

          vm.deleteIngestion(day1Morning.ingestion)
          advanceUntilIdle()
          coVerify(exactly = 1) { webhookSender.deleteWithMessages(day1Morning.ingestion) }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `filters ingestions by notes consumer name and custom unit name`() =
      runTest(testDispatcher) {
        val withNote =
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(
                    id = 1,
                    substanceName = "Matcha",
                    time = Instant.parse("2026-04-01T08:00:00Z"),
                    notes = "ceremonial grade",
                    consumerName = "Sam",
                ),
                null,
                foo.pilz.freaklog.data.room.experiences.entities.CustomUnit(
                    id = 5,
                    substanceName = "Matcha",
                    name = "Bamboo scoop",
                    administrationRoute =
                        foo.pilz.freaklog.data.substances.AdministrationRoute.ORAL,
                    dose = 2.0,
                    estimatedDoseStandardDeviation = null,
                    isEstimate = false,
                    isArchived = false,
                    unit = "scoop",
                    originalUnit = "g",
                    note = "",
                ),
            )
        val plain =
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(
                    id = 2,
                    substanceName = "Water",
                    time = Instant.parse("2026-04-01T09:00:00Z"),
                ),
                null,
                null,
            )
        every { experienceRepository.getSortedIngestionsWithSubstanceCompanionsFlow(500) } returns
            flowOf(listOf(withNote, plain))

        val vm = AllIngestionsViewModel(experienceRepository, webhookSender)
        try {
          suspend fun idsFor(query: String): List<Int> {
            vm.setSearchText(query)
            return withContext(Dispatchers.Default) {
              withTimeout(5_000) {
                vm.ingestionSectionsFlow
                    .first { list -> list != null && list.sumOf { it.ingestions.size } == 1 }
                    .orEmpty()
                    .flatMap { section -> section.ingestions.map { it.ingestion.id } }
              }
            }
          }

          assertEquals(listOf(1), idsFor("ceremonial"))
          assertEquals(listOf(1), idsFor("sam"))
          assertEquals(listOf(1), idsFor("bamboo"))
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
