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
import foo.pilz.freaklog.data.room.experiences.entities.TimedNote
import foo.pilz.freaklog.data.room.webhooks.TimedNoteWebhookMessageRepository
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.data.room.webhooks.entities.TimedNoteWebhookMessage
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
import kotlinx.coroutines.sync.withLock

private const val TAG = "TimedNoteWebhookSender"

/**
 * Posts newly logged timed notes to every enabled webhook with `sendTimedNotes = true`, remembers
 * the returned message ids, and keeps Discord synced on edits and deletes.
 */
@Singleton
class TimedNoteWebhookSender
internal constructor(
    private val webhookService: WebhookService,
    private val webhookRepository: WebhookRepository,
    private val timedNoteWebhookMessageRepository: TimedNoteWebhookMessageRepository,
    private val experienceRepo: ExperienceRepository,
    /** Remote deletes outlive the screen that asked for them. */
    @ApplicationScope private val remoteScope: CoroutineScope,
    private val zoneIdProvider: () -> ZoneId = ZoneId::systemDefault,
) {

  @Inject
  constructor(
      webhookService: WebhookService,
      webhookRepository: WebhookRepository,
      timedNoteWebhookMessageRepository: TimedNoteWebhookMessageRepository,
      experienceRepo: ExperienceRepository,
      @ApplicationScope remoteScope: CoroutineScope,
  ) : this(
      webhookService = webhookService,
      webhookRepository = webhookRepository,
      timedNoteWebhookMessageRepository = timedNoteWebhookMessageRepository,
      experienceRepo = experienceRepo,
      remoteScope = remoteScope,
      zoneIdProvider = ZoneId::systemDefault,
  )

  companion object {
    private val TIME_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
  }

  private val noteLocks = KeyedMutex<Int>()

  /**
   * Posts [timedNote] to every enabled webhook that allows timed notes. Failures are logged and
   * never thrown so saving the note locally cannot be blocked.
   */
  suspend fun send(timedNote: TimedNote) {
    if (timedNote.note.isBlank()) return
    if (timedNote.id > 0) {
      noteLocks.withLock(timedNote.id) { sendUnlocked(timedNote) }
    } else {
      sendUnlocked(timedNote)
    }
  }

  private suspend fun sendUnlocked(timedNote: TimedNote) {
    val hooks = loadTimedNoteHooks()
    if (hooks.isEmpty()) return

    val experienceTitle = loadExperienceTitle(timedNote.experienceId)
    val timeText = formatTime(timedNote.time)

    for (webhook in hooks) {
      val request = buildRequest(webhook, timedNote, experienceTitle, timeText)
      try {
        val result = webhookService.sendTimedNoteWebhook(url = webhook.url, request = request)
        if (result.success && result.messageId != null) {
          webhookService.storeLinkOrDeleteMessage(webhook.url, result.messageId) {
            timedNoteWebhookMessageRepository.insertForDestination(
                TimedNoteWebhookMessage(
                    timedNoteId = timedNote.id,
                    webhookId = webhook.id,
                    messageId = result.messageId,
                ),
                webhook.url,
            )
          }
        } else {
          android.util.Log.w(
              TAG,
              "Webhook \"${webhook.name}\" timed note send failed: " +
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

  /** Updates previously posted Discord messages when [timedNote] is edited. */
  suspend fun edit(timedNote: TimedNote) {
    if (timedNote.note.isBlank()) return
    noteLocks.withLock(timedNote.id) {
      val links = loadLinksByTimedNote(timedNote.id)
      if (links.isEmpty()) return@withLock

      val experienceTitle = loadExperienceTitle(timedNote.experienceId)
      val timeText = formatTime(timedNote.time)

      for (link in links) {
        val webhook =
            try {
              webhookRepository.getById(link.webhookId)?.takeIf {
                it.isEnabled &&
                    it.sendTimedNotes &&
                    timedNoteWebhookMessageRepository.isCurrentDestination(link, it.url)
              }
            } catch (ce: CancellationException) {
              throw ce
            } catch (e: Exception) {
              android.util.Log.w(TAG, "Failed to verify timed note webhook: ${e.message}", e)
              null
            } ?: continue

        val request = buildRequest(webhook, timedNote, experienceTitle, timeText)
        try {
          val result =
              webhookService.editTimedNoteWebhook(
                  url = webhook.url,
                  messageId = link.messageId,
                  request = request,
              )
          if (!result.success) {
            android.util.Log.w(
                TAG,
                "Webhook \"${webhook.name}\" timed note edit failed: " +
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
   * Deletes [timedNote] locally and deletes its posted messages on every webhook it was sent to;
   * remote deletes run in [remoteScope] so navigation back does not cancel them. A send still in
   * progress is not waited for; it deletes its own message when it finds the note gone.
   */
  suspend fun deleteWithMessages(timedNote: TimedNote) {
    // Read links before deleting the row so FK cascade cannot race the remote cleanup.
    val targets = webhookLinkMutex.withLock {
      val loaded =
          try {
            timedNoteWebhookMessageRepository.getByTimedNote(timedNote.id).mapNotNull { link ->
              webhookRepository
                  .getById(link.webhookId)
                  ?.takeIf {
                    timedNoteWebhookMessageRepository.isCurrentDestination(link, it.url)
                  }
                  ?.let { it to link.messageId }
            }
          } catch (ce: CancellationException) {
            throw ce
          } catch (e: Exception) {
            android.util.Log.w(
                TAG,
                "Failed to load timed note webhook messages: ${e.message}",
                e,
            )
            emptyList()
          }

      experienceRepo.delete(timedNote)
      loaded
    }
    if (targets.isEmpty()) return

    remoteScope.launch {
      for ((webhook, messageId) in targets) {
        val deleted =
            try {
              webhookService.deleteWebhookMessage(url = webhook.url, messageId = messageId)
            } catch (ce: CancellationException) {
              throw ce
            } catch (e: Exception) {
              android.util.Log.w(
                  TAG,
                  "Timed note webhook delete threw for \"${webhook.name}\"",
                  e,
              )
              false
            }
        if (!deleted) {
          android.util.Log.w(
              TAG,
              "Timed note webhook delete failed for \"${webhook.name}\" message $messageId",
          )
        }
      }
    }
  }

  private suspend fun loadTimedNoteHooks(): List<Webhook> =
      try {
        webhookRepository.getEnabledForTimedNotes()
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        android.util.Log.w(TAG, "Failed to load timed note webhooks: ${e.message}", e)
        emptyList()
      }

  private suspend fun loadLinksByTimedNote(timedNoteId: Int): List<TimedNoteWebhookMessage> =
      try {
        timedNoteWebhookMessageRepository.getByTimedNote(timedNoteId)
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        android.util.Log.w(TAG, "Failed to load timed note webhook links: ${e.message}", e)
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
      timedNote: TimedNote,
      experienceTitle: String?,
      timeText: String,
  ): TimedNoteWebhookRequest =
      TimedNoteWebhookRequest(
          user = webhook.displayName.ifBlank { "User" },
          note = timedNote.note,
          experienceTitle = experienceTitle,
          time = timeText,
          template =
              webhook.timedNoteTemplate.ifBlank { WebhookService.DEFAULT_TIMED_NOTE_TEMPLATE },
          isHyperlinked = webhook.isHyperlinked,
      )
}
