package foo.pilz.freaklog.data.ai.anodyne

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.endsWith
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNull
import foo.pilz.freaklog.data.ai.provider.AiException
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class AnodyneWikiClientTest {
  private lateinit var server: MockWebServer
  private val client = AnodyneWikiClient()

  @Before
  fun setUp() {
    server = MockWebServer().apply { start() }
  }

  @After fun tearDown() = server.shutdown()

  private fun base() = server.url("/api").toString()

  private fun json(body: String) =
      MockResponse().setHeader("Content-Type", "application/json").setBody(body)

  @Test
  fun keepsUsefulFieldsAndSkipsHugeOnes() = runBlocking {
    val reports =
        JSONArray().apply { repeat(2000) { put(JSONObject().put("Text", "x".repeat(1000))) } }
    val page =
        JSONObject()
            .put("Abbreviation", JSONArray(listOf("MDMA")))
            .put("Biological Half-Life", "6–10 hours")
            .put(
                "Dosing Info",
                JSONArray().put(JSONObject().put("Method", "Oral").put("Tiers", JSONObject())),
            )
            .put("DurationOfAction", "3 – 6&nbsp;hours")
            .put("Interactions", "Avoid {wkp 'MAOIs'} and <b>lithium</b>.{Ep}")
            .put("Reddit Experience Reports", reports)
            .put("SMILES", "CC(CC1=CC2=C(C=C1)OCO2)NC")
            .put("Title", "3,4-Methylenedioxymethamphetamine")
    server.enqueue(json(page.toString()))

    val result = client.substance(base(), "3,4-Methylenedioxymethamphetamine")!!

    assertThat(server.takeRequest().path)
        .isEqualTo("/api/substance/3%2C4-Methylenedioxymethamphetamine")
    assertThat(result.getString("name")).isEqualTo("3,4-Methylenedioxymethamphetamine")
    assertThat(result.getJSONArray("abbreviations").getString(0)).isEqualTo("MDMA")
    assertThat(result.getString("duration_of_action")).isEqualTo("3 – 6 hours")
    assertThat(result.getString("interactions")).isEqualTo("Avoid MAOIs and lithium.")
    assertThat(result.getJSONArray("dosing").getJSONObject(0).getString("Method")).isEqualTo("Oral")
    assertThat(result.has("SMILES")).isFalse()
    assertThat(result.toString().length < 2000).isEqualTo(true)
  }

  @Test
  fun abbreviationMayBeAPlainString() = runBlocking {
    server.enqueue(json("""{"Abbreviation":"SP","Title":"Substance P"}"""))
    val result = client.substance(base(), "Substance P")!!
    assertThat(result.getJSONArray("abbreviations").getString(0)).isEqualTo("SP")
    assertThat(server.takeRequest().path).isEqualTo("/api/substance/Substance%20P")
  }

  @Test
  fun missingPageIsNull() = runBlocking {
    server.enqueue(json("""{"NotFound":true,"Title":"nope"}"""))
    assertThat(client.substance(base(), "nope")).isNull()
  }

  @Test
  fun searchPrefersExactMatchesAndCachesTheIndex() = runBlocking {
    server.enqueue(
        json(
            """{"Name":"Substance","Entries":[
                  {"Title":"Methylone","Abr":"bk-MDMA"},
                  {"Title":"3,4-Methylenedioxymethamphetamine","Abr":["MDMA"],"Classes":["Entactogen"]},
                  {"Title":"Glucose","DTitle":"Dextrose"}]}""",
        ),
    )
    val first = client.search(base(), "mdma", 5)
    assertThat(first.map { it.title })
        .containsExactly("3,4-Methylenedioxymethamphetamine", "Methylone")
    val second = client.search(base(), "dextrose", 5)
    assertThat(second.map { it.title }).containsExactly("Glucose")
    assertThat(server.requestCount).isEqualTo(1)
  }

  @Test
  fun cleanStripsMarkup() {
    assertThat(AnodyneWikiClient.clean("C<sub>9</sub>H {wkp 'first-pass  metabolism'}{Ep}"))
        .isEqualTo("C9H first-pass metabolism")
  }

  @Test(timeout = 5000)
  fun malformedHtmlHasBoundedProcessingAndOutput() {
    val result = AnodyneWikiClient.clean("<".repeat(1_000_000))
    org.junit.Assert.assertTrue(result.length <= 12_000)
  }

  @Test
  fun manyExactAliasesKeepResultLimitAndPriority() = runBlocking {
    val entries =
        JSONArray().apply {
          repeat(2000) { put(JSONObject().put("Title", "Page$it").put("Abr", "same")) }
        }
    server.enqueue(json(JSONObject().put("Entries", entries).toString()))
    val matches = client.search(base(), "same", 10)
    assertThat(matches.size).isEqualTo(10)
    assertThat(matches.first().title).isEqualTo("Page0")
  }

  @Test
  fun capsHugeDosingAndEffectsBlocks() = runBlocking {
    val tiers = JSONArray().apply { repeat(5000) { put(JSONObject().put("Tier", "x".repeat(50))) } }
    val page =
        JSONObject()
            .put("Title", "Example")
            .put("Dosing Info", tiers)
            .put("Subjective Effects", tiers)
    server.enqueue(json(page.toString()))

    val result = client.substance(base(), "Example")!!

    assertThat(result.toString().length < 20_000).isEqualTo(true)
    assertThat(result.getString("dosing")).endsWith("… (truncated)")
  }

  @Test
  fun repeatedLookupIsServedFromMemoryAsAFreshCopy() = runBlocking {
    server.enqueue(json("""{"Title":"Caffeine","Biological Half-Life":"5 hours"}"""))
    val first = client.substance(base(), "Caffeine")!!
    first.put("status", "success")
    val second = client.substance(base(), " caffeine ")!!
    assertThat(server.requestCount).isEqualTo(1)
    assertThat(second.has("status")).isFalse()
    assertThat(second.getString("biological_half_life")).isEqualTo("5 hours")
  }

  @Test
  fun failedLookupIsNotCached() = runBlocking {
    server.enqueue(MockResponse().setResponseCode(500))
    server.enqueue(json("""{"Title":"Caffeine"}"""))
    runCatching { client.substance(base(), "Caffeine") }
    assertThat(client.substance(base(), "Caffeine")!!.getString("name")).isEqualTo("Caffeine")
    assertThat(server.requestCount).isEqualTo(2)
  }

  @Test
  fun rejectsDeeplyNestedJson() {
    val open = "{\"nested\":".repeat(70)
    val close = "}".repeat(70)
    val deepBody = """{"Title":"Example","Dosing Info":${open}1$close}"""
    server.enqueue(json(deepBody))
    try {
      runBlocking { client.substance(base(), "Example") }
      org.junit.Assert.fail("Expected AiException for deeply nested JSON")
    } catch (_: AiException) {
      // Expected bounded-recursion rejection.
    }
  }

  @Test
  fun resolvesPublicUsernameFromCachedUserIndex() = runBlocking {
    server.enqueue(
        json(
            """{"Entries":[
              {"Title":"Alice"},
              {"Title":"HiddenUser","NoBuild":true},
              {"Title":"0xea"}
            ]}"""
        )
    )
    assertThat(client.resolveUsername(base(), "alice")).isEqualTo("Alice")
    assertThat(client.resolveUsername(base(), "0XEA")).isEqualTo("0xea")
    assertThat(client.resolveUsername(base(), "HiddenUser")).isNull()
    assertThat(client.resolveUsername(base(), "unknown")).isNull()
    assertThat(server.requestCount).isEqualTo(1)
  }

  @Test
  fun parsesAndCachesUserPageAcrossTriedSubstancesAndSubstancesShapes() = runBlocking {
    server.enqueue(
        json(
            """{
              "Title": "0xea",
              "Bio": "Harm reduction notes {wkp 'pharmacology'}",
              "Medications": ["Escitalopram"],
              "Substances": [
                {
                  "Name": "Salbutamol",
                  "Routes": [{"Name": "Inhaled", "Dosage": "100µg", "Onset": "30s", "Active": "4h"}],
                  "Salts": ["Sulfate"],
                  "Effects": ["{sev 'light'} stimulation"],
                  "DEffects": [{"Dosage": "+400µg", "Effects": ["tremor"]}],
                  "Adverse": ["shaky hands"],
                  "Note": "{sub 'estradiol'} noted"
                }
              ]
            }"""
        )
    )
    val page = client.userPage(base(), "0xea")!!
    assertThat(server.takeRequest().path).isEqualTo("/api/user/0xea")
    assertThat(page.getString("username")).isEqualTo("0xea")
    assertThat(page.getJSONObject("profile").getString("Bio"))
        .isEqualTo("Harm reduction notes pharmacology")
    val subs = page.getJSONArray("substances")
    assertThat(subs.length()).isEqualTo(1)
    assertThat(subs.getJSONObject(0).getString("name")).isEqualTo("Salbutamol")
    assertThat(subs.getJSONObject(0).getJSONArray("routes").getJSONObject(0).getString("duration"))
        .isEqualTo("4h")
    assertThat(subs.getJSONObject(0).getJSONArray("effects").getString(0))
        .isEqualTo("light stimulation")

    // Cached repeat lookup doesn't hit server again
    assertThat(client.userPage(base(), "0XEA")!!.getString("username")).isEqualTo("0xea")
    assertThat(server.requestCount).isEqualTo(1)
  }

  private fun buildFullUserPageFixture(): String {
    val manyEffects = JSONArray((1..12).map { "effect-$it" }).toString()
    return """{
      "Title": "pilz",
      "About": "{wkp 'Computer'} touching {sub 'caffeine'} &lt;ok&gt;",
      "SubstanceMatrixMaxCols": "16",
      "SubstanceMatrixCellW": "60px",
      "SubstanceMatrixCellH": "60px",
      "Links": [{"Name": "Signal", "Url": "pilz.69"}],
      "Psyche": {
        "Interests": ["{wkp 'Pharmacology'}", "networking"],
        "Attributes": ["{wkp 'Cotard%27s syndrome' 'cotard{apos}s syndrome'}"]
      },
      "RoutesOfAdministration": [{"Name": "Oral", "Paraphernalia": ["Capsule"], "Sites": ["Mouth"]}],
      "Preferences": [{"Name": "Dissociatives", "Entries": [{"Substance": "Ketamine"}]}],
      "Synergy": [{"Substances": ["Amphetamine", "Bicarbonate"], "Effects": ["longer duration"], "Note": "raises urinary pH"}],
      "Logs": {"Ingestions": 1485},
      "TriedSubstances": [{
        "Name": "Coffea",
        "Composite": true,
        "Dosages": ["1 cup", "2 cups"],
        "Routes": [{"Name": "Oral", "Peak": "1h", "CustomRouteField": "kept"}],
        "Effects": $manyEffects,
        "DEffects": [{"Dosage": "high", "Effects": ["jittery"], "Note": "morning"}],
        "CustomSubField": "preserved"
      }]
    }"""
  }

  @Test
  fun parsesFullUserPageProfileRoutesLinksPreferencesSynergyLogsAndExtraFields() = runBlocking {
    server.enqueue(json(buildFullUserPageFixture()))

    val page = client.userPage(base(), "pilz")!!
    val profile = page.getJSONObject("profile")
    assertThat(profile.getString("About")).isEqualTo("Computer touching caffeine <ok>")
    assertThat(profile.has("SubstanceMatrixMaxCols")).isFalse()
    assertThat(profile.has("SubstanceMatrixCellW")).isFalse()
    assertThat(profile.has("SubstanceMatrixCellH")).isFalse()
    assertThat(profile.getJSONArray("Links").getJSONObject(0).getString("Url")).isEqualTo("pilz.69")
    assertThat(profile.getJSONObject("Psyche").getJSONArray("Attributes").getString(0))
        .isEqualTo("cotard's syndrome")
    assertThat(profile.getJSONArray("RoutesOfAdministration").getJSONObject(0).getString("Name"))
        .isEqualTo("Oral")
    assertThat(profile.getJSONArray("Preferences").getJSONObject(0).getString("Name"))
        .isEqualTo("Dissociatives")
    assertThat(profile.getJSONArray("Synergy").getJSONObject(0).getString("Note"))
        .isEqualTo("raises urinary pH")
    assertThat(profile.getJSONObject("Logs").getLong("Ingestions")).isEqualTo(1485L)

    val sub = page.getJSONArray("substances").getJSONObject(0)
    assertThat(sub.getBoolean("composite")).isEqualTo(true)
    assertThat(sub.getJSONArray("dosages").length()).isEqualTo(2)
    assertThat(sub.getJSONArray("effects").length()).isEqualTo(12)
    assertThat(sub.getString("CustomSubField")).isEqualTo("preserved")
    val route = sub.getJSONArray("routes").getJSONObject(0)
    assertThat(route.getString("peak")).isEqualTo("1h")
    assertThat(route.getString("CustomRouteField")).isEqualTo("kept")
    assertThat(sub.getJSONArray("dose_effects").getJSONObject(0).getString("Note"))
        .isEqualTo("morning")
  }

  @Test
  fun rejectsDeeplyNestedUserPageJson() {
    val open = "{\"nested\":".repeat(70)
    val close = "}".repeat(70)
    server.enqueue(json("""{"Title":"pilz","Psyche":${open}1$close}"""))
    try {
      runBlocking { client.userPage(base(), "pilz") }
      org.junit.Assert.fail("Expected AiException for deeply nested userpage JSON")
    } catch (_: AiException) {
      // Expected bounded-recursion rejection.
    }
  }

  @Test
  fun cleanKeepsDosesBetweenComparisonSigns() {
    assertThat(AnodyneWikiClient.clean("Light <10 mg, <b>strong</b> >50 mg<br/>"))
        .isEqualTo("Light <10 mg, strong >50 mg")
  }
}
