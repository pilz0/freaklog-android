/*
 * Copyright (c) 2026. Freaklog contributors.
 * This file is part of Freaklog.
 *
 * Freaklog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 */

package foo.pilz.freaklog.data.room.webhooks.entities

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.time.Instant

/**
 * Link table tracking which Discord message-id was returned for each (Health Connect blood pressure
 * record, webhook) pair. Lets us edit and delete the message later.
 */
@Entity(
    tableName = "blood_pressure_webhook_message",
    foreignKeys =
        [
            ForeignKey(
                entity = Webhook::class,
                parentColumns = ["id"],
                childColumns = ["webhookId"],
                onDelete = ForeignKey.CASCADE,
            ),
        ],
    indices =
        [
            Index(value = ["recordId", "webhookId"], unique = true),
            Index(value = ["webhookId"]),
        ],
)
data class BloodPressureWebhookMessage(
    @PrimaryKey(autoGenerate = true) val id: Int = 0,
    /** Health Connect `Metadata.id` of the blood pressure record. */
    val recordId: String,
    val webhookId: Int,
    /** Discord message id returned from the POST. */
    val messageId: String,
    val sentAt: Instant = Instant.now(),
)
