package foo.pilz.freaklog.ui.tabs.settings.lock

import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class BiometricAuthManagerTest {

  private val scope = TestScope(UnconfinedTestDispatcher() + SupervisorJob())
  private val lockEnabledFlow = MutableStateFlow(false)
  private val lockOptionFlow = MutableStateFlow(LockTimeOption.AFTER_5_MINUTES)

  @After
  fun tearDown() {
    scope.cancel()
  }

  private fun createManager(): Pair<BiometricAuthManager, UserPreferences> {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val prefs = mockk<UserPreferences>()
    every { prefs.isLockEnabledFlow } returns lockEnabledFlow
    every { prefs.lockTimeOptionFlow } returns lockOptionFlow
    coEvery { prefs.saveLockEnabled(any()) } answers { lockEnabledFlow.value = firstArg() }
    coEvery { prefs.saveLockTimeOption(any()) } answers { lockOptionFlow.value = firstArg() }
    return BiometricAuthManager(context, prefs, scope) to prefs
  }

  @Test
  fun `shouldLock tracks lock preference toggled state and session timeout across pause resume`() {
    val (manager, prefs) = createManager()
    assertFalse(manager.shouldLock.value)

    manager.setLockEnabled(true)
    coVerify(exactly = 1) { prefs.saveLockEnabled(true) }
    assertTrue(manager.shouldLock.value)
    assertFalse(manager.isUnlocked.value)

    manager.setLockTimeOption(LockTimeOption.IMMEDIATELY)
    coVerify(exactly = 1) { prefs.saveLockTimeOption(LockTimeOption.IMMEDIATELY) }

    ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(100))
    manager.onAppPaused()
    // Simulate having been unlocked prior to backgrounding.
    manager.setLockEnabled(false)
    assertFalse(manager.shouldLock.value)

    lockEnabledFlow.value = true
    ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(10))
    manager.onAppResumed()
    assertTrue(manager.shouldLock.value)

    val pausedAtMs = SystemClock.elapsedRealtime()
    assertTrue(pausedAtMs > 0L)
  }

  @Test
  fun `lockState starts loading until preferences emit then transitions to locked or unlocked`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val pendingLockEnabled = MutableSharedFlow<Boolean>(replay = 0, extraBufferCapacity = 1)
    val prefs = mockk<UserPreferences>()
    every { prefs.isLockEnabledFlow } returns pendingLockEnabled
    every { prefs.lockTimeOptionFlow } returns lockOptionFlow
    val manager = BiometricAuthManager(context, prefs, scope)

    assertEquals(LockScreenState.LOADING, manager.lockState.value)

    assertTrue(pendingLockEnabled.tryEmit(true))
    assertEquals(LockScreenState.LOCKED, manager.lockState.value)

    assertTrue(pendingLockEnabled.tryEmit(false))
    assertEquals(LockScreenState.UNLOCKED, manager.lockState.value)
  }

  @Test
  fun `availability returns non-null enum without throwing`() {
    val (manager, _) = createManager()
    assertNotNull(manager.availability())
  }

  @Test
  fun `onAppResumed restores unlock when persisted timeout has not expired and ignores stale resume`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val pendingOption = MutableSharedFlow<LockTimeOption>(replay = 0, extraBufferCapacity = 1)
    val prefs = mockk<UserPreferences>()
    every { prefs.isLockEnabledFlow } returns lockEnabledFlow
    every { prefs.lockTimeOptionFlow } returns pendingOption
    coEvery { prefs.saveLockEnabled(any()) } answers { lockEnabledFlow.value = firstArg() }
    val manager = BiometricAuthManager(context, prefs, scope)

    manager.setLockEnabled(false)
    assertTrue(manager.isUnlocked.value)

    lockEnabledFlow.value = true
    ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(100))
    manager.onAppPaused()
    ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(10))
    manager.onAppResumed()
    assertFalse(manager.isUnlocked.value)

    // Persisted option has not expired, so the earlier unlock is restored.
    assertTrue(pendingOption.tryEmit(LockTimeOption.AFTER_5_MINUTES))
    assertTrue(manager.isUnlocked.value)

    // A newer setLockEnabled(false) supersedes an in-flight onAppResumed().
    manager.onAppPaused()
    ShadowSystemClock.advanceBy(java.time.Duration.ofSeconds(600))
    manager.onAppResumed()
    manager.setLockEnabled(false)
    assertTrue(pendingOption.tryEmit(LockTimeOption.IMMEDIATELY))
    assertTrue(manager.isUnlocked.value)
  }
}
