package foo.pilz.freaklog.ui.tabs.journal.experience.timednote.add

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.TimedNote
import foo.pilz.freaklog.data.webhook.TimedNoteWebhookSender
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class AddTimedNoteViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val timedNoteWebhookSender = mockk<TimedNoteWebhookSender>()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    coEvery { experienceRepo.getIngestionsWithCompanions(5) } returns emptyList()
    coEvery { experienceRepo.getTimedNotes(5) } returns emptyList()
    coEvery { experienceRepo.insert(any<TimedNote>()) } returns 42
    coEvery { timedNoteWebhookSender.send(any()) } returns Unit
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `onDoneTap saves non-blank note and sends webhook with generated id`() =
      runTest(testDispatcher) {
        val externalScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val vm =
            AddTimedNoteViewModel(
                experienceRepo = experienceRepo,
                timedNoteWebhookSender = timedNoteWebhookSender,
                externalScope = externalScope,
                state = SavedStateHandle(mapOf("experienceId" to 5)),
            )
        try {
          advanceUntilIdle()
          vm.onChangeNote("Peaking nicely")
          var done = false
          vm.onDoneTap { done = true }
          advanceUntilIdle()

          assertTrue(done)
          coVerify(exactly = 1) {
            experienceRepo.insert(
                match<TimedNote> { it.experienceId == 5 && it.note == "Peaking nicely" }
            )
          }
          coVerify(exactly = 1) {
            timedNoteWebhookSender.send(
                match<TimedNote> {
                  it.id == 42 && it.experienceId == 5 && it.note == "Peaking nicely"
                }
            )
          }
        } finally {
          vm.viewModelScope.cancel()
          externalScope.cancel()
        }
      }

  @Test
  fun `onDoneTap with blank note dismisses without saving or sending webhook`() =
      runTest(testDispatcher) {
        val externalScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val vm =
            AddTimedNoteViewModel(
                experienceRepo = experienceRepo,
                timedNoteWebhookSender = timedNoteWebhookSender,
                externalScope = externalScope,
                state = SavedStateHandle(mapOf("experienceId" to 5)),
            )
        try {
          advanceUntilIdle()
          vm.onChangeNote("   ")
          var done = false
          vm.onDoneTap { done = true }
          advanceUntilIdle()

          assertTrue(done)
          coVerify(exactly = 0) { experienceRepo.insert(any<TimedNote>()) }
          coVerify(exactly = 0) { timedNoteWebhookSender.send(any()) }
        } finally {
          vm.viewModelScope.cancel()
          externalScope.cancel()
        }
      }
}
