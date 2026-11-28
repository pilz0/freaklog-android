package foo.pilz.freaklog.ui.tabs.journal.experience.notification

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.MainActivity
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceProfiles
import foo.pilz.freaklog.data.room.experiences.ExperienceDao
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanion
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class TimelineNotificationRendererTest {

  private val scope = TestScope(UnconfinedTestDispatcher() + SupervisorJob())

  @After
  fun tearDown() {
    scope.cancel()
  }

  private fun createRenderer(
      lockEnabled: Boolean = false
  ): Triple<TimelineNotificationRenderer, ExperienceRepository, SubstanceRepository> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val experienceRepo = mockk<ExperienceRepository>()
    val substanceRepo = mockk<SubstanceRepository>()
    val prefs = mockk<UserPreferences>()
    val dao = mockk<ExperienceDao>()
    every { dao.getAllCustomSubstancesWithEverythingFlow() } returns flowOf(emptyList())
    every { prefs.isLockEnabledFlow } returns MutableStateFlow(lockEnabled)
    every { prefs.useIntranasalForRectalFlow } returns flowOf(false)
    every { prefs.areSubstanceHeightsIndependentFlow } returns flowOf(false)
    every { substanceRepo.getSubstance(any()) } returns null
    return Triple(
        TimelineNotificationRenderer(
            context = context,
            experienceRepo = experienceRepo,
            substanceRepo = substanceRepo,
            userPreferences = prefs,
            customProfiles = CustomSubstanceProfiles(dao, scope),
        ),
        experienceRepo,
        substanceRepo,
    )
  }

  @Test
  fun `render returns null when app lock is enabled or only guest ingestions exist`() = runTest {
    val (lockedRenderer, _, _) = createRenderer(lockEnabled = true)
    assertNull(lockedRenderer.render(TimelineNotificationService.GLOBAL_TIMELINE_ID))

    val (renderer, repo, _) = createRenderer(lockEnabled = false)
    coEvery { repo.getIngestionsWithCompanions(9) } returns
        listOf(
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(experienceId = 9, consumerName = "Guest"),
                SubstanceCompanion("Caffeine", AdaptiveColor.BLUE),
                null,
            )
        )
    assertNull(renderer.render(9))
  }

  @Test
  fun `render builds global and per-experience notifications plus open intents`() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val (renderer, repo, _) = createRenderer(lockEnabled = false)
    val recent = Instant.now().minusSeconds(1200)
    val own =
        EntityBuilders.ingestion(
            id = 1,
            substanceName = "Caffeine",
            dose = 100.0,
            units = "mg",
            time = recent,
            experienceId = 14,
        )
    val companion = SubstanceCompanion("Caffeine", AdaptiveColor.GREEN)
    coEvery { repo.getIngestionsWithCompanions(any(), any()) } returns
        listOf(IngestionWithCompanion(own, companion))
    coEvery { repo.getIngestionsWithCompanions(14) } returns
        listOf(IngestionWithCompanionAndCustomUnit(own, companion, null))
    coEvery { repo.getExperience(14) } returns
        EntityBuilders.experience(id = 14, title = "Morning Focus")

    val globalResult = renderer.render(TimelineNotificationService.GLOBAL_TIMELINE_ID)
    assertNotNull(globalResult)
    assertTrue(globalResult!!.nextUpdateIntervalMs > 0L)

    val expResult = renderer.render(14)
    assertNotNull(expResult)
    assertTrue(expResult!!.nextUpdateIntervalMs > 0L)

    val globalIntent =
        TimelineNotificationRenderer.buildOpenIntent(
            context,
            TimelineNotificationService.GLOBAL_TIMELINE_ID,
        )
    assertEquals("${context.packageName}${MainActivity.ACTION_JOURNAL_SCREEN}", globalIntent.action)
    val expIntent = TimelineNotificationRenderer.buildOpenIntent(context, 14)
    assertEquals(
        "${context.packageName}${MainActivity.ACTION_OPEN_EXPERIENCE}",
        expIntent.action,
    )
    assertEquals(14, expIntent.getIntExtra("experienceId", -1))
  }
}
