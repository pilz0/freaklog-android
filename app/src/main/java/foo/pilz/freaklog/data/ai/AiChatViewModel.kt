package foo.pilz.freaklog.data.ai

import android.os.SystemClock
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import foo.pilz.freaklog.data.ai.history.AiChatHistoryStore
import foo.pilz.freaklog.data.ai.history.SavedAiChatSession
import foo.pilz.freaklog.data.ai.history.toAiMessage
import foo.pilz.freaklog.data.ai.history.toChatItem
import foo.pilz.freaklog.data.ai.history.toSaved
import foo.pilz.freaklog.data.ai.profiles.AiProfile
import foo.pilz.freaklog.data.ai.profiles.AiProfileStore
import foo.pilz.freaklog.data.ai.provider.AiConversation
import foo.pilz.freaklog.data.ai.provider.AiException
import foo.pilz.freaklog.data.ai.provider.AiTurnEvent
import java.util.UUID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A single bubble shown in the chat transcript. */
@Immutable
sealed interface ChatItem {
  val id: String

  data class Message(
      override val id: String = UUID.randomUUID().toString(),
      val text: String,
      val isUser: Boolean,
      /** Waiting for the first token. */
      val isLoading: Boolean = false,
      /** Tokens are still arriving. */
      val isStreaming: Boolean = false,
      val isError: Boolean = false,
      /** The user pressed Stop before the reply finished. */
      val isStopped: Boolean = false,
      val thinking: String = "",
      val isThinking: Boolean = false,
  ) : ChatItem

  /** Inline status chip describing a tool the assistant just executed. */
  data class ToolEvent(
      override val id: String = UUID.randomUUID().toString(),
      val toolName: String,
      val args: Map<String, Any?>,
      /** What the tool does, in words, e.g. "Searched the journal for “mdma”". */
      val label: String = toolName,
      val status: Status = Status.Running,
      val resultSummary: String? = null,
  ) : ChatItem {
    enum class Status {
      Running,
      Success,
      Error,
    }
  }
}

@Immutable
data class SavedChatSummary(
    val id: String,
    val title: String,
    val contextLabel: String,
    val updatedAtEpochMs: Long,
    val experienceId: Int?,
)

@Immutable
data class AiChatUiState(
    val items: List<ChatItem> = emptyList(),
    /** Set when the assistant can't start until something is configured in Settings. */
    val setupMessage: String? = null,
    val isAssistantDisabled: Boolean = false,
    val isContextLoading: Boolean = true,
    val isAssistantBusy: Boolean = false,
    val statusMessage: String? = null,
    val modelName: String? = null,
    val profiles: List<AiProfile> = emptyList(),
    val activeProfileId: String? = null,
    /** What the assistant already knows about, e.g. "This experience: Saturday". */
    val contextLabel: String? = null,
    /** The last turn can be sent again (it finished, failed or was stopped). */
    val canRetry: Boolean = false,
    val suggestionPrompts: List<String> = DEFAULT_SUGGESTIONS,
    val savedSessions: List<SavedChatSummary> = emptyList(),
    val currentSessionId: String? = null,
) {
  companion object {
    val DEFAULT_SUGGESTIONS =
        listOf(
            "Summarise my current session",
            "When did I last take this substance?",
            "What did I take in the past 30 days?",
            "Find my favourite past experiences",
        )

    /** Suggestions when the assistant is opened from the journal, without an experience. */
    val JOURNAL_SUGGESTIONS =
        listOf(
            "What is still active from today?",
            "What did I take in the past 30 days?",
            "Is it safe to combine what I took today with alcohol?",
            "What have I been using most this year?",
            "Find my favourite past experiences",
        )
  }
}

@HiltViewModel
class AiChatViewModel
@Inject
constructor(
    private val repository: AiChatbotRepository,
    private val profileStore: AiProfileStore,
    private val historyStore: AiChatHistoryStore,
    private val auth: foo.pilz.freaklog.ui.tabs.settings.lock.BiometricAuthManager,
) : ViewModel() {

  companion object {
    private const val TAG = "AiChatViewModel"

    /** Minimum time between transcript updates while text streams in. */
    private const val STREAM_UPDATE_INTERVAL_MS = 100L

    private const val WELCOME_TEXT =
        "Hi! I'm your in-app journal assistant. I can search your past " +
            "experiences, summarise patterns, and answer harm-reduction questions. " +
            "Try a suggestion below or ask me anything."
  }

  private val _uiState = MutableStateFlow(AiChatUiState())
  val uiState: StateFlow<AiChatUiState> = _uiState.asStateFlow()

  /** The screen the assistant was opened from: an experience, or null for the journal. */
  private var openedForExperienceId: Int? = null

  /** What the current chat is about; differs from the screen after [loadSession]. */
  private var experienceId: Int? = null
  private var initialized = false
  private var currentSessionId: String? = null

  /** `updatedAtEpochMs` of the current session when this ViewModel last saved or restored it. */
  private var sessionSavedAtMs = 0L
  private var activeSessionConfigKey: String? = null
  private var conversation: AiConversation? = null
  private var activeJob: Job? = null
  private var contextJob: Job? = null

  /**
   * Monotonically increasing token incremented every time we start a new chat. UI updates from an
   * in-flight turn are gated on this so a turn that's cancelled by [clearChat] cannot race with the
   * fresh state set up by [startNewChat].
   */
  private var sessionToken: Int = 0

  init {
    viewModelScope.launch {
      auth.shouldLock.collect { locked ->
        if (locked) {
          activeJob?.cancel()
          contextJob?.cancel()
          sessionToken++
          conversation = null
          initialized = false
          currentSessionId = null
          activeSessionConfigKey = null
          // Profiles are settings, not chat content; the profile flow won't re-emit them.
          _uiState.update {
            AiChatUiState(profiles = it.profiles, activeProfileId = it.activeProfileId)
          }
        }
      }
    }
    viewModelScope.launch {
      combine(profileStore.profilesFlow, profileStore.activeProfileIdFlow, ::Pair).collect {
          (profiles, active) ->
        _uiState.update { it.copy(profiles = profiles, activeProfileId = active) }
      }
    }
    viewModelScope.launch {
      combine(historyStore.sessionsFlow, auth.shouldLock) { sessions, locked ->
            if (locked) {
              emptyList()
            } else {
              sessions.map { s ->
                SavedChatSummary(
                    id = s.id,
                    title = s.title,
                    contextLabel = s.contextLabel,
                    updatedAtEpochMs = s.updatedAtEpochMs,
                    experienceId = s.experienceId,
                )
              }
            }
          }
          .flowOn(Dispatchers.Default)
          .collect { summaries -> _uiState.update { it.copy(savedSessions = summaries) } }
    }
  }

  fun initialize(expId: Int?) {
    if (auth.shouldLock.value) return
    if (
        initialized &&
            openedForExperienceId == expId &&
            conversation != null &&
            currentSessionId != null
    ) {
      if (!_uiState.value.isAssistantBusy) {
        val token = sessionToken
        viewModelScope.launch {
          // Another screen's assistant may have continued this chat in the meantime. Saving from
          // here without reloading would overwrite those turns.
          val saved = currentSessionId?.let { historyStore.getSession(it) }
          if (saved != null && saved.updatedAtEpochMs > sessionSavedAtMs) {
            if (
                token == sessionToken && !auth.shouldLock.value && !_uiState.value.isAssistantBusy
            ) {
              restoreSessionLocked(saved, token)
            }
            return@launch
          }
          val latestKey =
              runCatching { repository.currentSessionConfigKey() }.getOrNull() ?: return@launch
          if (
              token != sessionToken ||
                  auth.shouldLock.value ||
                  _uiState.value.isAssistantBusy ||
                  latestKey == activeSessionConfigKey
          ) {
            return@launch
          }
          refreshConversationForCurrentConfig()
        }
      }
      return
    }
    initialized = true
    openedForExperienceId = expId
    experienceId = expId
    contextJob?.cancel()
    sessionToken++
    val token = sessionToken
    conversation = null
    activeSessionConfigKey = null
    contextJob = viewModelScope.launch {
      _uiState.update {
        it.copy(
            items = emptyList(),
            isContextLoading = true,
            isAssistantBusy = false,
            statusMessage = null,
            canRetry = false,
        )
      }
      val saved = historyStore.latestForExperience(expId)
      if (token != sessionToken || auth.shouldLock.value) return@launch
      if (saved != null && saved.items.any { it.isUser }) {
        restoreSessionLocked(saved, token)
      } else {
        currentSessionId = UUID.randomUUID().toString()
        val result = repository.createChatSession(expId)
        if (token != sessionToken || auth.shouldLock.value) return@launch
        applySessionResult(result, restoredItems = null)
      }
    }
  }

  private fun refreshConversationForCurrentConfig() {
    val existingChat = conversation
    val existingItems = _uiState.value.items
    val savedHistory = existingChat?.messages.orEmpty()
    val savedLastTurn = existingChat?.isLastTurnInHistory
    contextJob?.cancel()
    sessionToken++
    val token = sessionToken
    contextJob = viewModelScope.launch {
      val result =
          repository.createChatSession(
              experienceId = experienceId,
              initialHistory = savedHistory,
              initialLastTurnInHistory = savedLastTurn,
          )
      if (token != sessionToken || auth.shouldLock.value || _uiState.value.isAssistantBusy) {
        return@launch
      }
      applySessionResult(
          result,
          restoredItems =
              if (existingItems.any { it is ChatItem.Message && it.isUser }) existingItems
              else null,
      )
    }
  }

  fun clearChat() {
    activeJob?.cancel()
    startNewChat()
  }

  /** Makes [profileId] the active profile and starts a new chat with it. */
  fun switchProfile(profileId: String) {
    if (auth.shouldLock.value) return
    activeJob?.cancel()
    viewModelScope.launch {
      if (auth.shouldLock.value) return@launch
      profileStore.setActive(profileId)
      startNewChat()
    }
  }

  fun loadSession(sessionId: String) {
    if (auth.shouldLock.value || _uiState.value.isAssistantBusy) return
    contextJob?.cancel()
    sessionToken++
    val token = sessionToken
    conversation = null
    activeSessionConfigKey = null
    contextJob = viewModelScope.launch {
      val saved = historyStore.getSession(sessionId) ?: return@launch
      if (token != sessionToken || auth.shouldLock.value) return@launch
      restoreSessionLocked(saved, token)
    }
  }

  fun deleteSession(sessionId: String) {
    if (auth.shouldLock.value || _uiState.value.isAssistantBusy) return
    viewModelScope.launch {
      try {
        historyStore.delete(sessionId)
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        Log.w(TAG, "Failed to delete saved chat session", e)
        return@launch
      }
      if (sessionId == currentSessionId) {
        startNewChat()
      }
    }
  }

  fun clearAllHistory() {
    if (auth.shouldLock.value || _uiState.value.isAssistantBusy) return
    viewModelScope.launch {
      historyStore.clearAll()
      startNewChat()
    }
  }

  private fun startNewChat() {
    if (auth.shouldLock.value) return
    contextJob?.cancel()
    sessionToken++
    val token = sessionToken
    conversation = null
    activeSessionConfigKey = null
    currentSessionId = UUID.randomUUID().toString()
    experienceId = openedForExperienceId
    contextJob = viewModelScope.launch {
      _uiState.update {
        it.copy(
            items = emptyList(),
            isContextLoading = true,
            isAssistantBusy = false,
            statusMessage = null,
            canRetry = false,
            currentSessionId = currentSessionId,
        )
      }
      val result = repository.createChatSession(experienceId)
      if (token != sessionToken || auth.shouldLock.value) return@launch
      applySessionResult(result, restoredItems = null)
    }
  }

  private suspend fun restoreSessionLocked(saved: SavedAiChatSession, token: Int) {
    experienceId = saved.experienceId
    currentSessionId = saved.id
    sessionSavedAtMs = saved.updatedAtEpochMs
    _uiState.update {
      it.copy(
          items = emptyList(),
          isContextLoading = true,
          isAssistantBusy = false,
          statusMessage = null,
          canRetry = false,
          currentSessionId = saved.id,
      )
    }
    val restoredHistory = saved.history.map { it.toAiMessage() }
    val inferredLastTurn =
        saved.lastTurnInHistory
            ?: (restoredHistory.any { it is foo.pilz.freaklog.data.ai.provider.AiMessage.User } &&
                saved.items.count { it.isUser } ==
                    restoredHistory.count {
                      it is foo.pilz.freaklog.data.ai.provider.AiMessage.User
                    })
    val result =
        repository.createChatSession(
            experienceId = saved.experienceId,
            initialHistory = restoredHistory,
            initialLastTurnInHistory = inferredLastTurn,
        )
    if (token != sessionToken || auth.shouldLock.value) return
    applySessionResult(result, restoredItems = saved.items.map { it.toChatItem() })
  }

  private fun applySessionResult(
      result: AiChatSessionResult,
      restoredItems: List<ChatItem>?,
  ) {
    when (result) {
      is AiChatSessionResult.Disabled ->
          _uiState.update {
            it.copy(
                isContextLoading = false,
                isAssistantDisabled = true,
                setupMessage = null,
                modelName = null,
            )
          }
      is AiChatSessionResult.NeedsSetup ->
          _uiState.update {
            it.copy(
                isContextLoading = false,
                setupMessage = result.message,
                isAssistantDisabled = false,
                modelName = null,
            )
          }
      is AiChatSessionResult.Failed ->
          _uiState.update {
            it.copy(
                isContextLoading = false,
                setupMessage = null,
                isAssistantDisabled = false,
                modelName = null,
                items =
                    listOf(
                        ChatItem.Message(
                            text = "Failed to initialise assistant: ${result.message}",
                            isUser = false,
                            isError = true,
                        )
                    ),
            )
          }
      is AiChatSessionResult.Ready -> {
        conversation = result.conversation
        activeSessionConfigKey = result.configKey
        val initialItems =
            if (!restoredItems.isNullOrEmpty()) {
              restoredItems
            } else {
              listOf(ChatItem.Message(text = WELCOME_TEXT, isUser = false))
            }
        val hasUserTurns = initialItems.any { it is ChatItem.Message && it.isUser }
        _uiState.update {
          it.copy(
              isContextLoading = false,
              setupMessage = null,
              isAssistantDisabled = false,
              modelName = result.profile.model,
              contextLabel = result.contextLabel,
              canRetry = hasUserTurns,
              currentSessionId = currentSessionId,
              suggestionPrompts =
                  if (experienceId == null) {
                    AiChatUiState.JOURNAL_SUGGESTIONS
                  } else {
                    AiChatUiState.DEFAULT_SUGGESTIONS
                  },
              items = initialItems,
          )
        }
      }
    }
  }

  fun sendMessage(messageText: String) {
    val text = messageText.trim()
    if (auth.shouldLock.value || text.isBlank() || _uiState.value.isAssistantBusy) return
    val chat = conversation ?: return
    val token = sessionToken

    val userMsg = ChatItem.Message(text = text, isUser = true)
    val placeholder = ChatItem.Message(text = "", isUser = false, isLoading = true)
    _uiState.update {
      it.copy(
          items = it.items + userMsg + placeholder,
          isAssistantBusy = true,
          canRetry = false,
          statusMessage = "Thinking…",
      )
    }
    val turn = TurnRenderer(placeholder.id, token)
    activeJob = viewModelScope.launch {
      try {
        chat.send(text, turnId = userMsg.id).collect { event -> turn.handle(event) }
      } catch (ce: CancellationException) {
        if (token == sessionToken && !auth.shouldLock.value) {
          turn.flushFinal()
        }
        throw ce
      } catch (t: Throwable) {
        Log.e(TAG, "Chat turn failed", t)
        turn.fail(
            message = t.message ?: t::class.java.simpleName,
            discardText = (t as? AiException)?.discardPartial == true,
        )
      } finally {
        if (activeJob === coroutineContext[Job]) activeJob = null
      }
    }
  }

  /** Stops the reply that is streaming. Text received so far stays in the transcript. */
  fun stop() {
    val job = activeJob ?: return
    activeJob = null
    val token = sessionToken
    viewModelScope.launch {
      // Wait until the conversation has repaired its history before allowing another send.
      job.cancelAndJoin()
      if (token != sessionToken) return@launch
      _uiState.update { state ->
        val items =
            state.items.mapNotNull { item ->
              when {
                item is ChatItem.Message &&
                    (item.isLoading || item.isStreaming || item.isThinking) ->
                    item.copy(
                        isLoading = false,
                        isStreaming = false,
                        isThinking = false,
                        isStopped = true,
                    )
                item is ChatItem.ToolEvent && item.status == ChatItem.ToolEvent.Status.Running ->
                    item.copy(status = ChatItem.ToolEvent.Status.Error, resultSummary = "stopped")
                else -> item
              }
            }
        state.copy(items = items, isAssistantBusy = false, statusMessage = null, canRetry = true)
      }
      persistCurrentSession()
    }
  }

  /** Sends the last user message again, replacing the reply it got. */
  fun retryLastTurn() {
    if (auth.shouldLock.value || _uiState.value.isAssistantBusy) return
    val chat = conversation ?: return
    val items = _uiState.value.items
    val lastUserIdx = items.indexOfLast { it is ChatItem.Message && it.isUser }
    val lastUserMsg = items.getOrNull(lastUserIdx) as? ChatItem.Message ?: return
    val userOccurrenceIndex = items.take(lastUserIdx).count { it is ChatItem.Message && it.isUser }
    val text = chat.rollbackToTurn(lastUserMsg.id, userOccurrenceIndex) ?: lastUserMsg.text
    _uiState.update { state ->
      val idx = state.items.indexOfLast { it is ChatItem.Message && it.isUser }
      state.copy(items = if (idx < 0) state.items else state.items.take(idx))
    }
    sendMessage(text)
  }

  /** Edits a past user prompt and resends from that turn onward. */
  fun editAndResend(messageId: String, newText: String) {
    val trimmed = newText.trim()
    if (auth.shouldLock.value || trimmed.isBlank() || _uiState.value.isAssistantBusy) return
    val chat = conversation ?: return
    val items = _uiState.value.items
    val msgIndex = items.indexOfFirst { it is ChatItem.Message && it.id == messageId && it.isUser }
    if (msgIndex < 0) return
    val userOccurrenceIndex = items.take(msgIndex).count { it is ChatItem.Message && it.isUser }
    val candidateTurnIds =
        items.drop(msgIndex).filterIsInstance<ChatItem.Message>().filter { it.isUser }.map { it.id }
    chat.rollbackFromAnyTurn(candidateTurnIds, userOccurrenceIndex)
    _uiState.update { state -> state.copy(items = items.take(msgIndex)) }
    sendMessage(trimmed)
  }

  internal fun persistCurrentSession() {
    if (auth.shouldLock.value) return
    val chat = conversation ?: return
    val state = _uiState.value
    val firstUser =
        state.items.firstOrNull { it is ChatItem.Message && it.isUser } as? ChatItem.Message
            ?: return
    val sessionId = currentSessionId ?: UUID.randomUUID().toString().also { currentSessionId = it }
    val title = firstUser.text.trim().replace('\n', ' ').take(48).ifBlank { "Chat" }
    val sessionExperienceId = experienceId
    val messages = chat.messages
    val lastTurnInHistory = chat.isLastTurnInHistory
    val now = System.currentTimeMillis()
    sessionSavedAtMs = now
    // Serializing long tool results takes a while, so it stays off the main thread; leaving the
    // screen right after an answer must not lose it.
    viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
      withContext(NonCancellable + Dispatchers.Default) {
        try {
          historyStore.upsert(
              SavedAiChatSession(
                  id = sessionId,
                  title = title,
                  experienceId = sessionExperienceId,
                  contextLabel = state.contextLabel ?: "Whole journal",
                  profileId = state.activeProfileId,
                  updatedAtEpochMs = now,
                  items = state.items.map { it.toSaved() },
                  history = messages.map { it.toSaved() },
                  lastTurnInHistory = lastTurnInHistory,
              )
          )
        } catch (e: Exception) {
          Log.w(TAG, "Failed to persist chat session", e)
        }
      }
    }
  }

  /**
   * Turns the [AiTurnEvent]s of one turn into transcript items. Text that arrives before a tool
   * call stays in its own bubble; the answer after the tools streams into a new one.
   */
  private inner class TurnRenderer(private var bubbleId: String, private val token: Int) {
    private val thinking = StringBuilder()
    private val text = StringBuilder()
    private var lastFlush = 0L
    private val toolItemIds = mutableMapOf<String, String>()

    fun handle(event: AiTurnEvent) {
      if (token != sessionToken) return
      when (event) {
        is AiTurnEvent.ThinkingDelta -> {
          thinking.append(event.text)
          val now = SystemClock.elapsedRealtime()
          if (now - lastFlush >= STREAM_UPDATE_INTERVAL_MS) {
            lastFlush = now
            flush(streaming = false, thinkingActive = true, statusMessage = "Reasoning…")
          }
        }
        is AiTurnEvent.TextDelta -> {
          text.append(event.text)
          val now = SystemClock.elapsedRealtime()
          if (now - lastFlush >= STREAM_UPDATE_INTERVAL_MS) {
            lastFlush = now
            flush(streaming = true, thinkingActive = false, statusMessage = "Writing…")
          }
        }
        is AiTurnEvent.ToolStarted -> handleToolStarted(event)
        is AiTurnEvent.ToolFinished -> handleToolFinished(event)
        is AiTurnEvent.Completed -> handleCompleted(event)
      }
    }

    private fun handleToolStarted(event: AiTurnEvent.ToolStarted) {
      val chip =
          ChatItem.ToolEvent(
              toolName = event.call.name,
              args = event.call.args,
              label = AiToolLabels.describe(event.call.name, event.call.args),
          )
      toolItemIds[event.key] = chip.id
      if (text.isBlank() && thinking.isBlank()) {
        insertBefore(bubbleId, chip)
      } else {
        flush(streaming = false, thinkingActive = false)
        val next = ChatItem.Message(text = "", isUser = false, isLoading = true)
        _uiState.update { it.copy(items = it.items + chip + next) }
        bubbleId = next.id
        text.setLength(0)
        thinking.setLength(0)
      }
      _uiState.update { it.copy(statusMessage = AiToolLabels.progress(event.call.name)) }
    }

    private fun handleToolFinished(event: AiTurnEvent.ToolFinished) {
      val isError = event.result.optString("status") == "error"
      val status =
          if (isError) ChatItem.ToolEvent.Status.Error else ChatItem.ToolEvent.Status.Success
      toolItemIds[event.key]?.let { id ->
        updateToolEvent(id) {
          it.copy(
              status = status,
              resultSummary = AiToolLabels.summarise(event.call.name, event.result),
          )
        }
      }
      _uiState.update { it.copy(statusMessage = "Thinking…") }
    }

    private fun handleCompleted(event: AiTurnEvent.Completed) {
      if (text.isBlank() && event.text.isNotBlank()) text.append(event.text)
      if (text.isBlank() && thinking.isBlank()) {
        val items = _uiState.value.items
        val hadEarlierText =
            items.drop(items.indexOfLast { it is ChatItem.Message && it.isUser } + 1).any {
              it is ChatItem.Message && !it.isUser && it.text.isNotBlank() && it.id != bubbleId
            }
        if (hadEarlierText) {
          _uiState.update { s -> s.copy(items = s.items.filterNot { it.id == bubbleId }) }
        } else {
          text.append("The assistant returned an empty response.")
          flush(streaming = false, thinkingActive = false)
        }
      } else {
        flush(streaming = false, thinkingActive = false)
      }
      if (event.truncated) {
        val notice =
            ChatItem.Message(
                text =
                    "The answer was cut off at the output limit. Raise Max tokens for " +
                        "this profile in Settings → AI assistant.",
                isUser = false,
                isError = true,
            )
        _uiState.update { it.copy(items = it.items + notice) }
      }
      _uiState.update {
        it.copy(isAssistantBusy = false, statusMessage = null, canRetry = true)
      }
      persistCurrentSession()
    }

    fun fail(message: String, discardText: Boolean) {
      if (token != sessionToken) return
      if (text.isBlank() || discardText) {
        replaceMessage(bubbleId) {
          it.copy(
              text = "Error: $message",
              thinking = if (discardText) "" else thinking.toString(),
              isLoading = false,
              isStreaming = false,
              isThinking = false,
              isError = true,
          )
        }
      } else {
        flush(streaming = false, thinkingActive = false)
        val error = ChatItem.Message(text = "Error: $message", isUser = false, isError = true)
        _uiState.update { it.copy(items = it.items + error) }
      }
      _uiState.update { it.copy(isAssistantBusy = false, statusMessage = null, canRetry = true) }
      persistCurrentSession()
    }

    fun flushFinal() {
      if (token != sessionToken) return
      if (text.isNotEmpty() || thinking.isNotEmpty()) {
        flush(streaming = false, thinkingActive = false)
      }
    }

    private fun flush(
        streaming: Boolean,
        thinkingActive: Boolean,
        statusMessage: String? = null,
    ) {
      val currentText = text.toString()
      val currentThinking = thinking.toString()
      replaceMessage(bubbleId, statusMessage) {
        it.copy(
            text = currentText,
            thinking = currentThinking,
            isLoading = false,
            isStreaming = streaming,
            isThinking = thinkingActive,
        )
      }
    }
  }

  internal fun replaceMessage(
      id: String,
      statusMessage: String? = null,
      transform: (ChatItem.Message) -> ChatItem.Message,
  ) {
    _uiState.update { state ->
      val idx = state.items.indexOfLast { it is ChatItem.Message && it.id == id }
      if (idx < 0) {
        if (statusMessage != null) state.copy(statusMessage = statusMessage) else state
      } else {
        val current = state.items[idx] as ChatItem.Message
        val newItems = state.items.toMutableList().apply { set(idx, transform(current)) }
        if (statusMessage != null) {
          state.copy(items = newItems, statusMessage = statusMessage)
        } else {
          state.copy(items = newItems)
        }
      }
    }
  }

  internal fun updateToolEvent(id: String, transform: (ChatItem.ToolEvent) -> ChatItem.ToolEvent) {
    _uiState.update { state ->
      val idx = state.items.indexOfLast { it is ChatItem.ToolEvent && it.id == id }
      if (idx < 0) {
        state
      } else {
        val current = state.items[idx] as ChatItem.ToolEvent
        val newItems = state.items.toMutableList().apply { set(idx, transform(current)) }
        state.copy(items = newItems)
      }
    }
  }

  internal fun insertBefore(targetId: String, item: ChatItem) {
    _uiState.update { state ->
      val idx = state.items.indexOfLast { it.id == targetId }
      val newItems =
          if (idx == -1) state.items + item
          else state.items.toMutableList().apply { add(idx, item) }
      state.copy(items = newItems)
    }
  }
}
