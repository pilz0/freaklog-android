package foo.pilz.freaklog.data.export

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.data.room.AppDatabase
import foo.pilz.freaklog.data.room.experiences.ExperienceDao
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.room.experiences.entities.IntakeLimitType
import foo.pilz.freaklog.data.room.experiences.entities.ShulginRatingOption
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.substances.AdministrationRoute
import java.time.Instant
import kotlin.random.Random
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Seeded property-based JSON -> decode -> Room replaceEverything round-trip verification. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExportRoundTripPropertyTest {

  private val json = Json {
    encodeDefaults = true
    ignoreUnknownKeys = true
  }
  private lateinit var db: AppDatabase
  private lateinit var dao: ExperienceDao

  @Before
  fun setUp() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    dao = db.experienceDao()
  }

  @After fun tearDown() = db.close()

  private fun generateExport(rng: Random, seedIndex: Int): JournalExport {
    val base = Instant.parse("2026-01-01T12:00:00Z").plusSeconds(seedIndex * 3_600L)
    val expCount = rng.nextInt(1, 5)
    val substances = listOf("Caffeine", "LSD", "Ketamine", "MDMA", "CustomTea")
    val experiences =
        (0 until expCount).map { eIdx ->
          val t0 = base.plusSeconds(eIdx * 7_200L)
          val ingCount = rng.nextInt(0, 5)
          val ingestions =
              (0 until ingCount).map { iIdx ->
                IngestionSerializable(
                    substanceName = substances[(eIdx + iIdx) % substances.size],
                    time = t0.plusSeconds(iIdx * 300L),
                    endTime = if (iIdx % 2 == 0) null else t0.plusSeconds(iIdx * 300L + 600L),
                    creationDate = t0,
                    administrationRoute =
                        AdministrationRoute.entries[iIdx % AdministrationRoute.entries.size],
                    dose = if (iIdx == 0 && rng.nextBoolean()) null else rng.nextInt(1, 500) / 2.0,
                    isDoseAnEstimate = rng.nextBoolean(),
                    estimatedDoseStandardDeviation =
                        if (rng.nextBoolean()) rng.nextInt(1, 20).toDouble() else null,
                    units = if (iIdx % 2 == 0) "mg" else "ug",
                    notes = if (rng.nextBoolean()) "note-$iIdx" else null,
                )
              }
          ExperienceSerializable(
              title = "Exp-$seedIndex-$eIdx",
              text = "Body $eIdx",
              creationDate = t0,
              sortDate = t0,
              isFavorite = rng.nextBoolean(),
              ingestions = ingestions,
              ratings =
                  listOf(RatingSerializable(ShulginRatingOption.TWO_PLUS, t0.plusSeconds(60), t0)),
              timedNotes =
                  listOf(
                      TimedNoteSerializable(t0, t0.plusSeconds(90), "TN", AdaptiveColor.BLUE, true)
                  ),
              bloodPressure = listOf(BloodPressureSerializable(t0, 120, 80, 70)),
          )
        }
    return JournalExport(
        experiences = experiences,
        substanceCompanions = listOf(SubstanceCompanion("Caffeine", AdaptiveColor.GREEN)),
        customSubstances =
            listOf(CustomSubstance(name = "CustomTea", units = "ml", description = "d")),
        intakeLimits =
            listOf(
                IntakeLimitSerializable(
                    substanceName = "Caffeine",
                    creationDate = base,
                    limitType = IntakeLimitType.DOSE,
                    maxDose = 400.0,
                    unit = "mg",
                    windowSeconds = 86_400L,
                    warningPercent = 80,
                )
            ),
    )
  }

  @Test
  fun `randomized journal exports round-trip losslessly through JSON and Room replaceEverything`() =
      runTest {
        val rng = Random(0xE0F0)
        repeat(12) { idx ->
          val original = generateExport(rng, idx)
          val encoded = json.encodeToString(JournalExport.serializer(), original)
          val decoded = json.decodeFromString(JournalExport.serializer(), encoded)
          dao.replaceEverything(decoded)

          val storedExps = dao.getSortedExperiencesWithIngestionsFlow().first()
          val storedIngestions = dao.getSortedIngestionsFlow().first()
          assertEquals(original.experiences.size, storedExps.size)
          assertEquals(original.experiences.sumOf { it.ingestions.size }, storedIngestions.size)
          assertEquals(
              original.experiences.map { it.title }.toSet(),
              storedExps.map { it.experience.title }.toSet(),
          )
          assertEquals(original.customSubstances.size, dao.getCustomSubstancesFlow().first().size)
          assertEquals(original.intakeLimits.size, dao.getIntakeLimitsFlow().first().size)
        }
      }
}
