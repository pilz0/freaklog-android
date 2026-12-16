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

import foo.pilz.freaklog.data.room.webhooks.entities.BloodPressureWebhookMessage
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BloodPressureWebhookMessageRepository
@Inject
constructor(private val dao: BloodPressureWebhookMessageDao) {
  suspend fun getByRecord(recordId: String): List<BloodPressureWebhookMessage> =
      dao.getByRecord(recordId)

  suspend fun getByRecordAndWebhook(
      recordId: String,
      webhookId: Int,
  ): BloodPressureWebhookMessage? = dao.getByRecordAndWebhook(recordId, webhookId)

  suspend fun insert(message: BloodPressureWebhookMessage): Long = dao.insert(message)

  suspend fun insertForDestination(message: BloodPressureWebhookMessage, url: String): Long? =
      dao.insertForDestination(message, url)

  suspend fun isCurrentDestination(message: BloodPressureWebhookMessage, url: String): Boolean =
      dao.isCurrentDestination(message.id, message.messageId, url)

  suspend fun delete(message: BloodPressureWebhookMessage) = dao.delete(message)

  suspend fun deleteByRecord(recordId: String) = dao.deleteByRecord(recordId)

  suspend fun deleteAll() = dao.deleteAll()
}
