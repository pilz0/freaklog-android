package foo.pilz.freaklog.data.substanceshare

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceRepository
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.SubstanceGroupRepository
import foo.pilz.freaklog.data.room.experiences.entities.CustomUnit
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceGroup
import foo.pilz.freaklog.data.room.experiences.relations.SubstanceGroupWithItems
import foo.pilz.freaklog.data.substances.AdministrationRoute
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class SharedSubstanceGroupImporterTest {

  private lateinit var context: Context
  private val groupRepo = mockk<SubstanceGroupRepository>()
  private val customRepo = mockk<CustomSubstanceRepository>()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val json = Json { ignoreUnknownKeys = true }

  @Before
  fun setUp() {
    context = ApplicationProvider.getApplicationContext()
    coEvery { groupRepo.getWithItemsByName(any()) } returns null
    coEvery { groupRepo.create(any(), any()) } returns 1
    coEvery { groupRepo.delete(any()) } returns Unit
    coEvery { customRepo.getExistingNames(any()) } returns emptySet()
    coEvery { customRepo.insertFromShared(any()) } returns 1
    coEvery { experienceRepo.getAllCustomUnitsSorted() } returns emptyList()
    coEvery { experienceRepo.insert(any<CustomUnit>()) } returns 42
    coEvery { experienceRepo.withTransaction(any<suspend () -> Any?>()) } coAnswers
        {
          firstArg<suspend () -> Any?>().invoke()
        }
  }

  private fun validGroup(name: String = "Stack"): SharedGroup {
    val ref = SharedCustomUnitRef("LSD", "Tab", AdministrationRoute.ORAL)
    val unit =
        SharedCustomUnit(
            substanceName = "LSD",
            name = "Tab",
            administrationRoute = AdministrationRoute.ORAL,
            dose = 100.0,
            unit = "tab",
            originalUnit = "ug",
            note = "",
        )
    return SharedGroup(
        name = name,
        customSubstances = listOf(SharedSubstance("MyHerb", "mg", "desc")),
        customUnits = listOf(unit),
        items =
            listOf(
                SharedGroupItem(
                    sortOrder = 0,
                    substanceName = "LSD",
                    isCustomSubstance = false,
                    administrationRoute = AdministrationRoute.ORAL,
                    dose = 1.0,
                    units = "tab",
                    customUnitRef = ref,
                )
            ),
    )
  }

  private fun writeTempFile(text: String): Uri {
    val file = File.createTempFile("shared-group-", ".json", context.cacheDir)
    file.writeText(text)
    file.deleteOnExit()
    return Uri.fromFile(file)
  }

  @Test
  fun `isSafeToImport validates bounds duplicate units duplicate substances and item refs`() {
    val safe = validGroup()
    assertTrue(safe.isSafeToImport())

    val tooMany = safe.copy(items = List(1001) { safe.items.first().copy(customUnitRef = null) })
    assertFalse(tooMany.isSafeToImport())

    val duplicateUnits = safe.copy(customUnits = safe.customUnits + safe.customUnits)
    assertFalse(duplicateUnits.isSafeToImport())

    val duplicateSubstances =
        safe.copy(customSubstances = safe.customSubstances + safe.customSubstances)
    assertFalse(duplicateSubstances.isSafeToImport())

    val danglingRef =
        safe.copy(
            items =
                listOf(
                    safe.items
                        .first()
                        .copy(
                            customUnitRef =
                                SharedCustomUnitRef("LSD", "Missing", AdministrationRoute.ORAL)
                        )
                )
        )
    assertFalse(danglingRef.isSafeToImport())

    val mismatchedSubstanceRef =
        safe.copy(items = listOf(safe.items.first().copy(substanceName = "MDMA")))
    assertFalse(mismatchedSubstanceRef.isSafeToImport())
  }

  @Test
  fun `parseAndImportGroup handles stream parse version and new import cases`() = runTest {
    val missingUri = Uri.fromFile(File(context.cacheDir, "does-not-exist-123.json"))
    assertEquals(
        GroupImportResult.Failed(ImportFailure.OpenStream),
        parseAndImportGroup(context, missingUri, groupRepo, customRepo, experienceRepo),
    )

    val badJson = writeTempFile("{not valid")
    assertEquals(
        GroupImportResult.Failed(ImportFailure.Parse),
        parseAndImportGroup(context, badJson, groupRepo, customRepo, experienceRepo),
    )

    val newerVersion =
        json.encodeToString(
            SharedGroupEnvelope.serializer(),
            SharedGroupEnvelope(
                SHARED_SUBSTANCE_GROUP_FORMAT,
                SHARED_SUBSTANCE_GROUP_VERSION + 1,
                validGroup(),
            ),
        )
    assertEquals(
        GroupImportResult.Failed(ImportFailure.UnsupportedFormat),
        parseAndImportGroup(
            context,
            writeTempFile(newerVersion),
            groupRepo,
            customRepo,
            experienceRepo,
        ),
    )

    val validJson =
        json.encodeToString(
            SharedGroupEnvelope.serializer(),
            SharedGroupEnvelope(
                SHARED_SUBSTANCE_GROUP_FORMAT,
                SHARED_SUBSTANCE_GROUP_VERSION,
                validGroup(),
            ),
        )
    val result =
        parseAndImportGroup(
            context,
            writeTempFile(validJson),
            groupRepo,
            customRepo,
            experienceRepo,
        )
    assertEquals(GroupImportResult.Imported("Stack"), result)
    coVerify(exactly = 1) { customRepo.insertFromShared(match { it.substance.name == "MyHerb" }) }
    coVerify(exactly = 1) {
      groupRepo.create(
          match { it.name == "Stack" },
          match { it.size == 1 && it.first().customUnitId == 42 },
      )
    }
  }

  @Test
  fun `collision helpers support pending replace and keepBoth reusing identical units`() = runTest {
    val group = validGroup("Morning")
    val existingGroup = SubstanceGroup(id = 9, name = "Morning")
    coEvery { groupRepo.getWithItemsByName("Morning") } returns
        SubstanceGroupWithItems(existingGroup, emptyList())

    val validJson =
        json.encodeToString(
            SharedGroupEnvelope.serializer(),
            SharedGroupEnvelope(
                SHARED_SUBSTANCE_GROUP_FORMAT,
                SHARED_SUBSTANCE_GROUP_VERSION,
                group,
            ),
        )
    val pending =
        parseAndImportGroup(
            context,
            writeTempFile(validJson),
            groupRepo,
            customRepo,
            experienceRepo,
        )
    assertEquals(GroupImportResult.CollisionPending(group, "Morning"), pending)

    resolveGroupCollisionReplace(group, groupRepo, customRepo, experienceRepo)
    coVerify(exactly = 1) { groupRepo.delete(existingGroup) }
    coVerify(exactly = 1) { groupRepo.create(match { it.name == "Morning" }, any()) }

    val matchingUnit = group.customUnits.first().toEntity().copy(id = 77)
    coEvery { experienceRepo.getAllCustomUnitsSorted() } returns listOf(matchingUnit)
    coEvery { customRepo.getExistingNames(listOf("MyHerb")) } returns setOf("MyHerb")

    val renamed =
        resolveGroupCollisionKeepBoth(
            payload = group,
            existingNames = setOf("Morning"),
            groupRepo = groupRepo,
            customSubstanceRepo = customRepo,
            experienceRepo = experienceRepo,
        )
    assertTrue(renamed != "Morning")
    coVerify(exactly = 1) {
      groupRepo.create(
          match { it.name == renamed },
          match { it.first().customUnitId == 77 },
      )
    }
    coVerify(exactly = 1) { experienceRepo.insert(any<CustomUnit>()) }
  }

  @Test
  fun `parseAndImportGroup preserves trimmed saltForm and defaults legacy missing saltForm to null`() =
      runTest {
        val withSaltJson =
            """
            {
              "format": "$SHARED_SUBSTANCE_GROUP_FORMAT",
              "version": $SHARED_SUBSTANCE_GROUP_VERSION,
              "group": {
                "name": "SaltStack",
                "items": [
                  {
                    "sortOrder": 0,
                    "substanceName": "MDMA",
                    "isCustomSubstance": false,
                    "administrationRoute": "ORAL",
                    "dose": 100.0,
                    "units": "mg",
                    "saltForm": "  HCl  "
                  },
                  {
                    "sortOrder": 1,
                    "substanceName": "Caffeine",
                    "isCustomSubstance": false,
                    "administrationRoute": "ORAL",
                    "dose": 50.0,
                    "units": "mg",
                    "saltForm": "   "
                  },
                  {
                    "sortOrder": 2,
                    "substanceName": "LSD",
                    "isCustomSubstance": false,
                    "administrationRoute": "SUBLINGUAL",
                    "dose": 100.0,
                    "units": "ug"
                  }
                ]
              }
            }
            """
                .trimIndent()

        val result =
            parseAndImportGroup(
                context,
                writeTempFile(withSaltJson),
                groupRepo,
                customRepo,
                experienceRepo,
            )

        assertEquals(GroupImportResult.Imported("SaltStack"), result)
        coVerify(exactly = 1) {
          groupRepo.create(
              match { it.name == "SaltStack" },
              match {
                it.size == 3 &&
                    it[0].saltForm == "HCl" &&
                    it[1].saltForm == null &&
                    it[2].saltForm == null
              },
          )
        }
      }
}
