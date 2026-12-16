package foo.pilz.freaklog.ui.tabs.journal.experience.bloodpressure

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.BloodPressureRecord
import androidx.health.connect.client.records.metadata.Metadata
import androidx.health.connect.client.response.InsertRecordsResponse
import androidx.health.connect.client.response.ReadRecordResponse
import androidx.health.connect.client.units.Pressure
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.data.webhook.BloodPressureWebhookReading
import foo.pilz.freaklog.data.webhook.BloodPressureWebhookSender
import foo.pilz.freaklog.ui.tabs.journal.experience.bloodpressure.add.AddBloodPressureViewModel
import foo.pilz.freaklog.ui.tabs.journal.experience.bloodpressure.edit.EditBloodPressureViewModel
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
class BloodPressureViewModelsTest {

  private val testDispatcher = StandardTestDispatcher()
  private lateinit var context: Context

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    context = ApplicationProvider.getApplicationContext()
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `AddBloodPressureViewModel inserts record and sends webhook with returned id`() =
      runTest(testDispatcher) {
        val client = mockk<HealthConnectClient>()
        val sender = mockk<BloodPressureWebhookSender>(relaxed = true)
        val externalScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val insertResponse =
            mockk<InsertRecordsResponse> { every { recordIdsList } returns listOf("hc-bp-1") }
        coEvery { client.insertRecords(any()) } returns insertResponse

        val vm =
            AddBloodPressureViewModel(
                context = context,
                bloodPressureWebhookSender = sender,
                externalScope = externalScope,
                state = SavedStateHandle(mapOf("experienceId" to 9)),
                clientProvider = { client },
            )
        try {
          vm.onChangeSystolic("125")
          vm.onChangeDiastolic("80")
          var done = false
          vm.onDoneTap { done = true }
          advanceUntilIdle()

          assertTrue(done)
          coVerify(exactly = 1) {
            sender.send(
                match<BloodPressureWebhookReading> {
                  it.recordId == "hc-bp-1" &&
                      it.experienceId == 9 &&
                      it.systolic == 125.0 &&
                      it.diastolic == 80.0
                }
            )
          }
        } finally {
          vm.viewModelScope.cancel()
          externalScope.cancel()
        }
      }

  @Test
  fun `EditBloodPressureViewModel updates and deletes webhook messages`() =
      runTest(testDispatcher) {
        val client = mockk<HealthConnectClient>()
        val sender = mockk<BloodPressureWebhookSender>(relaxed = true)
        val externalScope = CoroutineScope(SupervisorJob() + testDispatcher)
        val existingRecord =
            BloodPressureRecord(
                time = Instant.parse("2026-11-04T12:00:00Z"),
                zoneOffset = null,
                metadata = Metadata.manualEntry(),
                systolic = Pressure.millimetersOfMercury(120.0),
                diastolic = Pressure.millimetersOfMercury(75.0),
            )
        val readResponse =
            mockk<ReadRecordResponse<BloodPressureRecord>> {
              every { record } returns existingRecord
            }
        coEvery { client.readRecord(BloodPressureRecord::class, "hc-bp-2") } returns readResponse
        coEvery { client.updateRecords(any()) } returns Unit
        coEvery {
          client.deleteRecords(BloodPressureRecord::class, listOf("hc-bp-2"), emptyList())
        } returns Unit

        val vm =
            EditBloodPressureViewModel(
                context = context,
                bloodPressureWebhookSender = sender,
                externalScope = externalScope,
                state = SavedStateHandle(mapOf("recordId" to "hc-bp-2", "experienceId" to 11)),
                clientProvider = { client },
            )
        try {
          advanceUntilIdle()
          vm.onChangeSystolic("132")
          vm.onChangeDiastolic("84")
          var updated = false
          vm.onDoneTap { updated = true }
          advanceUntilIdle()

          assertTrue(updated)
          coVerify(exactly = 1) {
            sender.edit(
                match<BloodPressureWebhookReading> {
                  it.recordId == "hc-bp-2" &&
                      it.experienceId == 11 &&
                      it.systolic == 132.0 &&
                      it.diastolic == 84.0
                }
            )
          }

          var deleted = false
          vm.delete { deleted = true }
          advanceUntilIdle()

          assertTrue(deleted)
          coVerify(exactly = 1) { sender.deleteMessages("hc-bp-2") }
        } finally {
          vm.viewModelScope.cancel()
          externalScope.cancel()
        }
      }
}
