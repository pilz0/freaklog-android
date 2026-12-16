package foo.pilz.freaklog.data.room.webhooks

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import foo.pilz.freaklog.data.room.AppDatabase
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.entities.TimedNote
import foo.pilz.freaklog.data.room.webhooks.entities.BloodPressureWebhookMessage
import foo.pilz.freaklog.data.room.webhooks.entities.IngestionWebhookMessage
import foo.pilz.freaklog.data.room.webhooks.entities.TimedNoteWebhookMessage
import foo.pilz.freaklog.data.room.webhooks.entities.Webhook
import foo.pilz.freaklog.testing.EntityBuilders
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
class WebhookDestinationTest {
  @Test
  fun changingDestinationUnlinksMessageIdsButEditingLabelKeepsThem() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    try {
      val experience = db.experienceDao().insert(EntityBuilders.experience()).toInt()
      val ingestion =
          db.experienceDao().insert(EntityBuilders.ingestion(experienceId = experience)).toInt()
      val timedNote =
          db.experienceDao()
              .insert(
                  TimedNote(
                      time = EntityBuilders.FIXED_INSTANT,
                      note = "note",
                      color = AdaptiveColor.BLUE,
                      experienceId = experience,
                      isPartOfTimeline = true,
                  )
              )
              .toInt()
      val dao = db.webhookDao()
      val first = Webhook(name = "first", url = "https://example.com/webhooks/1/old")
      val id = dao.insert(first).toInt()
      val saved = first.copy(id = id)
      val links = db.ingestionWebhookMessageDao()
      val noteLinks = db.timedNoteWebhookMessageDao()
      links.insert(
          IngestionWebhookMessage(
              ingestionId = ingestion,
              webhookId = id,
              messageId = "private-message",
          )
      )
      noteLinks.insert(
          TimedNoteWebhookMessage(
              timedNoteId = timedNote,
              webhookId = id,
              messageId = "private-note-message",
          )
      )
      dao.update(saved.copy(name = "new label"))
      assertEquals(1, links.getByIngestion(ingestion).size)
      assertEquals(1, noteLinks.getByTimedNote(timedNote).size)
      val captured = links.getByIngestion(ingestion).single()
      val capturedNote = noteLinks.getByTimedNote(timedNote).single()
      dao.update(saved.copy(url = "https://example.com/webhooks/2/new"))
      assertTrue(links.getByIngestion(ingestion).isEmpty())
      assertTrue(noteLinks.getByTimedNote(timedNote).isEmpty())
      assertFalse(links.isCurrentDestination(captured.id, captured.messageId, saved.url))
      assertFalse(
          noteLinks.isCurrentDestination(capturedNote.id, capturedNote.messageId, saved.url)
      )
      assertNull(links.insertForDestination(captured.copy(id = 0), saved.url))
      assertNull(noteLinks.insertForDestination(capturedNote.copy(id = 0), saved.url))
      links.insert(
          IngestionWebhookMessage(
              ingestionId = ingestion,
              webhookId = id,
              messageId = "second-message",
          )
      )
      noteLinks.insert(
          TimedNoteWebhookMessage(
              timedNoteId = timedNote,
              webhookId = id,
              messageId = "second-note-message",
          )
      )
      dao.upsert(saved)
      assertTrue(links.getByIngestion(ingestion).isEmpty())
      assertTrue(noteLinks.getByTimedNote(timedNote).isEmpty())
    } finally {
      db.close()
    }
  }

  @Test
  fun changingDestinationUnlinksBloodPressureMessageIdsButEditingLabelKeepsThem() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db =
        Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    try {
      val dao = db.webhookDao()
      val first = Webhook(name = "first", url = "https://example.com/webhooks/1/old")
      val id = dao.insert(first).toInt()
      val saved = first.copy(id = id)
      val bpLinks = db.bloodPressureWebhookMessageDao()
      bpLinks.insert(
          BloodPressureWebhookMessage(
              recordId = "bp-record-1",
              webhookId = id,
              messageId = "private-bp-message",
          )
      )
      dao.update(saved.copy(name = "new label"))
      assertEquals(1, bpLinks.getByRecord("bp-record-1").size)
      val capturedBp = bpLinks.getByRecord("bp-record-1").single()
      dao.update(saved.copy(url = "https://example.com/webhooks/2/new"))
      assertTrue(bpLinks.getByRecord("bp-record-1").isEmpty())
      assertFalse(bpLinks.isCurrentDestination(capturedBp.id, capturedBp.messageId, saved.url))
      assertNull(bpLinks.insertForDestination(capturedBp.copy(id = 0), saved.url))
      bpLinks.insert(
          BloodPressureWebhookMessage(
              recordId = "bp-record-1",
              webhookId = id,
              messageId = "second-bp-message",
          )
      )
      dao.upsert(saved)
      assertTrue(bpLinks.getByRecord("bp-record-1").isEmpty())
    } finally {
      db.close()
    }
  }
}
