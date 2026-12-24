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
}
