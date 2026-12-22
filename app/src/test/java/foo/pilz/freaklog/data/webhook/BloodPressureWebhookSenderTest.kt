package foo.pilz.freaklog.data.webhook

import assertk.assertThat
import assertk.assertions.containsExactly
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.Experience
import foo.pilz.freaklog.data.room.webhooks.BloodPressureWebhookMessageRepository
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.data.room.webhooks.entities.BloodPressureWebhookMessage
import foo.pilz.freaklog.data.room.webhooks.entities.Webhook
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BloodPressureWebhookSenderTest {
  private val webhookService = mockk<WebhookService>()
  private val webhookRepository = mockk<WebhookRepository>()
  private val messageRepository = mockk<BloodPressureWebhookMessageRepository>()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val sender =
      BloodPressureWebhookSender(
          webhookService = webhookService,
          webhookRepository = webhookRepository,
          bloodPressureWebhookMessageRepository = messageRepository,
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
          sendBloodPressure = true,
          bloodPressureTemplate = "",
      )
  private val personal =
      Webhook(
          id = 2,
          name = "Personal",
          url = "https://discord.com/api/webhooks/2/b",
          displayName = "",
          sendBloodPressure = true,
          bloodPressureTemplate = "[{time}] {systolic}/{diastolic}",
      )

  private fun reading(
      recordId: String? = "hc-10",
      systolic: Double = 122.0,
      diastolic: Double = 78.0,
  ) =
      BloodPressureWebhookReading(
          recordId = recordId,
          experienceId = 7,
          time = Instant.parse("2026-11-04T14:05:00Z"),
          systolic = systolic,
          diastolic = diastolic,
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
  fun `send posts to enabled blood pressure webhooks and stores message ids`() = runTest {
    coEvery { webhookRepository.getEnabledForBloodPressure() } returns listOf(friends, personal)
    coEvery { experienceRepo.getExperience(7) } returns experience()
    coEvery { webhookService.sendBloodPressureWebhook(friends.url, any()) } returns
        WebhookResult(success = true, messageId = "m1", error = null)
    coEvery { webhookService.sendBloodPressureWebhook(personal.url, any()) } returns
        WebhookResult(success = true, messageId = "m2", error = null)
    val stored = mutableListOf<BloodPressureWebhookMessage>()
    coEvery { messageRepository.insertForDestination(capture(stored), any()) } returns 1L

    sender.send(reading())

    coVerify(exactly = 1) {
      webhookService.sendBloodPressureWebhook(
          friends.url,
          BloodPressureWebhookRequest(
              user = "Alice",
              systolic = 122.0,
              diastolic = 78.0,
              experienceTitle = "Lake Trip",
              time = "14:05",
              template = WebhookService.DEFAULT_BLOOD_PRESSURE_TEMPLATE,
              isHyperlinked = true,
          ),
      )
    }
    coVerify(exactly = 1) {
      webhookService.sendBloodPressureWebhook(
          personal.url,
          BloodPressureWebhookRequest(
              user = "User",
              systolic = 122.0,
              diastolic = 78.0,
              experienceTitle = "Lake Trip",
              time = "14:05",
              template = "[{time}] {systolic}/{diastolic}",
              isHyperlinked = true,
          ),
      )
    }
    assertThat(stored.map { Triple(it.recordId, it.webhookId, it.messageId) })
        .containsExactly(
            Triple("hc-10", friends.id, "m1"),
            Triple("hc-10", personal.id, "m2"),
        )
  }

  @Test
  fun `send posts without inserting link when recordId is null or blank`() = runTest {
    coEvery { webhookRepository.getEnabledForBloodPressure() } returns listOf(friends)
    coEvery { experienceRepo.getExperience(7) } returns null
    coEvery { webhookService.sendBloodPressureWebhook(friends.url, any()) } returns
        WebhookResult(success = true, messageId = "m1", error = null)

    sender.send(reading(recordId = null))

    coVerify(exactly = 1) { webhookService.sendBloodPressureWebhook(friends.url, any()) }
    coVerify(exactly = 0) { messageRepository.insertForDestination(any(), any()) }
  }

  @Test
  fun `send returns early without eligible webhooks`() = runTest {
    coEvery { webhookRepository.getEnabledForBloodPressure() } returns emptyList()

    sender.send(reading())

    coVerify(exactly = 0) { experienceRepo.getExperience(any()) }
  }

  @Test
  fun `send continues to remaining webhooks when one throws`() = runTest {
    coEvery { webhookRepository.getEnabledForBloodPressure() } returns listOf(friends, personal)
    coEvery { experienceRepo.getExperience(7) } returns null
    coEvery { webhookService.sendBloodPressureWebhook(friends.url, any()) } throws
        IllegalStateException("boom")
    coEvery { webhookService.sendBloodPressureWebhook(personal.url, any()) } returns
        WebhookResult(success = true, messageId = "m2", error = null)
    val stored = mutableListOf<BloodPressureWebhookMessage>()
    coEvery { messageRepository.insertForDestination(capture(stored), any()) } returns 1L

    sender.send(reading())

    assertThat(stored.map { it.webhookId to it.messageId }).containsExactly(personal.id to "m2")
  }

  @Test
  fun `edit updates active destinations and skips disabled or changed webhooks`() = runTest {
    val disabledBp = personal.copy(sendBloodPressure = false)
    val changedDestination =
        Webhook(
            id = 3,
            name = "Moved",
            url = "https://example.com/new",
            sendBloodPressure = true,
        )
    val link1 =
        BloodPressureWebhookMessage(id = 1, recordId = "hc-10", webhookId = 1, messageId = "m1")
    val link2 =
        BloodPressureWebhookMessage(id = 2, recordId = "hc-10", webhookId = 2, messageId = "m2")
    val link3 =
        BloodPressureWebhookMessage(id = 3, recordId = "hc-10", webhookId = 3, messageId = "m3")
    coEvery { messageRepository.getByRecord("hc-10") } returns listOf(link1, link2, link3)
    coEvery { experienceRepo.getExperience(7) } returns experience("Forest")
    coEvery { webhookRepository.getById(1) } returns friends
    coEvery { webhookRepository.getById(2) } returns disabledBp
    coEvery { webhookRepository.getById(3) } returns changedDestination
    coEvery { messageRepository.isCurrentDestination(link1, friends.url) } returns true
    coEvery {
      messageRepository.isCurrentDestination(link3, changedDestination.url)
    } returns false
    coEvery { webhookService.editBloodPressureWebhook(any(), any(), any()) } returns
        WebhookResult(success = true, messageId = null, error = null)

    sender.edit(reading(systolic = 135.0, diastolic = 88.0))

    coVerify(exactly = 1) {
      webhookService.editBloodPressureWebhook(
          friends.url,
          "m1",
          BloodPressureWebhookRequest(
              user = "Alice",
              systolic = 135.0,
              diastolic = 88.0,
              experienceTitle = "Forest",
              time = "14:05",
              template = WebhookService.DEFAULT_BLOOD_PRESSURE_TEMPLATE,
              isHyperlinked = true,
          ),
      )
    }
    coVerify(exactly = 0) {
      webhookService.editBloodPressureWebhook(disabledBp.url, any(), any())
    }
    coVerify(exactly = 0) {
      webhookService.editBloodPressureWebhook(changedDestination.url, any(), any())
    }
  }

  @Test
  fun `deleteMessages deletes links before remote delete and skips changed destinations`() =
      runTest {
        val link1 =
            BloodPressureWebhookMessage(
                id = 1,
                recordId = "hc-10",
                webhookId = 1,
                messageId = "m1",
            )
        val link2 =
            BloodPressureWebhookMessage(
                id = 2,
                recordId = "hc-10",
                webhookId = 2,
                messageId = "m2",
            )
        coEvery { messageRepository.getByRecord("hc-10") } returns listOf(link1, link2)
        coEvery { webhookRepository.getById(1) } returns friends
        coEvery { webhookRepository.getById(2) } returns personal
        coEvery { messageRepository.isCurrentDestination(link1, friends.url) } returns true
        coEvery { messageRepository.isCurrentDestination(link2, personal.url) } returns false
        coEvery { messageRepository.deleteByRecord("hc-10") } returns Unit
        coEvery { webhookService.deleteWebhookMessage(any(), any()) } returns true

        sender.deleteMessages("hc-10")

        coVerify(exactly = 1) { messageRepository.deleteByRecord("hc-10") }
        coVerify(exactly = 1) { webhookService.deleteWebhookMessage(friends.url, "m1") }
        coVerify(exactly = 0) { webhookService.deleteWebhookMessage(personal.url, any()) }
      }

  @Test
  fun `deleteMessages waits for in-flight send for the same recordId`() = runTest {
    val sendStarted = kotlinx.coroutines.CompletableDeferred<Unit>()
    val releaseSend = kotlinx.coroutines.CompletableDeferred<Unit>()
    val links = mutableListOf<BloodPressureWebhookMessage>()
    coEvery { webhookRepository.getEnabledForBloodPressure() } returns listOf(friends)
    coEvery { webhookRepository.getById(friends.id) } returns friends
    coEvery { experienceRepo.getExperience(7) } returns null
    coEvery { webhookService.sendBloodPressureWebhook(friends.url, any()) } coAnswers
        {
          sendStarted.complete(Unit)
          releaseSend.await()
          WebhookResult(success = true, messageId = "m-late", error = null)
        }
    coEvery { messageRepository.insertForDestination(any(), any()) } coAnswers
        {
          links.add(firstArg())
          1L
        }
    coEvery { messageRepository.getByRecord("hc-99") } answers { links.toList() }
    coEvery { messageRepository.isCurrentDestination(any(), friends.url) } returns true
    coEvery { messageRepository.deleteByRecord("hc-99") } answers { links.clear() }
    coEvery { webhookService.deleteWebhookMessage(friends.url, "m-late") } returns true

    val sendJob = launch { sender.send(reading(recordId = "hc-99")) }
    sendStarted.await()
    val deleteJob = launch { sender.deleteMessages("hc-99") }
    testScheduler.runCurrent()

    coVerify(exactly = 0) { messageRepository.deleteByRecord("hc-99") }
    releaseSend.complete(Unit)
    sendJob.join()
    deleteJob.join()

    coVerify(exactly = 1) { messageRepository.deleteByRecord("hc-99") }
    coVerify(exactly = 1) { webhookService.deleteWebhookMessage(friends.url, "m-late") }
  }
}
