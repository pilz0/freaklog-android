package foo.pilz.freaklog.ui.tabs.safer.tolerance

import foo.pilz.freaklog.data.room.experiences.CustomSubstanceProfiles
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.findProfile
import foo.pilz.freaklog.data.room.experiences.toTolerance
import foo.pilz.freaklog.data.substances.classes.Substance
import foo.pilz.freaklog.data.substances.classes.Tolerance
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.min

@Singleton
class ToleranceCalculator
@Inject
constructor(
    private val substanceRepo: SubstanceRepository,
    private val experienceRepo: ExperienceRepository,
    private val customProfiles: CustomSubstanceProfiles,
) {
  /** What the calculation needs from either a built-in or a custom substance. */
  private class ToleranceSubject(
      val name: String,
      val tolerance: Tolerance?,
      val crossTolerances: List<String>,
  )

  private class SubstanceIndex(
      val byLowerName: Map<String, Substance>,
      val byCrossTolerance: Map<String, List<String>>,
  )

  private class CachedParse(val value: ParsedTolerance?)

  private val indexLock = Any()
  @Volatile private var cachedSubstancesRef: List<Substance>? = null
  @Volatile private var cachedIndex: SubstanceIndex? = null
  private val parsedCache = ConcurrentHashMap<Tolerance, CachedParse>()

  private fun substanceIndex(substances: List<Substance>): SubstanceIndex {
    cachedIndex?.let { if (cachedSubstancesRef === substances) return it }
    return synchronized(indexLock) {
      cachedIndex?.let { if (cachedSubstancesRef === substances) return@synchronized it }
      val byLowerName = HashMap<String, Substance>(substances.size * 2)
      val byCross = HashMap<String, MutableList<String>>()
      for (s in substances) {
        byLowerName.putIfAbsent(s.name.trim().lowercase(Locale.ROOT), s)
        for (ct in s.crossTolerances) {
          val key = ct.trim().lowercase(Locale.ROOT)
          if (key.isNotEmpty()) {
            byCross.getOrPut(key) { mutableListOf() }.add(s.name)
          }
        }
      }
      val built = SubstanceIndex(byLowerName, byCross)
      cachedSubstancesRef = substances
      cachedIndex = built
      built
    }
  }

  private fun parseToleranceCached(tolerance: Tolerance): ParsedTolerance? =
      parsedCache.getOrPut(tolerance) { CachedParse(ToleranceTextParser.parse(tolerance)) }.value

  suspend fun calculate(substanceName: String): ToleranceEstimate? {
    val cleanedName = substanceName.trim()
    val cleanedLower = cleanedName.lowercase(Locale.ROOT)
    val profiles = customProfiles.byNameFlow.value
    val directBuiltIn = substanceRepo.getSubstance(cleanedName)
    val index by
        lazy(LazyThreadSafetyMode.NONE) { substanceIndex(substanceRepo.getAllSubstances()) }
    val builtIn = directBuiltIn ?: index.byLowerName[cleanedLower]
    val substance =
        builtIn?.let { ToleranceSubject(it.name, it.tolerance, it.crossTolerances) }
            ?: findProfile(profiles, cleanedName)?.let { profile ->
              ToleranceSubject(
                  name = profile.substance.name,
                  tolerance = profile.substance.toTolerance(),
                  crossTolerances = profile.crossTolerances.map { it.categoryName },
              )
            }
            ?: return null
    val tolerance = substance.tolerance ?: return null
    val parsed = parseToleranceCached(tolerance) ?: return null

    val crossToleranceValues =
        substance.crossTolerances.map { it.trim().lowercase(Locale.ROOT) }.toSet()
    val subjectLower = substance.name.trim().lowercase(Locale.ROOT)
    val crossSubstanceNames =
        if (crossToleranceValues.isNotEmpty()) {
          val seen = HashSet<String>()
          val names = mutableListOf<String>()
          seen.add(subjectLower)
          for (key in crossToleranceValues) {
            index.byCrossTolerance[key]?.forEach { name ->
              if (seen.add(name.trim().lowercase(Locale.ROOT))) names.add(name)
            }
          }
          for (other in profiles.values) {
            if (
                other.crossTolerances.any {
                  it.categoryName.trim().lowercase(Locale.ROOT) in crossToleranceValues
                }
            ) {
              val name = other.substance.name
              if (seen.add(name.trim().lowercase(Locale.ROOT))) names.add(name)
            }
          }
          names
        } else {
          emptyList()
        }

    val allNames = listOf(substance.name) + crossSubstanceNames
    val now = Instant.now()
    val safeZeroDays =
        if (parsed.zeroDays.isFinite() && parsed.zeroDays > 0f) {
          parsed.zeroDays.toDouble().coerceIn(1.0, 36500.0)
        } else {
          36500.0
        }
    val since = now.minus(ceil(safeZeroDays).toLong(), ChronoUnit.DAYS)
    // Ingestions planned for later have not built up any tolerance yet.
    val ingestions = experienceRepo.getIngestionsSince(allNames, since).filter { it.time <= now }

    val level = computeToleranceLevel(ingestions.map { it.time }, parsed, now)

    val lastIngestion =
        ingestions
            .filter { it.substanceName.trim().equals(substance.name.trim(), ignoreCase = true) }
            .maxByOrNull { it.time } ?: experienceRepo.getLastIngestion(substance.name)
    val contributors =
        ingestions
            .filter { !it.substanceName.trim().equals(substance.name.trim(), ignoreCase = true) }
            .map { it.substanceName.trim() }
            .distinctBy { it.lowercase(Locale.ROOT) }

    return ToleranceEstimate(
        toleranceLevel = level,
        substanceName = substance.name,
        lastIngestionTime = lastIngestion?.time,
        crossToleranceContributors = contributors,
        zeroDays = parsed.zeroDays,
        halfLifeDays = parsed.halfLifeDays,
        lastContributingTime = ingestions.maxOfOrNull { it.time } ?: lastIngestion?.time,
    )
  }

  companion object {
    fun computeToleranceLevel(
        ingestionTimes: List<Instant>,
        parsedTolerance: ParsedTolerance,
        now: Instant,
    ): Float {
      if (ingestionTimes.isEmpty()) return 0f
      val halfLifeSeconds = (parsedTolerance.halfLifeDays * 86400f).toDouble()
      if (halfLifeSeconds <= 0.0 || !halfLifeSeconds.isFinite()) return 0f

      val sum = ingestionTimes.sumOf { time ->
        val elapsedSeconds = Duration.between(time, now).seconds.toDouble().coerceAtLeast(0.0)
        exp(-0.693 * elapsedSeconds / halfLifeSeconds)
      }
      return if (sum.isFinite()) min(1f, sum.toFloat()).coerceAtLeast(0f) else 0f
    }
  }
}
