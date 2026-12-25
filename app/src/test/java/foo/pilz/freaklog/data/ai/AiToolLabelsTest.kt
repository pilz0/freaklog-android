package foo.pilz.freaklog.data.ai

import assertk.assertThat
import assertk.assertions.isEqualTo
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test

class AiToolLabelsTest {

  @Test
  fun describesProgressAndSummariesForWebAndVitalsTools() {
    assertThat(AiToolLabels.describe("web_search", mapOf("query" to "psilocin half life")))
        .isEqualTo("Searched the web for “psilocin half life”")
    assertThat(
            AiToolLabels.describe(
                "fetch_webpage",
                mapOf("url" to "https://en.wikipedia.org/wiki/LSD"),
            )
        )
        .isEqualTo("Read en.wikipedia.org")
    assertThat(AiToolLabels.describe("get_vitals", mapOf("experience_id" to 12)))
        .isEqualTo("Checked vitals for experience #12")
    assertThat(AiToolLabels.describe("get_vitals", mapOf("hours_back" to 48)))
        .isEqualTo("Checked vitals (last 48 h)")

    assertThat(AiToolLabels.progress("web_search")).isEqualTo("Searching the web…")
    assertThat(AiToolLabels.progress("fetch_webpage")).isEqualTo("Reading webpage…")
    assertThat(AiToolLabels.progress("get_vitals")).isEqualTo("Reading your vitals…")

    assertThat(
            AiToolLabels.summarise(
                "web_search",
                JSONObject().put("results", JSONArray().put(JSONObject()).put(JSONObject())),
            )
        )
        .isEqualTo("2 results")
    assertThat(
            AiToolLabels.summarise(
                "fetch_webpage",
                JSONObject().put("title", "Pharmacology of LSD"),
            )
        )
        .isEqualTo("Pharmacology of LSD")
    assertThat(
            AiToolLabels.summarise(
                "get_vitals",
                JSONObject()
                    .put(
                        "available_data_types",
                        JSONArray(listOf("heart_rate", "blood_glucose", "oxygen_saturation")),
                    ),
            )
        )
        .isEqualTo("heart rate, blood glucose, SpO₂")
    assertThat(
            AiToolLabels.summarise(
                "get_vitals",
                JSONObject().put("available_data_types", JSONArray()),
            )
        )
        .isEqualTo("no vitals recorded")
    assertThat(
            AiToolLabels.summarise(
                "web_search",
                JSONObject().put("status", "error").put("message", "Search disabled"),
            )
        )
        .isEqualTo("Search disabled")
  }

  @Test
  fun describesProgressAndSummariesForAnodyneUserPageAndNewJournalTools() {
    assertThat(AiToolLabels.describe("list_favorite_experiences", emptyMap()))
        .isEqualTo("Listed favourite experiences")
    assertThat(AiToolLabels.describe("get_intake_limits", mapOf("substance" to "Caffeine")))
        .isEqualTo("Checked intake limits for Caffeine")
    assertThat(AiToolLabels.describe("get_intake_limits", emptyMap()))
        .isEqualTo("Checked intake limits")
    assertThat(AiToolLabels.progress("get_intake_limits")).isEqualTo("Checking intake limits…")
    assertThat(
            AiToolLabels.summarise(
                "list_favorite_experiences",
                JSONObject().put("experiences", JSONArray().put(JSONObject())),
            )
        )
        .isEqualTo("1 favourites")
    assertThat(AiToolLabels.summarise("get_intake_limits", JSONObject().put("count", 2)))
        .isEqualTo("2 intake limits")

    assertThat(AiToolLabels.describe("lookup_anodyne_user_page", emptyMap()))
        .isEqualTo("Read your AnodyneWiki page")
    assertThat(
            AiToolLabels.describe(
                "lookup_anodyne_user_page",
                mapOf("username" to "0xea", "substance" to "MDMA"),
            )
        )
        .isEqualTo("Read anodyne.wiki/user/0xea (MDMA)")
    assertThat(
            AiToolLabels.describe(
                "lookup_anodyne_user_page",
                mapOf("query" to "tremor"),
            )
        )
        .isEqualTo("Read your AnodyneWiki page (tremor)")
    assertThat(
            AiToolLabels.describe(
                "lookup_anodyne_user_page",
                mapOf("offset" to 50),
            )
        )
        .isEqualTo("Read your AnodyneWiki page (from #50)")
    assertThat(AiToolLabels.progress("lookup_anodyne_user_page")).isEqualTo("Asking anodyne.wiki…")
    assertThat(
            AiToolLabels.summarise(
                "lookup_anodyne_user_page",
                JSONObject().put("username", "0xea").put("total_substances", 14),
            )
        )
        .isEqualTo("0xea (14 substances)")
  }

  private fun list(vararg items: Any) = JSONArray(items.toList())

  @Test
  fun `recent ingestions name the period and the substance`() {
    assertThat(AiToolLabels.describe("get_recent_ingestions", emptyMap()))
        .isEqualTo("Listed ingestions of the last 30 days")
    assertThat(
            AiToolLabels.describe(
                "get_recent_ingestions",
                mapOf("days_back" to 7, "substance" to "Caffeine"),
            )
        )
        .isEqualTo("Listed ingestions of the last 7 days (Caffeine)")
  }

  @Test
  fun `interaction checks accept a list or a comma separated text`() {
    val expected = "Checked interactions: MDMA + Tramadol"
    assertThat(
            AiToolLabels.describe(
                "check_interactions",
                mapOf("substances" to listOf("MDMA", "Tramadol")),
            )
        )
        .isEqualTo(expected)
    assertThat(AiToolLabels.describe("check_interactions", mapOf("substances" to "MDMA, Tramadol")))
        .isEqualTo(expected)
  }

  @Test
  fun `unknown tools fall back to neutral labels`() {
    assertThat(AiToolLabels.describe("new_tool", emptyMap())).isEqualTo("new_tool")
    assertThat(AiToolLabels.progress("new_tool")).isEqualTo("Looking through your journal…")
    assertThat(AiToolLabels.summarise("new_tool", JSONObject())).isEqualTo("done")
  }

  @Test
  fun `an unreadable url is shown shortened and a missing one as webpage`() {
    val raw = "not a url " + "x".repeat(80)
    assertThat(AiToolLabels.describe("fetch_webpage", mapOf("url" to raw)))
        .isEqualTo("Read ${raw.take(40)}")
    assertThat(AiToolLabels.describe("fetch_webpage", emptyMap())).isEqualTo("Read webpage")
  }

  @Test
  fun `interaction summary puts unknown substances first`() {
    val result =
        JSONObject()
            .put("unrecognized_substances", list("Foo", "Bar"))
            .put("interactions", list(JSONObject()))
    assertThat(AiToolLabels.summarise("check_interactions", result))
        .isEqualTo("unknown substance: Foo, Bar")
  }

  @Test
  fun `interaction summary counts what was found`() {
    fun summary(count: Int) =
        AiToolLabels.summarise(
            "check_interactions",
            JSONObject().put("interactions", JSONArray(List(count) { JSONObject() })),
        )
    assertThat(summary(0)).isEqualTo("no interactions on record")
    assertThat(summary(1)).isEqualTo("1 interaction found")
    assertThat(summary(3)).isEqualTo("3 interactions found")
  }

  @Test
  fun `only ingestions that are probably still active are counted`() {
    val result =
        JSONObject()
            .put(
                "ingestions",
                list(
                    JSONObject().put("status", "probably still active"),
                    JSONObject().put("status", "probably over"),
                    JSONObject(),
                ),
            )
    assertThat(AiToolLabels.summarise("get_active_ingestions", result))
        .isEqualTo("1 probably still active")
  }

  @Test
  fun `an error without a message still says that the tool failed`() {
    assertThat(AiToolLabels.summarise("get_tolerance", JSONObject().put("status", "error")))
        .isEqualTo("tool failed")
  }

  @Test
  fun `long page titles are cut and blank ones replaced`() {
    assertThat(AiToolLabels.summarise("fetch_webpage", JSONObject().put("title", "t".repeat(100))))
        .isEqualTo("t".repeat(60))
    assertThat(AiToolLabels.summarise("fetch_webpage", JSONObject().put("title", " ")))
        .isEqualTo("page loaded")
  }
}
