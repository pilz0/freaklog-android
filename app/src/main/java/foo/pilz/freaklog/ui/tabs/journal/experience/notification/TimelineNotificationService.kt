package foo.pilz.freaklog.ui.tabs.journal.experience.notification

import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import foo.pilz.freaklog.R
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.di.ApplicationScope
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel as cancelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.launch

@AndroidEntryPoint
class TimelineNotificationService : Service() {

  companion object {
    const val EXTRA_EXPERIENCE_ID = "experience_id"
    const val ACTION_STOP = "foo.pilz.freaklog.STOP_TIMELINE_NOTIFICATION"
    const val GLOBAL_TIMELINE_ID = -2

    fun start(context: Context, experienceId: Int) {
      val intent =
          Intent(context, TimelineNotificationService::class.java).apply {
            putExtra(EXTRA_EXPERIENCE_ID, experienceId)
          }
      context.startForegroundService(intent)
    }

    fun stop(context: Context) {
      val intent =
          Intent(context, TimelineNotificationService::class.java).apply {
            action = ACTION_STOP
          }
      context.startService(intent)
    }

    suspend fun refreshOrAutoStart(
        context: Context,
        userPreferences: UserPreferences,
        savedExperienceId: Int?,
    ) {
      val activeId =
          userPreferences.activeNotificationExperienceIdFlow.firstOrNull()
              ?: (savedExperienceId ?: GLOBAL_TIMELINE_ID).takeIf {
                userPreferences.isTimelineNotificationAutoStartEnabledFlow.first() &&
                    NotificationManagerCompat.from(context).areNotificationsEnabled()
              }
      if (activeId != null) {
        try {
          start(context, activeId)
        } catch (e: IllegalStateException) {
          // Android refuses the start when the app went to the background while saving. Callers
          // still have webhooks and syncs to run after this.
          android.util.Log.w("TimelineNotification", "Couldn't start the live notification", e)
        }
      }
    }
  }

  @Inject lateinit var experienceRepo: ExperienceRepository
  @Inject lateinit var substanceRepo: SubstanceRepository
  @Inject lateinit var userPreferences: UserPreferences
  @Inject
  lateinit var customProfiles: foo.pilz.freaklog.data.room.experiences.CustomSubstanceProfiles
  @Inject @ApplicationScope lateinit var appScope: CoroutineScope

  private val serviceScope = CoroutineScope(Dispatchers.Default + SupervisorJob())
  private var updateJob: Job? = null
  private var experienceId: Int = -1
  private var isExplicitStop = false

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      stopSelfAndCleanup()
      return START_NOT_STICKY
    }

    experienceId = intent?.getIntExtra(EXTRA_EXPERIENCE_ID, -1) ?: -1
    if (experienceId == -1) {
      stopSelf()
      return START_NOT_STICKY
    }
    isExplicitStop = false
    // A worker left over from a timed-out run would post its experience over this one.
    TimelineUpdateWorker.cancel(this)

    val initialNotification =
        NotificationCompat.Builder(this, TimelineNotificationChannel.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_foreground)
            .setContentTitle("Active Timeline")
            .setContentText("Loading...")
            .setSilent(true)
            .build()

    ServiceCompat.startForeground(
        this,
        TimelineNotificationChannel.NOTIFICATION_ID,
        initialNotification,
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        else 0,
    )

    serviceScope.launch {
      userPreferences.saveActiveNotificationExperienceId(experienceId)
    }

    updateJob?.cancel()
    updateJob = serviceScope.launch {
      updateLoop()
    }

    return START_NOT_STICKY
  }

  private suspend fun updateLoop() {
    val renderer =
        TimelineNotificationRenderer(
            this,
            experienceRepo,
            substanceRepo,
            userPreferences,
            customProfiles,
        )

    while (true) {
      val result = renderer.render(experienceId)
      if (result == null || result.isExperienceFinished) {
        stopSelfAndCleanup()
        return
      }

      val manager = getSystemService(NotificationManager::class.java)
      if (!userPreferences.isLockEnabledFlow.first()) {
        manager.notify(TimelineNotificationChannel.NOTIFICATION_ID, result.notification)
      }

      delay(result.nextUpdateIntervalMs)
    }
  }

  private fun stopSelfAndCleanup() {
    isExplicitStop = true
    appScope.launch(Dispatchers.IO) {
      userPreferences.saveActiveNotificationExperienceId(null)
    }
    TimelineUpdateWorker.cancel(this)
    stopForeground(STOP_FOREGROUND_REMOVE)
    // Notifications posted by TimelineUpdateWorker don't belong to the foreground service.
    getSystemService(NotificationManager::class.java)
        .cancel(TimelineNotificationChannel.NOTIFICATION_ID)
    stopSelf()
  }

  /**
   * Android 15+ gives dataSync services 6 hours a day and crashes the app if they don't stop then.
   * [onDestroy] hands the notification over to [TimelineUpdateWorker].
   */
  override fun onTimeout(startId: Int, fgsType: Int) {
    stopSelf()
  }

  override fun onDestroy() {
    if (!isExplicitStop && experienceId != -1) {
      TimelineUpdateWorker.schedule(this, experienceId)
    }
    serviceScope.cancelScope()
    super.onDestroy()
  }
}
