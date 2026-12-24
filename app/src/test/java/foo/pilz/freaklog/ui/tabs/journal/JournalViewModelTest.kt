package foo.pilz.freaklog.ui.tabs.journal

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasSize
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.relations.ExperienceWithIngestionsCompanionsAndRatings
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.substances.repositories.SearchRepository
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.tabs.settings.funny.UltraFunSkinController
import foo.pilz.freaklog.ui.tabs.settings.funny.UltraFunSkinEligibility
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel as cancelScope
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class JournalViewModelTest {

  private val testDispatcher = UnconfinedTestDispatcher()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val searchRepo = mockk<SearchRepository>()
  private val dataStore = mockk<DataStore<Preferences>>()
  private val userPreferences = mockk<UserPreferences>()
  private val skinEligibility = mockk<UltraFunSkinEligibility>()
  private val skinController = UltraFunSkinController()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    every { userPreferences.aiAssistantEnabledFlow } returns flowOf(false)
    every { skinEligibility.eligibleFlow } returns flowOf(false)
    every { searchRepo.getMatchingSubstances(any(), any(), any()) } returns emptyList()
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `experiences flow filters favorites and handles null companions`() = runBlocking {
    val exp1 =
        ExperienceWithIngestionsCompanionsAndRatings(
            experience = EntityBuilders.experience(id = 1, title = "First", isFavorite = false),
            ingestionsWithCompanions =
                listOf(
                    IngestionWithCompanionAndCustomUnit(
                        ingestion =
                            EntityBuilders.ingestion(
                                id = 1,
                                experienceId = 1,
                                substanceName = "Custom Sub",
                            ),
                        substanceCompanion = null,
                        customUnit = null,
                    )
                ),
            ratings = emptyList(),
        )
    val exp2 =
        ExperienceWithIngestionsCompanionsAndRatings(
            experience = EntityBuilders.experience(id = 2, title = "Second", isFavorite = true),
            ingestionsWithCompanions = emptyList(),
            ratings = emptyList(),
        )

    every { experienceRepo.getSortedExperienceWithIngestionsCompanionsAndRatingsFlow() } returns
        flowOf(listOf(exp1, exp2))
    every { experienceRepo.getCustomSubstancesFlow() } returns flowOf(emptyList())
    every { experienceRepo.getAllTimedNotesFlow() } returns flowOf(emptyList())

    val viewModel =
        JournalViewModel(
            experienceRepo = experienceRepo,
            searchRepository = searchRepo,
            dataStore = dataStore,
            userPreferences = userPreferences,
            skinEligibility = skinEligibility,
            skinController = skinController,
        )

    val collectJob =
        launch(start = CoroutineStart.UNDISPATCHED) {
          viewModel.experiences.collect()
        }

    val initialExperiences =
        withTimeout(5000) {
          viewModel.experiences.first { it?.size == 2 }
        }
    assertThat(initialExperiences.orEmpty()).hasSize(2)

    viewModel.onChangeFavorite(true)
    val favorites =
        withTimeout(5000) {
          viewModel.experiences.first {
            it?.map { experience -> experience.experience.id } == listOf(2)
          }
        }
    assertThat(favorites.orEmpty().map { it.experience.id }).containsExactly(2)

    viewModel.onChangeFavorite(false)
    viewModel.search("Fir")
    viewModel.search("Firs")
    viewModel.search("First")
    val searchResults =
        withTimeout(5000) {
          viewModel.experiences.first {
            it?.map { experience -> experience.experience.id } == listOf(1)
          }
        }
    assertThat(searchResults.orEmpty().map { it.experience.id }).containsExactly(1)
    verify(exactly = 0) { searchRepo.getMatchingSubstances("Fir", any(), any()) }
    verify(exactly = 0) { searchRepo.getMatchingSubstances("Firs", any(), any()) }
    verify(exactly = 1) { searchRepo.getMatchingSubstances("First", any(), any()) }

    collectJob.cancel()
    viewModel.viewModelScope.cancelScope()
  }

  private fun searchFixtureExperiences(): List<ExperienceWithIngestionsCompanionsAndRatings> {
    val locExp =
        ExperienceWithIngestionsCompanionsAndRatings(
            experience =
                EntityBuilders.experience(id = 1, title = "Day 1")
                    .copy(
                        location =
                            foo.pilz.freaklog.data.room.experiences.entities.Location(
                                name = "Berlin Loft",
                                latitude = null,
                                longitude = null,
                            )
                    ),
            ingestionsWithCompanions = emptyList(),
            ratings = emptyList(),
        )
    val noteExp =
        ExperienceWithIngestionsCompanionsAndRatings(
            experience = EntityBuilders.experience(id = 2, title = "Day 2"),
            ingestionsWithCompanions =
                listOf(
                    IngestionWithCompanionAndCustomUnit(
                        ingestion =
                            EntityBuilders.ingestion(
                                id = 20,
                                experienceId = 2,
                                substanceName = "Tea",
                                notes = "jasmine aroma",
                            ),
                        substanceCompanion = null,
                        customUnit =
                            foo.pilz.freaklog.data.room.experiences.entities.CustomUnit(
                                id = 9,
                                substanceName = "Tea",
                                name = "Gaiwan cup",
                                administrationRoute =
                                    foo.pilz.freaklog.data.substances.AdministrationRoute.ORAL,
                                dose = 5.0,
                                estimatedDoseStandardDeviation = null,
                                isEstimate = false,
                                isArchived = false,
                                unit = "cup",
                                originalUnit = "g",
                                note = "",
                            ),
                    )
                ),
            ratings = emptyList(),
        )
    val timedNoteExp =
        ExperienceWithIngestionsCompanionsAndRatings(
            experience = EntityBuilders.experience(id = 3, title = "Day 3"),
            ingestionsWithCompanions = emptyList(),
            ratings = emptyList(),
        )
    return listOf(locExp, noteExp, timedNoteExp)
  }

  @Test
  fun `experiences flow matches location timed notes ingestion notes and custom unit name`() =
      runBlocking {
        val timedNote =
            foo.pilz.freaklog.data.room.experiences.entities.TimedNote(
                id = 1,
                time = java.time.Instant.EPOCH,
                note = "sunset reflection",
                color = foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor.BLUE,
                experienceId = 3,
                isPartOfTimeline = true,
            )

        every { experienceRepo.getSortedExperienceWithIngestionsCompanionsAndRatingsFlow() } returns
            flowOf(searchFixtureExperiences())
        every { experienceRepo.getCustomSubstancesFlow() } returns flowOf(emptyList())
        every { experienceRepo.getAllTimedNotesFlow() } returns flowOf(listOf(timedNote))

        val viewModel =
            JournalViewModel(
                experienceRepo = experienceRepo,
                searchRepository = searchRepo,
                dataStore = dataStore,
                userPreferences = userPreferences,
                skinEligibility = skinEligibility,
                skinController = skinController,
            )
        val collectJob =
            launch(start = CoroutineStart.UNDISPATCHED) { viewModel.experiences.collect() }

        try {
          withTimeout(5000) { viewModel.experiences.first { it?.size == 3 } }

          suspend fun idsFor(query: String, expected: List<Int>): List<Int> {
            viewModel.search(query)
            return withTimeout(5000) {
              viewModel.experiences
                  .first { list -> list?.map { it.experience.id } == expected }
                  .orEmpty()
                  .map { it.experience.id }
            }
          }

          assertThat(idsFor("berlin", listOf(1))).containsExactly(1)
          assertThat(idsFor("jasmine", listOf(2))).containsExactly(2)
          assertThat(idsFor("sunset", listOf(3))).containsExactly(3)
          assertThat(idsFor("gaiwan", listOf(2))).containsExactly(2)
        } finally {
          collectJob.cancel()
          viewModel.viewModelScope.cancelScope()
        }
      }
}
