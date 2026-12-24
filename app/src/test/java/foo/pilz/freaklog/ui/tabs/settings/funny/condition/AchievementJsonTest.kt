package foo.pilz.freaklog.ui.tabs.settings.funny.condition

import foo.pilz.freaklog.ui.tabs.settings.funny.usesConditionLanguage
import java.io.File
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class AchievementJsonTest {

  private val conditionsById: Map<String, String> by lazy {
    val file =
        listOf(
                File("src/main/assets/achievements.json"),
                File("app/src/main/assets/achievements.json"),
            )
            .first { it.exists() }
    Json.parseToJsonElement(file.readText()).jsonArray.associate { entry ->
      val obj = entry.jsonObject
      obj.getValue("id").jsonPrimitive.content to obj.getValue("condition").jsonPrimitive.content
    }
  }

  @Test
  fun everyConditionLanguageConditionParsesAndEvaluates() {
    val engine = AchievementEngine()
    val context = evalContext()
    val conditions = conditionsById.filterValues { usesConditionLanguage(it) }
    assertTrue("expected upstream achievements in achievements.json", conditions.isNotEmpty())
    conditions.forEach { (id, condition) ->
      runCatching { engine.evaluate(condition, context) }
          .onFailure { fail("Condition for '$id' failed to evaluate: $condition\n${it.message}") }
    }
  }

  @Test
  fun olderPredicateSyntaxIsNotMistakenForTheConditionLanguage() {
    listOf(
            "min_experiences(1)",
            "min_ingestions(10)",
            "in_experience(category(opioid) & route(SMOKED))",
        )
        .forEach { assertFalse(it, usesConditionLanguage(it)) }
    assertTrue(usesConditionLanguage(conditionsById.getValue("night_owl")))
    assertFalse(conditionsById.containsKey("comfortably_numb"))
    assertTrue(usesConditionLanguage(conditionsById.getValue("john_antivirus")))
    assertTrue(usesConditionLanguage(conditionsById.getValue("going_strong")))
    assertTrue(usesConditionLanguage(conditionsById.getValue("self_control")))
  }

  @Test
  fun deeplyNestedConditionIsRejectedWithoutStackOverflow() {
    val nested = "(".repeat(80) + "experiences.size() > 0" + ")".repeat(80)
    org.junit.Assert.assertThrows(IllegalArgumentException::class.java) {
      ConditionParser(Lexer(nested).tokenize()).parse()
    }
    assertFalse(
        foo.pilz.freaklog.ui.tabs.settings.funny.evaluateAchievement(
            nested,
            foo.pilz.freaklog.ui.tabs.settings.funny.AchievementContext(
                experiences = emptyList(),
                allIngestions = emptyList(),
                allTimedNotes = emptyList(),
                allRatings = emptyList(),
                customUnits = emptyList(),
                customRecipes = emptyList(),
                substanceRepo = io.mockk.mockk(relaxed = true),
                interactionChecker = io.mockk.mockk(relaxed = true),
            ),
        )
    )
  }
}
