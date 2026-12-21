package foo.pilz.freaklog.data.ai.vitals

import assertk.assertThat
import assertk.assertions.contains
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import foo.pilz.freaklog.data.health.BloodGlucoseReading
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceProfiles
import foo.pilz.freaklog.data.room.experiences.ExperienceDao
import foo.pilz.freaklog.data.room.experiences.entities.BloodPressureReading as LegacyBloodPressure
import foo.pilz.freaklog.data.room.experiences.relations.ExperienceWithIngestionsCompanionsAndRatings
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepositoryInterface
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.BloodPressureReading
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.HeartRateSample
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.SleepSessionSample
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.SleepStageSample
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.SleepStageType
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.VitalKind
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.VitalSample
import foo.pilz.freaklog.ui.tabs.journal.experience.timeline.VitalSeries
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AiVitalsToolsTest {

  private val experienceDao = mockk<ExperienceDao>()
  private val enabledFlow = MutableStateFlow(true)
  private val userPreferences =
      mockk<UserPreferences> { every { aiVitalsEnabledFlow } returns enabledFlow }
  private val substances =
      mockk<SubstanceRepositoryInterface> { every { getSubstance(any()) } returns null }
  private val customProfiles =
      mockk<CustomSubstanceProfiles> { every { getRoa(any(), any()) } returns null }
  private val dataSource = mockk<VitalsDataSource>()
  private val tools =
      AiVitalsTools(experienceDao, userPreferences, substances, customProfiles, dataSource)

  @Test
  fun rejectsWhenDisabled() = runTest {
    enabledFlow.value = false
    val result = tools.execute("get_vitals", emptyMap())!!
    assertThat(result.getString("status")).isEqualTo("error")
  }

  @Test
  fun unknownExperienceIdAndUnknownTypesReturnError() = runTest {
    coEvery { experienceDao.getExperienceWithIngestionsCompanionsAndRatings(99) } returns null
    val missingExp = tools.execute("get_vitals", mapOf("experience_id" to 99))!!
    assertThat(missingExp.getString("status")).isEqualTo("error")

    val badType = tools.execute("get_vitals", mapOf("types" to listOf("astrology")))!!
    assertThat(badType.getString("status")).isEqualTo("error")
  }

  @Test
  fun formatsHeartRateBucketsSleepOverlapExtraVitalsAndMergedBpForExperience() = runTest {
    val startBase = Instant.parse("2026-01-01T12:00:00Z")
    stubExperienceWithLegacyBp(startBase)
    coEvery { dataSource.read(any(), any(), any()) } returns buildSampleSnapshot(startBase)

    val result = tools.execute("get_vitals", mapOf("experience_id" to 7))!!
    assertThat(result.getString("status")).isEqualTo("success")
    assertThat(result.getInt("experience_id")).isEqualTo(7)
    assertThat(result.getString("experience_title")).isEqualTo("Day Trip")

    val hr = result.getJSONObject("heart_rate")
    assertThat(hr.getInt("sample_count")).isEqualTo(30)
    assertThat(hr.getLong("min_bpm")).isEqualTo(65L)
    assertThat(hr.getLong("max_bpm")).isEqualTo(94L)
    assertThat(hr.getJSONArray("timeline").length() <= 24).isEqualTo(true)

    val bp = result.getJSONObject("blood_pressure")
    assertThat(bp.getInt("count")).isEqualTo(2)
    assertThat(bp.getJSONObject("latest").getString("source")).isEqualTo("journal_legacy")
    assertThat(bp.getJSONObject("latest").getInt("pulse_bpm")).isEqualTo(88)

    val sleep = result.getJSONArray("sleep")
    assertThat(sleep.length()).isEqualTo(1)
    assertThat(sleep.getJSONObject(0).getLong("duration_minutes")).isEqualTo(60L)
    assertThat(sleep.getJSONObject(0).getJSONObject("stages_minutes").getLong("deep"))
        .isEqualTo(60L)

    val extra = result.getJSONObject("extra_vitals").getJSONObject("oxygen_saturation")
    assertThat(extra.getDouble("latest")).isEqualTo(98.0)
    assertThat(result.getJSONArray("missing_permission_types").getString(0))
        .isEqualTo("respiratory_rate")
    assertThat(result.getString("note")).contains("respiratory_rate")
  }

  private fun stubExperienceWithLegacyBp(startBase: Instant) {
    val exp = EntityBuilders.experience(id = 7, title = "Day Trip", sortDate = startBase)
    val ing =
        EntityBuilders.ingestion(id = 1, experienceId = 7, substanceName = "LSD", time = startBase)
    val details =
        ExperienceWithIngestionsCompanionsAndRatings(
            experience = exp,
            ingestionsWithCompanions = listOf(IngestionWithCompanionAndCustomUnit(ing, null, null)),
            ratings = emptyList(),
        )
    coEvery { experienceDao.getExperienceWithIngestionsCompanionsAndRatings(7) } returns details
    coEvery { experienceDao.getTimedNotes(7) } returns emptyList()
    coEvery { experienceDao.getBloodPressureReadings(7) } returns
        listOf(
            LegacyBloodPressure(
                id = 1,
                experienceId = 7,
                time = startBase.plusSeconds(1800),
                systolic = 128,
                diastolic = 82,
                pulse = 88,
            )
        )
  }

  private fun buildSampleSnapshot(startBase: Instant): VitalsSnapshot {
    val hrSamples =
        (0 until 30).map { i -> HeartRateSample(startBase.plusSeconds(i * 300L), 65L + i) }
    val sleepInWindow =
        SleepSessionSample(
            stages =
                listOf(
                    SleepStageSample(
                        startBase.plus(Duration.ofHours(3)),
                        startBase.plus(Duration.ofHours(4)),
                        SleepStageType.SleepingDeep,
                    )
                )
        )
    val sleepOutsideWindow =
        SleepSessionSample(
            stages =
                listOf(
                    SleepStageSample(
                        startBase.minus(Duration.ofHours(10)),
                        startBase.minus(Duration.ofHours(5)),
                        SleepStageType.SleepingLight,
                    )
                )
        )
    return VitalsSnapshot(
        healthConnectAvailable = true,
        grantedTypes =
            setOf(
                VitalsTypes.HEART_RATE,
                VitalsTypes.BLOOD_PRESSURE,
                VitalsTypes.SLEEP,
                VitalsTypes.OXYGEN_SATURATION,
            ),
        missingPermissionTypes = setOf(VitalsTypes.RESPIRATORY_RATE),
        heartRate = hrSamples,
        bloodPressure =
            listOf(BloodPressureReading("hc-1", startBase.plusSeconds(600), 120.0, 78.0)),
        sleep = listOf(sleepOutsideWindow, sleepInWindow),
        extraVitals =
            listOf(
                VitalSeries(
                    VitalKind.OXYGEN_SATURATION,
                    listOf(VitalSample(startBase.plusSeconds(1200), 98.0)),
                )
            ),
    )
  }

  @Test
  fun hoursBackClampsAndReportsUnavailableHealthConnectAndAliases() = runTest {
    val startSlot = slot<Instant>()
    val endSlot = slot<Instant>()
    val typesSlot = slot<Set<String>>()
    coEvery { experienceDao.getBloodPressureReadingsBetween(any(), any()) } returns emptyList()
    coEvery { dataSource.read(capture(startSlot), capture(endSlot), capture(typesSlot)) } returns
        VitalsSnapshot(
            healthConnectAvailable = false,
            grantedTypes = emptySet(),
            missingPermissionTypes = setOf(VitalsTypes.HEART_RATE, VitalsTypes.OXYGEN_SATURATION),
            heartRate = emptyList(),
            bloodPressure = emptyList(),
            sleep = emptyList(),
            extraVitals = emptyList(),
        )

    val result =
        tools.execute(
            "get_vitals",
            mapOf("hours_back" to 300, "types" to listOf("hr", "spo2")),
        )!!
    assertThat(result.getString("status")).isEqualTo("success")
    assertThat(result.getBoolean("health_connect_available")).isFalse()
    assertThat(Duration.between(startSlot.captured, endSlot.captured).toHours()).isEqualTo(168L)
    assertThat(typesSlot.captured)
        .isEqualTo(setOf(VitalsTypes.HEART_RATE, VitalsTypes.OXYGEN_SATURATION))
    assertThat(result.getJSONArray("available_data_types").length()).isEqualTo(0)
    assertThat(result.getString("note")).contains("unavailable")
  }

  @Test
  fun formatsDiscreteBloodGlucoseReadingsWithMetadataAndFiltersInvalidValues() = runTest {
    val base = Instant.parse("2026-01-01T08:00:00Z")
    val readings =
        listOf(
            BloodGlucoseReading(
                id = "invalid-nan",
                time = base.minusSeconds(60),
                mgPerDl = Double.NaN,
                mmolPerL = 5.0,
            ),
            BloodGlucoseReading(
                id = "invalid-neg",
                time = base.minusSeconds(30),
                mgPerDl = -10.0,
                mmolPerL = -0.5,
            ),
            BloodGlucoseReading(
                id = "g-2",
                time = base.plusSeconds(3600),
                mgPerDl = 140.0,
                mmolPerL = 7.77,
                relationToMeal = "after_meal",
                mealType = "breakfast",
                specimenSource = "capillary_blood",
            ),
            BloodGlucoseReading(
                id = "g-1",
                time = base,
                mgPerDl = 90.0,
                mmolPerL = 5.0,
                relationToMeal = "fasting",
            ),
            BloodGlucoseReading(
                id = "g-3",
                time = base.plusSeconds(7200),
                mgPerDl = 110.0,
                mmolPerL = 6.11,
            ),
        )
    coEvery { experienceDao.getBloodPressureReadingsBetween(any(), any()) } returns emptyList()
    coEvery { dataSource.read(any(), any(), any()) } returns
        VitalsSnapshot(
            healthConnectAvailable = true,
            grantedTypes = setOf(VitalsTypes.BLOOD_GLUCOSE),
            missingPermissionTypes = emptySet(),
            heartRate = emptyList(),
            bloodPressure = emptyList(),
            sleep = emptyList(),
            extraVitals = emptyList(),
            bloodGlucose = readings,
        )

    val result = tools.execute("get_vitals", mapOf("types" to listOf("blood_glucose")))!!
    assertThat(result.getString("status")).isEqualTo("success")
    assertThat(result.getJSONArray("available_data_types").getString(0)).isEqualTo("blood_glucose")

    val bg = result.getJSONObject("blood_glucose")
    assertThat(bg.getInt("sample_count")).isEqualTo(3)
    assertThat(bg.getDouble("min_mg_dl")).isEqualTo(90.0)
    assertThat(bg.getDouble("min_mmol_l")).isEqualTo(5.0)
    assertThat(bg.getDouble("max_mg_dl")).isEqualTo(140.0)
    assertThat(bg.getDouble("max_mmol_l")).isEqualTo(7.8)
    assertThat(bg.getDouble("avg_mg_dl")).isEqualTo(113.3)
    assertThat(bg.getDouble("median_mg_dl")).isEqualTo(110.0)
    assertThat(bg.getDouble("median_mmol_l")).isEqualTo(6.1)
    assertThat(bg.has("timeline")).isFalse()

    val latest = bg.getJSONObject("latest")
    assertThat(latest.getDouble("mg_dl")).isEqualTo(110.0)
    assertThat(latest.has("relation_to_meal")).isFalse()
    assertThat(latest.has("meal_type")).isFalse()
    assertThat(latest.has("specimen_source")).isFalse()

    val arr = bg.getJSONArray("readings")
    assertThat(arr.length()).isEqualTo(3)
    assertThat(arr.getJSONObject(0).getString("relation_to_meal")).isEqualTo("fasting")
    assertThat(arr.getJSONObject(0).has("meal_type")).isFalse()
    assertThat(arr.getJSONObject(1).getString("relation_to_meal")).isEqualTo("after_meal")
    assertThat(arr.getJSONObject(1).getString("meal_type")).isEqualTo("breakfast")
    assertThat(arr.getJSONObject(1).getString("specimen_source")).isEqualTo("capillary_blood")
  }

  @Test
  fun bucketsHighFrequencyCgmReadingsAndReportsSpecimenSources() = runTest {
    val base = Instant.parse("2026-01-01T00:00:00Z")
    val cgmReadings =
        (0 until 60).map { i ->
          val mg = 85.0 + i
          BloodGlucoseReading(
              id = "cgm-$i",
              time = base.plusSeconds(i * 300L),
              mgPerDl = mg,
              mmolPerL = mg / 18.0182,
              specimenSource = "interstitial_fluid",
          )
        }
    coEvery { experienceDao.getBloodPressureReadingsBetween(any(), any()) } returns emptyList()
    coEvery { dataSource.read(any(), any(), any()) } returns
        VitalsSnapshot(
            healthConnectAvailable = true,
            grantedTypes = setOf(VitalsTypes.BLOOD_GLUCOSE),
            missingPermissionTypes = emptySet(),
            heartRate = emptyList(),
            bloodPressure = emptyList(),
            sleep = emptyList(),
            extraVitals = emptyList(),
            bloodGlucose = cgmReadings,
        )

    val result = tools.execute("get_vitals", mapOf("types" to listOf("cgm")))!!
    val bg = result.getJSONObject("blood_glucose")
    assertThat(bg.getInt("sample_count")).isEqualTo(60)
    assertThat(bg.has("readings")).isFalse()
    val timeline = bg.getJSONArray("timeline")
    assertThat(timeline.length() in 1..24).isEqualTo(true)
    val firstBucket = timeline.getJSONObject(0)
    assertThat(firstBucket.getInt("sample_count") > 0).isEqualTo(true)
    assertThat(firstBucket.has("avg_mg_dl")).isEqualTo(true)
    assertThat(firstBucket.has("min_mg_dl")).isEqualTo(true)
    assertThat(firstBucket.has("max_mg_dl")).isEqualTo(true)
    assertThat(firstBucket.has("avg_mmol_l")).isEqualTo(true)
    assertThat(firstBucket.has("min_mmol_l")).isEqualTo(true)
    assertThat(firstBucket.has("max_mmol_l")).isEqualTo(true)
    assertThat(bg.getJSONArray("specimen_sources").getString(0)).isEqualTo("interstitial_fluid")
    assertThat(bg.getJSONObject("latest").getDouble("mg_dl")).isEqualTo(144.0)
  }

  @Test
  fun normalizesBloodGlucoseAliasesAndReportsMissingPermission() = runTest {
    val typesSlot = slot<Set<String>>()
    coEvery { experienceDao.getBloodPressureReadingsBetween(any(), any()) } returns emptyList()
    coEvery { dataSource.read(any(), any(), capture(typesSlot)) } returns
        VitalsSnapshot(
            healthConnectAvailable = true,
            grantedTypes = emptySet(),
            missingPermissionTypes = setOf(VitalsTypes.BLOOD_GLUCOSE),
            heartRate = emptyList(),
            bloodPressure = emptyList(),
            sleep = emptyList(),
            extraVitals = emptyList(),
            bloodGlucose = emptyList(),
        )

    val result =
        tools.execute(
            "get_vitals",
            mapOf("types" to listOf("glucose", "blood_sugar", "cgm", "bg")),
        )!!
    assertThat(typesSlot.captured).isEqualTo(setOf(VitalsTypes.BLOOD_GLUCOSE))
    assertThat(result.getJSONArray("missing_permission_types").getString(0))
        .isEqualTo("blood_glucose")
    assertThat(result.getString("note")).contains("blood_glucose")
    assertThat(result.has("blood_glucose")).isFalse()
  }
}
