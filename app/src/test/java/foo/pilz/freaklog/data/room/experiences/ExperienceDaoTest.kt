/*
 * Copyright (c) 2026. Freaklog contributors.
 * This file is part of Freaklog.
 *
 * Freaklog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 */

package foo.pilz.freaklog.data.room.experiences

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.containsOnly
import assertk.assertions.hasSize
import assertk.assertions.isEqualTo
import foo.pilz.freaklog.data.room.AppDatabase
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.testing.EntityBuilders
import java.time.Instant
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class ExperienceDaoTest {

  private lateinit var db: AppDatabase
  private lateinit var dao: ExperienceDao

  @Before
  fun setUp() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    dao = db.experienceDao()
  }

  @After
  fun tearDown() {
    db.close()
  }

  @Test
  fun `getIngestionWithExperiencesFlow includes ingestion when time is exactly equal to fromInstant`() =
      runTest {
        val fromInstant = Instant.parse("2026-05-01T12:00:00Z")
        val toInstant = Instant.parse("2026-05-02T12:00:00Z")

        val expId = dao.insert(EntityBuilders.experience(title = "Boundary Trip")).toInt()
        val exactIngestionId =
            dao.insert(
                    EntityBuilders.ingestion(
                        experienceId = expId,
                        substanceName = "MDMA",
                        time = fromInstant,
                    )
                )
                .toInt()

        val results = dao.getIngestionWithExperiencesFlow(fromInstant, toInstant).first()
        assertThat(results).hasSize(1)
        assertThat(results.first().ingestion.id).isEqualTo(exactIngestionId)
      }

  @Test
  fun `getIngestionWithExperiencesFlow correctly filters boundary conditions`() = runTest {
    val fromInstant = Instant.parse("2026-05-01T12:00:00Z")
    val toInstant = Instant.parse("2026-05-02T12:00:00Z")

    val expId = dao.insert(EntityBuilders.experience(title = "Multi-Ingestion Trip")).toInt()

    // 1 second before window (should be excluded)
    dao.insert(
        EntityBuilders.ingestion(
            experienceId = expId,
            substanceName = "Before",
            time = fromInstant.minusSeconds(1),
        )
    )
    // Exactly at fromInstant (should be included)
    val atFromId =
        dao.insert(
                EntityBuilders.ingestion(
                    experienceId = expId,
                    substanceName = "AtFrom",
                    time = fromInstant,
                )
            )
            .toInt()
    // Mid-window (should be included)
    val midId =
        dao.insert(
                EntityBuilders.ingestion(
                    experienceId = expId,
                    substanceName = "Mid",
                    time = fromInstant.plusSeconds(3600),
                )
            )
            .toInt()
    // Exactly at toInstant (should be excluded by time < toInstant)
    dao.insert(
        EntityBuilders.ingestion(
            experienceId = expId,
            substanceName = "AtTo",
            time = toInstant,
        )
    )
    // After toInstant (should be excluded)
    dao.insert(
        EntityBuilders.ingestion(
            experienceId = expId,
            substanceName = "AfterTo",
            time = toInstant.plusSeconds(60),
        )
    )

    val results = dao.getIngestionWithExperiencesFlow(fromInstant, toInstant).first()
    val resultIds = results.map { it.ingestion.id }
    assertThat(resultIds).containsExactly(atFromId, midId)
  }

  @Test
  fun `getIngestionTimesBetween honors half-open bounds in ascending order`() = runTest {
    val t0 = Instant.parse("2026-06-01T00:00:00Z")
    val t1 = t0.plusSeconds(3600)
    val t2 = t0.plusSeconds(7200)
    val t3 = t0.plusSeconds(10800)
    val expId = dao.insert(EntityBuilders.experience(title = "Window Test")).toInt()
    dao.insertIngestions(
        listOf(
            EntityBuilders.ingestion(experienceId = expId, time = t2),
            EntityBuilders.ingestion(experienceId = expId, time = t0.minusSeconds(1)),
            EntityBuilders.ingestion(experienceId = expId, time = t0),
            EntityBuilders.ingestion(experienceId = expId, time = t3),
            EntityBuilders.ingestion(experienceId = expId, time = t1),
        )
    )

    val times = dao.getIngestionTimesBetween(t0, t3)
    assertThat(times).containsExactly(t0, t1, t2)
  }

  @Test
  fun `Wrapped includes only personal ingestions even within a shared experience`() = runTest {
    val id = dao.insert(EntityBuilders.experience()).toInt()
    dao.insert(EntityBuilders.ingestion(experienceId = id, dose = null))
    dao.insert(EntityBuilders.ingestion(experienceId = id, consumerName = "Guest"))
    assertThat(dao.getWrappedEntries().first())
        .containsExactly(
            WrappedEntry("Caffeine", EntityBuilders.FIXED_INSTANT, id, AdministrationRoute.ORAL)
        )
  }

  @Test
  fun `own widget queries exclude other consumers and honor half-open bounds`() = runTest {
    val t0 = Instant.parse("2026-07-01T00:00:00Z")
    val t1 = t0.plusSeconds(3600)
    val t2 = t0.plusSeconds(7200)
    val expId = dao.insert(EntityBuilders.experience(title = "Shared")).toInt()
    dao.insertIngestions(
        listOf(
            EntityBuilders.ingestion(
                experienceId = expId,
                substanceName = "Mine1",
                time = t0,
                consumerName = null,
            ),
            EntityBuilders.ingestion(
                experienceId = expId,
                substanceName = "Guest",
                time = t1,
                consumerName = "Alex",
            ),
            EntityBuilders.ingestion(
                experienceId = expId,
                substanceName = "Mine2",
                time = t1.plusSeconds(60),
                consumerName = null,
            ),
            EntityBuilders.ingestion(
                experienceId = expId,
                substanceName = "AtEnd",
                time = t2,
                consumerName = null,
            ),
        )
    )

    val times = dao.getOwnIngestionTimesBetween(t0, t2)
    assertThat(times).containsExactly(t0, t1.plusSeconds(60))

    val rows = dao.getOwnIngestionsWithCompanionsAndCustomUnits(t0, t2)
    assertThat(rows.map { it.ingestion.substanceName }).containsOnly("Mine1", "Mine2")
  }
}
