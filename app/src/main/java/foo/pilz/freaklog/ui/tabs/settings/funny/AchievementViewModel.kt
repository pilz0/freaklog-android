package foo.pilz.freaklog.ui.tabs.settings.funny

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import foo.pilz.freaklog.data.room.experiences.CustomRecipeRepository
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.CustomRecipe
import foo.pilz.freaklog.data.room.experiences.entities.CustomUnit
import foo.pilz.freaklog.data.room.experiences.entities.IntakeLimit
import foo.pilz.freaklog.data.room.experiences.relations.ExperienceWithIngestionsTimedNotesAndRatings
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.ui.tabs.journal.addingestion.interactions.InteractionChecker
import foo.pilz.freaklog.ui.tabs.settings.intakelimits.LimitIngestion
import foo.pilz.freaklog.ui.tabs.settings.intakelimits.LimitKeeping
import foo.pilz.freaklog.ui.tabs.settings.intakelimits.limitKeeping
import java.time.Instant
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class AchievementViewModel
@Inject
constructor(
    experienceRepo: ExperienceRepository,
    private val substanceRepo: SubstanceRepository,
    customRecipeRepository: CustomRecipeRepository,
    private val achievementPreferences: AchievementPreferences,
    interactionChecker: InteractionChecker,
    @ApplicationContext context: Context,
) : ViewModel() {

  private val defsFlow = flow { emit(loadAchievements(context)) }.flowOn(Dispatchers.IO)

  private data class AchievementInputs(
      val experiences: List<ExperienceWithIngestionsTimedNotesAndRatings>,
      val customUnits: List<CustomUnit>,
      val customRecipes: List<CustomRecipe>,
      val intakeLimits: List<IntakeLimit>,
      val allIngestions: List<IngestionWithCompanionAndCustomUnit>,
  )

  private val journalInputsFlow =
      combine(
              experienceRepo.getAllExperiencesWithIngestionsTimedNotesAndRatingsFlow(),
              experienceRepo.getAllCustomUnitsFlow(),
              customRecipeRepository.getActiveRecipesFlow(),
              experienceRepo.getIntakeLimitsFlow(),
              experienceRepo.getSortedIngestionsWithSubstanceCompanionsFlow(),
          ) { experiences, customUnits, recipes, limits, allIngestions ->
            AchievementInputs(experiences, customUnits, recipes, limits, allIngestions)
          }
          .distinctUntilChanged()

  /** Null until the first evaluation finished. */
  val achievementsFlow: StateFlow<List<UnlockedAchievement>?> =
      combine(defsFlow, journalInputsFlow) { defs, inputs ->
            val experiences = inputs.experiences
            val allIngestions = experiences.flatMap { it.ingestions }
            val allTimedNotes = experiences.flatMap { it.timedNotes }
            val allRatings = experiences.flatMap { it.ratings }
            val limits = limitKeepingOf(inputs.intakeLimits, inputs.allIngestions)

            val evaluationContext = currentCoroutineContext()
            val ctx =
                AchievementContext(
                    experiences = experiences,
                    allIngestions = allIngestions,
                    allTimedNotes = allTimedNotes,
                    allRatings = allRatings,
                    customUnits = inputs.customUnits,
                    customRecipes = inputs.customRecipes,
                    substanceRepo = substanceRepo,
                    interactionChecker = interactionChecker,
                    limits = limits,
                    checkActive = { evaluationContext.ensureActive() },
                )

            defs.map { def ->
              currentCoroutineContext().ensureActive()
              UnlockedAchievement(
                  def = def,
                  unlocked =
                      runCatching { evaluateAchievement(def.condition, ctx) }.getOrDefault(false),
              )
            }
          }
          .flowOn(Dispatchers.Default)
          .stateIn(
              scope = viewModelScope,
              started = SharingStarted.Eagerly,
              initialValue = null,
          )

  private fun limitKeepingOf(
      limits: List<IntakeLimit>,
      allIngestions: List<IngestionWithCompanionAndCustomUnit>,
  ): List<LimitKeeping> {
    val enabledLimits = limits.filter { it.isEnabled }
    if (enabledLimits.isEmpty()) return emptyList()
    val now = Instant.now()
    val ownBySubstance =
        allIngestions
            .filter { it.ingestion.consumerName == null }
            .groupBy({ it.ingestion.substanceName }) {
              LimitIngestion(it.pureDose, it.originalUnit, it.ingestion.time)
            }
    return enabledLimits.map { limitKeeping(it, ownBySubstance[it.substanceName].orEmpty(), now) }
  }

  val seenIdsFlow: StateFlow<Set<String>> =
      achievementPreferences.seenIdsFlow.stateIn(
          scope = viewModelScope,
          started = SharingStarted.WhileSubscribed(5000),
          initialValue = emptySet(),
      )

  fun markAllUnlockedAsSeen() {
    viewModelScope.launch {
      val unlocked =
          achievementsFlow.value.orEmpty().filter { it.unlocked }.map { it.def.id }.toSet()
      achievementPreferences.markSeen(unlocked)
    }
  }
}
