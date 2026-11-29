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

import foo.pilz.freaklog.data.room.webhooks.entities.TimedNoteWebhookMessage
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TimedNoteWebhookMessageRepository
@Inject
constructor(private val dao: TimedNoteWebhookMessageDao) {
  suspend fun getByTimedNote(timedNoteId: Int): List<TimedNoteWebhookMessage> =
      dao.getByTimedNote(timedNoteId)

  suspend fun getByExperience(experienceId: Int): List<TimedNoteWebhookMessage> =
      dao.getByExperience(experienceId)

  suspend fun getByTimedNoteAndWebhook(
      timedNoteId: Int,
      webhookId: Int,
  ): TimedNoteWebhookMessage? = dao.getByTimedNoteAndWebhook(timedNoteId, webhookId)

  suspend fun insert(message: TimedNoteWebhookMessage): Long = dao.insert(message)

  suspend fun insertForDestination(message: TimedNoteWebhookMessage, url: String): Long? =
      dao.insertForDestination(message, url)

  suspend fun isCurrentDestination(message: TimedNoteWebhookMessage, url: String): Boolean =
      dao.isCurrentDestination(message.id, message.messageId, url)

  suspend fun delete(message: TimedNoteWebhookMessage) = dao.delete(message)

  suspend fun deleteByTimedNote(timedNoteId: Int) = dao.deleteByTimedNote(timedNoteId)

  suspend fun deleteAll() = dao.deleteAll()
}
