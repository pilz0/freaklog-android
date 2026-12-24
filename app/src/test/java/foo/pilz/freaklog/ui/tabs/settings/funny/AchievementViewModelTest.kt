package foo.pilz.freaklog.ui.tabs.settings.funny

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.data.room.experiences.CustomRecipeRepository
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.relations.ExperienceWithIngestionsTimedNotesAndRatings
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.tabs.journal.addingestion.interactions.InteractionChecker
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class AchievementViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val substanceRepo = mockk<SubstanceRepository>()
  private val customRecipeRepo = mockk<CustomRecipeRepository>()
  private val achievementPreferences = mockk<AchievementPreferences>()
  private val interactionChecker = mockk<InteractionChecker>()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    clearAchievementCacheForTest()
    every { substanceRepo.getSubstance(any()) } returns null
    every { interactionChecker.getInteractionsAmong(any()) } returns emptyList()
    every { experienceRepo.getAllCustomUnitsFlow() } returns flowOf(emptyList())
    every { customRecipeRepo.getActiveRecipesFlow() } returns flowOf(emptyList())
    every { experienceRepo.getIntakeLimitsFlow() } returns flowOf(emptyList())
    every { experienceRepo.getSortedIngestionsWithSubstanceCompanionsFlow() } returns
        flowOf(emptyList())
    every { achievementPreferences.seenIdsFlow } returns flowOf(setOf("first_step"))
    coEvery { achievementPreferences.markSeen(any()) } returns Unit
  }

  @After
  fun tearDown() {
    clearAchievementCacheForTest()
    Dispatchers.resetMain()
  }

  @Test
  fun `loads real achievements evaluates unlocks and marks unlocked as seen`() =
      runTest(testDispatcher) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val exp = EntityBuilders.experience(id = 1, title = "First")
        val ing = EntityBuilders.ingestion(id = 1, substanceName = "Caffeine", experienceId = 1)
        every { experienceRepo.getAllExperiencesWithIngestionsTimedNotesAndRatingsFlow() } returns
            flowOf(
                listOf(
                    ExperienceWithIngestionsTimedNotesAndRatings(
                        experience = exp,
                        ingestions = listOf(ing),
                        timedNotes = emptyList(),
                        ratings = emptyList(),
                    )
                )
            )

        val vm =
            AchievementViewModel(
                experienceRepo = experienceRepo,
                substanceRepo = substanceRepo,
                customRecipeRepository = customRecipeRepo,
                achievementPreferences = achievementPreferences,
                interactionChecker = interactionChecker,
                context = context,
            )
        try {
          val evaluated =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) { vm.achievementsFlow.first { it != null } }
              }
          val list = requireNotNull(evaluated)
          assertTrue(list.isNotEmpty())
          val unlockedIds = list.filter { it.unlocked }.map { it.def.id }.toSet()
          assertTrue(unlockedIds.isNotEmpty())
          assertFalse(vm.seenIdsFlow.first { it.isNotEmpty() }.isEmpty())

          vm.markAllUnlockedAsSeen()
          advanceUntilIdle()
          coVerify(exactly = 1) { achievementPreferences.markSeen(unlockedIds) }
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
