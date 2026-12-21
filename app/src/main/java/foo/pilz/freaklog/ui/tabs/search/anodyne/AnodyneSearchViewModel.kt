package foo.pilz.freaklog.ui.tabs.search.anodyne

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import foo.pilz.freaklog.data.anodyne.AnodyneRepository
import foo.pilz.freaklog.data.anodyne.model.AnodyneIndexEntry
import java.util.Locale
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface AnodyneSearchState {
  data object Loading : AnodyneSearchState

  data class Success(val entries: List<AnodyneIndexEntry>) : AnodyneSearchState

  data class Error(val message: String) : AnodyneSearchState
}

@HiltViewModel
class AnodyneSearchViewModel
@Inject
constructor(
    private val repository: AnodyneRepository,
    savedStateHandle: SavedStateHandle,
) : ViewModel() {

  private class IndexedEntry(
      val entry: AnodyneIndexEntry,
      val titleLower: String,
      val abbrevLowers: List<String>,
      val classLowers: List<String>,
  )

  private val initialQuery: String = savedStateHandle.get<String>("query") ?: ""
  private val _searchQuery = MutableStateFlow(initialQuery)
  val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()
  val queryFlow: StateFlow<String> = _searchQuery.asStateFlow()

  private var indexedEntries: List<IndexedEntry> = emptyList()
  private val isLoadingFlow = MutableStateFlow(true)
  private val errorMessageFlow = MutableStateFlow<String?>(null)

  private val _filteredEntries = MutableStateFlow<List<AnodyneIndexEntry>>(emptyList())
  val filteredEntries: StateFlow<List<AnodyneIndexEntry>> = _filteredEntries.asStateFlow()

  val state: StateFlow<AnodyneSearchState> =
      combine(
              filteredEntries,
              isLoadingFlow,
              errorMessageFlow,
          ) { filtered, isLoading, error ->
            if (isLoading && filtered.isEmpty() && error == null) {
              AnodyneSearchState.Loading
            } else if (error != null && filtered.isEmpty()) {
              AnodyneSearchState.Error(error)
            } else {
              AnodyneSearchState.Success(filtered)
            }
          }
          .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AnodyneSearchState.Loading)

  init {
    loadIndex()
  }

  fun onSearchQueryChange(newQuery: String) {
    _searchQuery.value = newQuery
    _filteredEntries.value = filterAndRankIndexed(indexedEntries, newQuery)
  }

  fun onQueryChange(newQuery: String) {
    onSearchQueryChange(newQuery)
  }

  fun refresh() {
    loadIndex()
  }

  private fun loadIndex() {
    viewModelScope.launch {
      isLoadingFlow.value = true
      errorMessageFlow.value = null
      val result = repository.getIndexEntries()
      result.fold(
          onSuccess = { entries ->
            val indexed = entries.map(::toIndexedEntry).sortedBy { it.titleLower }
            indexedEntries = indexed
            _filteredEntries.value = filterAndRankIndexed(indexed, _searchQuery.value)
          },
          onFailure = { error ->
            errorMessageFlow.value = error.message ?: "Failed to load index"
          },
      )
      isLoadingFlow.value = false
    }
  }

  private fun toIndexedEntry(entry: AnodyneIndexEntry): IndexedEntry =
      IndexedEntry(
          entry = entry,
          titleLower = entry.title.lowercase(Locale.ROOT),
          abbrevLowers = entry.abbreviations.map { it.lowercase(Locale.ROOT) },
          classLowers = entry.classes.map { it.lowercase(Locale.ROOT) },
      )

  private fun filterAndRankIndexed(
      entries: List<IndexedEntry>,
      query: String,
  ): List<AnodyneIndexEntry> {
    val q = query.trim().lowercase(Locale.ROOT)
    if (q.isEmpty()) {
      return entries.map { it.entry }
    }
    return entries
        .mapNotNull { item ->
          val score =
              when {
                item.titleLower == q -> 0
                item.abbrevLowers.any { it == q } -> 1
                item.titleLower.startsWith(q) -> 2
                item.abbrevLowers.any { it.startsWith(q) } -> 3
                item.titleLower.contains(q) -> 4
                item.abbrevLowers.any { it.contains(q) } -> 5
                item.classLowers.any { it.contains(q) } -> 6
                else -> -1
              }
          if (score >= 0) score to item else null
        }
        .sortedWith(compareBy({ it.first }, { it.second.titleLower }))
        .map { it.second.entry }
  }

  internal fun filterAndRank(
      entries: List<AnodyneIndexEntry>,
      query: String,
  ): List<AnodyneIndexEntry> =
      filterAndRankIndexed(
          entries.map(::toIndexedEntry).sortedBy { it.titleLower },
          query,
      )
}
