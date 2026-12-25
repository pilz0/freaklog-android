package foo.pilz.freaklog.ui.tabs.journal.experience.notification

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.R
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class TimelineNotificationServiceTest {

  private val context = ApplicationProvider.getApplicationContext<Context>()
  private val manager = context.getSystemService(NotificationManager::class.java)
  private val preferences = mockk<UserPreferences>(relaxed = true)

  /** Not created, so that Hilt doesn't inject it. */
  private fun service() =
      Robolectric.buildService(TimelineNotificationService::class.java).get().apply {
        experienceRepo = mockk()
        substanceRepo = mockk()
        userPreferences = preferences
        customProfiles = mockk()
        appScope = CoroutineScope(Dispatchers.Unconfined)
      }

  @Before
  fun setUp() {
    // Keeps the update loop waiting before its first render.
    every { preferences.isLockEnabledFlow } returns flow { awaitCancellation() }
    mockkObject(TimelineUpdateWorker)
    every { TimelineUpdateWorker.schedule(any(), any()) } returns Unit
    every { TimelineUpdateWorker.cancel(any()) } returns Unit
  }

  @After
  fun tearDown() {
    unmockkObject(TimelineUpdateWorker)
  }

  @Test
  fun `running into the foreground time limit stops the service and schedules the worker`() {
    val service = service()
    val intent = Intent().putExtra(TimelineNotificationService.EXTRA_EXPERIENCE_ID, 5)
    service.onStartCommand(intent, 0, 1)
    verify(exactly = 1) { TimelineUpdateWorker.cancel(any()) }

    service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    assertTrue(shadowOf(service).isStoppedBySelf)
    service.onDestroy()
    verify(exactly = 1) { TimelineUpdateWorker.schedule(any(), 5) }
  }

  @Test
  fun `stopping removes a notification posted by the worker`() {
    manager.notify(
        TimelineNotificationChannel.NOTIFICATION_ID,
        NotificationCompat.Builder(context, TimelineNotificationChannel.CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher_foreground)
            .build(),
    )
    assertEquals(1, shadowOf(manager).size())

    service().onStartCommand(Intent(TimelineNotificationService.ACTION_STOP), 0, 1)

    assertEquals(0, shadowOf(manager).size())
  }

  @Test
  fun `a refused start in the background doesn't fail the save that triggered it`() = runTest {
    every { preferences.activeNotificationExperienceIdFlow } returns flowOf(5)
    val background = mockk<Context>(relaxed = true)
    every { background.startForegroundService(any()) } throws IllegalStateException("background")

    TimelineNotificationService.refreshOrAutoStart(background, preferences, null)

    verify(exactly = 1) { background.startForegroundService(any()) }
  }
}
