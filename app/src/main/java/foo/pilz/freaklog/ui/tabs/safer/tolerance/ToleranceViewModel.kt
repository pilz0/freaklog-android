package foo.pilz.freaklog.ui.tabs.safer.tolerance

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceProfiles
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class ToleranceViewModel
@Inject
constructor(
    private val toleranceCalculator: ToleranceCalculator,
    private val substanceRepo: SubstanceRepository,
    private val experienceRepo: ExperienceRepository,
    private val customProfiles: CustomSubstanceProfiles,
) : ViewModel() {

  private val _recentTolerances = MutableStateFlow<List<ToleranceEstimate>>(emptyList())
  val recentTolerances: StateFlow<List<ToleranceEstimate>> = _recentTolerances

  private val _searchedTolerance = MutableStateFlow<ToleranceEstimate?>(null)
  val searchedTolerance: StateFlow<ToleranceEstimate?> = _searchedTolerance

  private val _isLoading = MutableStateFlow(true)
  val isLoading: StateFlow<Boolean> = _isLoading

  var searchText by mutableStateOf("")
    private set

  private val builtInSubstanceNames by lazy { substanceRepo.getAllSubstances().map { it.name } }

  private var lastProfilesRef: Map<String, *>? = null
  private var cachedAllNames: List<String> = emptyList()
  private var lastSuggestionsQuery: String? = null
  private var lastSuggestionsProfilesRef: Map<String, *>? = null
  private var cachedSuggestions: List<String> = emptyList()
  private var selectJob: Job? = null

  private fun allSubstanceNames(profiles: Map<String, *>): List<String> {
    if (profiles !== lastProfilesRef) {
      val seen = HashSet<String>()
      val merged = ArrayList<String>(builtInSubstanceNames.size + profiles.size)
      for (name in builtInSubstanceNames) {
        if (seen.add(name.trim().lowercase(Locale.ROOT))) {
          merged.add(name)
        }
      }
      for (name in profiles.keys) {
        if (seen.add(name.trim().lowercase(Locale.ROOT))) {
          merged.add(name)
        }
      }
      cachedAllNames = merged
      lastProfilesRef = profiles
    }
    return cachedAllNames
  }

  val searchSuggestions: List<String>
    get() {
      val query = searchText
      if (query.isBlank()) return emptyList()
      val profiles = customProfiles.byNameFlow.value
      if (query == lastSuggestionsQuery && profiles === lastSuggestionsProfilesRef) {
        return cachedSuggestions
      }
      val lower = query.lowercase(Locale.ROOT)
      val results = ArrayList<String>(5)
      for (name in allSubstanceNames(profiles)) {
        if (name.contains(lower, ignoreCase = true)) {
          results.add(name)
          if (results.size == 5) break
        }
      }
      lastSuggestionsQuery = query
      lastSuggestionsProfilesRef = profiles
      cachedSuggestions = results
      return results
    }

  init {
    viewModelScope.launch {
      val now = Instant.now()
      val since = now.minus(90, ChronoUnit.DAYS)
      val recentIngestions = experienceRepo.getLatestIngestionOfEverySubstanceSinceDate(since)
      val substanceNames =
          recentIngestions
              .distinctBy { it.substanceName.trim().lowercase(Locale.ROOT) }
              .map { it.substanceName }

      val estimates =
          substanceNames
              .mapNotNull { name ->
                toleranceCalculator.calculate(name)
              }
              .distinctBy { it.substanceName }
              .filter { estimate ->
                val lastUse = estimate.lastIngestionTime ?: return@filter false
                val daysSinceUse = Duration.between(lastUse, now).toDays()
                estimate.toleranceLevel > 0f || daysSinceUse <= estimate.zeroDays.toLong() + 7
              }
              .sortedByDescending { it.toleranceLevel }

      _recentTolerances.value = estimates
      _isLoading.value = false
    }
  }

  fun onSearchTextChange(text: String) {
    searchText = text
    selectJob?.cancel()
    _searchedTolerance.value = null
  }

  fun onSelectSubstance(substanceName: String) {
    searchText = substanceName
    selectJob?.cancel()
    selectJob = viewModelScope.launch {
      _searchedTolerance.value = toleranceCalculator.calculate(substanceName)
    }
  }
}
