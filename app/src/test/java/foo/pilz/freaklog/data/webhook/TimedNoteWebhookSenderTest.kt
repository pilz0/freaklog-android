package foo.pilz.freaklog.data.webhook

import android.database.sqlite.SQLiteConstraintException
import assertk.assertThat
import assertk.assertions.containsExactly
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.Experience
import foo.pilz.freaklog.data.room.experiences.entities.TimedNote
import foo.pilz.freaklog.data.room.webhooks.TimedNoteWebhookMessageRepository
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.data.room.webhooks.entities.TimedNoteWebhookMessage
import foo.pilz.freaklog.data.room.webhooks.entities.Webhook
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TimedNoteWebhookSenderTest {
  private val webhookService = mockk<WebhookService>()
  private val webhookRepository = mockk<WebhookRepository>()
  private val messageRepository = mockk<TimedNoteWebhookMessageRepository>()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val sender =
      TimedNoteWebhookSender(
          webhookService = webhookService,
          webhookRepository = webhookRepository,
          timedNoteWebhookMessageRepository = messageRepository,
          experienceRepo = experienceRepo,
          remoteScope = TestScope(UnconfinedTestDispatcher()),
          zoneIdProvider = { ZoneOffset.UTC },
      )

  private val friends =
      Webhook(
          id = 1,
          name = "Friends",
          url = "https://discord.com/api/webhooks/1/a",
          displayName = "Alice",
          sendTimedNotes = true,
          timedNoteTemplate = "",
      )
  private val personal =
      Webhook(
          id = 2,
          name = "Personal",
          url = "https://discord.com/api/webhooks/2/b",
          displayName = "",
          sendTimedNotes = true,
          timedNoteTemplate = "[{time}] {note}",
      )

  private fun note(id: Int = 10, text: String = "Feeling calm") =
      TimedNote(
          id = id,
          creationDate = Instant.parse("2026-11-04T12:00:00Z"),
          time = Instant.parse("2026-11-04T14:05:00Z"),
          note = text,
          color = AdaptiveColor.BLUE,
          experienceId = 7,
          isPartOfTimeline = true,
      )

  private fun experience(title: String = "Lake Trip") =
      Experience(
          id = 7,
          title = title,
          text = "",
          sortDate = Instant.parse("2026-11-04T12:00:00Z"),
          location = null,
      )

  @Test
  fun `send posts to enabled timed note webhooks and stores message ids`() = runTest {
    coEvery { webhookRepository.getEnabledForTimedNotes() } returns listOf(friends, personal)
    coEvery { experienceRepo.getExperience(7) } returns experience()
    coEvery { webhookService.sendTimedNoteWebhook(friends.url, any()) } returns
        WebhookResult(success = true, messageId = "m1", error = null)
    coEvery { webhookService.sendTimedNoteWebhook(personal.url, any()) } returns
        WebhookResult(success = true, messageId = "m2", error = null)
    val stored = mutableListOf<TimedNoteWebhookMessage>()
    coEvery { messageRepository.insertForDestination(capture(stored), any()) } returns 1L

    sender.send(note())

    coVerify(exactly = 1) {
      webhookService.sendTimedNoteWebhook(
          friends.url,
          TimedNoteWebhookRequest(
              user = "Alice",
              note = "Feeling calm",
              experienceTitle = "Lake Trip",
              time = "14:05",
              template = WebhookService.DEFAULT_TIMED_NOTE_TEMPLATE,
              isHyperlinked = true,
          ),
      )
    }
    coVerify(exactly = 1) {
      webhookService.sendTimedNoteWebhook(
          personal.url,
          TimedNoteWebhookRequest(
              user = "User",
              note = "Feeling calm",
              experienceTitle = "Lake Trip",
              time = "14:05",
              template = "[{time}] {note}",
              isHyperlinked = true,
          ),
      )
    }
    assertThat(stored.map { Triple(it.timedNoteId, it.webhookId, it.messageId) })
        .containsExactly(Triple(10, friends.id, "m1"), Triple(10, personal.id, "m2"))
  }

  @Test
  fun `send skips blank notes and returns early without eligible webhooks`() = runTest {
    sender.send(note(text = "   "))
    coVerify(exactly = 0) { webhookRepository.getEnabledForTimedNotes() }

    coEvery { webhookRepository.getEnabledForTimedNotes() } returns emptyList()
    sender.send(note())
    coVerify(exactly = 0) { experienceRepo.getExperience(any()) }
  }

  @Test
  fun `send continues to remaining webhooks when one throws`() = runTest {
    coEvery { webhookRepository.getEnabledForTimedNotes() } returns listOf(friends, personal)
    coEvery { experienceRepo.getExperience(7) } returns null
    coEvery { webhookService.sendTimedNoteWebhook(friends.url, any()) } throws
        IllegalStateException("boom")
    coEvery { webhookService.sendTimedNoteWebhook(personal.url, any()) } returns
        WebhookResult(success = true, messageId = "m2", error = null)
    val stored = mutableListOf<TimedNoteWebhookMessage>()
    coEvery { messageRepository.insertForDestination(capture(stored), any()) } returns 1L

    sender.send(note())

    assertThat(stored.map { it.webhookId to it.messageId }).containsExactly(personal.id to "m2")
  }

  @Test
  fun `edit updates active destinations and skips disabled or changed webhooks`() = runTest {
    val disabledTimedNotes = personal.copy(sendTimedNotes = false)
    val changedDestination = Webhook(id = 3, name = "Moved", url = "https://example.com/new")
    val link1 = TimedNoteWebhookMessage(id = 1, timedNoteId = 10, webhookId = 1, messageId = "m1")
    val link2 = TimedNoteWebhookMessage(id = 2, timedNoteId = 10, webhookId = 2, messageId = "m2")
    val link3 = TimedNoteWebhookMessage(id = 3, timedNoteId = 10, webhookId = 3, messageId = "m3")
    coEvery { messageRepository.getByTimedNote(10) } returns listOf(link1, link2, link3)
    coEvery { experienceRepo.getExperience(7) } returns experience("Forest")
    coEvery { webhookRepository.getById(1) } returns friends
    coEvery { webhookRepository.getById(2) } returns disabledTimedNotes
    coEvery { webhookRepository.getById(3) } returns changedDestination
    coEvery { messageRepository.isCurrentDestination(link1, friends.url) } returns true
    coEvery {
      messageRepository.isCurrentDestination(link3, changedDestination.url)
    } returns false
    coEvery { webhookService.editTimedNoteWebhook(any(), any(), any()) } returns
        WebhookResult(success = true, messageId = null, error = null)

    sender.edit(note(text = "Edited note"))

    coVerify(exactly = 1) {
      webhookService.editTimedNoteWebhook(
          friends.url,
          "m1",
          TimedNoteWebhookRequest(
              user = "Alice",
              note = "Edited note",
              experienceTitle = "Forest",
              time = "14:05",
              template = WebhookService.DEFAULT_TIMED_NOTE_TEMPLATE,
              isHyperlinked = true,
          ),
      )
    }
    coVerify(exactly = 0) {
      webhookService.editTimedNoteWebhook(disabledTimedNotes.url, any(), any())
    }
    coVerify(exactly = 0) {
      webhookService.editTimedNoteWebhook(changedDestination.url, any(), any())
    }
  }

  @Test
  fun `deleting does not wait for a pending send, whose message is removed afterwards`() = runTest {
    val timedNote = note()
    val sent = CompletableDeferred<WebhookResult>()
    coEvery { webhookRepository.getEnabledForTimedNotes() } returns listOf(friends)
    coEvery { experienceRepo.getExperience(7) } returns experience()
    coEvery { webhookService.sendTimedNoteWebhook(friends.url, any()) } coAnswers { sent.await() }
    coEvery { messageRepository.getByTimedNote(10) } returns emptyList()
    coEvery { experienceRepo.delete(timedNote) } returns Unit
    // The note is gone, so the foreign key refuses the link.
    coEvery { messageRepository.insertForDestination(any(), any()) } throws
        SQLiteConstraintException()
    coEvery { webhookService.deleteWebhookMessage(any(), any()) } returns true

    val send = launch { sender.send(timedNote) }
    runCurrent()
    sender.deleteWithMessages(timedNote)
    coVerify(exactly = 1) { experienceRepo.delete(timedNote) }

    sent.complete(WebhookResult(success = true, messageId = "late", error = null))
    send.join()
    coVerify(exactly = 1) { webhookService.deleteWebhookMessage(friends.url, "late") }
  }

  @Test
  fun `deleteWithMessages reads links before local delete and deletes remote messages`() = runTest {
    val timedNote = note(id = 10)
    var cascaded = false
    val links =
        listOf(
            TimedNoteWebhookMessage(id = 1, timedNoteId = 10, webhookId = 1, messageId = "m1"),
            TimedNoteWebhookMessage(id = 2, timedNoteId = 10, webhookId = 2, messageId = "m2"),
        )
    coEvery { messageRepository.getByTimedNote(10) } answers
        {
          links.takeUnless { cascaded }.orEmpty()
        }
    coEvery { webhookRepository.getById(1) } returns friends
    coEvery { webhookRepository.getById(2) } returns personal
    coEvery { messageRepository.isCurrentDestination(any(), any()) } answers { !cascaded }
    coEvery { experienceRepo.delete(timedNote) } answers { cascaded = true }
    coEvery { webhookService.deleteWebhookMessage(any(), any()) } returns true

    sender.deleteWithMessages(timedNote)

    coVerify { experienceRepo.delete(timedNote) }
    coVerify { webhookService.deleteWebhookMessage(friends.url, "m1") }
    coVerify { webhookService.deleteWebhookMessage(personal.url, "m2") }
  }
}
