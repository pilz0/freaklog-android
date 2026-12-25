package foo.pilz.freaklog.data.ai.provider

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import org.json.JSONObject

/** What happens during one user turn, in order. */
sealed interface AiTurnEvent {
  data class ThinkingDelta(val text: String) : AiTurnEvent

  data class TextDelta(val text: String) : AiTurnEvent

  /** [key] is unique within the turn and pairs a start with its finish. */
  data class ToolStarted(val key: String, val call: AiToolCall) : AiTurnEvent

  data class ToolFinished(val key: String, val call: AiToolCall, val result: JSONObject) :
      AiTurnEvent

  /**
   * The model answered without asking for more tools. [truncated] means the answer stopped at the
   * output token limit.
   */
  data class Completed(val text: String, val truncated: Boolean = false) : AiTurnEvent
}

/**
 * A provider-neutral multi-turn chat with tool calling. Each [send] streams the model's reply, runs
 * the tools it asks for, sends the results back and repeats until the model answers, at most
 * [maxToolRounds] times.
 *
 * If a turn is cancelled or fails, the history is repaired so the next request is still valid: an
 * assistant message whose tool calls never got results is removed, partial text is kept as a normal
 * assistant reply, and a turn that produced nothing is rolled back entirely.
 */
data class AiConversationState(
    val history: List<AiMessage> = emptyList(),
    val lastTurnInHistory: Boolean? = null,
)

class AiConversation(
    private val client: AiChatClient,
    private val model: String,
    private val system: String,
    private val tools: List<AiToolSpec>,
    private val maxOutputTokens: Int,
    private val executeTool: suspend (AiToolCall) -> JSONObject,
    private val maxToolRounds: Int = DEFAULT_MAX_TOOL_ROUNDS,
    private val temperature: Double? = null,
    initialState: AiConversationState = AiConversationState(),
) {
  companion object {
    const val DEFAULT_MAX_TOOL_ROUNDS = 8

    /** Real turns use a handful of tools; a provider asking for more is refused, not run. */
    const val MAX_TOOL_CALLS_PER_TURN = 32

    /** Stop reasons meaning "hit the output limit": OpenAI, Anthropic, Gemini. */
    private val TRUNCATED_STOP_REASONS = setOf("length", "max_tokens", "MAX_TOKENS")
  }

  private val history = initialState.history.toMutableList()

  val messages: List<AiMessage>
    get() = history.toList()

  /**
   * False once the last turn's user message was removed again, so there is nothing to roll back.
   */
  private var lastTurnInHistory =
      initialState.lastTurnInHistory ?: initialState.history.any { it is AiMessage.User }

  val isLastTurnInHistory: Boolean
    get() = lastTurnInHistory

  fun send(text: String, turnId: String? = null): Flow<AiTurnEvent> = flow {
    val checkpoint = history.size
    history += AiMessage.User(text, turnId = turnId)
    lastTurnInHistory = true
    var finished = false
    val partial = StringBuilder()
    var toolCallsRun = 0
    try {
      for (round in 0..maxToolRounds) {
        partial.setLength(0)
        var reply: AiMessage.Assistant? = null
        var stopReason: String? = null
        // Callers collect on the main thread; clients serialize the history and parse every chunk.
        client.stream(request()).flowOn(Dispatchers.Default).collect { event ->
          when (event) {
            is AiStreamEvent.ThinkingDelta -> emit(AiTurnEvent.ThinkingDelta(event.text))
            is AiStreamEvent.TextDelta -> {
              partial.append(event.text)
              emit(AiTurnEvent.TextDelta(event.text))
            }
            is AiStreamEvent.Completed -> {
              reply = event.message
              stopReason = event.stopReason
            }
          }
        }
        val assistant = reply ?: throw AiException("The response ended unexpectedly.")
        val truncated = stopReason in TRUNCATED_STOP_REASONS
        // A cut-off tool call has incomplete arguments, and an empty cut-off reply (a thinking
        // model spending the whole budget) has nothing to show: both need a higher limit.
        if (truncated && (assistant.toolCalls.isNotEmpty() || assistant.text.isBlank())) {
          throw AiException(
              "The reply hit this profile's output limit of $maxOutputTokens tokens. " +
                  "Raise Max tokens in Settings → AI assistant."
          )
        }
        if (assistant.toolCalls.isEmpty()) {
          finished = true
          if (assistant.text.isNotBlank()) {
            history += assistant
          } else if (history.size == checkpoint + 1) {
            // Anthropic and Gemini reject an empty assistant message in every later request, so
            // an empty answer is not kept. Without tool results the turn holds nothing worth
            // keeping and is removed, so Retry sends this question again.
            history.removeAt(checkpoint)
            lastTurnInHistory = false
          }
          emit(AiTurnEvent.Completed(assistant.text, truncated))
          return@flow
        }
        history += assistant
        if (round == maxToolRounds) {
          throw AiException(
              "The assistant kept calling tools without answering. Try a more specific question.",
          )
        }
        toolCallsRun += assistant.toolCalls.size
        if (toolCallsRun > MAX_TOOL_CALLS_PER_TURN) {
          throw AiException(
              "The assistant asked for too many tools at once. Try a more specific question."
          )
        }
        val results = executeToolRound(round, assistant.toolCalls)
        history += AiMessage.ToolResults(results)
        partial.setLength(0)
      }
    } catch (e: AiException) {
      if (e.discardPartial) partial.setLength(0)
      throw e
    } finally {
      if (!finished) repair(checkpoint, partial.toString())
    }
  }

  private suspend fun FlowCollector<AiTurnEvent>.executeToolRound(
      round: Int,
      calls: List<AiToolCall>,
  ): List<AiToolResult> {
    if (calls.size == 1) {
      val call = calls[0]
      val key = "$round-0"
      emit(AiTurnEvent.ToolStarted(key, call))
      val result = executeTool(call)
      emit(AiTurnEvent.ToolFinished(key, call, result))
      return listOf(AiToolResult(call.id, call.name, result))
    }
    val ordered = arrayOfNulls<AiToolResult>(calls.size)
    coroutineScope {
      val completed = Channel<Triple<Int, String, JSONObject>>(calls.size)
      calls.forEachIndexed { index, call ->
        val key = "$round-$index"
        emit(AiTurnEvent.ToolStarted(key, call))
        launch {
          val result = executeTool(call)
          completed.send(Triple(index, key, result))
        }
      }
      repeat(calls.size) {
        val (index, key, result) = completed.receive()
        val call = calls[index]
        emit(AiTurnEvent.ToolFinished(key, call, result))
        ordered[index] = AiToolResult(call.id, call.name, result)
      }
    }
    return ordered.filterNotNull()
  }

  /**
   * Removes the last user message and everything after it, and returns its text so the turn can be
   * sent again.
   */
  fun rollbackLastTurn(): String? {
    // A failed turn may already have been removed by [repair]; rolling back would then drop the
    // previous, answered question instead.
    if (!lastTurnInHistory) return null
    lastTurnInHistory = false
    val index = history.indexOfLast { it is AiMessage.User }
    if (index < 0) return null
    val text = (history[index] as AiMessage.User).text
    while (history.size > index) history.removeAt(history.lastIndex)
    return text
  }

  /**
   * Removes the turn identified by [turnId] (or, for legacy history without ids, the
   * [fallbackUserOccurrenceIndex]-th user message) and everything after it. Returns null without
   * mutating history if the target turn is not present (for example after a failed or trimmed
   * turn).
   */
  fun rollbackToTurn(turnId: String?, fallbackUserOccurrenceIndex: Int): String? {
    val historyIndex =
        if (!turnId.isNullOrBlank()) {
          history.indexOfFirst { it is AiMessage.User && it.turnId == turnId }
        } else {
          -1
        }
    if (historyIndex >= 0) {
      val text = (history[historyIndex] as AiMessage.User).text
      while (history.size > historyIndex) history.removeAt(history.lastIndex)
      lastTurnInHistory = history.any { it is AiMessage.User }
      return text
    }
    val hasAnyTurnIds = history.any { it is AiMessage.User && !it.turnId.isNullOrBlank() }
    if (hasAnyTurnIds) return null
    return rollbackToUserMessage(fallbackUserOccurrenceIndex)
  }

  /**
   * Truncates history starting at the first user turn whose id appears in [turnIds]. Falls back to
   * [fallbackUserOccurrenceIndex] only when no user turn in history carries a turnId.
   */
  fun rollbackFromAnyTurn(turnIds: List<String>, fallbackUserOccurrenceIndex: Int): String? {
    val wanted = turnIds.filter { it.isNotBlank() }.toSet()
    if (wanted.isNotEmpty()) {
      val historyIndex = history.indexOfFirst { it is AiMessage.User && it.turnId in wanted }
      if (historyIndex >= 0) {
        val text = (history[historyIndex] as AiMessage.User).text
        while (history.size > historyIndex) history.removeAt(history.lastIndex)
        lastTurnInHistory = history.any { it is AiMessage.User }
        return text
      }
    }
    val hasAnyTurnIds = history.any { it is AiMessage.User && !it.turnId.isNullOrBlank() }
    if (hasAnyTurnIds) return null
    return rollbackToUserMessage(fallbackUserOccurrenceIndex)
  }

  /**
   * Removes the [userOccurrenceIndex]-th user message (0-based) and everything after it, returning
   * its text so the user can edit and resend from that point.
   */
  fun rollbackToUserMessage(userOccurrenceIndex: Int): String? {
    if (userOccurrenceIndex < 0) return null
    var seen = 0
    val historyIndex = history.indexOfFirst { message ->
      if (message is AiMessage.User) {
        if (seen == userOccurrenceIndex) return@indexOfFirst true
        seen++
      }
      false
    }
    if (historyIndex < 0) return null
    val text = (history[historyIndex] as AiMessage.User).text
    while (history.size > historyIndex) history.removeAt(history.lastIndex)
    lastTurnInHistory = history.any { it is AiMessage.User }
    return text
  }

  private fun request() =
      AiChatRequest(model, system, history.toList(), tools, maxOutputTokens, temperature)

  private fun repair(checkpoint: Int, partialText: String) {
    var text = partialText
    val last = history.lastOrNull()
    if (history.size > checkpoint && last is AiMessage.Assistant && last.toolCalls.isNotEmpty()) {
      history.removeAt(history.lastIndex)
      if (text.isBlank()) text = last.text
    }
    if (text.isNotBlank()) {
      history += AiMessage.Assistant(text)
    } else {
      while (history.size > checkpoint) history.removeAt(history.lastIndex)
      lastTurnInHistory = false
    }
  }
}
