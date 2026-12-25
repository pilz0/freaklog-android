/*
 * Copyright (c) 2026. Freaklog contributors.
 * This file is part of Freaklog.
 *
 * Freaklog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 */

package foo.pilz.freaklog.scheduled

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactlyInAnyOrder
import assertk.assertions.hasSize
import assertk.assertions.isEmpty
import assertk.assertions.isEqualTo
import assertk.assertions.isFalse
import assertk.assertions.isLessThan
import assertk.assertions.isNotNull
import assertk.assertions.isTrue
import foo.pilz.freaklog.data.room.AppDatabase
import foo.pilz.freaklog.data.room.experiences.ExperienceDao
import foo.pilz.freaklog.data.room.experiences.ExperienceRepository
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.SubstanceCompanion
import foo.pilz.freaklog.data.room.reminders.entities.Reminder
import foo.pilz.freaklog.testing.EntityBuilders
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ReminderActionReceiverTest {

  private lateinit var db: AppDatabase
  private lateinit var dao: ExperienceDao
  private lateinit var receiver: ReminderActionReceiver

  private val reminder =
      Reminder(
          title = "Morning meds",
          hour = 8,
          minute = 0,
          isEnabled = true,
          substanceName = "Caffeine",
          administrationRoute = "ORAL",
          dose = 100.0,
          units = "mg",
      )

  @Before
  fun setUp() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    dao = db.experienceDao()
    receiver =
        ReminderActionReceiver().apply {
          experienceRepository =
              ExperienceRepository(
                  db = db,
                  experienceDao = dao,
                  reminderDao = db.reminderDao(),
                  webhookDao = db.webhookDao(),
                  ingestionWebhookMessageDao = db.ingestionWebhookMessageDao(),
                  context = context,
              )
          userPreferences =
              io.mockk.mockk {
                io.mockk.every { isLockEnabledFlow } returns kotlinx.coroutines.flow.flowOf(false)
              }
          healthConnectIngestionSync = io.mockk.mockk(relaxed = true)
          ingestionWebhookSender = io.mockk.mockk(relaxed = true)
        }
  }

  @After
  fun tearDown() {
    db.close()
  }

  private suspend fun insertExperience(id: Int, title: String, at: Instant) {
    dao.insert(EntityBuilders.experience(id = id, title = title, creationDate = at, sortDate = at))
    dao.insert(EntityBuilders.ingestion(experienceId = id, time = at, creationDate = at))
  }

  @Test
  fun `take without recent experience does not overwrite the first experience`() = runTest {
    val longAgo = Instant.now().minus(10, ChronoUnit.DAYS)
    insertExperience(id = 1, title = "First trip", at = longAgo)

    receiver.handleTake(reminder)

    assertThat(dao.getExperience(1)?.title).isEqualTo("First trip")
    assertThat(dao.getIngestionsWithCompanionsFlow(1).first()).hasSize(1)
    val created = dao.getExperience(2)
    assertThat(created).isNotNull()
    assertThat(created?.title).isEqualTo("Morning meds")
    assertThat(dao.getIngestionsWithCompanionsFlow(2).first()).hasSize(1)
  }

  @Test
  fun `new experience id is above the global maximum, not just recent ones`() = runTest {
    val now = Instant.now()
    // Higher id but older sort date, so it is outside the two-day lookup window.
    insertExperience(id = 4, title = "Backdated", at = now.minus(30, ChronoUnit.DAYS))
    // Inside the window but too long ago to attach the new ingestion to.
    insertExperience(id = 3, title = "Yesterday", at = now.minus(20, ChronoUnit.HOURS))

    receiver.handleTake(reminder)

    assertThat(dao.getExperience(4)?.title).isEqualTo("Backdated")
    assertThat(dao.getExperience(3)?.title).isEqualTo("Yesterday")
    assertThat(dao.getExperience(5)?.title).isEqualTo("Morning meds")
  }

  @Test
  fun `take attaches to an experience that started recently`() = runTest {
    val now = Instant.now()
    insertExperience(id = 7, title = "Ongoing", at = now.minus(1, ChronoUnit.HOURS))

    receiver.handleTake(reminder)

    val ingestions = dao.getIngestionsWithCompanionsFlow(7).first()
    assertThat(ingestions.map { it.ingestion.notes })
        .containsExactlyInAnyOrder(null, "Logged from reminder")
    assertThat(dao.getExperience(8)).isEqualTo(null)
  }

  @Test
  fun `take attaches to a long experience whose last ingestion is recent`() = runTest {
    val now = Instant.now()
    insertExperience(id = 7, title = "Long", at = now.minus(20, ChronoUnit.HOURS))
    dao.insert(EntityBuilders.ingestion(experienceId = 7, time = now.minus(1, ChronoUnit.HOURS)))

    val logged = receiver.handleTake(reminder)

    assertThat(logged?.experienceId).isEqualTo(7)
  }

  @Test
  fun `two taps on the same notification log one dose`() = runTest {
    val dose = reminder.copy(id = 77)

    listOf(1L, 1L).map { async { receiver.takeOnce(dose, postedAt = it) } }.awaitAll()
    assertThat(dao.getSortedIngestionsFlow().first()).hasSize(1)

    receiver.takeOnce(dose, postedAt = 2L)
    assertThat(dao.getSortedIngestionsFlow().first()).hasSize(2)
  }

  @Test
  fun `a take that failed can be repeated`() = runTest {
    val dose = reminder.copy(id = 78)
    val workingRepository = receiver.experienceRepository
    receiver.experienceRepository =
        io.mockk.mockk {
          io.mockk.coEvery {
            getSortedExperiencesWithIngestionsWithSortDateBetween(any(), any())
          } throws IllegalStateException("disk full")
        }
    assertThat(runCatching { receiver.takeOnce(dose, postedAt = 1L) }.isFailure).isTrue()

    receiver.experienceRepository = workingRepository

    assertThat(receiver.takeOnce(dose, postedAt = 1L)).isNotNull()
  }

  @Test
  fun `take keeps the color the user picked for the substance`() = runTest {
    dao.insert(SubstanceCompanion(substanceName = "Caffeine", color = AdaptiveColor.RED))

    receiver.handleTake(reminder)

    assertThat(dao.getSubstanceCompanion("Caffeine")?.color).isEqualTo(AdaptiveColor.RED)
  }

  @Test
  fun `take sends webhook for saved ingestion`() = runTest {
    receiver.applicationScope = backgroundScope

    receiver.publish(checkNotNull(receiver.handleTake(reminder)))

    io.mockk.coVerify(exactly = 1) {
      receiver.ingestionWebhookSender.send(
          match { it.size == 1 && it.single().substanceName == "Caffeine" && it.single().id > 0 },
          emptyMap(),
      )
    }
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  @Test
  fun `a slow webhook does not hold up the broadcast or get cancelled with it`() = runTest {
    receiver.applicationScope = backgroundScope
    var delivered = false
    io.mockk.coEvery { receiver.ingestionWebhookSender.send(any(), any()) } coAnswers
        {
          delay(60_000)
          delivered = true
        }

    receiver.publish(EntityBuilders.ingestion())

    assertThat(currentTime).isLessThan(10_000L)
    assertThat(delivered).isFalse()
    advanceTimeBy(60_000)
    assertThat(delivered).isTrue()
  }

  @Test
  fun `take when locked does not insert ingestion`() = runTest {
    receiver.userPreferences =
        io.mockk.mockk {
          io.mockk.every { isLockEnabledFlow } returns kotlinx.coroutines.flow.flowOf(true)
        }
    receiver.handleTake(reminder)
    assertThat(dao.getSortedIngestionsFlow().first()).isEmpty()
  }
}
