package foo.pilz.freaklog.ui.tabs.settings.webhooks

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.data.room.webhooks.entities.Webhook
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class WebhookEditorViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val webhookRepository = mockk<WebhookRepository>()
  private val userPreferences = mockk<UserPreferences>()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    every { userPreferences.webhookUseFreakQueryFlow } returns flowOf(true)
    every { userPreferences.webhookFreakQuerySeparatorFlow } returns flowOf(", ")
    coEvery { webhookRepository.upsert(any()) } returns 1L
    coEvery { userPreferences.saveWebhookUseFreakQuery(any()) } returns Unit
    coEvery { userPreferences.saveWebhookFreakQuerySeparator(any()) } returns Unit
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `new webhook enables timed notes by default and persists updated toggle and template`() =
      runTest(testDispatcher) {
        val vm =
            WebhookEditorViewModel(
                webhookRepository = webhookRepository,
                userPreferences = userPreferences,
                state = SavedStateHandle(mapOf("webhookId" to -1)),
            )
        try {
          advanceUntilIdle()
          assertTrue(vm.sendTimedNotes)
          assertEquals("", vm.timedNoteTemplate)
          assertFalse(vm.sendBloodPressure)
          assertEquals("", vm.bloodPressureTemplate)

          vm.name = "Friends"
          vm.url = "https://discord.com/api/webhooks/1/a"
          vm.sendTimedNotes = false
          vm.timedNoteTemplate = "[{time}] {note}"
          vm.sendBloodPressure = true
          vm.bloodPressureTemplate = "{user}: {systolic}/{diastolic}"
          var saved = false
          vm.save { saved = true }
          advanceUntilIdle()

          assertTrue(saved)
          coVerify(exactly = 1) {
            webhookRepository.upsert(
                match {
                  it.name == "Friends" &&
                      !it.sendTimedNotes &&
                      it.timedNoteTemplate == "[{time}] {note}" &&
                      it.sendBloodPressure &&
                      it.bloodPressureTemplate == "{user}: {systolic}/{diastolic}"
                }
            )
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `existing webhook hydrates sendTimedNotes and timedNoteTemplate`() =
      runTest(testDispatcher) {
        coEvery { webhookRepository.getById(7) } returns
            Webhook(
                id = 7,
                name = "Friends",
                url = "https://discord.com/api/webhooks/1/a",
                displayName = "Alice",
                sendTimedNotes = false,
                timedNoteTemplate = "{user}: {note}",
                sendBloodPressure = true,
                bloodPressureTemplate = "{systolic}/{diastolic}",
            )

        val vm =
            WebhookEditorViewModel(
                webhookRepository = webhookRepository,
                userPreferences = userPreferences,
                state = SavedStateHandle(mapOf("webhookId" to 7)),
            )
        try {
          advanceUntilIdle()
          assertFalse(vm.sendTimedNotes)
          assertEquals("{user}: {note}", vm.timedNoteTemplate)
          assertTrue(vm.sendBloodPressure)
          assertEquals("{systolic}/{diastolic}", vm.bloodPressureTemplate)

          vm.sendTimedNotes = true
          vm.sendBloodPressure = false
          vm.save {}
          advanceUntilIdle()

          coVerify(exactly = 1) {
            webhookRepository.upsert(
                match {
                  it.id == 7 &&
                      it.sendTimedNotes &&
                      it.timedNoteTemplate == "{user}: {note}" &&
                      !it.sendBloodPressure &&
                      it.bloodPressureTemplate == "{systolic}/{diastolic}"
                }
            )
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `canSave stays false until existing webhook finishes loading`() =
      runTest(testDispatcher) {
        val gate = kotlinx.coroutines.CompletableDeferred<Webhook?>()
        coEvery { webhookRepository.getById(9) } coAnswers { gate.await() }

        val vm =
            WebhookEditorViewModel(
                webhookRepository = webhookRepository,
                userPreferences = userPreferences,
                state = SavedStateHandle(mapOf("webhookId" to 9)),
            )
        try {
          vm.name = "Draft"
          vm.url = "https://discord.com/api/webhooks/1/a"
          testScheduler.runCurrent()
          assertFalse(vm.canSave)

          gate.complete(
              Webhook(
                  id = 9,
                  name = "Loaded",
                  url = "https://discord.com/api/webhooks/9/x",
              )
          )
          advanceUntilIdle()
          assertTrue(vm.canSave)
          assertEquals("Loaded", vm.name)
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `tapping save twice stores a new webhook once`() =
      runTest(testDispatcher) {
        val vm =
            WebhookEditorViewModel(
                webhookRepository = webhookRepository,
                userPreferences = userPreferences,
                state = SavedStateHandle(mapOf("webhookId" to -1)),
            )
        try {
          advanceUntilIdle()
          vm.save {}
          vm.save {}
          advanceUntilIdle()

          coVerify(exactly = 1) { webhookRepository.upsert(any()) }
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
