/*
 * Copyright (c) 2026. Freaklog.
 * This file is part of Freaklog.
 *
 * Freaklog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 *
 * Freaklog is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with Freaklog.  If not, see https://www.gnu.org/licenses/gpl-3.0.en.html.
 */

package foo.pilz.freaklog.data.export

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import foo.pilz.freaklog.data.room.AppDatabase
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.CustomCategoryAssignment
import foo.pilz.freaklog.data.room.experiences.entities.CustomRecipe
import foo.pilz.freaklog.data.room.experiences.entities.CustomRecipeComponent
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceGroup
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceGroupItem
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.data.room.webhooks.entities.Webhook
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.testing.EntityBuilders
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Everything a backup writes must come back on restore. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExportRoundTripTest {
  private val lenientJson = Json { ignoreUnknownKeys = true }
  private lateinit var db: AppDatabase
  private lateinit var repository: ExperienceRepository

  @Before
  fun setUp() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    repository =
        ExperienceRepository(
            db,
            db.experienceDao(),
            db.reminderDao(),
            db.webhookDao(),
            db.ingestionWebhookMessageDao(),
            context,
        )
  }

  @After fun tearDown() = db.close()

  @Test
  fun recipesFormulationsIngestionDetailsAndCategoriesSurviveARestore() = runTest {
    val dao = db.experienceDao()
    val experienceId = dao.insert(EntityBuilders.experience()).toInt()
    dao.insert(
        EntityBuilders.ingestion(
                substanceName = "Methylphenidate",
                experienceId = experienceId,
                administrationSite = "left nostril",
            )
            .copy(formulationName = "Medikinet retard")
    )
    db.customRecipeDao()
        .insertRecipeWithComponents(
            CustomRecipe(name = "Morning"),
            listOf(
                CustomRecipeComponent(
                    customRecipeId = 0,
                    substanceName = "Caffeine",
                    dose = 100.0,
                    isDoseAnEstimate = false,
                    estimatedDoseStandardDeviation = null,
                    units = "mg",
                    administrationRoute = AdministrationRoute.ORAL,
                )
            ),
        )
    val substanceId =
        dao.insert(CustomSubstance(name = "Only categories", units = "mg", description = ""))
            .toInt()
    dao.insert(
        CustomCategoryAssignment(customSubstanceId = substanceId, categoryName = "stimulant")
    )

    val json = buildJournalExportJson(repository, WebhookRepository(db.webhookDao()))
    repository.deleteEverything()
    repository.replaceEverything(lenientJson.decodeFromString(json))

    val ingestion = dao.getSortedIngestionsFlow().first().single()
    assertThat(ingestion.administrationSite).isEqualTo("left nostril")
    assertThat(ingestion.formulationName).isEqualTo("Medikinet retard")
    val recipe = db.customRecipeDao().getAllRecipesWithComponents().single()
    assertThat(recipe.recipe.name).isEqualTo("Morning")
    assertThat(recipe.components.map { it.substanceName }).containsExactly("Caffeine")
    assertThat(
            dao.getCustomSubstanceWithEverythingByName("Only categories")!!.categories.map {
              it.categoryName
            }
        )
        .containsExactly("stimulant")
  }

  @Test
  fun legacyExportsWithCustomFormulationsStillRestoreFormulationName() = runTest {
    val legacyJson =
        """
        {
          "experiences": [
            {
              "title": "Study session",
              "text": "",
              "creationDate": 1700000000000,
              "sortDate": 1700000000000,
              "ingestions": [
                {
                  "substanceName": "Methylphenidate",
                  "time": 1700000000000,
                  "endTime": null,
                  "creationDate": 1700000000000,
                  "administrationRoute": "ORAL",
                  "dose": 20.0,
                  "isDoseAnEstimate": false,
                  "estimatedDoseStandardDeviation": null,
                  "units": "mg",
                  "formulationName": "Medikinet retard",
                  "customFormulationId": 7
                }
              ]
            }
          ],
          "customFormulations": [
            {
              "id": 7,
              "substanceName": "Methylphenidate",
              "baseRoa": "ORAL",
              "name": "Medikinet retard"
            }
          ]
        }
        """
            .trimIndent()

    val export = lenientJson.decodeFromString<JournalExport>(legacyJson)
    repository.replaceEverything(export)

    val ingestion = db.experienceDao().getSortedIngestionsFlow().first().single()
    assertThat(ingestion.substanceName).isEqualTo("Methylphenidate")
    assertThat(ingestion.formulationName).isEqualTo("Medikinet retard")
  }

  @Test
  fun webhookTimedNoteSettingsSurviveRoundTripAndLegacyImportsDefaultToEnabled() = runTest {
    val webhookRepo = WebhookRepository(db.webhookDao())
    webhookRepo.insert(
        Webhook(
            name = "Friends",
            url = "https://discord.com/api/webhooks/123/secret",
            displayName = "Alice",
            isEnabled = true,
            sendTimedNotes = false,
            timedNoteTemplate = "[{time}] {note}",
        )
    )

    val json = buildJournalExportJson(repository, webhookRepo)
    repository.deleteEverything()
    repository.replaceEverything(lenientJson.decodeFromString(json))

    val restored = webhookRepo.getAll().single()
    assertThat(restored.isEnabled).isEqualTo(false)
    assertThat(restored.sendTimedNotes).isEqualTo(false)
    assertThat(restored.timedNoteTemplate).isEqualTo("[{time}] {note}")

    val legacyJson =
        """
        {
          "webhooks": [
            {
              "name": "Legacy",
              "url": "https://discord.com/api/webhooks/456/REDACTED"
            }
          ]
        }
        """
            .trimIndent()
    repository.replaceEverything(lenientJson.decodeFromString(legacyJson))

    val legacyRestored = webhookRepo.getAll().single()
    assertThat(legacyRestored.sendTimedNotes).isEqualTo(true)
    assertThat(legacyRestored.timedNoteTemplate).isEqualTo("")
    assertThat(legacyRestored.sendBloodPressure).isEqualTo(false)
    assertThat(legacyRestored.bloodPressureTemplate).isEqualTo("")
  }

  @Test
  fun webhookBloodPressureSettingsSurviveRoundTripAndDefaultToOptInDisabled() = runTest {
    val webhookRepo = WebhookRepository(db.webhookDao())
    webhookRepo.insert(
        Webhook(
            name = "Friends",
            url = "https://discord.com/api/webhooks/123/secret",
            displayName = "Alice",
            isEnabled = true,
            sendBloodPressure = true,
            bloodPressureTemplate = "{user}: {systolic}/{diastolic}",
        )
    )

    val json = buildJournalExportJson(repository, webhookRepo)
    repository.deleteEverything()
    repository.replaceEverything(lenientJson.decodeFromString(json))

    val restored = webhookRepo.getAll().single()
    assertThat(restored.sendBloodPressure).isEqualTo(true)
    assertThat(restored.bloodPressureTemplate).isEqualTo("{user}: {systolic}/{diastolic}")
  }

  @Test
  fun substanceGroupItemSaltFormSurvivesRoundTripAndLegacyExportsDefaultToNull() = runTest {
    val dao = db.experienceDao()
    dao.insertSubstanceGroupWithItems(
        SubstanceGroup(name = "Salted"),
        listOf(
            SubstanceGroupItem(
                sortOrder = 0,
                substanceName = "MDMA",
                administrationRoute = AdministrationRoute.ORAL,
                dose = 100.0,
                units = "mg",
                saltForm = "HCl",
            )
        ),
    )

    val json = buildJournalExportJson(repository, WebhookRepository(db.webhookDao()))
    repository.deleteEverything()
    repository.replaceEverything(lenientJson.decodeFromString(json))

    val restoredItem = dao.getSubstanceGroupsWithItems().single().sortedItems.single()
    assertThat(restoredItem.saltForm).isEqualTo("HCl")

    val legacyJson =
        """
        {
          "substanceGroups": [
            {
              "name": "LegacyGroup",
              "items": [
                {
                  "sortOrder": 0,
                  "substanceName": "Caffeine",
                  "administrationRoute": "ORAL",
                  "dose": 100.0,
                  "units": "mg"
                }
              ]
            }
          ]
        }
        """
            .trimIndent()
    repository.replaceEverything(lenientJson.decodeFromString(legacyJson))

    val legacyRestored = dao.getSubstanceGroupsWithItems().single().sortedItems.single()
    assertThat(legacyRestored.substanceName).isEqualTo("Caffeine")
    assertThat(legacyRestored.saltForm).isEqualTo(null)
  }
}
