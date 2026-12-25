package foo.pilz.freaklog.ui.tabs.search.custom

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.isEqualTo
import foo.pilz.freaklog.data.health.HealthConnectIngestionSync
import foo.pilz.freaklog.data.room.AppDatabase
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceRepository
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.CustomInteraction
import foo.pilz.freaklog.data.room.experiences.entities.CustomInteractionSeverity
import foo.pilz.freaklog.data.room.experiences.entities.CustomInteractionTargetType
import foo.pilz.freaklog.data.room.experiences.entities.CustomSubstance
import foo.pilz.freaklog.testing.EntityBuilders
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Renames through the real DAO, which moves every reference to the substance. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class EditCustomSubstanceRenameTest {
  private lateinit var db: AppDatabase
  private lateinit var customRepo: CustomSubstanceRepository
  private val externalScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
  private val healthSync = mockk<HealthConnectIngestionSync>(relaxed = true)
  private val store = ViewModelStore()
  private var fooId = 0
  private var otherId = 0

  @Before
  fun setUp() =
      runBlocking<Unit> {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        val dao = db.experienceDao()
        customRepo = CustomSubstanceRepository(dao)
        fooId = dao.insert(CustomSubstance(name = "Foo", units = "mg", description = "")).toInt()
        otherId =
            dao.insert(CustomSubstance(name = "Other", units = "mg", description = "")).toInt()
        for (target in listOf("Foo", "MDMA")) {
          dao.insert(
              CustomInteraction(
                  customSubstanceId = otherId,
                  targetName = target,
                  targetType = CustomInteractionTargetType.SUBSTANCE,
                  severity = CustomInteractionSeverity.DANGEROUS,
              )
          )
        }
        val experienceId = dao.insert(EntityBuilders.experience()).toInt()
        dao.insert(EntityBuilders.ingestion(substanceName = "Foo", experienceId = experienceId))
      }

  @After
  fun tearDown() {
    store.clear()
    runBlocking {
      withTimeout(5_000) { externalScope.coroutineContext.job.children.forEach { it.join() } }
    }
    externalScope.cancel()
    db.close()
    Dispatchers.resetMain()
  }

  private suspend fun openEditor(): EditCustomSubstanceViewModel {
    val experienceRepo =
        ExperienceRepository(
            db,
            db.experienceDao(),
            db.reminderDao(),
            db.webhookDao(),
            db.ingestionWebhookMessageDao(),
            ApplicationProvider.getApplicationContext(),
        )
    val factory = viewModelFactory {
      initializer {
        EditCustomSubstanceViewModel(
            experienceRepo = experienceRepo,
            customRepo = customRepo,
            state = SavedStateHandle(mapOf("customSubstanceId" to fooId)),
            healthConnectIngestionSync = healthSync,
            externalScope = externalScope,
        )
      }
    }
    val viewModel = ViewModelProvider(store, factory)[EditCustomSubstanceViewModel::class.java]
    withTimeout(5_000) { viewModel.nameFlow.first { it == "Foo" } }
    return viewModel
  }

  private suspend fun waitForStored(matches: (CustomSubstance) -> Boolean) =
      withTimeout(5_000) {
        while (!matches(customRepo.getWithEverything(fooId)!!.substance)) delay(20)
      }

  @Test
  fun `typing through another substance's name leaves its references alone`() = runBlocking {
    val viewModel = openEditor()

    for (typed in listOf("MDMA", "MDMA crystals")) {
      viewModel.onNameChange(typed)
      // Saved after the name, so everything this keystroke triggers is done once it is stored.
      viewModel.onSummaryChange(typed)
      waitForStored { it.summary == typed }
    }
    viewModel.commitName()
    waitForStored { it.name == "MDMA crystals" }

    val targets = customRepo.getWithEverything(otherId)!!.interactions.map { it.targetName }
    assertThat(targets).containsExactlyInAnyOrder("MDMA", "MDMA crystals")
  }

  @Test
  fun `renaming to a name that is already an interaction target merges both`() = runBlocking {
    val viewModel = openEditor()

    viewModel.onNameChange("MDMA")
    viewModel.commitName()
    waitForStored { it.name == "MDMA" }

    val targets = customRepo.getWithEverything(otherId)!!.interactions.map { it.targetName }
    assertThat(targets).containsExactlyInAnyOrder("MDMA")
  }

  @Test
  fun `the final name is saved and resynced when the editor is left`() = runBlocking {
    val viewModel = openEditor()

    viewModel.onNameChange("Final")
    store.clear()

    waitForStored { it.name == "Final" }
    coVerify(timeout = 5_000, exactly = 1) {
      healthSync.syncIngestions(match { it.single().substanceName == "Final" })
    }
    assertThat(viewModel.nameFlow.value).isEqualTo("Final")
  }
}
