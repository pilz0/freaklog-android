package foo.pilz.freaklog.ui.tabs.settings.ai

import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import assertk.assertions.isTrue
import org.junit.Test

class AiProfileEditorStateTest {
  @Test
  fun remoteHttpProfileMustBeSecuredBeforeSaving() {
    val draft =
        AiProfileDraft(name = "Local model", model = "model", baseUrl = "http://192.168.1.5/v1")
    assertThat(AiProfileEditorState(draft = draft).canSave).isFalse()
    assertThat(AiProfileEditorState(draft = draft.copy(baseUrl = "https://192.168.1.5/v1")).canSave)
        .isTrue()
    assertThat(
            AiProfileEditorState(draft = draft.copy(baseUrl = "http://localhost:11434/v1")).canSave
        )
        .isTrue()
  }

  @Test
  fun temperatureAcceptsBlankAndValidRangeIncludingComma() {
    val validBase =
        AiProfileDraft(name = "Model", model = "m", baseUrl = "https://api.example.com/v1")
    assertThat(parseTemperature("")).isNull()
    assertThat(parseTemperature("0.7")).isEqualTo(0.7)
    assertThat(parseTemperature("0,7")).isEqualTo(0.7)
    assertThat(parseTemperature("2.5")).isNull()
    assertThat(parseTemperature("-0.1")).isNull()
    assertThat(parseTemperature("abc")).isNull()

    assertThat(AiProfileEditorState(draft = validBase.copy(temperature = "")).temperatureError)
        .isNull()
    assertThat(AiProfileEditorState(draft = validBase.copy(temperature = "0.7")).canSave).isTrue()
    val invalid = AiProfileEditorState(draft = validBase.copy(temperature = "2.5"))
    assertThat(invalid.temperatureError).isNotNull()
    assertThat(invalid.canSave).isFalse()
  }
}
