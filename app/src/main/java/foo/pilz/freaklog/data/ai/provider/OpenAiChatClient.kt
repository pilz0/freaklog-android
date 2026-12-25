package foo.pilz.freaklog.data.ai.provider

import java.net.URI
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import org.json.JSONArray
import org.json.JSONObject

/**
 * OpenAI Chat Completions client (`POST {base}/chat/completions` with `stream: true`). It also
 * works with the many servers that copy this API: OpenRouter, Mistral, Groq, DeepSeek, Ollama, LM
 * Studio, llama.cpp, vLLM and LiteLLM.
 */
class OpenAiChatClient(private val endpoint: AiEndpoint) : AiChatClient {
  override val standard = AiApiStandard.OPENAI_CHAT

  /** A tool call being assembled from streamed fragments. */
  private class PendingCall {
    var id: String? = null
    var name: String = ""
    val arguments = StringBuilder()
  }

  override fun stream(request: AiChatRequest): Flow<AiStreamEvent> = flow {
    val thinking = StringBuilder()
    val text = StringBuilder()
    val calls = sortedMapOf<Int, PendingCall>()
    var finishReason: String? = null
    AiHttp.postSse(AiHttp.join(endpoint.baseUrl, "chat/completions"), headers(), buildBody(request))
        .collect { event ->
          val chunk = AiHttp.parseJsonObject(event.data)
          // LiteLLM and others send explicit nulls ("error": null); Android's optString turns them
          // into "null".
          chunk
              .opt("error")
              ?.takeUnless { it == JSONObject.NULL }
              ?.let { throw AiException(errorMessage(it)) }
          val choice = chunk.optJSONArray("choices")?.optJSONObject(0) ?: return@collect
          // `delta` while streaming; `message` when the server ignored `stream: true`.
          val delta =
              choice.optJSONObject("delta") ?: choice.optJSONObject("message") ?: JSONObject()
          val reasoning =
              (delta.opt("reasoning_content") as? String)?.takeIf { it.isNotEmpty() }
                  ?: (delta.opt("reasoning") as? String)?.takeIf { it.isNotEmpty() }
          if (reasoning != null) {
            thinking.append(reasoning)
            emit(AiStreamEvent.ThinkingDelta(reasoning))
          }
          val content = delta.opt("content")
          if (content is String && content.isNotEmpty()) {
            text.append(content)
            emit(AiStreamEvent.TextDelta(content))
          }
          AiJson.objects(delta.optJSONArray("tool_calls")).forEachIndexed { position, fragment ->
            val id = fragment.stringOrNull("id")
            val knownId = calls[position]?.id
            // Gemini's OpenAI endpoint streams parallel calls in separate chunks without an index;
            // there a new id means a new call.
            val index =
                when {
                  fragment.has("index") -> fragment.optInt("index", position)
                  id != null && knownId != null && id != knownId -> calls.lastKey() + 1
                  else -> position
                }
            val pending = calls.getOrPut(index) { PendingCall() }
            id?.let { pending.id = it }
            val function = fragment.optJSONObject("function") ?: return@forEachIndexed
            function.stringOrNull("name")?.let { pending.name = it }
            when (val arguments = function.opt("arguments")) {
              is String -> pending.arguments.append(arguments)
              is JSONObject -> pending.arguments.append(arguments.toString())
            }
          }
          choice.stringOrNull("finish_reason")?.let { finishReason = it }
        }
    val toolCalls =
        calls.values
            .filter { it.name.isNotBlank() }
            .map { pending ->
              AiToolCall(
                  id =
                      pending.id
                          ?: "call_${UUID.randomUUID().toString().replace("-", "").take(24)}",
                  name = pending.name,
                  args = AiJson.toMap(AiJson.parseArguments(pending.arguments.toString())),
              )
            }
    if (finishReason == "content_filter" && text.isEmpty() && toolCalls.isEmpty()) {
      throw AiException("The provider's content filter blocked the response.")
    }
    emit(
        AiStreamEvent.Completed(
            AiMessage.Assistant(text.toString(), toolCalls, thinking = thinking.toString()),
            finishReason,
        )
    )
  }

  override suspend fun listModels(): List<String> {
    val json = AiHttp.getJson(AiHttp.join(endpoint.baseUrl, "models"), headers())
    return AiJson.objects(json.optJSONArray("data") ?: json.optJSONArray("models"))
        .map { it.optString("id").ifBlank { it.optString("name") } }
        .filter { it.isNotBlank() }
        .distinct()
        .sorted()
  }

  /**
   * Local servers (Ollama, LM Studio) need no key, so the header is only sent when there is one.
   */
  private fun headers(): Map<String, String> =
      if (endpoint.apiKey.isBlank()) emptyMap()
      else mapOf("Authorization" to "Bearer ${endpoint.apiKey}")

  internal fun buildBody(request: AiChatRequest): JSONObject =
      JSONObject().apply {
        put("model", request.model)
        put("stream", true)
        val isReasoning = isOfficialReasoningModel(request.model)
        if (request.maxOutputTokens > 0) {
          val key = if (isReasoning) "max_completion_tokens" else "max_tokens"
          put(key, request.maxOutputTokens)
        }
        if (!isReasoning) request.temperature?.let { put("temperature", it) }
        val messages =
            JSONArray().put(JSONObject().put("role", "system").put("content", request.system))
        val echoReasoning = needsReasoningEcho()
        var assistantIdx = 0
        var lastToolCallIds: List<String> = emptyList()
        request.messages.forEach { message ->
          when (message) {
            is AiMessage.User -> {
              lastToolCallIds = emptyList()
              toMessages(message, 0, emptyList()).forEach { messages.put(it) }
            }
            is AiMessage.Assistant -> {
              val currentIdx = assistantIdx++
              val resolvedIds =
                  message.toolCalls.mapIndexed { callIdx, call ->
                    call.id?.takeIf { it.isNotBlank() } ?: "call_${currentIdx}_$callIdx"
                  }
              lastToolCallIds = resolvedIds
              toMessages(message, currentIdx, resolvedIds).forEach {
                if (echoReasoning) it.put("reasoning_content", message.thinking)
                messages.put(it)
              }
            }
            is AiMessage.ToolResults -> {
              toMessages(message, assistantIdx, lastToolCallIds).forEach { messages.put(it) }
              lastToolCallIds = emptyList()
            }
          }
        }
        put("messages", messages)
        if (request.tools.isNotEmpty()) {
          put(
              "tools",
              JSONArray().apply {
                request.tools.forEach { tool ->
                  put(
                      JSONObject()
                          .put("type", "function")
                          .put(
                              "function",
                              JSONObject()
                                  .put("name", tool.name)
                                  .put("description", tool.description)
                                  .put("parameters", tool.parameters),
                          ),
                  )
                }
              },
          )
        }
      }

  private fun isHost(host: String): Boolean =
      runCatching { URI(endpoint.baseUrl.trim()).host }.getOrNull().equals(host, ignoreCase = true)

  /**
   * DeepSeek's thinking mode answers HTTP 400 when a request with tools leaves out the
   * `reasoning_content` of earlier replies. Strict servers such as Mistral reject the unknown
   * field, so only DeepSeek gets it.
   */
  private fun needsReasoningEcho(): Boolean = isHost("api.deepseek.com")

  private fun isOfficialReasoningModel(model: String): Boolean {
    if (!isHost("api.openai.com")) return false
    val m = model.trim().lowercase(Locale.ROOT)
    return m.startsWith("o1") || m.startsWith("o3") || m.startsWith("o4") || m.startsWith("gpt-5")
  }

  private fun toMessages(
      message: AiMessage,
      assistantIdx: Int,
      toolCallIds: List<String>,
  ): List<JSONObject> =
      when (message) {
        is AiMessage.User -> listOf(JSONObject().put("role", "user").put("content", message.text))

        is AiMessage.Assistant -> {
          val json = JSONObject().put("role", "assistant")
          if (message.toolCalls.isEmpty()) {
            json.put("content", message.text)
          } else {
            json.put("content", message.text.ifBlank { null } ?: JSONObject.NULL)
            json.put(
                "tool_calls",
                JSONArray().apply {
                  message.toolCalls.forEachIndexed { callIdx, call ->
                    val callId =
                        toolCallIds.getOrNull(callIdx)
                            ?: call.id?.takeIf { it.isNotBlank() }
                            ?: "call_${assistantIdx}_$callIdx"
                    put(
                        JSONObject()
                            .put("id", callId)
                            .put("type", "function")
                            .put(
                                "function",
                                JSONObject()
                                    .put("name", call.name)
                                    .put("arguments", AiJson.fromMap(call.args).toString()),
                            ),
                    )
                  }
                },
            )
          }
          listOf(json)
        }

        is AiMessage.ToolResults ->
            message.results.mapIndexed { idx, result ->
              val callId =
                  result.callId?.takeIf { it.isNotBlank() }
                      ?: toolCallIds.getOrNull(idx)
                      ?: "call_${(assistantIdx - 1).coerceAtLeast(0)}_$idx"
              JSONObject()
                  .put("role", "tool")
                  .put("tool_call_id", callId)
                  .put("content", result.result.toString())
            }
      }

  private fun errorMessage(error: Any): String =
      when (error) {
        is JSONObject -> error.optString("message").ifBlank { error.toString() }
        else -> error.toString()
      }
}

/** A non-blank string value; null for a missing key, a JSON null or another type. */
internal fun JSONObject.stringOrNull(name: String): String? =
    (opt(name) as? String)?.takeIf { it.isNotBlank() }
