package foo.pilz.freaklog.ui.tabs.journal.addingestion.time

import foo.pilz.freaklog.data.room.experiences.entities.Experience
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.data.room.experiences.relations.ExperienceWithIngestions
import foo.pilz.freaklog.data.substances.AdministrationRoute
import java.time.Instant
import java.time.temporal.ChronoUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ExperienceSelectionResolverTest {

  private val baseTime: Instant = Instant.parse("2026-06-05T20:00:00Z")

  private fun makeExperience(
      id: Int,
      title: String = "Experience $id",
      sortDate: Instant = baseTime,
      ingestionTimes: List<Instant> = listOf(sortDate),
  ): ExperienceWithIngestions {
    val experience =
        Experience(
            id = id,
            title = title,
            text = "",
            creationDate = sortDate,
            sortDate = sortDate,
            location = null,
        )
    val ingestions = ingestionTimes.mapIndexed { idx, time ->
      Ingestion(
          id = id * 100 + idx,
          substanceName = "Substance",
          time = time,
          endTime = null,
          creationDate = time,
          administrationRoute = AdministrationRoute.ORAL,
          dose = 10.0,
          isDoseAnEstimate = false,
          estimatedDoseStandardDeviation = null,
          units = "mg",
          experienceId = id,
          notes = null,
          stomachFullness = null,
          consumerName = null,
          customUnitId = null,
      )
    }
    return ExperienceWithIngestions(experience = experience, ingestions = ingestions)
  }

  @Test
  fun `initial time stays null for multi-day experience within 72 hours`() {
    val target = makeExperience(id = 1, sortDate = baseTime)
    val saturdayEvening = baseTime.plus(24, ChronoUnit.HOURS)
    val sundayEvening = baseTime.plus(48, ChronoUnit.HOURS)

    assertNull(
        resolveInitialIngestionTime(
            saturdayEvening,
            clonedIngestionTime = null,
            targetExperience = target,
        )
    )
    assertNull(
        resolveInitialIngestionTime(
            sundayEvening,
            clonedIngestionTime = null,
            targetExperience = target,
        )
    )
  }

  @Test
  fun `initial time prefills last ingestion time for old experiences beyond 72 hours`() {
    val lastDose = baseTime.plus(2, ChronoUnit.HOURS)
    val target =
        makeExperience(id = 1, sortDate = baseTime, ingestionTimes = listOf(baseTime, lastDose))
    val fiveDaysLater = lastDose.plus(5, ChronoUnit.DAYS)

    assertEquals(
        lastDose,
        resolveInitialIngestionTime(
            fiveDaysLater,
            clonedIngestionTime = null,
            targetExperience = target,
        ),
    )
  }

  @Test
  fun `initial time falls back to sortDate for old experience without ingestions`() {
    val target = makeExperience(id = 1, sortDate = baseTime, ingestionTimes = emptyList())
    val tenDaysLater = baseTime.plus(10, ChronoUnit.DAYS)

    assertEquals(
        baseTime,
        resolveInitialIngestionTime(
            tenDaysLater,
            clonedIngestionTime = null,
            targetExperience = target,
        ),
    )
  }

  @Test
  fun `cloned ingestion time takes precedence over target experience`() {
    val target = makeExperience(id = 1, sortDate = baseTime)
    val cloned = baseTime.plus(1, ChronoUnit.HOURS)
    val tenDaysLater = baseTime.plus(10, ChronoUnit.DAYS)

    assertEquals(
        cloned,
        resolveInitialIngestionTime(
            tenDaysLater,
            clonedIngestionTime = cloned,
            targetExperience = target,
        ),
    )
  }

  @Test
  fun `selected experience uses target experience even outside automatic time window`() {
    val target = makeExperience(id = 1, title = "Weekend", sortDate = baseTime)
    val twoDaysLater = baseTime.plus(48, ChronoUnit.HOURS)

    val selected =
        resolveSelectedExperience(
            experiencesInRange = listOf(target),
            selectedInstant = twoDaysLater,
            targetExperience = target,
            currentSelection = null,
            hasUserChangedExperience = false,
        )

    assertEquals(target, selected)
  }

  @Test
  fun `selected experience respects explicit user choice after changing time`() {
    val target = makeExperience(id = 1, title = "Weekend", sortDate = baseTime)
    val other =
        makeExperience(id = 2, title = "Other", sortDate = baseTime.plus(1, ChronoUnit.DAYS))
    val later = baseTime.plus(36, ChronoUnit.HOURS)

    val chosenNew =
        resolveSelectedExperience(
            experiencesInRange = listOf(other, target),
            selectedInstant = later,
            targetExperience = target,
            currentSelection = null,
            hasUserChangedExperience = true,
        )
    assertNull(chosenNew)

    val chosenOther =
        resolveSelectedExperience(
            experiencesInRange = listOf(other, target),
            selectedInstant = later,
            targetExperience = target,
            currentSelection = other,
            hasUserChangedExperience = true,
        )
    assertEquals(other, chosenOther)
  }

  @Test
  fun `selected experience falls back to closest match when no target experience`() {
    val recent = makeExperience(id = 1, sortDate = baseTime)
    val withinWindow = baseTime.plus(10, ChronoUnit.HOURS)
    val outsideWindow = baseTime.plus(20, ChronoUnit.HOURS)

    assertEquals(
        recent,
        resolveSelectedExperience(
            experiencesInRange = listOf(recent),
            selectedInstant = withinWindow,
            targetExperience = null,
            currentSelection = null,
            hasUserChangedExperience = false,
        ),
    )
    assertNull(
        resolveSelectedExperience(
            experiencesInRange = listOf(recent),
            selectedInstant = outsideWindow,
            targetExperience = null,
            currentSelection = null,
            hasUserChangedExperience = false,
        )
    )
  }

  @Test
  fun `mergeExperiencesInRange includes out-of-window target without duplicating entries`() {
    val oldTarget = makeExperience(id = 1, title = "Festival Day 1", sortDate = baseTime)
    val recent =
        makeExperience(id = 2, title = "Recent", sortDate = baseTime.plus(5, ChronoUnit.DAYS))

    val mergedOutOfWindow =
        mergeExperiencesInRange(
            experiencesInRange = listOf(recent),
            targetExperience = oldTarget,
            currentSelection = oldTarget,
        )
    assertEquals(listOf(oldTarget, recent), mergedOutOfWindow)

    val mergedInWindow =
        mergeExperiencesInRange(
            experiencesInRange = listOf(recent, oldTarget),
            targetExperience = oldTarget,
            currentSelection = oldTarget,
        )
    assertEquals(listOf(recent, oldTarget), mergedInWindow)
  }
}
