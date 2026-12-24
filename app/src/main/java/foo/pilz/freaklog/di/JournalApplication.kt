/*
 * Copyright (c) 2022. Isaak Hanimann.
 * This file is part of PsychonautWiki Journal.
 *
 * PsychonautWiki Journal is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 *
 * PsychonautWiki Journal is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with PsychonautWiki Journal.  If not, see https://www.gnu.org/licenses/gpl-3.0.en.html.
 */

package foo.pilz.freaklog.di

import android.app.Application
import android.database.ContentObserver
import android.util.Log
import dagger.hilt.android.HiltAndroidApp
import foo.pilz.freaklog.data.anodyne.AnodyneInstance
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceProfiles
import foo.pilz.freaklog.data.room.webhooks.WebhookSeeder
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.provider.JournalContract
import foo.pilz.freaklog.ui.recolorJournalWidgets
import foo.pilz.freaklog.ui.refreshJournalWidgets
import foo.pilz.freaklog.ui.tabs.journal.experience.notification.TimelineNotificationChannel
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.theme.AccentColor
import foo.pilz.freaklog.ui.widgetThemeFlow
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

@HiltAndroidApp
class JournalApplication : Application() {

  @Inject lateinit var webhookSeeder: WebhookSeeder

  // Injected only so it is created at startup: it loads custom substance profiles
  // into memory before the first screen asks for them synchronously.
  @Inject lateinit var customSubstanceProfiles: CustomSubstanceProfiles

  @Inject lateinit var substanceRepository: SubstanceRepository

  @Inject @ApplicationScope lateinit var applicationScope: CoroutineScope

  @Inject lateinit var userPreferences: UserPreferences

  private val widgetRefreshTriggers =
      MutableSharedFlow<Unit>(
          extraBufferCapacity = 1,
          onBufferOverflow = BufferOverflow.DROP_OLDEST,
      )

  override fun onCreate() {
    super.onCreate()
    TimelineNotificationChannel.create(this)
    registerWidgetRefreshObserver()
    applicationScope.launch(Dispatchers.IO) { substanceRepository.preload() }
    applicationScope.launch {
      userPreferences.anodyneBaseUrlFlow.collect { AnodyneInstance.baseUrl = it }
    }
    applicationScope.launch { userPreferences.accentColorFlow.collect { AccentColor.argb = it } }
    applicationScope.launch(Dispatchers.IO) {
      userPreferences.widgetThemeFlow.drop(1).collect {
        recolorJournalWidgets(this@JournalApplication)
        widgetRefreshTriggers.tryEmit(Unit)
      }
    }
    applicationScope.launch(Dispatchers.IO) {
      // Migrate the legacy single-webhook configuration into the new
      // multi-webhook tables on first launch after upgrade. Idempotent.
      // Wrap in try/catch so a failed migration cannot crash app startup.
      try {
        webhookSeeder.seedIfNeeded()
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        Log.e("JournalApplication", "Webhook seeding failed", e)
      }
    }
  }

  private fun registerWidgetRefreshObserver() {
    applicationScope.launch(Dispatchers.IO) {
      widgetRefreshTriggers.collectLatest {
        delay(WIDGET_REFRESH_DEBOUNCE_MS)
        refreshJournalWidgets(this@JournalApplication)
      }
    }
    val observer =
        object : ContentObserver(null) {
          override fun onChange(selfChange: Boolean) {
            widgetRefreshTriggers.tryEmit(Unit)
          }
        }
    contentResolver.registerContentObserver(
        JournalContract.ingestionChangesUri(this),
        true,
        observer,
    )
  }

  companion object {
    private const val WIDGET_REFRESH_DEBOUNCE_MS = 500L
  }
}
