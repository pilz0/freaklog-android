package foo.pilz.freaklog.ui.tabs.journal.addingestion.time

import foo.pilz.freaklog.data.room.experiences.relations.ExperienceWithIngestions
import java.time.Instant
import java.time.temporal.ChronoUnit

private const val RETROACTIVE_PREFILL_THRESHOLD_HOURS: Long = 72

internal fun resolveInitialIngestionTime(
    now: Instant,
    clonedIngestionTime: Instant?,
    targetExperience: ExperienceWithIngestions?,
): Instant? {
  if (clonedIngestionTime != null) {
    return clonedIngestionTime
  }
  val lastIngestionTime =
      targetExperience?.ingestions?.maxOfOrNull { it.time }
          ?: targetExperience?.experience?.sortDate
          ?: return null
  val isOldExperience =
      lastIngestionTime < now.minus(RETROACTIVE_PREFILL_THRESHOLD_HOURS, ChronoUnit.HOURS)
  return if (isOldExperience) lastIngestionTime else null
}

internal fun mergeExperiencesInRange(
    experiencesInRange: List<ExperienceWithIngestions>,
    targetExperience: ExperienceWithIngestions?,
    currentSelection: ExperienceWithIngestions?,
): List<ExperienceWithIngestions> {
  val result = mutableListOf<ExperienceWithIngestions>()
  val seenIds = HashSet<Int>()

  fun addIfMissing(experience: ExperienceWithIngestions?) {
    if (experience != null && seenIds.add(experience.experience.id)) {
      result.add(experience)
    }
  }

  if (
      targetExperience != null &&
          experiencesInRange.none { it.experience.id == targetExperience.experience.id }
  ) {
    addIfMissing(targetExperience)
  }
  if (
      currentSelection != null &&
          experiencesInRange.none { it.experience.id == currentSelection.experience.id }
  ) {
    addIfMissing(currentSelection)
  }
  for (experience in experiencesInRange) {
    addIfMissing(experience)
  }
  return result
}

internal fun resolveSelectedExperience(
    experiencesInRange: List<ExperienceWithIngestions>,
    selectedInstant: Instant,
    targetExperience: ExperienceWithIngestions?,
    currentSelection: ExperienceWithIngestions?,
    hasUserChangedExperience: Boolean,
): ExperienceWithIngestions? {
  if (hasUserChangedExperience) {
    return currentSelection
  }
  if (targetExperience != null) {
    return targetExperience
  }
  return findClosestExperience(experiencesInRange, selectedInstant)
}

internal fun findClosestExperience(
    experiencesInRange: List<ExperienceWithIngestions>,
    selectedInstant: Instant,
): ExperienceWithIngestions? {
  return experiencesInRange.firstOrNull { experience ->
    val sortedIngestions = experience.ingestions.sortedBy { it.time }
    val firstIngestionTime = sortedIngestions.firstOrNull()?.time ?: return@firstOrNull false
    val upperBoundBasedOnFirstIngestion = firstIngestionTime.plus(15, ChronoUnit.HOURS)
    val lastIngestionTime = sortedIngestions.lastOrNull()?.time ?: return@firstOrNull false
    val upperBoundBasedOnLastIngestion = lastIngestionTime.plus(3, ChronoUnit.HOURS)
    val finalUpperBound = maxOf(upperBoundBasedOnFirstIngestion, upperBoundBasedOnLastIngestion)
    val lowerBound = firstIngestionTime.minus(3, ChronoUnit.HOURS)
    selectedInstant in lowerBound..finalUpperBound
  }
}
