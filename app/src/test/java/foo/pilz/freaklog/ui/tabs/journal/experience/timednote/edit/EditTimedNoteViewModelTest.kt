package foo.pilz.freaklog.ui.tabs.journal.experience.timednote.edit

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.experiences.entities.TimedNote
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.webhook.TimedNoteWebhookSender
import foo.pilz.freaklog.testing.EntityBuilders
import foo.pilz.freaklog.ui.utils.getLocalDateTime
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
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
class EditTimedNoteViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val experienceRepo = mockk<ExperienceRepository>()
  private val timedNoteWebhookSender = mockk<TimedNoteWebhookSender>()
  private val t0 = Instant.parse("2026-05-01T14:00:00Z")

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    every { experienceRepo.getIngestionsWithCompanionsFlow(5) } returns flowOf(emptyList())
    every { experienceRepo.getTimedNotesFlowSorted(5) } returns flowOf(emptyList())
    coEvery { experienceRepo.update(any<TimedNote>()) } returns Unit
    coEvery { experienceRepo.delete(any<TimedNote>()) } returns Unit
    coEvery { timedNoteWebhookSender.edit(any()) } returns Unit
    coEvery { timedNoteWebhookSender.deleteWithMessages(any()) } returns Unit
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `hydrates timed note updates colors and saves edits`() =
      runTest(testDispatcher) {
        val note =
            TimedNote(
                id = 12,
                time = t0,
                note = "Peak",
                color = AdaptiveColor.PURPLE,
                experienceId = 5,
                isPartOfTimeline = true,
            )
        coEvery { experienceRepo.getTimedNote(12) } returns note
        every { experienceRepo.getIngestionsWithCompanionsFlow(5) } returns
            flowOf(
                listOf(
                    IngestionWithCompanionAndCustomUnit(
                        EntityBuilders.ingestion(experienceId = 5),
                        SubstanceCompanion("Caffeine", AdaptiveColor.RED),
                        null,
                    )
                )
            )
        every { experienceRepo.getTimedNotesFlowSorted(5) } returns flowOf(listOf(note))

        val externalScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val vm =
            EditTimedNoteViewModel(
                experienceRepo = experienceRepo,
                timedNoteWebhookSender = timedNoteWebhookSender,
                externalScope = externalScope,
                state = SavedStateHandle(mapOf("timedNoteId" to 12, "experienceId" to 5)),
            )
        try {
          advanceUntilIdle()
          assertEquals("Peak", vm.note)
          assertEquals(AdaptiveColor.PURPLE, vm.color)
          assertTrue(vm.isPartOfTimeline)
          assertEquals(t0.getLocalDateTime(), vm.localDateTimeFlow.value)

          val used = vm.alreadyUsedColorsFlow.first { it.isNotEmpty() }
          val unused = vm.otherColorsFlow.first { it.isNotEmpty() }
          assertEquals(listOf(AdaptiveColor.RED, AdaptiveColor.PURPLE), used)
          assertFalse(unused.contains(AdaptiveColor.RED))
          assertFalse(unused.contains(AdaptiveColor.PURPLE))

          val t1 = t0.plusSeconds(1800)
          vm.onChangeTime(t1.getLocalDateTime())
          vm.onChangeNote("Comedown")
          vm.onChangeColor(AdaptiveColor.BLUE)
          vm.onChangeIsPartOfTimeline(false)
          var done = false
          vm.onDoneTap { done = true }
          advanceUntilIdle()

          assertTrue(done)
          coVerify(exactly = 1) {
            experienceRepo.update(
                match<TimedNote> {
                  it.time == t1 &&
                      it.note == "Comedown" &&
                      it.color == AdaptiveColor.BLUE &&
                      !it.isPartOfTimeline
                }
            )
          }
          coVerify(exactly = 1) {
            timedNoteWebhookSender.edit(
                match<TimedNote> {
                  it.id == 12 &&
                      it.time == t1 &&
                      it.note == "Comedown" &&
                      it.color == AdaptiveColor.BLUE &&
                      !it.isPartOfTimeline
                }
            )
          }
        } finally {
          vm.viewModelScope.cancel()
          externalScope.cancel()
        }
      }

  @Test
  fun `delete deletes loaded note and null note ignores save or delete`() =
      runTest(testDispatcher) {
        val loaded =
            TimedNote(
                id = 12,
                time = t0,
                note = "Note",
                color = AdaptiveColor.BLUE,
                experienceId = 5,
                isPartOfTimeline = true,
            )
        coEvery { experienceRepo.getTimedNote(12) } returns loaded
        coEvery { experienceRepo.getTimedNote(99) } returns null

        val externalScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val vm =
            EditTimedNoteViewModel(
                experienceRepo = experienceRepo,
                timedNoteWebhookSender = timedNoteWebhookSender,
                externalScope = externalScope,
                state = SavedStateHandle(mapOf("timedNoteId" to 12, "experienceId" to 5)),
            )
        val missingVm =
            EditTimedNoteViewModel(
                experienceRepo = experienceRepo,
                timedNoteWebhookSender = timedNoteWebhookSender,
                externalScope = externalScope,
                state = SavedStateHandle(mapOf("timedNoteId" to 99, "experienceId" to 5)),
            )
        try {
          advanceUntilIdle()
          var deleted = false
          vm.delete { deleted = true }
          missingVm.onDoneTap()
          missingVm.delete()
          advanceUntilIdle()

          assertTrue(deleted)
          coVerify(exactly = 1) { timedNoteWebhookSender.deleteWithMessages(loaded) }
          coVerify(exactly = 0) { experienceRepo.update(any<TimedNote>()) }
          coVerify(exactly = 0) { timedNoteWebhookSender.edit(any()) }
        } finally {
          vm.viewModelScope.cancel()
          missingVm.viewModelScope.cancel()
          externalScope.cancel()
        }
      }
}
