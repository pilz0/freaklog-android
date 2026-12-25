package foo.pilz.freaklog.data.anodyne

import android.app.Application
import android.util.Base64
import foo.pilz.freaklog.data.anodyne.model.AnodyneLink
import foo.pilz.freaklog.data.anodyne.model.AnodyneSubstance
import foo.pilz.freaklog.data.anodyne.model.EffectGroup
import foo.pilz.freaklog.data.anodyne.model.Reagent
import foo.pilz.freaklog.data.anodyne.model.Schedule
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33], application = Application::class)
class AnodyneParserDetailsTest {

  private fun parse(fields: String): AnodyneSubstance =
      AnodyneParser.parseSubstance(JSONObject("""{"Title": "Test", $fields}"""))!!

  @Test
  fun `a page that was not found is no substance`() {
    assertNull(AnodyneParser.parseSubstance(JSONObject("""{"Title": "X", "NotFound": true}""")))
  }

  @Test
  fun `a page without a title is no substance`() {
    assertNull(AnodyneParser.parseSubstance(JSONObject("""{"Title": " "}""")))
  }

  @Test
  fun `effect groups are sorted and empty groups dropped`() {
    val effects =
        parse(
                """"Subjective Effects": {"Visual": ["Drifting"], "Auditory": [], "Physical": "Nausea"}"""
            )
            .effectGroups
    assertEquals(
        listOf(
            EffectGroup("Physical", listOf("Nausea")),
            EffectGroup("Visual", listOf("Drifting")),
        ),
        effects,
    )
  }

  @Test
  fun `scheduling keeps the label after the last separator`() {
    val scheduling =
        parse(
                """"Scheduling": [{"gov": "US", "schedule": "link|Schedule I"}, {"gov": "DE"}, {"schedule": "II"}]"""
            )
            .scheduling
    assertEquals(listOf(Schedule("US", "Schedule I")), scheduling)
  }

  @Test
  fun `reagents without a name are dropped`() {
    val reagents =
        parse(
                """"Reagents": [{"Name": "Marquis", "Colors": ["purple", "black"]}, {"Colors": []}]"""
            )
            .reagents
    assertEquals(listOf(Reagent("Marquis", listOf("purple", "black"))), reagents)
  }

  @Test
  fun `erowid reports need a positive id`() {
    val reports =
        parse(
                """"Erowid Experience Reports": [{"Id": 42, "Title": "A trip"}, {"Id": 0, "Title": "No"}, {"Title": "No"}]"""
            )
            .erowidReports
    assertEquals(
        listOf(AnodyneLink("A trip", "https://www.erowid.org/experiences/exp.php?ID=42")),
        reports,
    )
  }

  @Test
  fun `report links other than http are dropped`() {
    val reports =
        parse(
                """"Reddit Experience Reports": [
                {"title": "ok", "url": " https://reddit.com/r/x "},
                {"title": "script", "url": "javascript:alert(1)"},
                {"title": "app", "url": "intent://scan/#Intent;end"},
                {"title": "file", "url": "file:///data/data/x"},
                {"title": "no host", "url": "https:///x"},
                {"title": "broken", "url": "https://exa mple.com"},
                {"title": "empty", "url": ""}
                ]"""
            )
            .redditReports
    assertEquals(listOf(AnodyneLink("ok", "https://reddit.com/r/x")), reports)
  }

  @Test
  fun `references use their first link and need a safe one`() {
    val references =
        parse(
                """"References": [
                {"Name": "Paper", "Urls": [{"Link": "https://doi.org/1"}, {"Link": "https://doi.org/2"}]},
                {"Name": "No link", "Urls": []},
                {"Name": "Unsafe", "Urls": [{"Link": "content://foo"}]}
                ]"""
            )
            .references
    assertEquals(listOf(AnodyneLink("Paper", "https://doi.org/1")), references)
  }

  @Test
  fun `dosing without any entries is dropped`() {
    val tiers = """{"Common": {"Lower": 1, "Upper": 2, "Unit": "mg", "Entries": 0}}"""
    assertTrue(parse(""""Dosing Info": [{"Method": "Oral", "Tiers": $tiers}]""").dosing.isEmpty())
  }

  @Test
  fun `a tier with a missing bound is left out`() {
    val tiers =
        """{"Light": {"Lower": 1, "Unit": "mg", "Entries": 9}, "Common": {"Lower": 1, "Upper": 2, "Unit": "mg", "Entries": 3}}"""
    val dosing = parse(""""Dosing Info": [{"Method": "Oral", "Tiers": $tiers}]""").dosing.single()
    assertNull(dosing.light)
    assertEquals(3, dosing.totalEntries)
  }

  @Test
  fun `a base64 structure is decoded`() {
    val svg = "<svg viewBox='0 0 1 1'></svg>"
    val encoded = Base64.encodeToString(svg.toByteArray(), Base64.NO_WRAP)
    assertEquals(svg, parse(""""StructureBase64": "$encoded"""").structureSvg)
  }

  @Test
  fun `a structure that is not an svg is ignored`() {
    val encoded = Base64.encodeToString("<html></html>".toByteArray(), Base64.NO_WRAP)
    assertNull(parse(""""StructureBase64": "$encoded"""").structureSvg)
    assertNull(parse(""""StructureBase64": "a"""").structureSvg)
  }

  @Test
  fun `user notes without a user or a list are empty`() {
    assertTrue(AnodyneParser.parseUserNotes(JSONObject("""{"Substances": []}""")).isEmpty())
    assertTrue(AnodyneParser.parseUserNotes(JSONObject("""{"Title": "alice"}""")).isEmpty())
  }
}
