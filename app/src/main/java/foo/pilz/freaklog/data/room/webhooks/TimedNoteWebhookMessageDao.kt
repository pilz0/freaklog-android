/*
 * Copyright (c) 2026. Freaklog contributors.
 * This file is part of Freaklog.
 *
 * Freaklog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 */

package foo.pilz.freaklog.data.room.webhooks

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import foo.pilz.freaklog.data.room.webhooks.entities.TimedNoteWebhookMessage

@Dao
interface TimedNoteWebhookMessageDao {

  @Query("SELECT * FROM timed_note_webhook_message WHERE timedNoteId = :timedNoteId")
  suspend fun getByTimedNote(timedNoteId: Int): List<TimedNoteWebhookMessage>

  @Query(
      "SELECT m.* FROM timed_note_webhook_message m " +
          "JOIN TimedNote n ON n.id = m.timedNoteId WHERE n.experienceId = :experienceId"
  )
  suspend fun getByExperience(experienceId: Int): List<TimedNoteWebhookMessage>

  @Query(
      "SELECT * FROM timed_note_webhook_message " +
          "WHERE timedNoteId = :timedNoteId AND webhookId = :webhookId LIMIT 1"
  )
  suspend fun getByTimedNoteAndWebhook(
      timedNoteId: Int,
      webhookId: Int,
  ): TimedNoteWebhookMessage?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insert(message: TimedNoteWebhookMessage): Long

  @Query("SELECT url FROM webhook WHERE id = :webhookId")
  suspend fun destination(webhookId: Int): String?

  @Transaction
  suspend fun insertForDestination(message: TimedNoteWebhookMessage, url: String): Long? =
      if (destination(message.webhookId) == url) insert(message) else null

  @Query(
      "SELECT COUNT(*) FROM timed_note_webhook_message m JOIN webhook w ON w.id = m.webhookId " +
          "WHERE m.id = :id AND m.messageId = :messageId AND w.url = :url"
  )
  suspend fun isCurrentDestination(id: Int, messageId: String, url: String): Boolean

  @Delete suspend fun delete(message: TimedNoteWebhookMessage)

  @Query("DELETE FROM timed_note_webhook_message WHERE timedNoteId = :timedNoteId")
  suspend fun deleteByTimedNote(timedNoteId: Int)

  @Query("DELETE FROM timed_note_webhook_message") suspend fun deleteAll()
}
