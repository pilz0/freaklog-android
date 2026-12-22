/*
 * Copyright (c) 2026. Freaklog contributors.
 * This file is part of Freaklog.
 *
 * Freaklog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 */

package foo.pilz.freaklog.data.webhook

import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.webhooks.BloodPressureWebhookMessageRepository
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.data.room.webhooks.entities.BloodPressureWebhookMessage
import foo.pilz.freaklog.data.room.webhooks.entities.Webhook
import foo.pilz.freaklog.di.ApplicationScope
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

private const val TAG = "BloodPressureWebhookSender"

data class BloodPressureWebhookReading(
    val recordId: String?,
    val experienceId: Int,
    val time: Instant,
    val systolic: Double,
    val diastolic: Double,
)

/**
 * Posts newly logged blood pressure readings to every enabled webhook with `sendBloodPressure =
 * true`, remembers the returned message ids, and keeps Discord synced on edits and deletes.
 */
@Singleton
class BloodPressureWebhookSender
internal constructor(
    private val webhookService: WebhookService,
    private val webhookRepository: WebhookRepository,
    private val bloodPressureWebhookMessageRepository: BloodPressureWebhookMessageRepository,
    private val experienceRepo: ExperienceRepository,
    /** Remote deletes outlive the screen that asked for them. */
    @ApplicationScope private val remoteScope: CoroutineScope,
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault,
) {

  @Inject
  constructor(
      webhookService: WebhookService,
      webhookRepository: WebhookRepository,
      bloodPressureWebhookMessageRepository: BloodPressureWebhookMessageRepository,
      experienceRepo: ExperienceRepository,
      @ApplicationScope remoteScope: CoroutineScope,
  ) : this(
      webhookService = webhookService,
      webhookRepository = webhookRepository,
      bloodPressureWebhookMessageRepository = bloodPressureWebhookMessageRepository,
      experienceRepo = experienceRepo,
      remoteScope = remoteScope,
      zoneIdProvider = ZoneId::systemDefault,
  )

  companion object {
    private val TIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
  }

  private val recordLocks = KeyedMutex<String>()

  /**
   * Posts [reading] to every enabled webhook that allows blood pressure readings. Failures are
   * logged and never thrown so saving the reading locally cannot be blocked.
   */
  suspend fun send(reading: BloodPressureWebhookReading) {
    val recordId = reading.recordId?.takeIf { it.isNotBlank() }
    if (recordId != null) {
      recordLocks.withLock(recordId) { sendUnlocked(reading) }
    } else {
      sendUnlocked(reading)
    }
  }

  private suspend fun sendUnlocked(reading: BloodPressureWebhookReading) {
    val hooks = loadBloodPressureHooks()
    if (hooks.isEmpty()) return

    val experienceTitle = loadExperienceTitle(reading.experienceId)
    val timeText = formatTime(reading.time)

    for (webhook in hooks) {
      val request = buildRequest(webhook, reading, experienceTitle, timeText)
      try {
        val result = webhookService.sendBloodPressureWebhook(url = webhook.url, request = request)
        if (result.success && result.messageId != null && !reading.recordId.isNullOrBlank()) {
          bloodPressureWebhookMessageRepository.insertForDestination(
              BloodPressureWebhookMessage(
                  recordId = reading.recordId,
                  webhookId = webhook.id,
                  messageId = result.messageId,
              ),
              webhook.url,
          )
        } else if (!result.success) {
          android.util.Log.w(
              TAG,
              "Webhook \"${webhook.name}\" blood pressure send failed: " +
                  (result.error?.message ?: "Unknown error"),
          )
        }
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        android.util.Log.w(TAG, "Webhook \"${webhook.name}\" exception: ${e.message}", e)
      }
    }
  }

  /** Updates previously posted Discord messages when [reading] is edited. */
  suspend fun edit(reading: BloodPressureWebhookReading) {
    val recordId = reading.recordId?.takeIf { it.isNotBlank() } ?: return
    recordLocks.withLock(recordId) {
      val links = loadLinksByRecord(recordId)
      if (links.isEmpty()) return@withLock

      val experienceTitle = loadExperienceTitle(reading.experienceId)
      val timeText = formatTime(reading.time)

      for (link in links) {
        val webhook = loadVerifiedWebhook(link) ?: continue
        val request = buildRequest(webhook, reading, experienceTitle, timeText)
        try {
          val result =
              webhookService.editBloodPressureWebhook(
                  url = webhook.url,
                  messageId = link.messageId,
                  request = request,
              )
          if (!result.success) {
            android.util.Log.w(
                TAG,
                "Webhook \"${webhook.name}\" blood pressure edit failed: " +
                    (result.error?.message ?: "Unknown error"),
            )
          }
        } catch (ce: CancellationException) {
          throw ce
        } catch (e: Exception) {
          android.util.Log.w(TAG, "Webhook \"${webhook.name}\" edit exception: ${e.message}", e)
        }
      }
    }
  }

  /**
   * Deletes local webhook link rows for [recordId] and deletes posted messages on every webhook it
   * was sent to; remote deletes run in [remoteScope] so navigation back does not cancel them.
   */
  suspend fun deleteMessages(recordId: String) {
    if (recordId.isBlank()) return
    // Read links before deleting locally so remote cleanup has all target destinations.
    val targets =
        recordLocks.withLock(recordId) {
          val loaded = loadDeleteTargets(recordId)
          deleteLocalLinks(recordId)
          loaded
        }
    if (targets.isEmpty()) return

    remoteScope.launch {
      recordLocks.withLock(recordId) {
        for ((webhook, messageId) in targets) {
          val deleted = deleteRemoteMessage(webhook, messageId)
          if (!deleted) {
            android.util.Log.w(
                TAG,
                "Blood pressure webhook delete failed for \"${webhook.name}\" message $messageId",
            )
          }
        }
      }
    }
  }

  private suspend fun loadDeleteTargets(recordId: String): List<Pair<Webhook, String>> =
      try {
        bloodPressureWebhookMessageRepository.getByRecord(recordId).mapNotNull { link ->
          webhookRepository
              .getById(link.webhookId)
              ?.takeIf { bloodPressureWebhookMessageRepository.isCurrentDestination(link, it.url) }
              ?.let { it to link.messageId }
        }
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        android.util.Log.w(TAG, "Failed to load blood pressure webhook messages: ${e.message}", e)
        emptyList()
      }

  private suspend fun deleteLocalLinks(recordId: String) {
    try {
      bloodPressureWebhookMessageRepository.deleteByRecord(recordId)
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      android.util.Log.w(TAG, "Failed to delete blood pressure webhook links: ${e.message}", e)
    }
  }

  private suspend fun deleteRemoteMessage(webhook: Webhook, messageId: String): Boolean =
      try {
        webhookService.deleteWebhookMessage(url = webhook.url, messageId = messageId)
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        android.util.Log.w(TAG, "Blood pressure webhook delete threw for \"${webhook.name}\"", e)
        false
      }

  private suspend fun loadVerifiedWebhook(link: BloodPressureWebhookMessage): Webhook? =
      try {
        webhookRepository.getById(link.webhookId)?.takeIf {
          it.isEnabled &&
              it.sendBloodPressure &&
              bloodPressureWebhookMessageRepository.isCurrentDestination(link, it.url)
        }
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        android.util.Log.w(TAG, "Failed to verify blood pressure webhook: ${e.message}", e)
        null
      }

  private suspend fun loadBloodPressureHooks(): List<Webhook> =
      try {
        webhookRepository.getEnabledForBloodPressure()
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        android.util.Log.w(TAG, "Failed to load blood pressure webhooks: ${e.message}", e)
        emptyList()
      }

  private suspend fun loadLinksByRecord(recordId: String): List<BloodPressureWebhookMessage> =
      try {
        bloodPressureWebhookMessageRepository.getByRecord(recordId)
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        android.util.Log.w(TAG, "Failed to load blood pressure webhook links: ${e.message}", e)
        emptyList()
      }

  private suspend fun loadExperienceTitle(experienceId: Int): String? =
      try {
        experienceRepo.getExperience(experienceId)?.title?.takeIf { it.isNotBlank() }
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        android.util.Log.w(TAG, "Failed to load experience title: ${e.message}", e)
        null
      }

  private fun formatTime(instant: Instant): String =
      instant.atZone(zoneIdProvider()).format(TIME_FORMATTER)

  private fun buildRequest(
      webhook: Webhook,
      reading: BloodPressureWebhookReading,
      experienceTitle: String?,
      timeText: String,
  ): BloodPressureWebhookRequest =
      BloodPressureWebhookRequest(
          user = webhook.displayName.ifBlank { "User" },
          systolic = reading.systolic,
          diastolic = reading.diastolic,
          experienceTitle = experienceTitle,
          time = timeText,
          template =
              webhook.bloodPressureTemplate.ifBlank {
                WebhookService.DEFAULT_BLOOD_PRESSURE_TEMPLATE
              },
          isHyperlinked = webhook.isHyperlinked,
      )
}
