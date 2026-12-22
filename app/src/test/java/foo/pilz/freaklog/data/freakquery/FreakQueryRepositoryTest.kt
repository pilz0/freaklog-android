package foo.pilz.freaklog.data.freakquery

import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.Experience
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.data.room.experiences.relations.ExperienceWithIngestions
import foo.pilz.freaklog.data.substances.AdministrationRoute
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.time.Instant
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test

class FreakQueryRepositoryTest {

  @Test
  fun render_withoutTags_returnsTemplateWithoutQueryingRepository() = runTest {
    val experienceRepository = mockk<ExperienceRepository>()
    val repo = FreakQueryRepository(experienceRepository)

    val result = repo.render("plain text without tags")

    assertEquals("plain text without tags", result)
    verify(exactly = 0) { experienceRepository.getSortedExperiencesWithIngestionsFlow() }
  }

  @Test
  fun renderTags_loadsLogsOnceAcrossMultipleTags() = runTest {
    val experienceRepository = mockk<ExperienceRepository>()
    val exp =
        Experience(
            id = 1,
            title = "Test",
            text = "",
            creationDate = Instant.parse("2026-01-01T10:00:00Z"),
            sortDate = Instant.parse("2026-01-01T10:00:00Z"),
            location = null,
        )
    val ing1 =
        Ingestion(
            id = 1,
            substanceName = "LSD",
            time = Instant.parse("2026-01-01T10:00:00Z"),
            endTime = null,
            creationDate = Instant.parse("2026-01-01T10:00:00Z"),
            administrationRoute = AdministrationRoute.ORAL,
            dose = 100.0,
            isDoseAnEstimate = false,
            estimatedDoseStandardDeviation = null,
            units = "ug",
            experienceId = 1,
            notes = null,
            stomachFullness = null,
            consumerName = null,
            customUnitId = null,
        )
    val ing2 =
        ing1.copy(
            id = 2,
            substanceName = "MDMA",
            time = Instant.parse("2026-01-01T11:00:00Z"),
            dose = 120.0,
            units = "mg",
        )
    every { experienceRepository.getSortedExperiencesWithIngestionsFlow() } returns
        flowOf(
            listOf(
                ExperienceWithIngestions(
                    experience = exp,
                    ingestions = listOf(ing1, ing2),
                )
            )
        )

    val repo = FreakQueryRepository(experienceRepository)
    val results = repo.renderTags(listOf("{{count}}", "{{last|substance}}"))

    assertEquals(listOf("2", "MDMA"), results)
    verify(exactly = 1) { experienceRepository.getSortedExperiencesWithIngestionsFlow() }
  }

  @Test
  fun render_withoutTags_appliesMaxOutputLength() = runTest {
    val experienceRepository = mockk<ExperienceRepository>()
    val repo = FreakQueryRepository(experienceRepository)

    val result = repo.render("abcdef", com.ndm4.freakquery.FreakQueryConfig(maxOutputLength = 3))

    assertEquals("abc", result)
    verify(exactly = 0) { experienceRepository.getSortedExperiencesWithIngestionsFlow() }
  }
}
