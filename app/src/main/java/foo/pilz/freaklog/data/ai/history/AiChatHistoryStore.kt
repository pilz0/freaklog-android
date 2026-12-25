package foo.pilz.freaklog.data.ai.history

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import foo.pilz.freaklog.data.ai.ChatItem
import foo.pilz.freaklog.data.ai.profiles.AiKeyCipher
import foo.pilz.freaklog.data.ai.provider.AiApiStandard
import foo.pilz.freaklog.data.ai.provider.AiJson
import foo.pilz.freaklog.data.ai.provider.AiMessage
import foo.pilz.freaklog.data.ai.provider.AiToolCall
import foo.pilz.freaklog.data.ai.provider.AiToolResult
import foo.pilz.freaklog.data.ai.provider.NativeContent
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import org.json.JSONException
import org.json.JSONObject

@Serializable
data class SavedAiChatSession(
    val id: String,
    val title: String,
    val experienceId: Int? = null,
    val contextLabel: String = "Whole journal",
    val profileId: String? = null,
    val updatedAtEpochMs: Long,
    val items: List<SavedChatItem>,
    val history: List<SavedAiMessage>,
)

@Serializable
data class SavedChatItem(
    val type: String,
    val id: String,
    val text: String = "",
    val thinking: String = "",
    val isUser: Boolean = false,
    val isError: Boolean = false,
    val isStopped: Boolean = false,
    val toolName: String = "",
    val argsJson: String = "{}",
    val label: String = "",
    val status: String = ChatItem.ToolEvent.Status.Success.name,
    val resultSummary: String? = null,
)

@Serializable
sealed interface SavedAiMessage {
  @Serializable data class User(val text: String, val turnId: String? = null) : SavedAiMessage

  @Serializable
  data class Assistant(
      val text: String,
      val thinking: String = "",
      val toolCalls: List<SavedToolCall> = emptyList(),
      val nativeStandard: AiApiStandard? = null,
      val nativeJson: String? = null,
  ) : SavedAiMessage

  @Serializable data class ToolResults(val results: List<SavedToolResult>) : SavedAiMessage
}

@Serializable
data class SavedToolCall(val id: String? = null, val name: String, val argsJson: String)

@Serializable
data class SavedToolResult(val callId: String? = null, val name: String, val resultJson: String)

fun ChatItem.toSaved(): SavedChatItem =
    when (this) {
      is ChatItem.Message ->
          SavedChatItem(
              type = TYPE_MESSAGE,
              id = id,
              text = text,
              thinking = thinking,
              isUser = isUser,
              isError = isError,
              isStopped = isStopped,
          )
      is ChatItem.ToolEvent ->
          SavedChatItem(
              type = TYPE_TOOL,
              id = id,
              toolName = toolName,
              argsJson = AiJson.fromMap(args).toString(),
              label = label,
              status = status.name,
              resultSummary = resultSummary,
          )
    }

fun SavedChatItem.toChatItem(): ChatItem =
    when (type) {
      TYPE_TOOL ->
          ChatItem.ToolEvent(
              id = id,
              toolName = toolName,
              args = parseJsonObjectSafe(argsJson).let(AiJson::toMap),
              label = label.ifBlank { toolName },
              status =
                  runCatching { ChatItem.ToolEvent.Status.valueOf(status) }
                      .getOrDefault(ChatItem.ToolEvent.Status.Success),
              resultSummary = resultSummary,
          )
      else ->
          ChatItem.Message(
              id = id,
              text = text,
              thinking = thinking,
              isUser = isUser,
              isLoading = false,
              isStreaming = false,
              isThinking = false,
              isError = isError,
              isStopped = isStopped,
          )
    }

fun AiMessage.toSaved(): SavedAiMessage =
    when (this) {
      is AiMessage.User -> SavedAiMessage.User(text, turnId)
      is AiMessage.Assistant ->
          SavedAiMessage.Assistant(
              text = text,
              thinking = thinking,
              toolCalls =
                  toolCalls.map { call ->
                    SavedToolCall(
                        id = call.id,
                        name = call.name,
                        argsJson = AiJson.fromMap(call.args).toString(),
                    )
                  },
              nativeStandard = native?.standard,
              nativeJson = native?.json?.toString(),
          )
      is AiMessage.ToolResults ->
          SavedAiMessage.ToolResults(
              results.map { result ->
                SavedToolResult(
                    callId = result.callId,
                    name = result.name,
                    resultJson = result.result.toString(),
                )
              }
          )
    }

fun SavedAiMessage.toAiMessage(): AiMessage =
    when (this) {
      is SavedAiMessage.User -> AiMessage.User(text, turnId)
      is SavedAiMessage.Assistant -> {
        val nativeContent =
            if (nativeStandard != null && !nativeJson.isNullOrBlank()) {
              parseJsonObjectOrNull(nativeJson)?.let { NativeContent(nativeStandard, it) }
            } else {
              null
            }
        AiMessage.Assistant(
            text = text,
            toolCalls =
                toolCalls.map { call ->
                  AiToolCall(
                      id = call.id,
                      name = call.name,
                      args = parseJsonObjectSafe(call.argsJson).let(AiJson::toMap),
                  )
                },
            native = nativeContent,
            thinking = thinking,
        )
      }
      is SavedAiMessage.ToolResults ->
          AiMessage.ToolResults(
              results.map { result ->
                AiToolResult(
                    callId = result.callId,
                    name = result.name,
                    result = parseJsonObjectSafe(result.resultJson),
                )
              }
          )
    }

private const val TYPE_MESSAGE = "message"
private const val TYPE_TOOL = "tool"

private fun parseJsonObjectSafe(raw: String): JSONObject =
    parseJsonObjectOrNull(raw) ?: JSONObject()

private fun parseJsonObjectOrNull(raw: String): JSONObject? =
    try {
      JSONObject(raw)
    } catch (_: JSONException) {
      null
    }

/**
 * Encrypted on-disk store of saved AI chat sessions. Payloads are encrypted with [AiKeyCipher]
 * before writing to [file], which sits in app-private storage (excluded from backup/device
 * transfer).
 */
@Singleton
class AiChatHistoryStore
internal constructor(
    private val file: File,
    private val cipher: AiKeyCipher,
) {
  @Inject
  constructor(
      @ApplicationContext context: Context,
      cipher: AiKeyCipher,
  ) : this(File(context.filesDir, FILE_NAME), cipher)

  companion object {
    const val MAX_SESSIONS = 30
    const val MAX_MESSAGES_PER_SESSION = 120
    private const val FILE_NAME = "ai_chat_history.enc"
    private val json = Json { ignoreUnknownKeys = true }
  }

  private val mutex = Mutex()
  private var loaded = false
  private val sessionsState = MutableStateFlow<List<SavedAiChatSession>>(emptyList())

  val sessionsFlow: Flow<List<SavedAiChatSession>> = sessionsState.asStateFlow()

  suspend fun list(): List<SavedAiChatSession> = mutex.withLock { ensureLoadedLocked() }

  suspend fun latestForExperience(experienceId: Int?): SavedAiChatSession? = mutex.withLock {
    ensureLoadedLocked().firstOrNull { it.experienceId == experienceId }
  }

  suspend fun getSession(id: String): SavedAiChatSession? = mutex.withLock {
    ensureLoadedLocked().firstOrNull { it.id == id }
  }

  suspend fun upsert(session: SavedAiChatSession) {
    mutex.withLock {
      val current = ensureLoadedLocked(throwOnUnreadable = true)
      val bounded = trimSessionAtTurnBoundary(session)
      val next =
          (listOf(bounded) + current.filterNot { it.id == bounded.id })
              .sortedByDescending { it.updatedAtEpochMs }
              .take(MAX_SESSIONS)
      writeLocked(next)
    }
  }

  suspend fun delete(id: String) {
    mutex.withLock {
      val current = ensureLoadedLocked(throwOnUnreadable = true)
      val next = current.filterNot { it.id == id }
      if (next.size != current.size) writeLocked(next)
    }
  }

  suspend fun clearAll() {
    mutex.withLock {
      withContext(NonCancellable + Dispatchers.IO) {
        file.delete()
        // The temporary file and unreadable histories that were set aside.
        file.parentFile
            ?.listFiles { sibling -> sibling.name.startsWith("${file.name}.") }
            ?.forEach { it.delete() }
        loaded = true
        sessionsState.value = emptyList()
      }
    }
  }

  private suspend fun ensureLoadedLocked(
      throwOnUnreadable: Boolean = false
  ): List<SavedAiChatSession> {
    if (loaded) return sessionsState.value
    val result =
        withContext(Dispatchers.IO) {
          if (!file.exists()) return@withContext LoadOutcome.Loaded(emptyList())
          val raw =
              try {
                file.readText(Charsets.UTF_8)
              } catch (e: IOException) {
                return@withContext LoadOutcome.Unreadable("Failed to read chat history", e)
              }
          if (raw.isBlank()) return@withContext LoadOutcome.Loaded(emptyList())
          val decrypted =
              cipher.decrypt(raw)
                  ?: return@withContext LoadOutcome.Unreadable(
                      "Failed to decrypt chat history",
                      isPermanent = cipher.isPermanentlyUnreadable(raw),
                  )
          try {
            LoadOutcome.Loaded(
                json
                    .decodeFromString<List<SavedAiChatSession>>(decrypted)
                    .sortedByDescending { it.updatedAtEpochMs }
                    .take(MAX_SESSIONS)
            )
          } catch (e: SerializationException) {
            LoadOutcome.Unreadable("Failed to parse chat history", e, isPermanent = true)
          } catch (e: IllegalArgumentException) {
            LoadOutcome.Unreadable("Failed to decode chat history", e, isPermanent = true)
          }
        }
    return when (result) {
      is LoadOutcome.Loaded -> {
        loaded = true
        sessionsState.value = result.sessions
        result.sessions
      }
      is LoadOutcome.Unreadable -> {
        if (throwOnUnreadable) {
          if (!result.isPermanent) throw IOException(result.message, result.cause)
          setUnreadableFileAside()
        }
        emptyList()
      }
    }
  }

  private sealed interface LoadOutcome {
    data class Loaded(val sessions: List<SavedAiChatSession>) : LoadOutcome

    data class Unreadable(
        val message: String,
        val cause: Throwable? = null,
        val isPermanent: Boolean = false,
    ) : LoadOutcome
  }

  /** Otherwise no chat could ever be saved again. The old file is kept until [clearAll]. */
  private suspend fun setUnreadableFileAside() {
    withContext(Dispatchers.IO) {
      val aside = File(file.parentFile, "${file.name}.unreadable-${System.currentTimeMillis()}")
      if (!file.renameTo(aside)) throw IOException("Failed to set unreadable chat history aside")
    }
  }

  /**
   * Not cancellable: if leaving the screen stopped this between the file and [sessionsState], the
   * next write would start from the stale list and drop the chat that was just saved.
   */
  private suspend fun writeLocked(sessions: List<SavedAiChatSession>) {
    withContext(NonCancellable + Dispatchers.IO) {
      val encoded = cipher.encrypt(json.encodeToString(sessions))
      file.parentFile?.mkdirs()
      val tmp = File(file.parentFile, "${file.name}.tmp")
      tmp.writeText(encoded, Charsets.UTF_8)
      if (!tmp.renameTo(file)) {
        tmp.copyTo(file, overwrite = true)
        tmp.delete()
      }
      loaded = true
      sessionsState.value = sessions
    }
  }

  private fun trimSessionAtTurnBoundary(session: SavedAiChatSession): SavedAiChatSession {
    val history = session.history
    if (history.size <= MAX_MESSAGES_PER_SESSION) return session
    val minStart = history.size - MAX_MESSAGES_PER_SESSION
    val boundary =
        (minStart until history.size).firstOrNull { history[it] is SavedAiMessage.User }
            ?: return session.copy(
                history = emptyList(),
                items = emptyList(),
            )
    val droppedUserCount = history.take(boundary).count { it is SavedAiMessage.User }
    val keptHistory = history.subList(boundary, history.size)
    val firstKeptUser = keptHistory.firstOrNull() as? SavedAiMessage.User
    val firstKeptItemIndex =
        findFirstKeptItemIndex(session.items, firstKeptUser?.turnId, droppedUserCount)
    val keptItems =
        if (firstKeptItemIndex >= 0) session.items.subList(firstKeptItemIndex, session.items.size)
        else session.items
    return session.copy(
        items = keptItems,
        history = keptHistory,
    )
  }

  private fun findFirstKeptItemIndex(
      items: List<SavedChatItem>,
      firstKeptTurnId: String?,
      droppedUserCount: Int,
  ): Int {
    if (!firstKeptTurnId.isNullOrBlank()) {
      val byId = items.indexOfFirst { it.isUser && it.id == firstKeptTurnId }
      if (byId >= 0) return byId
    }
    var seenUsers = 0
    return items.indexOfFirst { item ->
      if (item.isUser) {
        if (seenUsers == droppedUserCount) return@indexOfFirst true
        seenUsers++
      }
      false
    }
  }
}
