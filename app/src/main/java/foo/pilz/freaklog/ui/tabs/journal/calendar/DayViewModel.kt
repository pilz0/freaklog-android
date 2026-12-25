/*
 * Copyright (c) 2024. Isaak Hanimann.
 * This file is part of PsychonautWiki Journal.
 *
 * PsychonautWiki Journal is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 *
 * PsychonautWiki Journal is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with PsychonautWiki Journal.  If not, see https://www.gnu.org/licenses/gpl-3.0.en.html.
 */

package foo.pilz.freaklog.ui.tabs.journal.calendar

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kizitonwose.calendar.core.CalendarDay
import dagger.hilt.android.lifecycle.HiltViewModel
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@HiltViewModel
class DayViewModel
@Inject
constructor(
    val experienceRepo: ExperienceRepository,
) : ViewModel() {

  companion object {
    internal const val MAX_CACHED_MONTHS = 36
  }

  private val _monthData =
      MutableStateFlow<Map<YearMonth, Map<LocalDate, ExperienceInfo>>>(emptyMap())
  val monthData: StateFlow<Map<YearMonth, Map<LocalDate, ExperienceInfo>>> =
      _monthData.asStateFlow()

  private val cacheMutex = Mutex()
  private val monthCache = LinkedHashMap<YearMonth, Map<LocalDate, ExperienceInfo>>()
  private val inFlightMonths = mutableSetOf<YearMonth>()
  private var pinnedMonths: Set<YearMonth> = emptySet()

  fun ensureMonthLoaded(yearMonth: YearMonth) {
    ensureMonthsLoaded(listOf(yearMonth))
  }

  fun ensureMonthsLoaded(months: Collection<YearMonth>) {
    val distinct = months.distinct()
    if (distinct.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
      val missing = cacheMutex.withLock {
        pinnedMonths = distinct.toSet()
        var promoted = false
        for (ym in distinct) {
          val existing = monthCache.remove(ym)
          if (existing != null) {
            monthCache[ym] = existing
            promoted = true
          }
        }
        if (promoted) {
          _monthData.value = LinkedHashMap(monthCache)
        }
        distinct.filter { it !in monthCache && inFlightMonths.add(it) }
      }
      if (missing.isEmpty()) return@launch
      loadAndStoreMonths(missing)
    }
  }

  /** Reloads [months] and forgets the other ones, which load again when they are scrolled to. */
  fun refreshMonths(months: Collection<YearMonth>) {
    val distinct = months.distinct()
    if (distinct.isEmpty()) return
    viewModelScope.launch(Dispatchers.IO) {
      val toLoad = cacheMutex.withLock {
        pinnedMonths = distinct.toSet()
        monthCache.keys.retainAll(pinnedMonths)
        distinct.filter { inFlightMonths.add(it) }
      }
      if (toLoad.isEmpty()) return@launch
      loadAndStoreMonths(toLoad)
    }
  }

  private suspend fun loadAndStoreMonths(months: List<YearMonth>) {
    val loadedPairs =
        kotlinx.coroutines.coroutineScope {
          months
              .map { ym ->
                async {
                  try {
                    ym to loadMonthInfo(ym)
                  } catch (ce: CancellationException) {
                    cacheMutex.withLock { inFlightMonths.remove(ym) }
                    throw ce
                  } catch (e: Exception) {
                    android.util.Log.w("DayViewModel", "Failed to load month $ym", e)
                    null
                  }
                }
              }
              .awaitAll()
              .filterNotNull()
        }
    cacheMutex.withLock {
      inFlightMonths.removeAll(months.toSet())
      for ((ym, info) in loadedPairs) {
        monthCache.remove(ym)
        monthCache[ym] = info
      }
      if (loadedPairs.isNotEmpty()) {
        val iter = monthCache.entries.iterator()
        while (monthCache.size > MAX_CACHED_MONTHS && iter.hasNext()) {
          val entry = iter.next()
          if (entry.key !in pinnedMonths) {
            iter.remove()
          }
        }
        _monthData.value = LinkedHashMap(monthCache)
      }
    }
  }

  internal suspend fun loadMonthInfo(
      yearMonth: YearMonth,
      zone: ZoneId = ZoneId.systemDefault(),
  ): Map<LocalDate, ExperienceInfo> {
    val startOfMonth = yearMonth.atDay(1).atStartOfDay(zone).toInstant()
    val startOfNextMonth = yearMonth.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant()
    val ingestions =
        experienceRepo.getIngestionsWithCompanions(
            fromInstant = startOfMonth,
            toInstant = startOfNextMonth,
        )
    if (ingestions.isEmpty()) return emptyMap()
    return ingestions
        .groupBy { it.ingestion.time.atZone(zone).toLocalDate() }
        .mapValues { (_, entries) ->
          ExperienceInfo(
              experienceIds = entries.map { it.ingestion.experienceId }.distinct(),
              colors = entries.mapNotNull { it.substanceCompanion?.color },
          )
        }
  }

  suspend fun getExperienceInfo(day: CalendarDay): ExperienceInfo {
    val zone = ZoneId.systemDefault()
    val startOfDay = day.date.atStartOfDay(zone).toInstant()
    val endOfDay = day.date.plusDays(1).atStartOfDay(zone).toInstant()
    val ingestions =
        experienceRepo.getIngestionsWithCompanions(
            fromInstant = startOfDay,
            toInstant = endOfDay,
        )
    return ExperienceInfo(
        experienceIds = ingestions.map { it.ingestion.experienceId }.toSet().toList(),
        colors = ingestions.mapNotNull { it.substanceCompanion?.color },
    )
  }
}

data class ExperienceInfo(
    val experienceIds: List<Int>,
    val colors: List<AdaptiveColor>,
)
