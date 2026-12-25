/*
 * Copyright (c) 2026. Freaklog contributors.
 * This file is part of Freaklog.
 *
 * Freaklog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 */

package foo.pilz.freaklog.ui.tabs.settings.webhooks

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.navigation.toRoute
import dagger.hilt.android.lifecycle.HiltViewModel
import foo.pilz.freaklog.data.room.webhooks.WebhookRepository
import foo.pilz.freaklog.data.room.webhooks.entities.Webhook
import foo.pilz.freaklog.ui.main.navigation.graphs.WebhookEditorRoute
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import javax.inject.Inject
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@HiltViewModel
class WebhookEditorViewModel
@Inject
constructor(
    private val webhookRepository: WebhookRepository,
    private val userPreferences: UserPreferences,
    state: SavedStateHandle,
) : ViewModel() {

  /** Webhook id being edited, or null when creating a new one. */
  val webhookId: Int? = state.toRoute<WebhookEditorRoute>().webhookId.takeIf { it >= 0 }

  var name by mutableStateOf("")
  var url by mutableStateOf("")
  var displayName by mutableStateOf("")
  var template by mutableStateOf("")
  var sendTimedNotes by mutableStateOf(true)
  var timedNoteTemplate by mutableStateOf("")
  var sendBloodPressure by mutableStateOf(false)
  var bloodPressureTemplate by mutableStateOf("")
  var isHyperlinked by mutableStateOf(true)
  var isEnabled by mutableStateOf(true)
  var useFreakQuery by mutableStateOf(true)
  var freakQuerySeparator by mutableStateOf(", ")
  var sortOrder: Int = 0

  /**
   * Guard so [save] cannot persist the in-memory defaults for [useFreakQuery] /
   * [freakQuerySeparator] before the async load in [init] finishes.
   */
  private var isPrefsLoaded by mutableStateOf(false)

  val isExisting: Boolean
    get() = webhookId != null

  init {
    viewModelScope.launch {
      try {
        useFreakQuery = userPreferences.webhookUseFreakQueryFlow.first()
        freakQuerySeparator = userPreferences.webhookFreakQuerySeparatorFlow.first()

        val id = webhookId ?: return@launch
        val existing = webhookRepository.getById(id) ?: return@launch
        name = existing.name
        url = existing.url
        displayName = existing.displayName
        template = existing.template
        sendTimedNotes = existing.sendTimedNotes
        timedNoteTemplate = existing.timedNoteTemplate
        sendBloodPressure = existing.sendBloodPressure
        bloodPressureTemplate = existing.bloodPressureTemplate
        isHyperlinked = existing.isHyperlinked
        isEnabled = existing.isEnabled
        sortOrder = existing.sortOrder
      } finally {
        isPrefsLoaded = true
      }
    }
  }

  val canSave: Boolean
    get() =
        foo.pilz.freaklog.data.webhook.isSecureWebhookUrl(url) && name.isNotBlank() && isPrefsLoaded

  private var isSaving = false

  fun save(onDone: () -> Unit) {
    if (!isPrefsLoaded || isSaving) return
    isSaving = true
    viewModelScope.launch {
      val webhook =
          Webhook(
              id = webhookId ?: 0,
              name = name.trim(),
              url = url.trim(),
              displayName = displayName.trim(),
              template = template,
              isHyperlinked = isHyperlinked,
              isEnabled = isEnabled,
              sortOrder = sortOrder,
              sendTimedNotes = sendTimedNotes,
              timedNoteTemplate = timedNoteTemplate,
              sendBloodPressure = sendBloodPressure,
              bloodPressureTemplate = bloodPressureTemplate,
          )
      webhookRepository.upsert(webhook)
      userPreferences.saveWebhookUseFreakQuery(useFreakQuery)
      userPreferences.saveWebhookFreakQuerySeparator(freakQuerySeparator)
      onDone()
    }
  }
}
