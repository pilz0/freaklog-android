package foo.pilz.freaklog.data.webhook

import foo.pilz.freaklog.data.health.HealthConnectIngestionSync
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.data.room.webhooks.IngestionWebhookMessageRepository
import foo.pilz.freaklog.data.room.webhooks.TimedNoteWebhookMessageRepository
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.data.room.webhooks.entities.IngestionWebhookMessage
import foo.pilz.freaklog.data.room.webhooks.entities.Webhook
import foo.pilz.freaklog.di.ApplicationScope
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock

private const val TAG = "IngestionWebhookSender"

/**
 * Posts newly logged ingestions to every enabled webhook and remembers the returned message ids so
 * later edits and deletes can update the messages.
 */
@Singleton
class IngestionWebhookSender
@Inject
constructor(
    private val webhookService: WebhookService,
    private val webhookRepository: WebhookRepository,
    private val ingestionWebhookMessageRepository: IngestionWebhookMessageRepository,
    private val timedNoteWebhookMessageRepository: TimedNoteWebhookMessageRepository,
    private val experienceRepo: ExperienceRepository,
    private val healthConnectIngestionSync: HealthConnectIngestionSync,
    /** Remote deletes outlive the screen that asked for them. */
    @ApplicationScope private val remoteScope: CoroutineScope,
) {

  private val ingestionLocks = KeyedMutex<Int>()

  /**
   * Sends one message per ingestion, in order, to each enabled webhook. [selection] maps webhook id
   * -> "send to this webhook"; missing ids count as selected. Failures are logged and never thrown,
   * so they can't undo or block the logging itself.
   */
  suspend fun send(ingestions: List<Ingestion>, selection: Map<Int, Boolean>) {
    val hooks = loadSelectedHooks(selection)
    if (hooks.isEmpty()) return

    for (ingestion in ingestions) {
      if (ingestion.id > 0) {
        ingestionLocks.withLock(ingestion.id) { sendIngestionUnlocked(ingestion, hooks) }
      } else {
        sendIngestionUnlocked(ingestion, hooks)
      }
    }
  }

  private suspend fun sendIngestionUnlocked(ingestion: Ingestion, hooks: List<Webhook>) {
    val (displayDose, displayUnits) = resolveDisplayValues(ingestion)
    val route = ingestion.administrationRoute.displayText

    for (webhook in hooks) {
      val template = webhook.template.ifBlank { WebhookService.DEFAULT_TEMPLATE }
      val user = webhook.displayName.ifBlank { "User" }
      try {
        debugLog { "Sending webhook \"${webhook.name}\"" }
        val result =
            webhookService.sendWebhook(
                url = webhook.url,
                user = user,
                substance = ingestion.substanceName,
                dose = displayDose,
                units = displayUnits,
                isEstimate = ingestion.isDoseAnEstimate,
                route = route,
                site = ingestion.administrationSite,
                note = ingestion.notes,
                template = template,
                isHyperlinked = webhook.isHyperlinked,
                formulation = ingestion.formulationName,
                saltForm = ingestion.saltForm,
            )
        if (result.success && result.messageId != null) {
          webhookService.storeLinkOrDeleteMessage(webhook.url, result.messageId) {
            ingestionWebhookMessageRepository.insertForDestination(
                IngestionWebhookMessage(
                    ingestionId = ingestion.id,
                    webhookId = webhook.id,
                    messageId = result.messageId,
                ),
                webhook.url,
            )
          }
        } else {
          android.util.Log.w(
              TAG,
              "Webhook \"${webhook.name}\" send failed: " +
                  (result.error?.message ?: "Unknown error"),
          )
        }
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        // Silently fail - don't block ingestion creation if webhook fails
        android.util.Log.w(TAG, "Webhook \"${webhook.name}\" exception: ${e.message}", e)
      }
    }
  }

  private suspend fun loadSelectedHooks(
      selection: Map<Int, Boolean>
  ): List<foo.pilz.freaklog.data.room.webhooks.entities.Webhook> {
    val enabledHooks =
        try {
          webhookRepository.getEnabled()
        } catch (ce: CancellationException) {
          throw ce
        } catch (e: Exception) {
          android.util.Log.w(TAG, "Failed to load webhooks: ${e.message}", e)
          return emptyList()
        }
    val hooks = enabledHooks.filter { webhook ->
      (selection[webhook.id] ?: true).also { isSelected ->
        if (!isSelected) {
          debugLog { "Webhook \"${webhook.name}\" deselected for this ingestion" }
        }
      }
    }
    if (hooks.isEmpty()) {
      debugLog { "No enabled webhooks selected, skipping" }
    }
    return hooks
  }

  private suspend fun resolveDisplayValues(ingestion: Ingestion): Pair<Double?, String?> =
      try {
        experienceRepo.getWebhookDisplayValues(ingestion)
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        android.util.Log.w(TAG, "Failed to compute webhook display values: ${e.message}", e)
        Pair(ingestion.dose, ingestion.units)
      }

  /**
   * Deletes [ingestion] and its message on every webhook it was posted to; the remote deletes run
   * in the background.
   */
  suspend fun deleteWithMessages(ingestion: Ingestion) {
    deleteWithMessages(
        collectTargets = {
          collectTargets(
              links = ingestionWebhookMessageRepository.getByIngestion(ingestion.id),
              webhookIdOf = { it.webhookId },
              messageIdOf = { it.messageId },
              isCurrent = { link, url ->
                ingestionWebhookMessageRepository.isCurrentDestination(link, url)
              },
          )
        },
        deleteLocally = { experienceRepo.delete(ingestion) },
    )
    remoteScope.launch { healthConnectIngestionSync.deleteIngestion(ingestion.id) }
  }

  /**
   * Deletes the experience with everything in it, and both its ingestions' and timed notes' webhook
   * messages.
   */
  suspend fun deleteExperienceWithMessages(experienceId: Int) {
    val ingestionIds =
        try {
          experienceRepo.getIngestionsWithCompanions(experienceId).map { it.ingestion.id }
        } catch (ce: CancellationException) {
          throw ce
        } catch (e: Exception) {
          android.util.Log.w(TAG, "Failed to load ingestion ids: ${e.message}", e)
          emptyList()
        }
    deleteWithMessages(
        collectTargets = {
          val ingestionTargets =
              collectTargets(
                  links = ingestionWebhookMessageRepository.getByExperience(experienceId),
                  webhookIdOf = { it.webhookId },
                  messageIdOf = { it.messageId },
                  isCurrent = { link, url ->
                    ingestionWebhookMessageRepository.isCurrentDestination(link, url)
                  },
              )
          val timedNoteTargets =
              collectTargets(
                  links = timedNoteWebhookMessageRepository.getByExperience(experienceId),
                  webhookIdOf = { it.webhookId },
                  messageIdOf = { it.messageId },
                  isCurrent = { link, url ->
                    timedNoteWebhookMessageRepository.isCurrentDestination(link, url)
                  },
              )
          ingestionTargets + timedNoteTargets
        },
        deleteLocally = { experienceRepo.deleteEverythingOfExperience(experienceId) },
    )
    if (ingestionIds.isNotEmpty()) {
      remoteScope.launch { healthConnectIngestionSync.deleteIngestions(ingestionIds) }
    }
  }

  private suspend fun <T> collectTargets(
      links: List<T>,
      webhookIdOf: (T) -> Int,
      messageIdOf: (T) -> String,
      isCurrent: suspend (T, String) -> Boolean,
  ): List<Pair<Webhook, String>> = links.mapNotNull { link ->
    webhookRepository
        .getById(webhookIdOf(link))
        // A changed URL is another destination that never got this message.
        ?.takeIf { isCurrent(link, it.url) }
        ?.let { it to messageIdOf(link) }
  }

  /**
   * The message links are read before [deleteLocally]: deleting ingestions or timed notes cascades
   * to their links, which used to race the remote deletes so only the first webhook lost its
   * message. A send still in progress is not waited for; it deletes its own message when it finds
   * the entry gone.
   */
  private suspend fun deleteWithMessages(
      collectTargets: suspend () -> List<Pair<Webhook, String>>,
      deleteLocally: suspend () -> Unit,
  ) {
    val targets = webhookLinkMutex.withLock {
      val loaded =
          try {
            collectTargets()
          } catch (ce: CancellationException) {
            throw ce
          } catch (e: Exception) {
            android.util.Log.w(TAG, "Failed to load webhook messages: ${e.message}", e)
            emptyList()
          }
      deleteLocally()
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
              android.util.Log.w(TAG, "Webhook delete threw for \"${webhook.name}\"", e)
              false
            }
        if (!deleted) {
          android.util.Log.w(
              TAG,
              "Webhook delete failed for \"${webhook.name}\" message $messageId",
          )
        }
      }
    }
  }

  private inline fun debugLog(message: () -> String) {
    if (android.util.Log.isLoggable(TAG, android.util.Log.DEBUG)) {
      android.util.Log.d(TAG, message())
    }
  }
}
