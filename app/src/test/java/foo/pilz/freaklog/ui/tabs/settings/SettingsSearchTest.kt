package foo.pilz.freaklog.ui.tabs.settings

import assertk.assertThat
import assertk.assertions.containsAtLeast
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import org.junit.Test

class SettingsSearchTest {

  @Test
  fun blankQueryMatchesNothing() {
    assertThat(searchSettings("  ")).isEmpty()
  }

  @Test
  fun keywordFindsTheSettingAndItsScreen() {
    val first = searchSettings("Discord").first()
    assertThat(first.label).isEqualTo("Webhooks")
    assertThat(first.link).isEqualTo(SettingsLink.WEBHOOKS)
  }

  @Test
  fun everyWordMustMatchAndLabelMatchesRankFirst() {
    assertThat(searchSettings("app lock").map { it.label }).isEqualTo(listOf("Lock journal"))
    assertThat(searchSettings("custom").take(2).map { it.label })
        .isEqualTo(listOf("Custom substances", "Custom units"))
  }

  @Test
  fun indexCoversEveryCategoryAndScreen() {
    val index = settingsSearchIndex
    assertThat(index.map { it.category }.toSet()).isEqualTo(SettingsCategory.entries.toSet())
    // Wrapped is only reachable while ultra fun mode is on, so its entry opens the Fun submenu.
    assertThat(index.mapNotNull { it.link }.toSet())
        .containsAtLeast(*(SettingsLink.entries - SettingsLink.WRAPPED).toTypedArray())
  }

  @Test
  fun searchMatchesAsciiCaseInsensitivelyUnderTurkishLocaleAndMultipleWhitespace() {
    val previous = java.util.Locale.getDefault()
    java.util.Locale.setDefault(java.util.Locale.forLanguageTag("tr-TR"))
    try {
      assertThat(searchSettings("ICON").map { it.label }.first()).isEqualTo("App icon")
      assertThat(searchSettings("app\t\tlock").map { it.label }).isEqualTo(listOf("Lock journal"))
    } finally {
      java.util.Locale.setDefault(previous)
    }
  }
}
