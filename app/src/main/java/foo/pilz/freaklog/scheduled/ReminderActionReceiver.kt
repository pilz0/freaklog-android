/*
 * Copyright (c) 2026. FreakLog contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package foo.pilz.freaklog.scheduled

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.annotation.VisibleForTesting
import androidx.core.app.NotificationManagerCompat
import dagger.hilt.android.AndroidEntryPoint
import foo.pilz.freaklog.data.health.HealthConnectIngestionSync
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.Experience
import foo.pilz.freaklog.data.room.experiences.entities.Ingestion
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.reminders.RemindersRepository
import foo.pilz.freaklog.data.room.reminders.entities.Reminder
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.webhook.IngestionWebhookSender
import foo.pilz.freaklog.di.ApplicationScope
import foo.pilz.freaklog.ui.tabs.journal.addingestion.time.findClosestExperience
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import java.time.Instant
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Handles user-initiated actions on a posted reminder notification:
 * - [ACTION_TAKE] → log an [Ingestion] using the reminder's preset substance/dose/route
 * - [ACTION_SNOOZE] → re-schedule a one-shot fire N minutes out
 * - [ACTION_SKIP] → just dismiss the notification
 */
@AndroidEntryPoint
class ReminderActionReceiver : BroadcastReceiver() {

  @Inject lateinit var remindersRepository: RemindersRepository

  @Inject lateinit var experienceRepository: ExperienceRepository

  @Inject lateinit var notificationScheduler: NotificationScheduler

  @Inject lateinit var userPreferences: UserPreferences

  @Inject lateinit var healthConnectIngestionSync: HealthConnectIngestionSync

  @Inject lateinit var ingestionWebhookSender: IngestionWebhookSender

  @Inject @ApplicationScope lateinit var applicationScope: CoroutineScope

  override fun onReceive(context: Context, intent: Intent) {
    val reminderId = intent.getIntExtra(EXTRA_REMINDER_ID, -1)
    if (reminderId == -1) return
    val action = intent.action ?: return

    val pendingResult = goAsync()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    scope.launch {
      try {
        val reminder = remindersRepository.getReminderById(reminderId)
        if (reminder == null) {
          NotificationManagerCompat.from(context).cancel(reminderId)
          return@launch
        }
        var logged: Ingestion? = null
        when (action) {
          ACTION_TAKE -> {
            if (userPreferences.isLockEnabledFlow.first()) {
              // Android doesn't let a notification action open the app from a receiver. Replace the
              // notification with its locked form instead; tapping that opens the app.
              notificationScheduler.postReminderNotification(reminder)
              return@launch
            }
            logged = takeOnce(reminder, intent.getLongExtra(EXTRA_POSTED_AT, 0L))
          }
          ACTION_SNOOZE -> {
            val minutes = intent.getIntExtra(EXTRA_SNOOZE_MINUTES, 15)
            val triggerAt = System.currentTimeMillis() + minutes * 60_000L
            notificationScheduler.snooze(reminder, triggerAt)
          }
          ACTION_SKIP -> {
            /* no-op; just dismiss */
          }
        }
        // Dismiss before the slow part: a second tap on "Take" would log the dose twice.
        NotificationManagerCompat.from(context).cancel(reminderId)
        logged?.let { publish(it) }
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        Log.e(
            "ReminderActionReceiver",
            "Error processing reminder action $action for id $reminderId",
            e,
        )
      } finally {
        scope.cancel()
        pendingResult.finish()
      }
    }
  }

  /**
   * Syncs [ingestion] to Health Connect and the webhooks. Retries can outlast the broadcast, which
   * Android ends with an ANR after about 10 seconds, so they continue in [applicationScope].
   */
  @VisibleForTesting
  internal suspend fun publish(ingestion: Ingestion) {
    val job = applicationScope.launch {
      healthConnectIngestionSync.syncIngestion(ingestion)
      ingestionWebhookSender.send(listOf(ingestion), emptyMap())
    }
    withTimeoutOrNull(MAX_BROADCAST_MS) { job.join() }
  }

  /**
   * [handleTake], but only once for the notification posted at [postedAt]: a second quick tap is
   * already queued when the first one dismisses it. A failed attempt can be repeated.
   */
  @VisibleForTesting
  internal suspend fun takeOnce(reminder: Reminder, postedAt: Long): Ingestion? =
      takeMutex.withLock {
        if (takenPosts[reminder.id] == postedAt) null
        else handleTake(reminder).also { takenPosts[reminder.id] = postedAt }
      }

  /** Logs the ingestion of [reminder] and returns it, or null if there is nothing to log. */
  @VisibleForTesting
  internal suspend fun handleTake(reminder: Reminder): Ingestion? {
    if (userPreferences.isLockEnabledFlow.first()) return null
    val substanceName = reminder.substanceName?.takeIf { it.isNotBlank() } ?: return null
    val routeName = reminder.administrationRoute?.takeIf { it.isNotBlank() } ?: return null
    val route =
        try {
          AdministrationRoute.valueOf(routeName)
        } catch (_: IllegalArgumentException) {
          return null
        }

    val now = Instant.now()
    // Same range and rule as when logging by hand.
    val recent =
        experienceRepository.getSortedExperiencesWithIngestionsWithSortDateBetween(
            fromInstant = now.minus(3, ChronoUnit.DAYS),
            toInstant = now.plus(1, ChronoUnit.DAYS),
        )
    val attachTo = findClosestExperience(recent, now)

    // The companion is stored with REPLACE, so reuse the existing one to keep the user's color.
    val companion =
        experienceRepository.getSubstanceCompanion(substanceName)
            ?: SubstanceCompanion(substanceName = substanceName, color = AdaptiveColor.BLUE)
    return if (attachTo != null) {
      val ingestion = newIngestion(reminder, substanceName, route, attachTo.experience.id, now)
      val insertedId = experienceRepository.insertIngestionAndCompanion(ingestion, companion)
      ingestion.copy(id = insertedId.toInt())
    } else {
      val experience =
          Experience(
              id = 0,
              title = reminder.title.ifBlank { substanceName },
              text = "",
              creationDate = now,
              sortDate = now,
              location = null,
          )
      val ingestion = newIngestion(reminder, substanceName, route, 0, now)
      val created =
          experienceRepository.insertNewExperienceWithIngestionAndCompanion(
              ingestion = ingestion,
              experience = experience,
              substanceCompanion = companion,
          )
      ingestion.copy(id = created.ingestionId.toInt(), experienceId = created.experienceId)
    }
  }

  private fun newIngestion(
      reminder: Reminder,
      substanceName: String,
      route: AdministrationRoute,
      experienceId: Int,
      now: Instant,
  ) =
      Ingestion(
          substanceName = substanceName,
          time = now,
          endTime = null,
          creationDate = now,
          administrationRoute = route,
          dose = reminder.dose,
          isDoseAnEstimate = false,
          estimatedDoseStandardDeviation = null,
          units = reminder.units,
          experienceId = experienceId,
          notes =
              reminder.notes.takeIf { it.isNotBlank() }?.let { "From reminder: $it" }
                  ?: "Logged from reminder",
          stomachFullness = null,
          consumerName = null,
          customUnitId = null,
      )

  companion object {
    const val ACTION_TAKE = "foo.pilz.freaklog.action.REMINDER_TAKE"
    const val ACTION_SNOOZE = "foo.pilz.freaklog.action.REMINDER_SNOOZE"
    const val ACTION_SKIP = "foo.pilz.freaklog.action.REMINDER_SKIP"
    const val EXTRA_REMINDER_ID = "REMINDER_ID"
    const val EXTRA_SNOOZE_MINUTES = "SNOOZE_MINUTES"
    private const val EXTRA_POSTED_AT = "POSTED_AT"

    /** Reminder id -> the last notification whose dose was logged. Guarded by [takeMutex]. */
    private val takenPosts = mutableMapOf<Int, Long>()
    private val takeMutex = Mutex()

    private const val MAX_BROADCAST_MS = 8_000L

    private const val REQ_BASE_TAKE = 1_000_000
    private const val REQ_BASE_SNOOZE = 2_000_000
    private const val REQ_BASE_SKIP = 3_000_000

    fun takePendingIntent(context: Context, reminderId: Int, postedAt: Long): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQ_BASE_TAKE + reminderId,
            Intent(context, ReminderActionReceiver::class.java).apply {
              action = ACTION_TAKE
              putExtra(EXTRA_REMINDER_ID, reminderId)
              putExtra(EXTRA_POSTED_AT, postedAt)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun snoozePendingIntent(context: Context, reminderId: Int, snoozeMinutes: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQ_BASE_SNOOZE + reminderId,
            Intent(context, ReminderActionReceiver::class.java).apply {
              action = ACTION_SNOOZE
              putExtra(EXTRA_REMINDER_ID, reminderId)
              putExtra(EXTRA_SNOOZE_MINUTES, snoozeMinutes)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    fun skipPendingIntent(context: Context, reminderId: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            REQ_BASE_SKIP + reminderId,
            Intent(context, ReminderActionReceiver::class.java).apply {
              action = ACTION_SKIP
              putExtra(EXTRA_REMINDER_ID, reminderId)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
  }
}
