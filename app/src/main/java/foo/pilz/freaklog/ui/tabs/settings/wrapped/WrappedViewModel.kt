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

  // The screen subscribes to this cold Room flow only after the mode is confirmed on.
  val years =
      dao.getWrappedEntries()
          .map { wrappedYears(it, Instant.now(), ZoneId.systemDefault()) }
          .flowOn(Dispatchers.Default)
}
