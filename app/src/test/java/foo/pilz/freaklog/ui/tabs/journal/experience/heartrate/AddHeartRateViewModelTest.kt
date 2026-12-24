package foo.pilz.freaklog.ui.tabs.journal.experience.heartrate

import android.content.Context
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.response.InsertRecordsResponse
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@OptIn(ExperimentalCoroutinesApi::class)
class AddHeartRateViewModelTest {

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
  fun `validates bpm input range and format`() {
    val vm = AddHeartRateViewModel(context = context, clientProvider = { mockk() })
    try {
      assertFalse(vm.isInputValid)
      assertNull(vm.bpmError)

      vm.onChangeBpm("abc")
      assertFalse(vm.isInputValid)
      assertEquals("Enter a whole number", vm.bpmError)

      vm.onChangeBpm("0")
      assertFalse(vm.isInputValid)
      assertNotNull(vm.bpmError)

      vm.onChangeBpm("301")
      assertFalse(vm.isInputValid)
      assertNotNull(vm.bpmError)

      vm.onChangeBpm("72")
      assertTrue(vm.isInputValid)
      assertNull(vm.bpmError)
    } finally {
      vm.viewModelScope.cancel()
    }
  }

  @Test
  fun `inserts heart rate record and invokes onDone`() =
      runTest(testDispatcher) {
        val client = mockk<HealthConnectClient>()
        val insertResponse =
            mockk<InsertRecordsResponse> { every { recordIdsList } returns listOf("hr-1") }
        coEvery { client.insertRecords(any()) } returns insertResponse
        val vm = AddHeartRateViewModel(context = context, clientProvider = { client })
        try {
          vm.onChangeBpm("88")
          var done = false
          vm.onDoneTap { done = true }
          advanceUntilIdle()

          assertTrue(done)
          coVerify(exactly = 1) {
            client.insertRecords(
                match { records ->
                  val record = records.singleOrNull() as? HeartRateRecord
                  record != null && record.samples.single().beatsPerMinute == 88L
                }
            )
          }
        } finally {
          vm.viewModelScope.cancel()
        }
      }

  @Test
  fun `does not call onDone when Health Connect insert fails`() =
      runTest(testDispatcher) {
        val client = mockk<HealthConnectClient>()
        coEvery { client.insertRecords(any()) } throws IllegalStateException("write failed")
        val vm = AddHeartRateViewModel(context = context, clientProvider = { client })
        try {
          vm.onChangeBpm("75")
          var done = false
          vm.onDoneTap { done = true }
          advanceUntilIdle()

          assertFalse(done)
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
