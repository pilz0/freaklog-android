package foo.pilz.freaklog.data.anodyne.model

import foo.pilz.freaklog.data.substances.AdministrationRoute
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AnodyneSubstanceTest {

  private fun tier(unit: String, entries: Int) = AnodyneTier(1.0, 2.0, unit, entries)

  @Test
  fun `every wiki method maps to its route`() {
    val expected =
        mapOf(
            "Oral" to AdministrationRoute.ORAL,
            "Sublingual" to AdministrationRoute.SUBLINGUAL,
            "Buccal" to AdministrationRoute.BUCCAL,
            "Insufflated" to AdministrationRoute.INSUFFLATED,
            "Intranasal" to AdministrationRoute.INSUFFLATED,
            "Rectal" to AdministrationRoute.RECTAL,
            "Transdermal" to AdministrationRoute.TRANSDERMAL,
            "Subcutaneous" to AdministrationRoute.SUBCUTANEOUS,
            "Intramuscular" to AdministrationRoute.INTRAMUSCULAR,
            "Intravenous" to AdministrationRoute.INTRAVENOUS,
            "Smoked" to AdministrationRoute.SMOKED,
            "Vaporized" to AdministrationRoute.INHALED,
            "Inhaled" to AdministrationRoute.INHALED,
        )
    assertEquals(expected, expected.keys.associateWith { AnodyneDosing.mapRoute(it) })
  }

  @Test
  fun `method names are matched ignoring case`() {
    assertEquals(AdministrationRoute.INTRAVENOUS, AnodyneDosing.mapRoute("INTRAVENOUS (IV)"))
  }

  @Test
  fun `an unknown method has no route`() {
    assertNull(AnodyneDosing("Ocular").route)
  }

  @Test
  fun `unit skips tiers without one`() {
    val dosing = AnodyneDosing("Oral", light = tier("", 1), common = tier("mg", 1))
    assertEquals("mg", dosing.unit)
  }

  @Test
  fun `entries add up over all tiers`() {
    val dosing =
        AnodyneDosing(
            "Oral",
            light = tier("mg", 1),
            common = tier("mg", 2),
            strong = tier("mg", 4),
            heavy = tier("mg", 8),
            extreme = tier("mg", 16),
        )
    assertEquals(31, dosing.totalEntries)
  }

  @Test
  fun `a long title is replaced by the first short abbreviation`() {
    val substance =
        AnodyneSubstance(
            title = "3,4-Methylenedioxymethamphetamine",
            abbreviations = listOf("Methylenedioxymethamphetamine", "MDMA", "Molly"),
        )
    assertEquals("MDMA", substance.commonName)
  }

  @Test
  fun `a short title is kept even with abbreviations`() {
    assertEquals("Ketamine", AnodyneSubstance("Ketamine", abbreviations = listOf("K")).commonName)
  }

  @Test
  fun `a long title without a short abbreviation is kept`() {
    val title = "3,4-Methylenedioxymethamphetamine"
    assertEquals(title, AnodyneSubstance(title).commonName)
  }
}
