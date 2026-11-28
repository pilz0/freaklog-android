/*
 * Copyright (c) 2026. Freaklog contributors.
 * This file is part of Freaklog.
 *
 * Freaklog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 */

package foo.pilz.freaklog.data.room.experiences

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.data.export.BloodPressureSerializable
import foo.pilz.freaklog.data.export.CustomUnitSerializable
import foo.pilz.freaklog.data.export.ExperienceSerializable
import foo.pilz.freaklog.data.export.IngestionSerializable
import foo.pilz.freaklog.data.export.IntakeLimitSerializable
import foo.pilz.freaklog.data.export.JournalExport
import foo.pilz.freaklog.data.export.LocationSerializable
import foo.pilz.freaklog.data.export.RatingSerializable
import foo.pilz.freaklog.data.export.TimedNoteSerializable
import foo.pilz.freaklog.data.room.AppDatabase
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.room.experiences.entities.IntakeLimitType
import foo.pilz.freaklog.data.room.experiences.entities.ShulginRatingOption
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.testing.EntityBuilders
import java.time.Instant
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReplaceEverythingTest {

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

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `replaceEverything atomically replaces existing experiences and ingestions with new export`() =
      runTest {
        val oldId = dao.insert(EntityBuilders.experience(title = "Old experience")).toInt()
        dao.insert(EntityBuilders.ingestion(experienceId = oldId))

        val export =
            JournalExport(
                experiences =
                    listOf(
                        ExperienceSerializable(
                            title = "Imported experience",
                            text = "Freshly imported",
                            creationDate = Instant.parse("2026-02-01T12:00:00Z"),
                            sortDate = Instant.parse("2026-02-01T12:00:00Z"),
                            isFavorite = true,
                            location = null,
                            ingestions = emptyList(),
                            ratings = emptyList(),
                            timedNotes = emptyList(),
                            bloodPressure = emptyList(),
                        )
                    ),
                customUnits = emptyList(),
                reminders = emptyList(),
                webhooks = emptyList(),
                substanceGroups = emptyList(),
                customSubstances = emptyList(),
                customSubstanceDetails = emptyList(),
                intakeLimits = emptyList(),
            )

        dao.replaceEverything(export)

        val imported = dao.getExperience(1)
        assertNotNull(imported)
        assertEquals("Imported experience", imported!!.title)
      }

  private fun buildSampleExperienceExport(t0: Instant): ExperienceSerializable =
      ExperienceSerializable(
          title = "Full Day",
          text = "Notes",
          creationDate = t0,
          sortDate = t0,
          isFavorite = false,
          location = LocationSerializable("Park", 52.5, 13.4),
          ingestions =
              listOf(
                  IngestionSerializable(
                      substanceName = "Caffeine",
                      time = t0,
                      endTime = null,
                      creationDate = t0,
                      administrationRoute = AdministrationRoute.ORAL,
                      dose = 100.0,
                      isDoseAnEstimate = false,
                      units = "mg",
                  )
              ),
          ratings =
              listOf(
                  RatingSerializable(
                      option = ShulginRatingOption.PLUS,
                      time = t0.plusSeconds(60),
                      creationDate = t0,
                  )
              ),
          timedNotes =
              listOf(
                  TimedNoteSerializable(
                      creationDate = t0,
                      time = t0.plusSeconds(120),
                      note = "Alert",
                      color = AdaptiveColor.BLUE,
                      isPartOfTimeline = true,
                  )
              ),
          bloodPressure =
              listOf(
                  BloodPressureSerializable(
                      time = t0,
                      systolic = 120,
                      diastolic = 80,
                      pulse = 65,
                  )
              ),
      )

  private fun buildFullExport(t0: Instant): JournalExport =
      JournalExport(
          experiences = listOf(buildSampleExperienceExport(t0)),
          substanceCompanions = listOf(SubstanceCompanion("Caffeine", AdaptiveColor.GREEN)),
          customSubstances =
              listOf(CustomSubstance(name = "CustomX", units = "mg", description = "d")),
          customUnits =
              listOf(
                  CustomUnitSerializable(
                      id = 5,
                      substanceName = "Caffeine",
                      name = "Espresso",
                      creationDate = t0,
                      administrationRoute = AdministrationRoute.ORAL,
                      dose = 60.0,
                      isEstimate = false,
                      isArchived = false,
                      unit = "shot",
                      unitPlural = "shots",
                      originalUnit = "mg",
                      note = "",
                  )
              ),
          intakeLimits =
              listOf(
                  IntakeLimitSerializable(
                      substanceName = "Caffeine",
                      creationDate = t0,
                      limitType = IntakeLimitType.DOSE,
                      maxDose = 400.0,
                      unit = "mg",
                      windowSeconds = 86_400,
                      warningPercent = 80,
                  )
              ),
      )

  @Test
  fun `replaceEverything batch inserts ingestions ratings notes bloodPressure companions customSubstances units and limits`() =
      runTest {
        val t0 = Instant.parse("2026-03-01T12:00:00Z")
        dao.replaceEverything(buildFullExport(t0))

        val fullExp = dao.getExperienceWithIngestionsCompanionsAndRatings(1)
        assertNotNull(fullExp)
        assertEquals(1, fullExp?.ingestionsWithCompanions?.size)
        assertEquals(1, fullExp?.ratings?.size)
        assertEquals(1, dao.getTimedNotes(1).size)
        assertEquals(1, dao.getAllBloodPressureReadings().size)
        assertEquals(1, dao.getAllSubstanceCompanions().size)
        assertEquals("CustomX", dao.getAllCustomSubstances().single().name)
        assertEquals("Espresso", dao.getAllCustomUnitsSorted().single().name)
        assertEquals(400.0, dao.getIntakeLimits().single().maxDose ?: 0.0, 0.001)
      }
}
