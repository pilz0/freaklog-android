package foo.pilz.freaklog.ui.tabs.settings.ai

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEqualTo
import foo.pilz.freaklog.data.ai.profiles.AiProfile
import foo.pilz.freaklog.data.ai.profiles.AiProfileStore
import foo.pilz.freaklog.data.ai.provider.AiApiStandard
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class AiProfileEditorViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val store = mockk<AiProfileStore>(relaxed = true)

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  private fun viewModel(profileId: String) =
      AiProfileEditorViewModel(SavedStateHandle(mapOf("profileId" to profileId)), store)

  @Test
  fun `tapping save twice stores a new profile once`() =
      runTest(testDispatcher) {
        val vm = viewModel(profileId = "")
        try {
          runCurrent()
          vm.edit {
            it.copy(name = "Local", baseUrl = "https://ai.example.com/v1", model = "model")
          }
          vm.save {}
          vm.save {}
          runCurrent()

          coVerify(exactly = 1) { store.save(any(), any()) }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `editing during a connection test drops the result for the old settings`() =
      runTest(testDispatcher) {
        val keyRead = CompletableDeferred<Unit>()
        coEvery { store.profile("p") } returns
            AiProfile(
                id = "p",
                name = "Local",
                presetId = "CUSTOM",
                standard = AiApiStandard.OPENAI_CHAT,
                baseUrl = "https://ai.example.com/v1",
                model = "model",
            )
        coEvery { store.apiKey("p") } returns
            "" coAndThen
            {
              keyRead.await()
              error("old settings failed")
            }
        val vm = viewModel(profileId = "p")
        try {
          runCurrent()
          vm.testConnection()
          runCurrent()
          vm.edit { it.copy(model = "other") }
          keyRead.complete(Unit)
          runCurrent()

          assertThat(vm.state.value.test).isEqualTo(ConnectionTest.Idle)
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
