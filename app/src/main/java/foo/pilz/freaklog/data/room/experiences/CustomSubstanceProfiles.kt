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

package foo.pilz.freaklog.data.room.experiences

import foo.pilz.freaklog.data.room.experiences.entities.CustomInteractionSeverity
import foo.pilz.freaklog.data.room.experiences.entities.CustomInteractionTargetType
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.room.experiences.relations.CustomSubstanceWithEverything
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.InteractionType
import foo.pilz.freaklog.data.substances.classes.Tolerance
import foo.pilz.freaklog.data.substances.classes.roa.Roa
import foo.pilz.freaklog.di.ApplicationScope
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn

/**
 * In-memory view of every custom substance profile, keyed by substance name.
 *
 * Built-in substance data is available synchronously, and much of the app (timelines, the
 * interaction checker) relies on that. This keeps custom profiles readable the same way instead of
 * making those call sites suspend.
 */
@Singleton
class CustomSubstanceProfiles
@Inject
constructor(
    dao: ExperienceDao,
    @ApplicationScope scope: CoroutineScope,
) {
  private class ProfileIndex(
      val byName: Map<String, CustomSubstanceWithEverything>,
      val byNormalizedName: Map<String, CustomSubstanceWithEverything>,
  )

  private val emptyIndex = ProfileIndex(emptyMap(), emptyMap())

  private val indexFlow: StateFlow<ProfileIndex> =
      dao.getAllCustomSubstancesWithEverythingFlow()
          .conflate()
          .distinctUntilChanged()
          .map { all ->
            val byName = HashMap<String, CustomSubstanceWithEverything>(all.size * 2)
            val byNormalized = HashMap<String, CustomSubstanceWithEverything>(all.size * 2)
            for (profile in all) {
              val name = profile.substance.name
              byName[name] = profile
              byNormalized.putIfAbsent(normalizeProfileKey(name), profile)
            }
            ProfileIndex(byName, byNormalized)
          }
          .stateIn(scope, SharingStarted.Eagerly, emptyIndex)

  val byNameFlow: StateFlow<Map<String, CustomSubstanceWithEverything>> =
      indexFlow.map { it.byName }.stateIn(scope, SharingStarted.Eagerly, emptyMap())

  private fun lookup(substanceName: String): CustomSubstanceWithEverything? {
    val index = indexFlow.value
    if (index.byName.isEmpty()) return null
    val cleaned = substanceName.trim()
    return index.byName[cleaned] ?: index.byNormalizedName[cleaned.lowercase(Locale.ROOT)]
  }

  fun getRoa(substanceName: String, route: AdministrationRoute): Roa? =
      lookup(substanceName)?.roasByRoute?.get(route)

  fun getEffectiveRoa(
      substanceName: String,
      route: AdministrationRoute,
      useIntranasalForRectal: Boolean = false,
  ): Roa? {
    val profile = lookup(substanceName) ?: return null
    val byRoute = profile.roasByRoute
    return if (useIntranasalForRectal && route == AdministrationRoute.RECTAL) {
      byRoute[AdministrationRoute.INSUFFLATED] ?: byRoute[route]
    } else {
      byRoute[route]
    }
  }

  fun getInteraction(
      aName: String,
      bName: String,
      categoriesOf: (String) -> List<String>,
  ): InteractionType? =
      findCustomInteraction(lookup(aName), lookup(bName), aName, bName, categoriesOf)
}

internal fun normalizeProfileKey(name: String): String = name.trim().lowercase(Locale.ROOT)

/** The profile named [substanceName], ignoring case and surrounding spaces. */
fun findProfile(
    profiles: Map<String, CustomSubstanceWithEverything>,
    substanceName: String,
): CustomSubstanceWithEverything? {
  if (profiles.isEmpty()) return null
  val cleanedName = substanceName.trim()
  return profiles[cleanedName]
      ?: profiles.values.firstOrNull {
        it.substance.name.trim().equals(cleanedName, ignoreCase = true)
      }
}

/** The custom substance's tolerance texts, or null if none is set. */
fun CustomSubstance.toTolerance(): Tolerance? =
    if (toleranceFull == null && toleranceHalf == null && toleranceZero == null) {
      null
    } else {
      Tolerance(full = toleranceFull, half = toleranceHalf, zero = toleranceZero)
    }

fun findRoa(
    profiles: Map<String, CustomSubstanceWithEverything>,
    substanceName: String,
    route: AdministrationRoute,
): Roa? = findProfile(profiles, substanceName)?.roasByRoute?.get(route)

fun findEffectiveRoa(
    profiles: Map<String, CustomSubstanceWithEverything>,
    substanceName: String,
    route: AdministrationRoute,
    useIntranasalForRectal: Boolean = false,
): Roa? {
  return if (useIntranasalForRectal && route == AdministrationRoute.RECTAL) {
    findRoa(profiles, substanceName, AdministrationRoute.INSUFFLATED)
        ?: findRoa(profiles, substanceName, route)
  } else {
    findRoa(profiles, substanceName, route)
  }
}

/**
 * The most severe interaction either substance declares against the other. A declared target
 * matches by substance name, or by one of the other substance's categories for category targets;
 * both ignore case.
 */
fun findCustomInteraction(
    profiles: Map<String, CustomSubstanceWithEverything>,
    aName: String,
    bName: String,
    categoriesOf: (String) -> List<String>,
): InteractionType? =
    findCustomInteraction(
        aProfile = findProfile(profiles, aName),
        bProfile = findProfile(profiles, bName),
        aName = aName,
        bName = bName,
        categoriesOf = categoriesOf,
    )

internal fun findCustomInteraction(
    aProfile: CustomSubstanceWithEverything?,
    bProfile: CustomSubstanceWithEverything?,
    aName: String,
    bName: String,
    categoriesOf: (String) -> List<String>,
): InteractionType? {
  if (aProfile == null && bProfile == null) return null
  fun declaredBy(
      owner: CustomSubstanceWithEverything?,
      other: String,
      otherProfile: CustomSubstanceWithEverything?,
  ): List<InteractionType> =
      owner
          ?.interactions
          .orEmpty()
          .filter { interaction ->
            when (interaction.targetType) {
              CustomInteractionTargetType.CATEGORY ->
                  (categoriesOf(other) + otherProfile?.categories.orEmpty().map { it.categoryName })
                      .any { it.equals(interaction.targetName, ignoreCase = true) }
              else -> interaction.targetName.equals(other, ignoreCase = true)
            }
          }
          .map {
            when (it.severity) {
              CustomInteractionSeverity.DANGEROUS -> InteractionType.DANGEROUS
              CustomInteractionSeverity.UNSAFE -> InteractionType.UNSAFE
              CustomInteractionSeverity.UNCERTAIN -> InteractionType.UNCERTAIN
            }
          }
  return (declaredBy(aProfile, bName, bProfile) + declaredBy(bProfile, aName, aProfile))
      .maxByOrNull { it.dangerCount }
}
