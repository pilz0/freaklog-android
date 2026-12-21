package foo.pilz.freaklog.data.room.experiences.relations

import androidx.room.Embedded
import androidx.room.Ignore
import androidx.room.Relation
import foo.pilz.freaklog.data.room.experiences.entities.CustomCategoryAssignment
import foo.pilz.freaklog.data.room.experiences.entities.CustomCrossTolerance
import foo.pilz.freaklog.data.room.experiences.entities.CustomInteraction
import foo.pilz.freaklog.data.room.experiences.entities.CustomRoa
import foo.pilz.freaklog.data.room.experiences.entities.CustomRoaDose
import foo.pilz.freaklog.data.room.experiences.entities.CustomRoaDuration
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.roa.Roa

data class CustomSubstanceWithEverything(
    @Embedded val substance: CustomSubstance,
    @Relation(
        entity = CustomRoa::class,
        parentColumn = "id",
        entityColumn = "customSubstanceId",
    )
    val roas: List<CustomRoa> = emptyList(),
    @Relation(
        entity = CustomRoaDose::class,
        parentColumn = "id",
        entityColumn = "customSubstanceId",
    )
    val doses: List<CustomRoaDose> = emptyList(),
    @Relation(
        entity = CustomRoaDuration::class,
        parentColumn = "id",
        entityColumn = "customSubstanceId",
    )
    val durations: List<CustomRoaDuration> = emptyList(),
    @Relation(
        entity = CustomInteraction::class,
        parentColumn = "id",
        entityColumn = "customSubstanceId",
    )
    val interactions: List<CustomInteraction> = emptyList(),
    @Relation(
        entity = CustomCategoryAssignment::class,
        parentColumn = "id",
        entityColumn = "customSubstanceId",
    )
    val categories: List<CustomCategoryAssignment> = emptyList(),
    @Relation(
        entity = CustomCrossTolerance::class,
        parentColumn = "id",
        entityColumn = "customSubstanceId",
    )
    val crossTolerances: List<CustomCrossTolerance> = emptyList(),
) {
  @Ignore @Volatile private var cachedRoaInfos: List<CustomRoaInfo>? = null

  @Ignore @Volatile private var cachedRoasByRoute: Map<AdministrationRoute, Roa>? = null

  val roaInfos: List<CustomRoaInfo>
    get() =
        cachedRoaInfos
            ?: run {
              val roaByRoute = roas.associateBy { it.route }
              val doseByRoute = doses.associateBy { it.route }
              val durationByRoute = durations.associateBy { it.route }
              val routes = LinkedHashSet<AdministrationRoute>()
              routes.addAll(roaByRoute.keys)
              routes.addAll(doseByRoute.keys)
              routes.addAll(durationByRoute.keys)
              routes
                  .map { route ->
                    CustomRoaInfo(
                        route = route,
                        roa = roaByRoute[route],
                        dose = doseByRoute[route],
                        duration = durationByRoute[route],
                    )
                  }
                  .sortedBy { it.route.ordinal }
                  .also { cachedRoaInfos = it }
            }

  val roasByRoute: Map<AdministrationRoute, Roa>
    get() =
        cachedRoasByRoute
            ?: roaInfos.associate { it.route to it.toRoa() }.also { cachedRoasByRoute = it }
}

fun List<CustomRoaInfo>.byRoute(route: AdministrationRoute): CustomRoaInfo? = find {
  it.route == route
}
