package foo.pilz.freaklog.ui.tabs.settings.ai

import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.ai.history.AiChatHistoryStore
import foo.pilz.freaklog.data.ai.history.SavedAiChatSession
import foo.pilz.freaklog.data.ai.profiles.AiProfile
import foo.pilz.freaklog.data.ai.profiles.AiProfileStore
import foo.pilz.freaklog.data.ai.profiles.AiProviderPreset
import foo.pilz.freaklog.data.ai.provider.AiApiStandard
import foo.pilz.freaklog.data.ai.web.AiWebSearchEngine
import foo.pilz.freaklog.data.ai.web.AiWebSettingsStore
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiSettingsViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val profileStore = mockk<AiProfileStore>()
  private val userPreferences = mockk<UserPreferences>()
  private val webSettings = mockk<AiWebSettingsStore>()
  private val historyStore = mockk<AiChatHistoryStore>()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    val profile =
        AiProfile(
            id = "p1",
            name = "Gemini",
            presetId = AiProviderPreset.GEMINI.name,
            standard = AiApiStandard.GEMINI,
            baseUrl = "https://generativelanguage.googleapis.com/v1beta",
            model = "gemini-2.5-flash",
        )
    coEvery { profileStore.migrateLegacySettings() } returns Unit
    coEvery { profileStore.setActive(any()) } returns Unit
    every { profileStore.profilesFlow } returns flowOf(listOf(profile))
    every { profileStore.activeProfileIdFlow } returns flowOf("p1")
    every { profileStore.profilesWithKeyFlow } returns flowOf(setOf("p1"))

    every { userPreferences.aiAssistantEnabledFlow } returns flowOf(true)
    every { userPreferences.aiAnodyneEnabledFlow } returns flowOf(false)
    every { userPreferences.anodyneUsernameFlow } returns flowOf("0xea")
    every { userPreferences.aiVitalsEnabledFlow } returns flowOf(true)
    every { userPreferences.aiCustomInstructionsFlow } returns flowOf("Be concise")
    coEvery { userPreferences.saveAiAssistantEnabled(any()) } returns Unit
    coEvery { userPreferences.saveAiAnodyneEnabled(any()) } returns Unit
    coEvery { userPreferences.saveAiVitalsEnabled(any()) } returns Unit
    coEvery { userPreferences.saveAiCustomInstructions(any()) } returns Unit

    every { historyStore.sessionsFlow } returns
        flowOf(
            listOf(
                SavedAiChatSession(
                    id = "s1",
                    title = "Chat",
                    updatedAtEpochMs = 1L,
                    items = emptyList(),
                    history = emptyList(),
                )
            )
        )
    coEvery { historyStore.list() } returns emptyList()
    coEvery { historyStore.clearAll() } returns Unit

    every { webSettings.isEnabledFlow } returns flowOf(true)
    every { webSettings.searchEngineFlow } returns flowOf(AiWebSearchEngine.BRAVE)
    every { webSettings.searxngUrlFlow } returns flowOf("https://search.example")
    every { webSettings.hasBraveApiKeyFlow } returns flowOf(true)
    coEvery { webSettings.setEnabled(any()) } returns Unit
    coEvery { webSettings.setSearchEngine(any()) } returns Unit
    coEvery { webSettings.setSearxngUrl(any()) } returns Unit
    coEvery { webSettings.setBraveApiKey(any()) } returns Unit
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `migrates legacy settings exposes state and persists all updates`() =
      runTest(testDispatcher) {
        val vm = AiSettingsViewModel(profileStore, userPreferences, webSettings, historyStore)
        try {
          advanceUntilIdle()
          coVerify(exactly = 1) { profileStore.migrateLegacySettings() }
          coVerify(exactly = 1) { historyStore.list() }

          assertTrue(vm.isEnabled.first { it })
          assertEquals("p1", vm.activeProfileId.first { it != null })
          assertEquals(setOf("p1"), vm.profilesWithKey.first { it.isNotEmpty() })
          assertEquals(
              AiWebSearchEngine.BRAVE,
              vm.webSearchEngine.first { it == AiWebSearchEngine.BRAVE },
          )
          assertEquals("https://search.example", vm.searxngUrl.first { it.isNotEmpty() })
          assertTrue(vm.hasBraveApiKey.first { it })
          assertTrue(vm.isVitalsEnabled.first { it })
          assertEquals("0xea", vm.anodyneUsername.first { it.isNotEmpty() })
          assertEquals("Be concise", vm.customInstructions.first { it.isNotEmpty() })
          assertEquals(1, vm.savedChatCount.first { it > 0 })

          vm.setEnabled(false)
          vm.setAnodyneEnabled(true)
          vm.setWebEnabled(false)
          vm.setWebSearchEngine(AiWebSearchEngine.SEARXNG)
          vm.setSearxngUrl("https://searx.local")
          vm.saveBraveApiKey("secret-key")
          vm.removeBraveApiKey()
          vm.setVitalsEnabled(false)
          vm.saveCustomInstructions("Updated")
          vm.clearChatHistory()
          vm.setActive("p2")
          advanceUntilIdle()

          coVerify(exactly = 1) { userPreferences.saveAiAssistantEnabled(false) }
          coVerify(exactly = 1) { userPreferences.saveAiAnodyneEnabled(true) }
          coVerify(exactly = 1) { userPreferences.saveAiVitalsEnabled(false) }
          coVerify(exactly = 1) { userPreferences.saveAiCustomInstructions("Updated") }
          coVerify(exactly = 1) { historyStore.clearAll() }
          coVerify(exactly = 1) { webSettings.setEnabled(false) }
          coVerify(exactly = 1) { webSettings.setSearchEngine(AiWebSearchEngine.SEARXNG) }
          coVerify(exactly = 1) { webSettings.setSearxngUrl("https://searx.local") }
          coVerify(exactly = 1) { webSettings.setBraveApiKey("secret-key") }
          coVerify(exactly = 1) { webSettings.setBraveApiKey("") }
          coVerify(exactly = 1) { profileStore.setActive("p2") }
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
