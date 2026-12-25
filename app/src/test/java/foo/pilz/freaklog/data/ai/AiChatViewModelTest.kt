package foo.pilz.freaklog.data.ai

import androidx.lifecycle.viewModelScope
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isTrue
import foo.pilz.freaklog.data.ai.history.AiChatHistoryStore
import foo.pilz.freaklog.data.ai.history.SavedAiChatSession
import foo.pilz.freaklog.data.ai.history.SavedAiMessage
import foo.pilz.freaklog.data.ai.history.SavedChatItem
import foo.pilz.freaklog.data.ai.profiles.AiProfile
import foo.pilz.freaklog.data.ai.profiles.AiProfileStore
import foo.pilz.freaklog.data.ai.profiles.AiProviderPreset
import foo.pilz.freaklog.data.ai.provider.AiApiStandard
import foo.pilz.freaklog.data.ai.provider.AiConversation
import foo.pilz.freaklog.data.ai.provider.AiException
import foo.pilz.freaklog.data.ai.provider.AiToolCall
import foo.pilz.freaklog.data.ai.provider.AiTurnEvent
import foo.pilz.freaklog.ui.tabs.settings.lock.BiometricAuthManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.json.JSONObject
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AiChatViewModelTest {
  private val testDispatcher = StandardTestDispatcher()
  private val repository = mockk<AiChatbotRepository>()
  private val profileStore = mockk<AiProfileStore>()
  private val historyStore = mockk<AiChatHistoryStore>()
  private val auth = mockk<BiometricAuthManager>()
  private val viewModels = mutableListOf<AiChatViewModel>()

  private val shouldLockFlow = MutableStateFlow(false)
  private val profilesFlow = MutableStateFlow<List<AiProfile>>(emptyList())
  private val activeProfileIdFlow = MutableStateFlow<String?>("p1")
  private val sessionsFlow = MutableStateFlow<List<SavedAiChatSession>>(emptyList())

  private val testProfile =
      AiProfile(
          id = "p1",
          name = "Default",
          presetId = AiProviderPreset.OPENAI.name,
          standard = AiApiStandard.OPENAI_CHAT,
          baseUrl = "https://api.openai.com",
          model = "gpt-4o",
      )

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    every { auth.shouldLock } returns shouldLockFlow
    every { profileStore.profilesFlow } returns profilesFlow
    every { profileStore.activeProfileIdFlow } returns activeProfileIdFlow
    every { historyStore.sessionsFlow } returns sessionsFlow
    coEvery { historyStore.latestForExperience(any()) } returns null
    coEvery { historyStore.upsert(any()) } returns Unit
    coEvery { historyStore.getSession(any()) } returns null
    coEvery { historyStore.delete(any()) } returns Unit
    coEvery { historyStore.clearAll() } returns Unit
    profilesFlow.value = listOf(testProfile)
  }

  @After
  fun tearDown() {
    // Saves and session summaries run on Dispatchers.Default and come back to Main. Without
    // waiting for them, they fail in whichever test runs next.
    viewModels.forEach { vm ->
      val job = vm.viewModelScope.coroutineContext.job
      job.cancel()
      repeat(5_000) {
        if (job.isCompleted) return@forEach
        testDispatcher.scheduler.advanceUntilIdle()
        Thread.sleep(1)
      }
      error("The ViewModel's coroutines did not finish")
    }
    Dispatchers.resetMain()
  }

  private fun createViewModel(conversation: AiConversation): AiChatViewModel {
    coEvery { repository.createChatSession(any(), any()) } returns
        AiChatSessionResult.Ready(conversation, testProfile, "Context", "cfg-1")
    coEvery { repository.currentSessionConfigKey() } returns "cfg-1"

    val vm = AiChatViewModel(repository, profileStore, historyStore, auth).also(viewModels::add)
    testDispatcher.scheduler.advanceUntilIdle()
    vm.initialize(null)
    testDispatcher.scheduler.advanceUntilIdle()
    return vm
  }

  @Test
  fun `locking clears chat items and active session but preserves loaded profiles and activeProfileId`() =
      runTest(testDispatcher) {
        val conversation = mockk<AiConversation>(relaxed = true)
        val vm = createViewModel(conversation)

        assertThat(vm.uiState.value.profiles).isEqualTo(listOf(testProfile))
        assertThat(vm.uiState.value.activeProfileId).isEqualTo("p1")
        assertThat(vm.uiState.value.items.isNotEmpty()).isTrue()

        shouldLockFlow.value = true
        advanceUntilIdle()

        // Locking resets items and initialized session, but keeps profiles and activeProfileId
        assertThat(vm.uiState.value.items).isEqualTo(emptyList())
        assertThat(vm.uiState.value.profiles).isEqualTo(listOf(testProfile))
        assertThat(vm.uiState.value.activeProfileId).isEqualTo("p1")
      }

  @Test
  fun `retryLastTurn resends failed user message when turn failed before any text`() =
      runTest(testDispatcher) {
        val conversation = mockk<AiConversation>()
        every { conversation.messages } returns emptyList()
        // First turn fails before any text
        every { conversation.send("Hello", any()) } returns
            flow { throw AiException("Network error") }
        // Rollback returns null because the turn had already rolled back on failure
        every { conversation.rollbackToTurn(any(), any()) } returns null

        val vm = createViewModel(conversation)
        vm.sendMessage("Hello")
        advanceUntilIdle()

        assertThat(vm.uiState.value.canRetry).isTrue()
        assertThat(vm.uiState.value.items.last().let { (it as ChatItem.Message).isError }).isTrue()

        // On retry, it should resend "Hello"
        every { conversation.send("Hello", any()) } returns
            flowOf(AiTurnEvent.TextDelta("Hi back!"), AiTurnEvent.Completed("Hi back!"))
        vm.retryLastTurn()
        advanceUntilIdle()

        val messages = vm.uiState.value.items.filterIsInstance<ChatItem.Message>()
        assertThat(messages.any { it.isUser && it.text == "Hello" }).isTrue()
        assertThat(messages.last().text).isEqualTo("Hi back!")
      }

  @Test
  fun `empty assistant response shows empty response notice for current turn`() =
      runTest(testDispatcher) {
        val conversation = mockk<AiConversation>()
        every { conversation.messages } returns emptyList()
        // First turn succeeds with text
        every { conversation.send("Turn 1", any()) } returns
            flowOf(AiTurnEvent.TextDelta("Answer 1"), AiTurnEvent.Completed("Answer 1"))
        val vm = createViewModel(conversation)
        vm.sendMessage("Turn 1")
        advanceUntilIdle()

        // Second turn returns empty response
        every { conversation.send("Turn 2", any()) } returns flowOf(AiTurnEvent.Completed(""))
        vm.sendMessage("Turn 2")
        advanceUntilIdle()

        val messages = vm.uiState.value.items.filterIsInstance<ChatItem.Message>()
        assertThat(messages.last().text).isEqualTo("The assistant returned an empty response.")
      }

  @Test
  fun `turn with earlier text before tool call does not show empty response notice`() =
      runTest(testDispatcher) {
        val conversation = mockk<AiConversation>()
        every { conversation.messages } returns emptyList()
        val call = AiToolCall("call1", "tool", emptyMap())
        every { conversation.send("Use tool", any()) } returns
            flowOf(
                AiTurnEvent.TextDelta("Checking..."),
                AiTurnEvent.ToolStarted("t1", call),
                AiTurnEvent.ToolFinished("t1", call, JSONObject()),
                AiTurnEvent.Completed(""),
            )
        val vm = createViewModel(conversation)
        vm.sendMessage("Use tool")
        advanceUntilIdle()

        val messages = vm.uiState.value.items.filterIsInstance<ChatItem.Message>()
        assertThat(messages.any { it.text == "Checking..." }).isTrue()
        assertThat(messages.none { it.text == "The assistant returned an empty response." })
            .isTrue()
      }

  @Test
  fun `thinking delta updates thinking state and persists on completion`() =
      runTest(testDispatcher) {
        val conversation = mockk<AiConversation>(relaxed = true)
        every { conversation.send("Think", any()) } returns
            flowOf(
                AiTurnEvent.ThinkingDelta("step 1"),
                AiTurnEvent.TextDelta("Final answer"),
                AiTurnEvent.Completed("Final answer"),
            )
        val vm = createViewModel(conversation)
        vm.sendMessage("Think")
        advanceUntilIdle()

        val last = vm.uiState.value.items.last() as ChatItem.Message
        assertThat(last.thinking).isEqualTo("step 1")
        assertThat(last.text).isEqualTo("Final answer")
        assertThat(last.isThinking).isEqualTo(false)
        io.mockk.coVerify(timeout = 5_000, atLeast = 1) { historyStore.upsert(any()) }
      }

  @Test
  fun `initialize restores saved session for experience and editAndResend rolls back`() =
      runTest(testDispatcher) {
        val saved =
            SavedAiChatSession(
                id = "sess-1",
                title = "Old prompt",
                experienceId = 9,
                contextLabel = "This experience: Trip",
                updatedAtEpochMs = 100L,
                items =
                    listOf(
                        SavedChatItem(
                            type = "message",
                            id = "u1",
                            text = "Old prompt",
                            isUser = true,
                        ),
                        SavedChatItem(
                            type = "message",
                            id = "a1",
                            text = "Old answer",
                            isUser = false,
                        ),
                    ),
                history = listOf(SavedAiMessage.User("Old prompt", turnId = "u1")),
            )
        coEvery { historyStore.latestForExperience(9) } returns saved
        val conversation = mockk<AiConversation>(relaxed = true)
        every { conversation.rollbackFromAnyTurn(listOf("u1"), 0) } returns "Old prompt"
        every { conversation.send("New prompt", any()) } returns
            flowOf(AiTurnEvent.TextDelta("New answer"), AiTurnEvent.Completed("New answer"))
        coEvery { repository.createChatSession(9, any()) } returns
            AiChatSessionResult.Ready(conversation, testProfile, "This experience: Trip", "cfg-1")
        coEvery { repository.currentSessionConfigKey() } returns "cfg-1"

        val vm = AiChatViewModel(repository, profileStore, historyStore, auth).also(viewModels::add)
        testDispatcher.scheduler.advanceUntilIdle()
        vm.initialize(9)
        advanceUntilIdle()

        assertThat(vm.uiState.value.currentSessionId).isEqualTo("sess-1")
        assertThat(vm.uiState.value.items.size).isEqualTo(2)

        vm.editAndResend("u1", "New prompt")
        advanceUntilIdle()

        val msgs = vm.uiState.value.items.filterIsInstance<ChatItem.Message>()
        assertThat(msgs.map { it.text }).isEqualTo(listOf("New prompt", "New answer"))
      }

  private fun savedSession(updatedAt: Long, vararg questions: String) =
      SavedAiChatSession(
          id = "sess-9",
          title = questions.first(),
          experienceId = 9,
          updatedAtEpochMs = updatedAt,
          items =
              questions.map { SavedChatItem(type = "message", id = it, text = it, isUser = true) },
          history = questions.map { SavedAiMessage.User(it, turnId = it) },
      )

  private fun AiChatViewModel.texts() =
      uiState.value.items.filterIsInstance<ChatItem.Message>().map { it.text }

  @Test
  fun `reopening the journal assistant keeps a chat loaded from an experience`() =
      runTest(testDispatcher) {
        val vm = createViewModel(mockk<AiConversation>(relaxed = true))
        coEvery { historyStore.getSession("sess-9") } returns savedSession(100L, "q1")
        vm.loadSession("sess-9")
        advanceUntilIdle()

        vm.initialize(null)
        advanceUntilIdle()
        assertThat(vm.texts()).isEqualTo(listOf("q1"))

        // A new chat belongs to the screen again, here the journal.
        vm.clearChat()
        advanceUntilIdle()
        assertThat(vm.uiState.value.suggestionPrompts).isEqualTo(AiChatUiState.JOURNAL_SUGGESTIONS)
      }

  @Test
  fun `reopening reloads a chat that another screen continued`() =
      runTest(testDispatcher) {
        val vm = createViewModel(mockk<AiConversation>(relaxed = true))
        coEvery { historyStore.getSession("sess-9") } returns savedSession(100L, "q1")
        vm.loadSession("sess-9")
        advanceUntilIdle()

        coEvery { historyStore.getSession("sess-9") } returns savedSession(200L, "q1", "q2")
        vm.initialize(null)
        advanceUntilIdle()
        assertThat(vm.texts()).isEqualTo(listOf("q1", "q2"))
      }
}
