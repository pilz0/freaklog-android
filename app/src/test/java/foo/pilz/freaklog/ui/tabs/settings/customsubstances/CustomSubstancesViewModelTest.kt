package foo.pilz.freaklog.ui.tabs.settings.customsubstances

import android.content.Context
import android.net.Uri
import androidx.lifecycle.viewModelScope
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceRepository
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.substanceshare.SHARED_SUBSTANCE_FORMAT
import foo.pilz.freaklog.data.substanceshare.SHARED_SUBSTANCE_VERSION
import foo.pilz.freaklog.data.substanceshare.SharedSubstance
import foo.pilz.freaklog.data.substanceshare.SharedSubstanceEnvelope
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.serialization.json.Json
import org.junit.After
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CustomSubstancesViewModelTest {

  private val testDispatcher = StandardTestDispatcher()
  private val customRepo = mockk<CustomSubstanceRepository>(relaxed = true)
  private val experienceRepo = mockk<ExperienceRepository>()

  @Before
  fun setUp() {
    Dispatchers.setMain(testDispatcher)
    every { experienceRepo.getCustomSubstancesFlow() } returns flowOf(emptyList())
  }

  @After
  fun tearDown() {
    Dispatchers.resetMain()
  }

  @Test
  fun `tapping keep both twice imports the substance once`() =
      runTest(testDispatcher) {
        val file =
            Json.encodeToString(
                SharedSubstanceEnvelope(
                    format = SHARED_SUBSTANCE_FORMAT,
                    version = SHARED_SUBSTANCE_VERSION,
                    substance = SharedSubstance(name = "MyHerb", units = "g", description = ""),
                )
            )
        val uri = mockk<Uri>()
        val context = mockk<Context>()
        every { context.contentResolver.openInputStream(uri) } returns file.byteInputStream()
        val vm = CustomSubstancesViewModel(customRepo, experienceRepo)
        try {
          vm.importFromUri(context, uri)
          vm.pendingCollision.filterNotNull().first()

          vm.resolveKeepBoth()
          vm.resolveKeepBoth()
          advanceUntilIdle()

          coVerify(exactly = 1) { customRepo.insertFromShared(any()) }
        } finally {
          vm.viewModelScope.cancel()
        }
      }
}
