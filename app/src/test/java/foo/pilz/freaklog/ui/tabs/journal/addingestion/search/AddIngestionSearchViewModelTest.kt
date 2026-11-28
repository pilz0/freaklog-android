package foo.pilz.freaklog.ui.tabs.journal.addingestion.search

import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.SubstanceGroupRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.room.experiences.entities.CustomUnit
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceGroup
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceGroupItem
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.room.experiences.relations.SubstanceGroupWithItems
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.Substance
import foo.pilz.freaklog.data.substances.classes.SubstanceWithCategories
import foo.pilz.freaklog.data.substances.repositories.SearchRepository
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.tabs.journal.addingestion.search.suggestion.models.Suggestion
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AddIngestionSearchViewModelTest {

  private val testDispatcher = UnconfinedTestDispatcher()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val substanceGroupRepo = mockk<SubstanceGroupRepository>()
  private val substanceRepo = mockk<SubstanceRepository>()
  private val searchRepo = mockk<SearchRepository>()
  private val t1 = Instant.parse("2026-02-01T10:00:00Z")
  private val t2 = Instant.parse("2026-02-02T10:00:00Z")
  private val t3 = Instant.parse("2026-02-03T10:00:00Z")

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    every { experienceRepo.getSortedLastUsedSubstanceNamesFlow(any()) } returns
        flowOf(listOf("LSD"))
    every { substanceGroupRepo.getGroupsWithItemsFlow() } returns flowOf(emptyList())
    every { experienceRepo.getCustomUnitsFlow(false) } returns flowOf(emptyList())
    every { experienceRepo.getCustomSubstancesFlow() } returns flowOf(emptyList())
    every { experienceRepo.getSortedIngestionsWithSubstanceCompanionsFlow(any()) } returns
        flowOf(emptyList())
    every { substanceRepo.getSubstance(any()) } returns null
    every { searchRepo.getMatchingSubstances(any(), any(), any()) } returns emptyList()
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun substance(name: String) =
      Substance(
          name = name,
          commonNames = emptyList(),
          url = "",
          isApproved = true,
          tolerance = null,
          crossTolerances = emptyList(),
          addictionPotential = null,
          toxicities = emptyList(),
          categories = emptyList(),
          summary = null,
          effectsSummary = null,
          dosageRemark = null,
          generalRisks = null,
          longtermRisks = null,
          saferUse = emptyList(),
          interactions = null,
          roas = emptyList(),
      )

  private fun customUnit(
      id: Int,
      name: String,
      substanceName: String,
      archived: Boolean = false,
      note: String = "blotter",
  ) =
      CustomUnit(
          id = id,
          substanceName = substanceName,
          name = name,
          administrationRoute = AdministrationRoute.ORAL,
          dose = 100.0,
          estimatedDoseStandardDeviation = null,
          isEstimate = false,
          isArchived = archived,
          unit = "tab",
          originalUnit = "ug",
          note = note,
      )

  private fun createVm() =
      AddIngestionSearchViewModel(
          experienceRepo = experienceRepo,
          substanceGroupRepo = substanceGroupRepo,
          substanceRepo = substanceRepo,
          searchRepo = searchRepo,
      )

  @Test
  fun `search filters substances groups custom units and custom substances`() =
      runTest(testDispatcher) {
        val lsd = SubstanceWithCategories(substance("LSD"), emptyList())
        every { searchRepo.getMatchingSubstances("", emptyList(), listOf("LSD")) } returns
            listOf(lsd)
        every { searchRepo.getMatchingSubstances("blotter", emptyList(), listOf("LSD")) } returns
            emptyList()
        every { substanceGroupRepo.getGroupsWithItemsFlow() } returns
            flowOf(
                listOf(
                    SubstanceGroupWithItems(
                        SubstanceGroup(id = 1, name = "Weekend"),
                        listOf(
                            SubstanceGroupItem(
                                sortOrder = 0,
                                substanceName = "Caffeine",
                                administrationRoute = AdministrationRoute.ORAL,
                            )
                        ),
                    ),
                    SubstanceGroupWithItems(
                        SubstanceGroup(id = 2, name = "Other"),
                        emptyList(),
                    ),
                )
            )
        every { experienceRepo.getCustomUnitsFlow(false) } returns
            flowOf(
                listOf(
                    customUnit(1, "Square", "LSD"),
                    customUnit(2, "Cap", "MDMA", note = "capsule"),
                )
            )
        every { experienceRepo.getCustomSubstancesFlow() } returns
            flowOf(
                listOf(CustomSubstance(id = 1, name = "SpecialTea", units = "mg", description = ""))
            )

        val vm = createVm()
        try {
          val initialSubs =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) { vm.filteredSubstancesFlow.first { it.isNotEmpty() } }
              }
          assertEquals(listOf("LSD"), initialSubs.map { it.name })

          vm.updateSearchText("blotter")
          val units =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) {
                  vm.filteredCustomUnitsFlow.first { it.size == 1 && it.first().name == "Square" }
                }
              }
          assertEquals(1, units.size)

          vm.updateSearchText("caff")
          val groups =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) { vm.filteredSubstanceGroupsFlow.first { it.size == 1 } }
              }
          assertEquals("Weekend", groups.single().group.name)

          vm.updateSearchText("tea")
          val customs =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) { vm.filteredCustomSubstancesFlow.first { it.size == 1 } }
              }
          assertEquals("SpecialTea", customs.single().name)
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  private fun buildSuggestionIngestions(
      activeUnit: CustomUnit,
      archivedUnit: CustomUnit,
  ): List<IngestionWithCompanionAndCustomUnit> {
    val lsdCompanion = SubstanceCompanion("LSD", AdaptiveColor.PURPLE)
    val mdmaCompanion = SubstanceCompanion("MDMA", AdaptiveColor.BLUE)
    val teaCompanion = SubstanceCompanion("Oolong", AdaptiveColor.GREEN)
    val mdmaIngestions =
        (1..10).map { i ->
          IngestionWithCompanionAndCustomUnit(
              EntityBuilders.ingestion(
                  id = i,
                  substanceName = "MDMA",
                  dose = i * 10.0,
                  units = "mg",
                  time = t1,
                  creationDate = t1.plusSeconds(i.toLong()),
              ),
              mdmaCompanion,
              null,
          )
        }
    val others =
        listOf(
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(
                    id = 20,
                    substanceName = "LSD",
                    dose = 1.0,
                    units = "drop",
                    time = t3,
                    creationDate = t3,
                    customUnitId = 1,
                ),
                lsdCompanion,
                activeUnit,
            ),
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(
                    id = 21,
                    substanceName = "LSD",
                    dose = 2.0,
                    units = "drop",
                    time = t3,
                    creationDate = t3,
                    customUnitId = 2,
                ),
                lsdCompanion,
                archivedUnit,
            ),
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(
                    id = 22,
                    substanceName = "Oolong",
                    dose = 100.0,
                    units = "ml",
                    time = t2,
                    creationDate = t2,
                ),
                teaCompanion,
                null,
            ),
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(id = 23, substanceName = "MDMA", time = t1),
                null,
                null,
            ),
            IngestionWithCompanionAndCustomUnit(
                EntityBuilders.ingestion(id = 24, substanceName = "UnknownX", time = t3),
                SubstanceCompanion("UnknownX", AdaptiveColor.RED),
                null,
            ),
        )
    return mdmaIngestions + others
  }

  @Test
  fun `filteredSuggestions builds sorted suggestions excludes archived units and caps doses`() =
      runTest(testDispatcher) {
        val lsdSub = substance("LSD")
        val mdmaSub = substance("MDMA")
        val customTea = CustomSubstance(id = 5, name = "Oolong", units = "ml", description = "")
        val activeUnit = customUnit(1, "Drop", "LSD", archived = false)
        val archivedUnit = customUnit(2, "OldDrop", "LSD", archived = true)

        every { substanceRepo.getSubstance("LSD") } returns lsdSub
        every { substanceRepo.getSubstance("MDMA") } returns mdmaSub
        every { searchRepo.getMatchingSubstances("", any(), any()) } returns
            listOf(
                SubstanceWithCategories(lsdSub, emptyList()),
                SubstanceWithCategories(mdmaSub, emptyList()),
            )
        every { experienceRepo.getCustomSubstancesFlow() } returns flowOf(listOf(customTea))
        every { experienceRepo.getSortedIngestionsWithSubstanceCompanionsFlow(any()) } returns
            flowOf(buildSuggestionIngestions(activeUnit, archivedUnit))

        val vm = createVm()
        try {
          val suggestions =
              withContext(Dispatchers.Default) {
                withTimeout(5_000) { vm.filteredSuggestions.first { it.size == 3 } }
              }
          assertTrue(suggestions[0] is Suggestion.CustomUnitSuggestion)
          assertTrue(suggestions[1] is Suggestion.CustomSubstanceSuggestion)
          val pureMdma = suggestions[2] as Suggestion.PureSubstanceSuggestion
          assertEquals(8, pureMdma.dosesAndUnit.size)
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
