package foo.pilz.freaklog.ui.tabs.settings.wrapped

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import foo.pilz.freaklog.data.room.experiences.ExperienceDao
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

@HiltViewModel
internal class WrappedViewModel
@Inject
constructor(preferences: UserPreferences, dao: ExperienceDao) : ViewModel() {
  val enabled: StateFlow<Boolean?> =
      preferences.funnyConfigFlow
          .map { it.isUltraFunModeEnabled }
          .stateIn(viewModelScope, SharingStarted.Eagerly, null)

  val years: StateFlow<List<WrappedYear>?> =
      dao.getWrappedEntries()
          .map { wrappedYears(it, Instant.now(), ZoneId.systemDefault()) }
          .flowOn(Dispatchers.Default)
          .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}
