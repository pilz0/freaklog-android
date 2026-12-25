package foo.pilz.freaklog.data.ai.history

import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isInstanceOf
import assertk.assertions.isNotNull
import assertk.assertions.isNull
import foo.pilz.freaklog.data.ai.ChatItem
import foo.pilz.freaklog.data.ai.profiles.AiKeyCipher
import foo.pilz.freaklog.data.ai.provider.AiApiStandard
import foo.pilz.freaklog.data.ai.provider.AiMessage
import foo.pilz.freaklog.data.ai.provider.AiToolCall
import foo.pilz.freaklog.data.ai.provider.NativeContent
import java.io.File
import java.io.IOException
import java.util.Base64
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class AiChatHistoryStoreTest {
  @get:Rule val tmp = TemporaryFolder()

  private object ReversibleObfuscatingCipher : AiKeyCipher {
    private const val PREFIX = "ENC:"

    override fun isPermanentlyUnreadable(sealed: String) = decrypt(sealed) == null

    override fun encrypt(plain: String): String =
        PREFIX + Base64.getEncoder().encodeToString(plain.toByteArray(Charsets.UTF_8))

    override fun decrypt(sealed: String): String? {
      if (!sealed.startsWith(PREFIX)) return null
      return runCatching {
            String(Base64.getDecoder().decode(sealed.removePrefix(PREFIX)), Charsets.UTF_8)
          }
          .getOrNull()
    }
  }

  private fun newStore(file: File = File(tmp.root, "history.enc")): AiChatHistoryStore =
      AiChatHistoryStore(file, ReversibleObfuscatingCipher)

  @Test
  fun `upsert persists encrypted payload and restores NativeContent and ToolEvents`() = runTest {
    val file = File(tmp.root, "history.enc")
    val store = newStore(file)
    val nativeJson = JSONObject().put("role", "model").put("thoughtSignature", "SIG_XYZ")
    val assistant =
        AiMessage.Assistant(
            text = "Done",
            toolCalls =
                listOf(AiToolCall("c1", "get_experience_details", mapOf("experience_id" to 5))),
            native = NativeContent(AiApiStandard.GEMINI, nativeJson),
            thinking = "checked dose",
        )
    val session =
        SavedAiChatSession(
            id = "s1",
            title = "How was experience 5?",
            experienceId = 5,
            contextLabel = "This experience: Test",
            updatedAtEpochMs = 5000L,
            items =
                listOf(
                    ChatItem.Message(text = "How was experience 5?", isUser = true).toSaved(),
                    ChatItem.ToolEvent(
                            toolName = "get_experience_details",
                            args = mapOf("experience_id" to 5),
                            label = "Opened experience #5",
                            status = ChatItem.ToolEvent.Status.Success,
                            resultSummary = "Test",
                        )
                        .toSaved(),
                    ChatItem.Message(text = "Done", thinking = "checked dose", isUser = false)
                        .toSaved(),
                ),
            history =
                listOf(AiMessage.User("How was experience 5?").toSaved(), assistant.toSaved()),
        )

    store.upsert(session)
    assertThat(file.readText().contains("How was experience 5?")).isFalse()

    // Reopen from disk in a fresh store instance.
    val reloaded = newStore(file)
    val loaded = reloaded.latestForExperience(5)
    assertThat(loaded).isNotNull()
    val restoredAssistant = loaded!!.history[1].toAiMessage() as AiMessage.Assistant
    assertThat(restoredAssistant.thinking).isEqualTo("checked dose")
    assertThat(restoredAssistant.native?.standard).isEqualTo(AiApiStandard.GEMINI)
    assertThat(restoredAssistant.native?.json?.getString("thoughtSignature")).isEqualTo("SIG_XYZ")
    val restoredTool = loaded.items[1].toChatItem() as ChatItem.ToolEvent
    assertThat(restoredTool.args["experience_id"]).isEqualTo(5)
  }

  @Test
  fun `caps stored sessions at MAX_SESSIONS sorted newest first and handles delete and clearAll`() =
      runTest {
        val store = newStore()
        repeat(AiChatHistoryStore.MAX_SESSIONS + 5) { idx ->
          store.upsert(
              SavedAiChatSession(
                  id = "s-$idx",
                  title = "Chat $idx",
                  updatedAtEpochMs = idx.toLong(),
                  items = emptyList(),
                  history = emptyList(),
              )
          )
        }
        val list = store.list()
        assertThat(list).hasSize(AiChatHistoryStore.MAX_SESSIONS)
        assertThat(list.first().id).isEqualTo("s-${AiChatHistoryStore.MAX_SESSIONS + 4}")

        store.delete(list.first().id)
        assertThat(store.list()).hasSize(AiChatHistoryStore.MAX_SESSIONS - 1)

        store.clearAll()
        assertThat(store.list()).isEmpty()
        assertThat(store.latestForExperience(null)).isNull()
      }

  private fun emptySession(id: String) =
      SavedAiChatSession(
          id = id,
          title = "Chat",
          updatedAtEpochMs = 1L,
          items = emptyList(),
          history = emptyList(),
      )

  @Test
  fun `a history that may become readable again is never replaced`() = runTest {
    val file = File(tmp.root, "history.enc")
    newStore(file).upsert(emptySession("s-old"))
    val original = file.readText()
    val failingKeystore =
        object : AiKeyCipher by ReversibleObfuscatingCipher {
          override fun decrypt(sealed: String): String? = null

          override fun isPermanentlyUnreadable(sealed: String) = false
        }
    val store = AiChatHistoryStore(file, failingKeystore)

    assertThat(store.list()).isEmpty()
    assertFailure { store.upsert(emptySession("s-new")) }.isInstanceOf<IOException>()
    assertFailure { store.delete("s-old") }.isInstanceOf<IOException>()

    assertThat(file.readText()).isEqualTo(original)
    assertThat(tmp.root.list()!!.toList()).isEqualTo(listOf("history.enc"))
  }

  @Test
  fun `a permanently unreadable history is set aside so new chats can be saved`() = runTest {
    val file = File(tmp.root, "history.enc")
    val invalidJson = ReversibleObfuscatingCipher.encrypt("{broken")
    listOf("not-valid-ciphertext", invalidJson).forEach { unreadable ->
      file.writeText(unreadable)
      val store = newStore(file)
      assertThat(store.list()).isEmpty()
      assertThat(file.readText()).isEqualTo(unreadable)

      store.upsert(emptySession("s-new"))

      assertThat(newStore(file).list().map { it.id }).isEqualTo(listOf("s-new"))
      val aside = tmp.root.listFiles()!!.single { it != file }
      assertThat(aside.readText()).isEqualTo(unreadable)

      store.clearAll()
      assertThat(tmp.root.list()!!.toList()).isEmpty()
    }
  }

  @Test
  fun `cancelling during a write keeps memory and file in step`() = runTest {
    val file = File(tmp.root, "history.enc")
    var writer: Job? = null
    val cancellingCipher =
        object : AiKeyCipher by ReversibleObfuscatingCipher {
          override fun encrypt(plain: String): String {
            writer?.cancel()
            return ReversibleObfuscatingCipher.encrypt(plain)
          }
        }
    val store = AiChatHistoryStore(file, cancellingCipher)
    writer =
        launch(start = CoroutineStart.LAZY) {
          store.upsert(emptySession("s1"))
        }
    writer.join()

    assertThat(newStore(file).list()).hasSize(1)
    assertThat(store.list()).hasSize(1)
  }
}
