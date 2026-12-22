package foo.pilz.freaklog.data.ai

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import foo.pilz.freaklog.data.ai.anodyne.AiAnodyneTools
import foo.pilz.freaklog.data.ai.provider.AiToolSpec
import foo.pilz.freaklog.data.ai.vitals.AiVitalsTools
import foo.pilz.freaklog.data.ai.web.AiWebTools
import foo.pilz.freaklog.data.room.experiences.ExperienceDao
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.CustomUnit
import foo.pilz.freaklog.data.room.experiences.entities.IntakeLimit
import foo.pilz.freaklog.data.room.experiences.entities.IntakeLimitType
import foo.pilz.freaklog.data.room.experiences.entities.Location
import foo.pilz.freaklog.data.room.experiences.entities.StomachFullness
import foo.pilz.freaklog.data.room.experiences.entities.TimedNote
import foo.pilz.freaklog.data.room.experiences.relations.ExperienceWithIngestionsTimedNotesAndRatings
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.tabs.settings.lock.BiometricAuthManager
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiToolsTest {

  private val experienceDao = mockk<ExperienceDao>()
  private val substanceTools =
      mockk<AiSubstanceTools> {
        every { specs } returns emptyList()
        coEvery { execute(any(), any()) } returns null
      }
  private val anodyneTools =
      mockk<AiAnodyneTools> {
        coEvery { isEnabled() } returns false
        every { specs } returns emptyList()
        coEvery { execute(any(), any()) } returns null
      }
  private val webTools =
      mockk<AiWebTools> {
        coEvery { isEnabled() } returns false
        every { specs } returns
            listOf(
                AiToolSpec("web_search", "Search web", JSONObject()),
                AiToolSpec("fetch_webpage", "Fetch webpage", JSONObject()),
            )
        coEvery { execute(any(), any()) } returns null
      }
  private val vitalsTools =
      mockk<AiVitalsTools> {
        coEvery { isEnabled() } returns false
        every { specs } returns listOf(AiToolSpec("get_vitals", "Read vitals", JSONObject()))
        coEvery { execute(any(), any()) } returns null
      }
  private val locked = MutableStateFlow(false)
  private val auth = mockk<BiometricAuthManager> { every { shouldLock } returns locked }
  private val aiTools =
      AiTools(experienceDao, substanceTools, anodyneTools, webTools, vitalsTools, auth)

  @Test
  fun executeUnknownToolReturnsErrorStatus() = runTest {
    val result = aiTools.execute("non_existent_tool", emptyMap())
    assertThat(result.getString("status")).isEqualTo("error")
    assertThat(result.getString("message")).isEqualTo("Unknown tool 'non_existent_tool'.")
  }

  @Test
  fun executeListRecentExperiencesCoercesLimitAndReturnsArray() = runTest {
    val mockExp =
        EntityBuilders.experience(
            id = 1,
            title = "Test Trip",
            sortDate = Instant.ofEpochMilli(1700000000000L),
            text = "Notes",
        )
    val mockRow =
        ExperienceWithIngestionsTimedNotesAndRatings(
            experience = mockExp,
            ingestions = emptyList(),
            timedNotes = emptyList(),
            ratings = emptyList(),
        )
    coEvery {
      experienceDao.getRecentExperiencesWithIngestionsTimedNotesAndRatingsSorted(5)
    } returns listOf(mockRow)

    val result = aiTools.execute("list_recent_experiences", mapOf("limit" to 5))
    assertThat(result.getString("status")).isEqualTo("success")
    val experiences = result.getJSONArray("experiences")
    assertThat(experiences.length()).isEqualTo(1)
    assertThat(experiences.getJSONObject(0).getString("title")).isEqualTo("Test Trip")
  }

  @Test
  fun executeGetExperienceDetailsReturnsErrorWhenMissing() = runTest {
    coEvery {
      experienceDao.getExperienceWithIngestionsCompanionsAndRatings(999)
    } returns null

    val result = aiTools.execute("get_experience_details", mapOf("experience_id" to 999))
    assertThat(result.getString("status")).isEqualTo("error")
    assertThat(result.getString("message")).isEqualTo("No experience found with id 999.")
  }

  @Test
  fun executeSearchExperiencesRequiresQuery() = runTest {
    val result = aiTools.execute("search_experiences", mapOf("query" to "  "))
    assertThat(result.getString("status")).isEqualTo("error")
    assertThat(result.getString("message")).isEqualTo("Parameter 'query' is required.")
  }

  @Test
  fun executeSearchExperiencesBySubstanceRequiresSubstance() = runTest {
    val result = aiTools.execute("search_experiences_by_substance", mapOf("substance" to ""))
    assertThat(result.getString("status")).isEqualTo("error")
    assertThat(result.getString("message")).isEqualTo("Parameter 'substance' is required.")
  }

  @Test
  fun executeGetRecentIngestionsReturnsEmptyListWhenNoData() = runTest {
    coEvery {
      experienceDao.getIngestionsSince(any<Instant>(), any<Int>())
    } returns emptyList()

    val result = aiTools.execute("get_recent_ingestions", mapOf("days_back" to 7))
    assertThat(result.getString("status")).isEqualTo("success")
    assertThat(result.getInt("days_back")).isEqualTo(7)
    assertThat(result.getInt("count")).isEqualTo(0)
  }

  @Test
  fun executeGetSubstanceUsageStatsGroupsCorrectly() = runTest {
    val now = Instant.now()
    val mockIngestions =
        listOf(
            EntityBuilders.ingestion(
                id = 1,
                experienceId = 1,
                substanceName = "Caffeine",
                time = now,
                administrationRoute = AdministrationRoute.ORAL,
                dose = 100.0,
                units = "mg",
            ),
            EntityBuilders.ingestion(
                id = 2,
                experienceId = 2,
                substanceName = "Caffeine",
                time = now.minusSeconds(3600),
                administrationRoute = AdministrationRoute.ORAL,
                dose = 50.0,
                units = "mg",
            ),
        )
    coEvery {
      experienceDao.getIngestionsSince(any<Instant>(), 10000)
    } returns mockIngestions

    val result = aiTools.execute("get_substance_usage_stats", mapOf("days_back" to 30))
    assertThat(result.getString("status")).isEqualTo("success")
    assertThat(result.getInt("total_ingestions")).isEqualTo(2)
    val substances = result.getJSONArray("substances")
    assertThat(substances.length()).isEqualTo(1)
    assertThat(substances.getJSONObject(0).getString("substance")).isEqualTo("Caffeine")
    assertThat(substances.getJSONObject(0).getInt("times_logged")).isEqualTo(2)
  }

  @Test
  fun executeHandlesDaoExceptionsGracefully() = runTest {
    coEvery {
      experienceDao.getRecentExperiencesWithIngestionsTimedNotesAndRatingsSorted(any<Int>())
    } throws RuntimeException("Database error")

    val result = aiTools.execute("list_recent_experiences", emptyMap())
    assertThat(result.getString("status")).isEqualTo("error")
    assertThat(result.getString("message").contains("Database error")).isTrue()
  }

  @Test
  fun executeGetRecentIngestionsHandlesStringArgumentsAndNonFiniteDoses() = runTest {
    val now = Instant.now()
    val mockIngestions =
        listOf(
            EntityBuilders.ingestion(
                id = 1,
                experienceId = 1,
                substanceName = "Ketamine",
                time = now,
                dose = Double.NaN,
            )
        )
    coEvery {
      experienceDao.getIngestionsSince(any<Instant>(), any<Int>())
    } returns mockIngestions

    val result = aiTools.execute("get_recent_ingestions", mapOf("days_back" to "14"))
    assertThat(result.getString("status")).isEqualTo("success")
    assertThat(result.getInt("days_back")).isEqualTo(14)
    val ingestions = result.getJSONArray("ingestions")
    assertThat(ingestions.length()).isEqualTo(1)
    assertThat(ingestions.getJSONObject(0).isNull("dose")).isTrue()
  }

  @Test
  fun executeGetExperienceDetailsHandlesStringArgumentsAndNonFiniteDoses() = runTest {
    val exp = EntityBuilders.experience(id = 42, title = "Trip")
    val ing =
        EntityBuilders.ingestion(
            id = 10,
            experienceId = 42,
            substanceName = "LSD",
            dose = Double.POSITIVE_INFINITY,
        )
    val ic =
        foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit(
            ing,
            null,
            null,
        )
    val details =
        foo.pilz.freaklog.data.room.experiences.relations
            .ExperienceWithIngestionsCompanionsAndRatings(
                experience = exp,
                ingestionsWithCompanions = listOf(ic),
                ratings = emptyList(),
            )
    coEvery {
      experienceDao.getExperienceWithIngestionsCompanionsAndRatings(42)
    } returns details
    coEvery { experienceDao.getTimedNotes(42) } returns emptyList()

    val result =
        aiTools.execute(
            "get_experience_details",
            mapOf("experience_id" to "42", "max_notes_chars" to "500"),
        )
    assertThat(result.getString("status")).isEqualTo("success")
    assertThat(result.getInt("experience_id")).isEqualTo(42)
    val ingestions = result.getJSONArray("ingestions")
    assertThat(ingestions.length()).isEqualTo(1)
    assertThat(ingestions.getJSONObject(0).isNull("dose")).isTrue()
  }

  @Test
  fun lockedJournalRejectsToolsBeforeReadingData() = runTest {
    locked.value = true
    val result = aiTools.execute("list_recent_experiences", emptyMap())
    assertThat(result.getString("status")).isEqualTo("error")
    coVerify(exactly = 0) {
      experienceDao.getRecentExperiencesWithIngestionsTimedNotesAndRatingsSorted(any())
    }
  }

  @Test
  fun specsIncludeWebAndVitalsOnlyWhenEnabled() = runTest {
    val offNames = aiTools.specs().map { it.name }
    assertThat("web_search" in offNames).isEqualTo(false)
    assertThat("fetch_webpage" in offNames).isEqualTo(false)
    assertThat("get_vitals" in offNames).isEqualTo(false)

    coEvery { webTools.isEnabled() } returns true
    coEvery { vitalsTools.isEnabled() } returns true
    val onNames = aiTools.specs().map { it.name }
    assertThat("web_search" in onNames).isEqualTo(true)
    assertThat("fetch_webpage" in onNames).isEqualTo(true)
    assertThat("get_vitals" in onNames).isEqualTo(true)
  }

  @Test
  fun executeDispatchesToWebAndVitalsAndHonorsBiometricLock() = runTest {
    coEvery { webTools.execute("web_search", any()) } returns
        JSONObject().put("status", "success").put("tag", "web")
    coEvery { vitalsTools.execute("get_vitals", any()) } returns
        JSONObject().put("status", "success").put("tag", "vitals")

    assertThat(aiTools.execute("web_search", mapOf("query" to "lsd")).getString("tag"))
        .isEqualTo("web")
    assertThat(aiTools.execute("get_vitals", emptyMap()).getString("tag")).isEqualTo("vitals")

    locked.value = true
    assertThat(aiTools.execute("web_search", mapOf("query" to "lsd")).getString("status"))
        .isEqualTo("error")
    assertThat(aiTools.execute("get_vitals", emptyMap()).getString("status")).isEqualTo("error")
    coVerify(exactly = 1) { webTools.execute("web_search", any()) }
    coVerify(exactly = 1) { vitalsTools.execute("get_vitals", any()) }
  }

  @Test
  fun executeListFavoriteExperiencesReturnsFavoritesWithNotesExcerpt() = runTest {
    val fav =
        EntityBuilders.experience(
            id = 7,
            title = "Forest Walk",
            sortDate = Instant.ofEpochMilli(1700000000000L),
            isFavorite = true,
            text = "Peaceful afternoon",
        )
    val row =
        ExperienceWithIngestionsTimedNotesAndRatings(
            experience = fav,
            ingestions =
                listOf(EntityBuilders.ingestion(substanceName = "Psilocin", experienceId = 7)),
            timedNotes = emptyList(),
            ratings = emptyList(),
        )
    coEvery {
      experienceDao.getFavoriteExperiencesWithIngestionsTimedNotesAndRatingsSorted(10)
    } returns listOf(row)

    val result = aiTools.execute("list_favorite_experiences", emptyMap())
    assertThat(result.getString("status")).isEqualTo("success")
    val experiences = result.getJSONArray("experiences")
    assertThat(experiences.length()).isEqualTo(1)
    assertThat(experiences.getJSONObject(0).getString("title")).isEqualTo("Forest Walk")
    assertThat(experiences.getJSONObject(0).getBoolean("is_favorite")).isEqualTo(true)
    assertThat(experiences.getJSONObject(0).getString("notes_excerpt"))
        .isEqualTo("Peaceful afternoon")
  }

  @Test
  fun executeGetExperienceDetailsIncludesTimedNotesLocationAndRicherIngestionFields() = runTest {
    val now = Instant.ofEpochMilli(1700000000000L)
    val exp =
        EntityBuilders.experience(
            id = 55,
            title = "Rich Session",
            location = Location("Home", longitude = 13.4, latitude = 52.5),
        )
    val ing =
        EntityBuilders.ingestion(
                id = 1,
                experienceId = 55,
                substanceName = "2C-B",
                time = now,
                dose = 2.0,
                units = "pills",
                stomachFullness = StomachFullness.EMPTY,
                customUnitId = 3,
                administrationSite = "left",
            )
            .apply {
              saltForm = "HCl"
              formulationName = "Pressed tablet"
            }
    val customUnit =
        CustomUnit(
            id = 3,
            substanceName = "2C-B",
            name = "Blue Rocket",
            administrationRoute = AdministrationRoute.ORAL,
            dose = 12.0,
            estimatedDoseStandardDeviation = null,
            isEstimate = false,
            isArchived = false,
            unit = "pill",
            originalUnit = "mg",
            note = "",
        )
    val details =
        foo.pilz.freaklog.data.room.experiences.relations
            .ExperienceWithIngestionsCompanionsAndRatings(
                experience = exp,
                ingestionsWithCompanions =
                    listOf(IngestionWithCompanionAndCustomUnit(ing, null, customUnit)),
                ratings = emptyList(),
            )
    coEvery { experienceDao.getExperienceWithIngestionsCompanionsAndRatings(55) } returns details
    coEvery { experienceDao.getTimedNotes(55) } returns
        listOf(
            TimedNote(
                id = 1,
                time = now.plusSeconds(1800),
                note = "Onset starting",
                color = AdaptiveColor.BLUE,
                experienceId = 55,
                isPartOfTimeline = true,
            )
        )

    val result = aiTools.execute("get_experience_details", mapOf("experience_id" to 55))
    assertThat(result.getString("status")).isEqualTo("success")
    assertThat(result.getJSONObject("location").getString("name")).isEqualTo("Home")
    val timedNotes = result.getJSONArray("timed_notes")
    assertThat(timedNotes.length()).isEqualTo(1)
    assertThat(timedNotes.getJSONObject(0).getString("note")).isEqualTo("Onset starting")
    val firstIng = result.getJSONArray("ingestions").getJSONObject(0)
    assertThat(firstIng.getString("salt_form")).isEqualTo("HCl")
    assertThat(firstIng.getString("formulation")).isEqualTo("Pressed tablet")
    assertThat(firstIng.getString("stomach_fullness")).isEqualTo("EMPTY")
    assertThat(firstIng.getDouble("pure_dose")).isEqualTo(24.0)
    assertThat(firstIng.getString("pure_unit")).isEqualTo("mg")
  }

  @Test
  fun executeGetIntakeLimitsEvaluatesEnabledLimitsAndRespectsFilter() = runTest {
    val now = Instant.now()
    val caffeineLimit =
        IntakeLimit(
            id = 1,
            substanceName = "Caffeine",
            limitType = IntakeLimitType.DOSE,
            maxDose = 400.0,
            unit = "mg",
            maxCount = null,
            windowSeconds = 86_400,
            warningPercent = 75,
            isEnabled = true,
        )
    val disabledNicotine =
        IntakeLimit(
            id = 2,
            substanceName = "Nicotine",
            limitType = IntakeLimitType.COUNT,
            maxDose = null,
            unit = null,
            maxCount = 5,
            windowSeconds = 86_400,
            warningPercent = 80,
            isEnabled = false,
        )
    coEvery { experienceDao.getIntakeLimits() } returns listOf(caffeineLimit, disabledNicotine)
    coEvery {
      experienceDao.getIngestionsWithCustomUnitsForSubstanceSince("Caffeine", any())
    } returns
        listOf(
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(
                    substanceName = "Caffeine",
                    dose = 350.0,
                    units = "mg",
                    time = now.minusSeconds(600),
                ),
                null,
                null,
            )
        )

    val enabledOnly = aiTools.execute("get_intake_limits", emptyMap())
    assertThat(enabledOnly.getString("status")).isEqualTo("success")
    assertThat(enabledOnly.getInt("count")).isEqualTo(1)
    val item = enabledOnly.getJSONArray("limits").getJSONObject(0)
    assertThat(item.getString("substance")).isEqualTo("Caffeine")
    assertThat(item.getDouble("current_value")).isEqualTo(350.0)
    assertThat(item.getBoolean("crosses_warning")).isEqualTo(true)
    assertThat(item.getBoolean("exceeds_limit")).isEqualTo(false)
    assertThat(item.isNull("under_warning_at")).isEqualTo(false)

    coEvery {
      experienceDao.getIngestionsWithCustomUnitsForSubstanceSince("Nicotine", any())
    } returns emptyList()
    val filteredDisabled =
        aiTools.execute(
            "get_intake_limits",
            mapOf("substance" to "nico", "include_disabled" to true),
        )
    assertThat(filteredDisabled.getInt("count")).isEqualTo(1)
    assertThat(filteredDisabled.getJSONArray("limits").getJSONObject(0).getString("substance"))
        .isEqualTo("Nicotine")
  }

  @Test
  fun recentIngestionsIncludesConsumerAndUsageStatsExcludesOtherConsumers() = runTest {
    val now = Instant.now()
    coEvery { experienceDao.getIngestionsSince(any<Instant>(), any<Int>()) } returns
        listOf(
            EntityBuilders.ingestion(
                id = 1,
                substanceName = "Caffeine",
                time = now,
                consumerName = null,
            ),
            EntityBuilders.ingestion(
                id = 2,
                substanceName = "MDMA",
                time = now,
                consumerName = "Alex",
            ),
        )
    val recent = aiTools.execute("get_recent_ingestions", mapOf("days_back" to 7))
    val arr = recent.getJSONArray("ingestions")
    assertThat(arr.length()).isEqualTo(2)
    assertThat(arr.getJSONObject(1).getString("consumer")).isEqualTo("Alex")

    val stats = aiTools.execute("get_substance_usage_stats", mapOf("days_back" to 30))
    val statsArr = stats.getJSONArray("substances")
    assertThat(statsArr.length()).isEqualTo(1)
    assertThat(statsArr.getJSONObject(0).getString("substance")).isEqualTo("Caffeine")
  }
}
