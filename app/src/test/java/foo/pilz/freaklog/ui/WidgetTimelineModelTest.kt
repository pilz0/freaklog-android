/*
 * Copyright (c) 2024-2026.
 * This file is part of FreakLog.
 *
 * FreakLog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 */

package foo.pilz.freaklog.ui

import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.roa.DurationRange
import foo.pilz.freaklog.data.substances.classes.roa.DurationUnits
import foo.pilz.freaklog.data.substances.classes.roa.RoaDuration
import java.time.Duration
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetTimelineModelTest {

  private val now: Instant = Instant.parse("2024-06-15T12:00:00Z")

  private fun mins(min: Float?, max: Float?) =
      DurationRange(min = min, max = max, units = DurationUnits.MINUTES)

  private fun hours(min: Float?, max: Float?) =
      DurationRange(min = min, max = max, units = DurationUnits.HOURS)

  private val mdmaOral =
      RoaDuration(
          onset = mins(20f, 40f),
          comeup = mins(15f, 30f),
          peak = hours(2f, 3f),
          offset = hours(1f, 2f),
          total = hours(4f, 6f),
          afterglow = null,
      )

  private val totalOnly =
      RoaDuration(
          onset = null,
          comeup = null,
          peak = null,
          offset = null,
          total = hours(4f, 6f),
          afterglow = null,
      )

  private val emptyRoa =
      RoaDuration(
          onset = null,
          comeup = null,
          peak = null,
          offset = null,
          total = null,
          afterglow = null,
      )

  private fun durationsOf(
      vararg pairs: Pair<String, RoaDuration>
  ): Map<String, Map<AdministrationRoute, RoaDuration?>> = pairs.associate { (name, roa) ->
    name to mapOf(AdministrationRoute.ORAL to roa)
  }

  @Test
  fun `empty input returns default window with no groups`() {
    val model = WidgetTimelineModel.build(now, emptyList(), emptyMap())
    assertTrue(model.groups.isEmpty())
    assertFalse(model.hasContent)
    assertEquals(now.minusSeconds(3600), model.windowStart)
    assertEquals(now.plusSeconds(3 * 3600), model.windowEnd)
  }

  @Test
  fun `expired ingestion is filtered out`() {
    val expired =
        WidgetTimelineModel.IngestionInput(
            "MDMA",
            AdministrationRoute.ORAL,
            now.minus(Duration.ofHours(12)),
            AdaptiveColor.PINK,
        )
    val model = WidgetTimelineModel.build(now, listOf(expired), durationsOf("MDMA" to mdmaOral))
    assertTrue("expired ingestion should be filtered", model.groups.isEmpty())
    assertFalse(model.hasContent)
  }

  @Test
  fun `recent ingestion produces a normalized curve with breakpoints and a dot`() {
    val ingestion =
        WidgetTimelineModel.IngestionInput(
            "MDMA",
            AdministrationRoute.ORAL,
            now.minus(Duration.ofMinutes(30)),
            AdaptiveColor.PINK,
        )
    val model = WidgetTimelineModel.build(now, listOf(ingestion), durationsOf("MDMA" to mdmaOral))
    val group = model.groups.single()
    assertTrue("should be drawn solid (full RoA)", group.isComplete)
    val points = group.segments.flatMap { it.points }
    assertTrue("must contain at least 2 points", points.size >= 2)
    assertEquals(1f, points.maxOf { it.height }, 0.0001f)
    assertEquals(1, group.ingestionDots.size)
  }

  @Test
  fun `total-only RoA produces a dotted bezier curve`() {
    val ingestion =
        WidgetTimelineModel.IngestionInput(
            "MysterySubstance",
            AdministrationRoute.ORAL,
            now,
            AdaptiveColor.GREEN,
        )
    val model =
        WidgetTimelineModel.build(
            now,
            listOf(ingestion),
            durationsOf("MysterySubstance" to totalOnly),
        )
    val group = model.groups.single()
    assertFalse("total-only data should render dotted", group.isComplete)
    assertTrue(
        group.segments.single().points.any { it.controlSeconds != null && it.controlHeight != null }
    )
  }

  @Test
  fun `unknown and all-null RoA substances produce no curve and no fake graph`() {
    val unknown =
        WidgetTimelineModel.IngestionInput(
            "Unknown",
            AdministrationRoute.ORAL,
            now,
            AdaptiveColor.GREEN,
        )
    val emptyDuration =
        WidgetTimelineModel.IngestionInput(
            "EmptyDuration",
            AdministrationRoute.ORAL,
            now.minusSeconds(600),
            AdaptiveColor.BLUE,
        )
    val model =
        WidgetTimelineModel.build(
            now,
            listOf(unknown, emptyDuration),
            durationsOf("EmptyDuration" to emptyRoa),
        )
    assertTrue("durationless substances must not produce groups", model.groups.isEmpty())
    assertFalse("hasContent must be false when no duration data exists", model.hasContent)
  }

  @Test
  fun `mixed known and durationless ingestions only draw real curve and do not stretch window`() {
    val shortRoa =
        RoaDuration(mins(5f, 5f), mins(10f, 10f), mins(30f, 30f), mins(30f, 30f), null, null)
    val real =
        WidgetTimelineModel.IngestionInput(
            "Short",
            AdministrationRoute.INSUFFLATED,
            now.minus(Duration.ofMinutes(10)),
            AdaptiveColor.PINK,
        )
    val durationlessInside =
        WidgetTimelineModel.IngestionInput(
            "NoData",
            AdministrationRoute.ORAL,
            now.minus(Duration.ofMinutes(20)),
            AdaptiveColor.GREEN,
        )
    val durationlessOld =
        WidgetTimelineModel.IngestionInput(
            "OldNoData",
            AdministrationRoute.ORAL,
            now.minus(Duration.ofHours(5)),
            AdaptiveColor.BLUE,
        )
    val model =
        WidgetTimelineModel.build(
            now,
            listOf(real, durationlessInside, durationlessOld),
            mapOf("Short" to mapOf(AdministrationRoute.INSUFFLATED to shortRoa)),
        )
    assertTrue(model.hasContent)
    assertEquals(now.minusSeconds(3600), model.windowStart)
    assertEquals(now.plusSeconds(3 * 3600), model.windowEnd)

    val curveGroups = model.groups.filter { it.segments.isNotEmpty() }
    val dotOnlyGroups = model.groups.filter { it.segments.isEmpty() }
    assertEquals(1, curveGroups.size)
    assertEquals(AdaptiveColor.PINK, curveGroups.single().color)
    assertEquals(1, dotOnlyGroups.size)
    assertEquals(AdaptiveColor.GREEN, dotOnlyGroups.single().color)
    assertNull(dotOnlyGroups.single().nowHeightFraction)
  }

  @Test
  fun `partial RoA shapes and single-bound ranges render real curves and phases`() {
    val partialShapes =
        listOf(
            RoaDuration(mins(10f, 20f), mins(15f, 25f), hours(1f, 2f), null, hours(3f, 5f), null),
            RoaDuration(mins(10f, 20f), mins(15f, 25f), null, null, hours(3f, 5f), null),
            RoaDuration(mins(10f, 20f), null, null, null, hours(3f, 5f), null),
            RoaDuration(mins(10f, null), mins(null, 20f), hours(1f, null), null, null, null),
        )
    partialShapes.forEachIndexed { idx, roa ->
      val model =
          WidgetTimelineModel.build(
              now,
              listOf(
                  WidgetTimelineModel.IngestionInput(
                      "Sub$idx",
                      AdministrationRoute.ORAL,
                      now.minus(Duration.ofMinutes(20)),
                      AdaptiveColor.CYAN,
                  )
              ),
              durationsOf("Sub$idx" to roa),
          )
      assertTrue("shape #$idx should produce a curve", model.hasContent)
      assertTrue(
          WidgetTimelineModel.resolveIngestionPhase(1200f, roa) !is IngestionPhase.UnknownDuration
      )
    }
  }

  @Test
  fun `two doses of the same substance stack heights`() {
    val a =
        WidgetTimelineModel.IngestionInput(
            "MDMA",
            AdministrationRoute.ORAL,
            now,
            AdaptiveColor.PINK,
        )
    val b =
        WidgetTimelineModel.IngestionInput(
            "MDMA",
            AdministrationRoute.ORAL,
            now.plus(Duration.ofMinutes(45)),
            AdaptiveColor.PINK,
        )
    val singleModel = WidgetTimelineModel.build(now, listOf(a), durationsOf("MDMA" to mdmaOral))
    val doubleModel = WidgetTimelineModel.build(now, listOf(a, b), durationsOf("MDMA" to mdmaOral))
    val doubleGroup = doubleModel.groups.single()
    assertEquals(2, doubleGroup.ingestionDots.size)
    assertTrue(doubleGroup.segments.single().points.any { it.height in 0.45f..0.55f })
    assertTrue(
        singleModel.groups.single().segments.single().points.count { it.height >= 0.99f } >= 2
    )
  }

  @Test
  fun `independent heights scales each substance to full height`() {
    val strong =
        WidgetTimelineModel.IngestionInput(
            "A",
            AdministrationRoute.ORAL,
            now.minus(Duration.ofMinutes(90)),
            AdaptiveColor.RED,
            height = 2f,
        )
    val light =
        WidgetTimelineModel.IngestionInput(
            "B",
            AdministrationRoute.ORAL,
            now.minus(Duration.ofMinutes(90)),
            AdaptiveColor.BLUE,
            height = 0.5f,
        )
    val durations = durationsOf("A" to mdmaOral, "B" to mdmaOral)
    val shared = WidgetTimelineModel.build(now, listOf(strong, light), durations, false)
    val independent = WidgetTimelineModel.build(now, listOf(strong, light), durations, true)
    val sharedLightMax =
        shared.groups
            .first { it.color == AdaptiveColor.BLUE }
            .segments
            .flatMap { it.points }
            .maxOf { it.height }
    val indepLightMax =
        independent.groups
            .first { it.color == AdaptiveColor.BLUE }
            .segments
            .flatMap { it.points }
            .maxOf { it.height }
    assertEquals(0.25f, sharedLightMax, 0.01f)
    assertEquals(1f, indepLightMax, 0.01f)
  }

  @Test
  fun `full time-range uses rangeWeightToUse matching drawn curve`() {
    // range=2h >= peak.min (2h) -> weightToUse=0.5 regardless of horizontalWeight=0f or 1f.
    val range = Duration.ofHours(2)
    val start = now.minus(Duration.ofMinutes(6 * 60 + 35))
    val end = start.plus(range)
    val low =
        WidgetTimelineModel.IngestionInput(
            "MDMA",
            AdministrationRoute.ORAL,
            start,
            AdaptiveColor.PURPLE,
            endTime = end,
            horizontalWeight = 0f,
        )
    val high = low.copy(horizontalWeight = 1f)
    val durations = durationsOf("MDMA" to mdmaOral)

    // With weightToUse=0.5, end offset from `end` is 30m+22.5m+150m+90m = 292.5m = 4h52.5m.
    // At now (4h35m after `end`), ~17.5m remains -> MUST still be active & in Offset phase.
    val modelLow = WidgetTimelineModel.build(now, listOf(low), durations)
    val modelHigh = WidgetTimelineModel.build(now, listOf(high), durations)
    assertTrue("w=0 range must remain active via rangeWeightToUse=0.5", modelLow.hasContent)
    assertTrue("w=1 range must remain active via rangeWeightToUse=0.5", modelHigh.hasContent)
    assertEquals(modelLow.windowEnd, modelHigh.windowEnd)

    val phaseLow =
        WidgetTimelineModel.resolveIngestionPhase(
            elapsedSeconds = Duration.between(start, now).seconds.toFloat(),
            roa = mdmaOral,
            horizontalWeight = 0f,
            endTimeOffsetSeconds = range.seconds.toFloat(),
        )
    assertTrue("expected Offset with ~17.5m left, got $phaseLow", phaseLow is IngestionPhase.Offset)
    assertEquals(17.5f * 60f, (phaseLow as IngestionPhase.Offset).remainingSeconds, 1f)
  }

  @Test
  fun `full time-range anchors onset to ingestion start`() {
    // onset=30m median, range=30m, elapsed=45m -> past onset (30m), now in Comeup (ends at 82.5m).
    val phase =
        WidgetTimelineModel.resolveIngestionPhase(
            elapsedSeconds = Duration.ofMinutes(45).seconds.toFloat(),
            roa = mdmaOral,
            horizontalWeight = 0.5f,
            endTimeOffsetSeconds = Duration.ofMinutes(30).seconds.toFloat(),
        )
    assertTrue(
        "45m into 30m range with 30m onset should be Comeup, got $phase",
        phase is IngestionPhase.Comeup,
    )
  }

  @Test
  fun `onset-only time-range does not shift end past onset`() {
    val onsetOnly = RoaDuration(mins(30f, 30f), null, null, null, null, null)
    val rangeStart = now.minus(Duration.ofMinutes(120))
    val rangeEnd = now.minus(Duration.ofMinutes(30))
    val input =
        WidgetTimelineModel.IngestionInput(
            "OnsetOnly",
            AdministrationRoute.ORAL,
            rangeStart,
            AdaptiveColor.CYAN,
            endTime = rangeEnd,
        )
    // Curve ends unshifted at rangeStart + 30m (90m ago, past 30m grace).
    val model = WidgetTimelineModel.build(now, listOf(input), durationsOf("OnsetOnly" to onsetOnly))
    assertFalse("onset-only curve already ended unshifted", model.hasContent)
    assertEquals(
        IngestionPhase.Finished,
        WidgetTimelineModel.resolveIngestionPhase(
            elapsedSeconds = Duration.between(rangeStart, now).seconds.toFloat(),
            roa = onsetOnly,
            endTimeOffsetSeconds = Duration.between(rangeStart, rangeEnd).seconds.toFloat(),
        ),
    )
  }

  @Test
  fun `window expands for long-acting substances and caps at 24h`() {
    val longRoa =
        RoaDuration(
            mins(15f, 30f),
            mins(15f, 30f),
            hours(4f, 6f),
            hours(8f, 10f),
            hours(13f, 17f),
            null,
        )
    val lsd =
        WidgetTimelineModel.IngestionInput(
            "LSD",
            AdministrationRoute.ORAL,
            now.minus(Duration.ofMinutes(30)),
            AdaptiveColor.PURPLE,
        )
    val expanded = WidgetTimelineModel.build(now, listOf(lsd), durationsOf("LSD" to longRoa))
    assertTrue(Duration.between(expanded.windowStart, expanded.windowEnd).toHours() >= 5)

    val many =
        (1..5).map { i ->
          WidgetTimelineModel.IngestionInput(
              "MDMA",
              AdministrationRoute.ORAL,
              now.minus(Duration.ofHours(i.toLong())),
              AdaptiveColor.PINK,
          )
        }
    val capped = WidgetTimelineModel.build(now, many, durationsOf("MDMA" to mdmaOral))
    assertTrue(Duration.between(capped.windowStart, capped.windowEnd).toHours() <= 24)
  }

  @Test
  fun `resolveIngestionPhase handles UnknownDuration, MDMA, total-only, and future`() {
    assertEquals(
        IngestionPhase.UnknownDuration,
        WidgetTimelineModel.resolveIngestionPhase(1800f, null),
    )
    assertEquals(
        IngestionPhase.UnknownDuration,
        WidgetTimelineModel.resolveIngestionPhase(1800f, emptyRoa),
    )
    assertEquals(
        IngestionPhase.Finished,
        WidgetTimelineModel.resolveIngestionPhase(Duration.ofDays(10).seconds.toFloat(), null),
    )
    val early = WidgetTimelineModel.resolveIngestionPhase(1800f, mdmaOral)
    assertTrue(early is IngestionPhase.Onset || early is IngestionPhase.Comeup)
    assertTrue(WidgetTimelineModel.resolveIngestionPhase(5400f, mdmaOral) is IngestionPhase.Peak)
    assertEquals(IngestionPhase.NotStarted, WidgetTimelineModel.resolveIngestionPhase(-60f, null))
    assertTrue(
        WidgetTimelineModel.resolveIngestionPhase(Duration.ofHours(3).seconds.toFloat(), totalOnly)
            is IngestionPhase.Active
    )
    assertEquals(
        IngestionPhase.Finished,
        WidgetTimelineModel.resolveIngestionPhase(Duration.ofHours(8).seconds.toFloat(), totalOnly),
    )
  }
}
