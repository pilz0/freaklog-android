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
import foo.pilz.freaklog.data.room.experiences.entities.CustomRoaDuration
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.data.room.experiences.relations.CustomSubstanceWithEverything
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.Substance
import foo.pilz.freaklog.data.substances.classes.roa.DurationRange
import foo.pilz.freaklog.data.substances.classes.roa.DurationUnits
import foo.pilz.freaklog.data.substances.classes.roa.Roa
import foo.pilz.freaklog.data.substances.classes.roa.RoaDuration
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetTimelineHelpersTest {

  private val now: Instant = Instant.parse("2024-06-15T12:00:00Z")

  private fun mins(min: Float, max: Float) =
      DurationRange(min = min, max = max, units = DurationUnits.MINUTES)

  private fun hours(min: Float, max: Float) =
      DurationRange(min = min, max = max, units = DurationUnits.HOURS)

  private val mdmaOral =
      RoaDuration(mins(20f, 40f), mins(15f, 30f), hours(2f, 3f), hours(1f, 2f), hours(4f, 6f), null)

  private val totalOnly = RoaDuration(null, null, null, null, hours(4f, 6f), null)

  @Test
  fun `custom profile durations provide full curves and built-in takes precedence`() {
    val builtIn =
        mockk<Substance> {
          every { name } returns "MDMA"
          every { roas } returns listOf(Roa(AdministrationRoute.ORAL, null, mdmaOral, null))
        }
    val collidingCustom =
        CustomSubstanceWithEverything(
            substance = CustomSubstance(name = "MDMA", units = "mg", description = ""),
            durations =
                listOf(
                    CustomRoaDuration(
                        route = AdministrationRoute.ORAL,
                        onset = null,
                        comeup = null,
                        peak = null,
                        offset = null,
                        total = hours(1f, 1f),
                    )
                ),
        )
    val customDuration =
        CustomRoaDuration(
            route = AdministrationRoute.INSUFFLATED,
            onset = mins(5f, 5f),
            comeup = mins(10f, 10f),
            peak = hours(1f, 1f),
            offset = hours(1f, 1f),
            total = null,
        )
    val profile =
        CustomSubstanceWithEverything(
            substance = CustomSubstance(name = "Custom", units = "mg", description = ""),
            durations = listOf(customDuration),
        )
    val durations =
        WidgetTimelineModel.buildSubstanceDurations(
            substances = listOf(builtIn),
            customProfiles = mapOf("MDMA" to collidingCustom, "Custom" to profile),
        )
    // Built-in takes precedence over custom on name collision.
    assertEquals(mdmaOral, durations["MDMA"]?.get(AdministrationRoute.ORAL))
    val resolved = durations["Custom"]?.get(AdministrationRoute.INSUFFLATED)
    assertEquals(customDuration.toRoaDuration(), resolved)

    val model =
        WidgetTimelineModel.build(
            now = now,
            ingestions =
                listOf(
                    WidgetTimelineModel.IngestionInput(
                        "Custom",
                        AdministrationRoute.INSUFFLATED,
                        now.minusSeconds(30 * 60),
                        AdaptiveColor.GREEN,
                    )
                ),
            durationsBySubstance = durations,
        )
    assertTrue(model.hasContent)
    assertEquals(1f, model.groups.single().nowHeightFraction ?: 0f, 0.0001f)
  }

  @Test
  fun `buildSubstanceDurations substitutes intranasal for rectal when enabled`() {
    val sniffDuration =
        RoaDuration(
            mins(5f, 10f),
            mins(10f, 15f),
            hours(1f, 1.5f),
            hours(1f, 1.5f),
            hours(2f, 3f),
            null,
        )
    val ketamine =
        mockk<Substance> {
          every { name } returns "Ketamine"
          every { roas } returns
              listOf(Roa(AdministrationRoute.INSUFFLATED, null, sniffDuration, null))
          every { getEffectiveRoa(AdministrationRoute.RECTAL, true) } returns
              Roa(AdministrationRoute.INSUFFLATED, null, sniffDuration, null)
        }
    assertNull(
        WidgetTimelineModel.buildSubstanceDurations(listOf(ketamine), emptyMap(), false)["Ketamine"]
            ?.get(AdministrationRoute.RECTAL)
    )
    assertEquals(
        sniffDuration,
        WidgetTimelineModel.buildSubstanceDurations(listOf(ketamine), emptyMap(), true)["Ketamine"]
            ?.get(AdministrationRoute.RECTAL),
    )
  }

  @Test
  fun `findRoaDuration handles case, whitespace, and colliding normalized keys`() {
    val durations = mapOf("MDMA" to mapOf(AdministrationRoute.ORAL to mdmaOral))
    assertEquals(
        mdmaOral,
        WidgetTimelineModel.findRoaDuration(durations, "mdma", AdministrationRoute.ORAL),
    )
    assertEquals(
        mdmaOral,
        WidgetTimelineModel.findRoaDuration(durations, "  MDMA  ", AdministrationRoute.ORAL),
    )
    val index = WidgetTimelineModel.buildNormalizedDurationIndex(durations)
    assertEquals(
        mdmaOral,
        WidgetTimelineModel.findRoaDuration(durations, "mdma", AdministrationRoute.ORAL, index),
    )

    val colliding =
        mapOf(
            "MDMA" to mapOf(AdministrationRoute.ORAL to mdmaOral),
            " mdma " to mapOf(AdministrationRoute.ORAL to totalOnly),
        )
    val collidingIndex = WidgetTimelineModel.buildNormalizedDurationIndex(colliding)
    val resolved =
        WidgetTimelineModel.findRoaDuration(
            colliding,
            "MDMA",
            AdministrationRoute.ORAL,
            collidingIndex,
        )
    assertNotNull(resolved)
    assertEquals(
        WidgetTimelineModel.findRoaDuration(colliding, "MDMA", AdministrationRoute.ORAL),
        resolved,
    )
  }

  @Test
  fun `geometry helpers clamp labels and detect overlap`() {
    assertTrue(TimelineGraphGeometry.canRender(3600f, 800f, 200f))
    assertFalse(TimelineGraphGeometry.canRender(0f, 800f, 200f))
    assertFalse(TimelineGraphGeometry.canRender(Float.NaN, 800f, 200f))

    assertEquals(36f, TimelineGraphGeometry.clampLabelX(5f, 20f, 16f, 824f), 0.001f)
    assertEquals(804f, TimelineGraphGeometry.clampLabelX(830f, 20f, 16f, 824f), 0.001f)
    assertEquals(420f, TimelineGraphGeometry.clampLabelX(420f, 20f, 16f, 824f), 0.001f)

    assertTrue(TimelineGraphGeometry.labelsOverlap(100f, 20f, 130f, 20f, 8f))
    assertFalse(TimelineGraphGeometry.labelsOverlap(100f, 20f, 160f, 20f, 8f))
  }

  @Test
  fun `formatWidgetElapsedTime formats past and future times without negative values`() {
    assertEquals("23m 21s", formatWidgetElapsedTime(now.minusSeconds(23 * 60 + 21), now))
    assertEquals("1h 5m", formatWidgetElapsedTime(now.minusSeconds(65 * 60), now))
    assertEquals("in 15m", formatWidgetElapsedTime(now.plusSeconds(15 * 60), now))
    assertEquals("in 30s", formatWidgetElapsedTime(now.plusSeconds(30), now))
  }

  @Test
  fun parseSubstanceColorsHandlesEscapesAndMalformedJson() {
    val parsed =
        parseSubstanceColors(
            """{"Literal\\nName":123,"Quoted\"Name":456,"NotANumber":"abc","Bool":true}"""
        )
    assertEquals(mapOf("""Literal\nName""" to 123, """Quoted"Name""" to 456), parsed)
    assertEquals(emptyMap<String, Int>(), parseSubstanceColors("not-json"))
    assertEquals(emptyMap<String, Int>(), parseSubstanceColors(""))
  }
}
