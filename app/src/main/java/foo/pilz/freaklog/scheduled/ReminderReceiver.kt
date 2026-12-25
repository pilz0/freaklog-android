/*
 * Copyright (c) 2026. FreakLog contributors.
 * SPDX-License-Identifier: GPL-3.0-or-later
 */
package foo.pilz.freaklog.scheduled

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import dagger.hilt.android.AndroidEntryPoint
import foo.pilz.freaklog.data.room.reminders.RemindersRepository
import foo.pilz.freaklog.scheduled.NotificationScheduler.Companion.EXTRA_REMINDER_ID
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Receives the alarm broadcast for a reminder, enqueues the next firing, then posts the
 * user-visible notification via [NotificationScheduler].
 */
@AndroidEntryPoint
class ReminderReceiver : BroadcastReceiver() {

  @Inject lateinit var notificationScheduler: NotificationScheduler
  @Inject lateinit var remindersRepository: RemindersRepository

  override fun onReceive(context: Context, intent: Intent) {
    val reminderId = intent.getIntExtra(EXTRA_REMINDER_ID, -1)
    if (reminderId == -1) return

    val pendingResult = goAsync()
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    scope.launch {
      try {
        val reminder = remindersRepository.getReminderById(reminderId) ?: return@launch
        if (!reminder.isEnabled) return@launch
        // Re-arm first, so that a failure to post doesn't end the whole reminder.
        if (intent.action?.endsWith(".snooze") != true) {
          notificationScheduler.scheduleReminder(
              reminder = reminder,
              fromMillis = System.currentTimeMillis() + 1000L,
          )
        }
        notificationScheduler.postReminderNotification(reminder)
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        Log.e("ReminderReceiver", "Error processing reminder alarm for id $reminderId", e)
      } finally {
        scope.cancel()
        pendingResult.finish()
      }
    }
  }
}
