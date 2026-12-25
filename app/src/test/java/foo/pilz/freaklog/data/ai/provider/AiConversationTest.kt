package foo.pilz.freaklog.data.ai.provider

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.hasMessage
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isInstanceOf
import assertk.assertions.isNull
import assertk.assertions.isTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.json.JSONObject
import org.junit.Test

class AiConversationTest {

  /** Replays one scripted reply per request and records what it was asked. */
  private class ScriptedClient(vararg replies: List<AiStreamEvent>) : AiChatClient {
    override val standard = AiApiStandard.OPENAI_CHAT
    private val queue = ArrayDeque(replies.toList())
    val requests = mutableListOf<AiChatRequest>()
    var hangAfterText: String? = null

    override fun stream(request: AiChatRequest): Flow<AiStreamEvent> = flow {
      requests += request
      hangAfterText?.let {
        emit(AiStreamEvent.TextDelta(it))
        awaitCancellation()
      }
      queue.removeFirst().forEach { emit(it) }
    }

    override suspend fun listModels() = emptyList<String>()
  }

  private fun text(value: String) =
      listOf(
          AiStreamEvent.TextDelta(value),
          AiStreamEvent.Completed(AiMessage.Assistant(value), "stop"),
      )

  private fun toolCall(vararg calls: AiToolCall, text: String = "") =
      listOf(
          AiStreamEvent.Completed(AiMessage.Assistant(text, calls.toList()), "tool_calls"),
      )

  private fun conversation(
      client: AiChatClient,
      maxRounds: Int = 8,
      tool: suspend (AiToolCall) -> JSONObject = {
        JSONObject().put("status", "success").put("echo", it.name)
      },
  ) = AiConversation(client, "m", "sys", emptyList(), 1000, tool, maxRounds)

  @Test
  fun plainAnswerStreamsAndIsStored() = runTest {
    val client = ScriptedClient(text("Hello"))
    val chat = conversation(client)
    val events = chat.send("hi").toList()
    assertThat(events)
        .containsExactly(AiTurnEvent.TextDelta("Hello"), AiTurnEvent.Completed("Hello"))
    assertThat(chat.messages).containsExactly(AiMessage.User("hi"), AiMessage.Assistant("Hello"))
  }

  @Test
  fun toolCallsRunAndResultsGoBackToTheModel() = runTest {
    val call = AiToolCall("c1", "list_recent_experiences", mapOf("limit" to 3))
    val client = ScriptedClient(toolCall(call), text("Done"))
    val chat = conversation(client)
    val events = chat.send("what did I do").toList()

    assertThat(events.map { it::class.simpleName })
        .containsExactly(
            "ToolStarted",
            "ToolFinished",
            "TextDelta",
            "Completed",
        )
    val second = client.requests[1].messages
    assertThat(second.size).isEqualTo(3)
    val results = second[2] as AiMessage.ToolResults
    assertThat(results.results.single().callId).isEqualTo("c1")
    assertThat(results.results.single().result.getString("echo"))
        .isEqualTo("list_recent_experiences")
  }

  @Test
  fun endlessToolCallsStopAtTheRoundCapAndLeaveValidHistory() = runTest {
    val call = AiToolCall("c", "t", emptyMap())
    val client = ScriptedClient(toolCall(call), toolCall(call), toolCall(call))
    val chat = conversation(client, maxRounds = 2)
    assertFailure { chat.send("loop").toList() }.isInstanceOf(AiException::class)
    // Nothing was answered, so the whole turn is rolled back.
    assertThat(chat.messages.isEmpty()).isTrue()
  }

  @Test
  fun oversizedToolBatchIsRefusedBeforeAnyToolRuns() = runTest {
    val calls =
        (0..AiConversation.MAX_TOOL_CALLS_PER_TURN).map { AiToolCall("c$it", "t", emptyMap()) }
    val client = ScriptedClient(toolCall(*calls.toTypedArray()))
    var ran = 0
    val chat =
        conversation(
            client,
            tool = {
              ran++
              JSONObject()
            },
        )
    assertFailure { chat.send("many").toList() }.isInstanceOf(AiException::class)
    assertThat(ran).isEqualTo(0)
    assertThat(chat.messages.isEmpty()).isTrue()
  }

  @Test
  fun cancelKeepsPartialTextAsAnswer() = runTest {
    val client = ScriptedClient().apply { hangAfterText = "Partial" }
    val chat = conversation(client)
    val started = CompletableDeferred<Unit>()
    val job = launch {
      chat.send("hi").collect { started.complete(Unit) }
    }
    started.await()
    job.cancelAndJoin()
    assertThat(chat.messages).containsExactly(AiMessage.User("hi"), AiMessage.Assistant("Partial"))
  }

  @Test
  fun cancelDuringToolDropsUnansweredToolCall() = runTest {
    val call = AiToolCall("c", "slow", emptyMap())
    val client = ScriptedClient(toolCall(call))
    val toolStarted = CompletableDeferred<Unit>()
    val chat =
        conversation(client) {
          toolStarted.complete(Unit)
          awaitCancellation()
        }
    val job = async { chat.send("hi").toList() }
    toolStarted.await()
    job.cancelAndJoin()
    yield()
    assertThat(chat.messages.isEmpty()).isTrue()
  }

  @Test
  fun streamErrorWithoutTextRollsBackTheTurn() = runTest {
    val failing =
        object : AiChatClient {
          override val standard = AiApiStandard.GEMINI

          override fun stream(request: AiChatRequest): Flow<AiStreamEvent> = flow {
            throw AiException("boom")
          }

          override suspend fun listModels() = emptyList<String>()
        }
    val chat = conversation(failing)
    assertFailure { chat.send("hi").toList() }.hasMessage("boom")
    assertThat(chat.messages.isEmpty()).isTrue()
  }

  @Test
  fun refusalDiscardsStreamedTextFromHistory() = runTest {
    val refusing =
        object : AiChatClient {
          override val standard = AiApiStandard.ANTHROPIC_MESSAGES

          override fun stream(request: AiChatRequest): Flow<AiStreamEvent> = flow {
            emit(AiStreamEvent.TextDelta("Sure, here"))
            throw AiException("declined", discardPartial = true)
          }

          override suspend fun listModels() = emptyList<String>()
        }
    val chat = conversation(refusing)
    assertFailure { chat.send("hi").toList() }.hasMessage("declined")
    assertThat(chat.messages.isEmpty()).isTrue()
  }

  @Test
  fun failureBeforeAnyTextKeepsTheEarlierTurn() = runTest {
    // The second reply ends without a Completed event, so the turn fails before any text.
    val client = ScriptedClient(text("first answer"), emptyList())
    val chat = conversation(client)
    chat.send("first").toList()
    assertFailure { chat.send("second").toList() }.isInstanceOf(AiException::class)

    assertThat(chat.messages)
        .containsExactly(AiMessage.User("first"), AiMessage.Assistant("first answer"))
  }

  @Test
  fun emptyAnswerIsNotSentBackInLaterRequests() = runTest {
    val client = ScriptedClient(text(""), text("ok"))
    val chat = conversation(client)
    chat.send("first").toList()
    assertThat(chat.messages).isEmpty()

    chat.send("second").toList()
    assertThat(client.requests[1].messages).containsExactly(AiMessage.User("second"))
  }

  @Test
  fun emptyAnswerAfterToolsKeepsTheToolResults() = runTest {
    val call = AiToolCall("c1", "list_recent_experiences", emptyMap())
    val client = ScriptedClient(toolCall(call), text(""))
    val chat = conversation(client)
    chat.send("what did I do").toList()

    assertThat(chat.messages.map { it::class.simpleName })
        .containsExactly("User", "Assistant", "ToolResults")
  }

  @Test
  fun answerCutOffAtTheTokenLimitIsKeptAndFlagged() = runTest {
    val client =
        ScriptedClient(
            listOf(
                AiStreamEvent.TextDelta("Half an"),
                AiStreamEvent.Completed(AiMessage.Assistant("Half an"), "max_tokens"),
            )
        )
    val chat = conversation(client)
    val events = chat.send("long question").toList()
    assertThat(events.last()).isEqualTo(AiTurnEvent.Completed("Half an", truncated = true))
    assertThat(chat.messages.last()).isEqualTo(AiMessage.Assistant("Half an"))
  }

  @Test
  fun cutOffToolCallFailsWithoutRunningItAndLeavesValidHistory() = runTest {
    val call = AiToolCall("c1", "search", mapOf("q" to "mdm"))
    val client =
        ScriptedClient(
            listOf(AiStreamEvent.Completed(AiMessage.Assistant("", listOf(call)), "length"))
        )
    var ran = false
    val chat =
        conversation(client) {
          ran = true
          JSONObject()
        }
    assertFailure { chat.send("search").toList() }
        .hasMessage(
            "The reply hit this profile's output limit of 1000 tokens. " +
                "Raise Max tokens in Settings → AI assistant."
        )
    assertThat(ran).isEqualTo(false)
    assertThat(chat.messages).isEmpty()
  }

  @Test
  fun parallelToolCallsRunConcurrentlyAndKeepResultOrder() = runTest {
    val firstCall = AiToolCall("c1", "slow", emptyMap())
    val secondCall = AiToolCall("c2", "fast", emptyMap())
    val client = ScriptedClient(toolCall(firstCall, secondCall), text("Combined"))
    val firstGate = CompletableDeferred<Unit>()
    val secondStarted = CompletableDeferred<Unit>()
    val chat =
        conversation(client) { call ->
          if (call.id == "c1") {
            secondStarted.await()
            firstGate.complete(Unit)
          } else {
            secondStarted.complete(Unit)
            firstGate.await()
          }
          JSONObject().put("status", "success").put("tool", call.name)
        }

    val events = chat.send("run both").toList()
    assertThat(events.take(2).map { it::class.simpleName })
        .containsExactly("ToolStarted", "ToolStarted")
    val secondReqMessages = client.requests[1].messages
    val results = secondReqMessages[2] as AiMessage.ToolResults
    assertThat(results.results.map { it.callId }).containsExactly("c1", "c2")
    assertThat(events.last()).isEqualTo(AiTurnEvent.Completed("Combined"))
  }

  @Test
  fun thinkingDeltasAreForwardedWithoutPollutingAnswerText() = runTest {
    val client =
        ScriptedClient(
            listOf(
                AiStreamEvent.ThinkingDelta("pondering"),
                AiStreamEvent.TextDelta("Answer"),
                AiStreamEvent.Completed(
                    AiMessage.Assistant("Answer", thinking = "pondering"),
                    "stop",
                ),
            )
        )
    val chat =
        AiConversation(client, "m", "sys", emptyList(), 1000, { JSONObject() }, temperature = 0.3)
    val events = chat.send("why").toList()
    assertThat(events)
        .containsExactly(
            AiTurnEvent.ThinkingDelta("pondering"),
            AiTurnEvent.TextDelta("Answer"),
            AiTurnEvent.Completed("Answer"),
        )
    assertThat(client.requests.single().temperature).isEqualTo(0.3)
  }

  @Test
  fun rollbackRemovesThatTurnAndFollowingHistory() = runTest {
    val client = ScriptedClient(text("first reply"), text("second reply"), text("third reply"))
    val chat = conversation(client)
    // The same question three times: only the ids tell the turns apart.
    chat.send("q", turnId = "t1").toList()
    chat.send("q", turnId = "t2").toList()
    chat.send("q", turnId = "t3").toList()

    assertThat(chat.rollbackToTurn("unknown", 0)).isNull()
    assertThat(chat.rollbackToTurn("t2", 0)).isEqualTo("q")
    assertThat(chat.messages)
        .containsExactly(AiMessage.User("q", "t1"), AiMessage.Assistant("first reply"))
  }

  @Test
  fun rollbackFallsBackToThePositionForHistoryWithoutIds() = runTest {
    val chat = conversation(ScriptedClient(text("first reply"), text("second reply")))
    chat.send("q1").toList()
    chat.send("q2").toList()

    assertThat(chat.rollbackToTurn("t2", 5)).isNull()
    assertThat(chat.rollbackToTurn("t2", 1)).isEqualTo("q2")
    assertThat(chat.messages)
        .containsExactly(AiMessage.User("q1"), AiMessage.Assistant("first reply"))
  }
}
