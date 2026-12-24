/*
 * Copyright (c) 2026. Freaklog contributors.
 * This file is part of Freaklog (a fork of PsychonautWiki Journal).
 *
 * Freaklog is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 */

package foo.pilz.freaklog.ui.tabs.settings

import androidx.annotation.Keep
import kotlinx.serialization.Serializable

/**
 * The submenus of the settings tab, in menu order. [directLink] skips the submenu for a category
 * that is a single screen already. [group] splits the menu into cards.
 */
@Keep // enums used as navigation args lose their metadata in minified builds (see
// AdministrationRoute)
@Serializable
enum class SettingsCategory(
    val title: String,
    val group: Int,
    val directLink: SettingsLink? = null,
) {
  JOURNAL("Journal", 0),
  DOSING("Dosing & safety", 0),
  SUBSTANCES("Substances & units", 0),
  APPEARANCE("Appearance", 1),
  NOTIFICATIONS("Notifications", 1),
  INTEGRATIONS("Integrations", 1),
  AI_ASSISTANT("AI assistant", 1, SettingsLink.AI_ASSISTANT),
  FUN("Fun", 2),
  PRIVACY("Privacy & data", 2),
  ABOUT("About", 2),
}

/** Screens of their own reachable from settings. The nav graph maps each to its route. */
enum class SettingsLink {
  CUSTOM_SUBSTANCES,
  CUSTOM_UNITS,
  SUBSTANCE_GROUPS,
  INTAKE_LIMITS,
  INTERACTIONS,
  SUBSTANCE_COLORS,
  REMINDERS,
  WEBHOOKS,
  ANODYNE,
  HEALTH,
  FREAKQUERY,
  AI_ASSISTANT,
  ACHIEVEMENTS,
  WRAPPED,
  EXPORT_BACKUP,
  FAQ,
}

/**
 * One searchable setting. Tapping a result opens [link] when it has one, otherwise the submenu of
 * [category] that holds the setting.
 */
data class SettingsSearchEntry(
    val label: String,
    val category: SettingsCategory,
    val link: SettingsLink? = null,
    val keywords: String = "",
)

private typealias C = SettingsCategory

private typealias L = SettingsLink

/** Every setting, in menu order. Keep in step with the rows of [SettingsCategoryContent]. */
val settingsSearchIndex: List<SettingsSearchEntry> =
    listOf(
        SettingsSearchEntry("Hide timeline", C.JOURNAL, keywords = "graph curve experience"),
        SettingsSearchEntry("Hide dosage dots", C.JOURNAL, keywords = "ingestion row strength"),
        SettingsSearchEntry(
            "Independent substance heights",
            C.JOURNAL,
            keywords = "timeline scale height",
        ),
        SettingsSearchEntry(
            "Show redose recommendation",
            C.DOSING,
            keywords = "redose formula onset comeup peak",
        ),
        SettingsSearchEntry(
            "Use intranasal for rectal",
            C.DOSING,
            keywords = "route insufflated nasal",
        ),
        SettingsSearchEntry("Intake limits", C.DOSING, L.INTAKE_LIMITS, "cap maximum warning"),
        SettingsSearchEntry(
            "Interaction settings",
            C.DOSING,
            L.INTERACTIONS,
            "combinations combos dangerous",
        ),
        SettingsSearchEntry("Custom substances", C.SUBSTANCES, L.CUSTOM_SUBSTANCES, "own drug"),
        SettingsSearchEntry("Custom units", C.SUBSTANCES, L.CUSTOM_UNITS, "tab pill dose unit"),
        SettingsSearchEntry(
            "Substance groups",
            C.SUBSTANCES,
            L.SUBSTANCE_GROUPS,
            "preset stack combo",
        ),
        SettingsSearchEntry("Theme", C.APPEARANCE, keywords = "dark light mode night white"),
        SettingsSearchEntry(
            "Accent color",
            C.APPEARANCE,
            keywords = "colour theme material you dynamic custom",
        ),
        SettingsSearchEntry("Substance colors", C.APPEARANCE, L.SUBSTANCE_COLORS, "colour theme"),
        SettingsSearchEntry(
            "Visible tabs",
            C.APPEARANCE,
            keywords = "hide stats drugs safer use bottom navigation",
        ),
        SettingsSearchEntry("App icon", C.APPEARANCE, keywords = "launcher"),
        SettingsSearchEntry("Haptic feedback", C.APPEARANCE, keywords = "vibration vibrate"),
        SettingsSearchEntry("Reminders", C.NOTIFICATIONS, L.REMINDERS, "alarm schedule"),
        SettingsSearchEntry(
            "Live notification on new ingestion",
            C.NOTIFICATIONS,
            keywords = "timeline notification",
        ),
        SettingsSearchEntry("Webhooks", C.INTEGRATIONS, L.WEBHOOKS, "discord"),
        SettingsSearchEntry("AnodyneWiki", C.INTEGRATIONS, L.ANODYNE, "wiki instance username"),
        SettingsSearchEntry(
            "Health & vitals",
            C.INTEGRATIONS,
            L.HEALTH,
            "health connect heart rate blood pressure sleep fhir patient name date of birth",
        ),
        SettingsSearchEntry("FreakQuery shell", C.INTEGRATIONS, L.FREAKQUERY, "query console"),
        SettingsSearchEntry(
            "AI assistant",
            C.AI_ASSISTANT,
            L.AI_ASSISTANT,
            "chatbot openai anthropic gemini ollama provider model api key",
        ),
        SettingsSearchEntry("Ultra fun mode", C.FUN, keywords = "skin teams outlook excel"),
        SettingsSearchEntry("Freaklog Wrapped", C.FUN, keywords = "year review annual"),
        SettingsSearchEntry("Achievements", C.FUN, L.ACHIEVEMENTS, "trophies"),
        SettingsSearchEntry(
            "Lock journal",
            C.PRIVACY,
            keywords = "app lock biometric fingerprint pin",
        ),
        SettingsSearchEntry(
            "Journal access for other apps",
            C.PRIVACY,
            keywords = "provider clients permission",
        ),
        SettingsSearchEntry(
            "Export, import & backup",
            C.PRIVACY,
            L.EXPORT_BACKUP,
            "restore json encryption report doctor therapist pdf",
        ),
        SettingsSearchEntry("Delete everything", C.PRIVACY, keywords = "reset wipe erase"),
        SettingsSearchEntry("FAQ", C.ABOUT, L.FAQ, "help questions"),
        SettingsSearchEntry("Source code", C.ABOUT, keywords = "repository license version"),
        SettingsSearchEntry(
            "Original repository (archived)",
            C.ABOUT,
            keywords = "attribution credits codeberg psychonautwiki",
        ),
    )

/**
 * Entries whose label, category title or keywords contain every word of [query], ignoring case.
 * Label matches rank first. A blank query matches nothing.
 */
private val WHITESPACE_REGEX = Regex("\\s+")

fun searchSettings(
    query: String,
    index: List<SettingsSearchEntry> = settingsSearchIndex,
): List<SettingsSearchEntry> {
  val words =
      query.lowercase(java.util.Locale.ROOT).split(WHITESPACE_REGEX).filter { it.isNotBlank() }
  if (words.isEmpty()) return emptyList()
  return index
      .filter { entry ->
        val haystack =
            "${entry.label} ${entry.category.title} ${entry.keywords}"
                .lowercase(java.util.Locale.ROOT)
        words.all { it in haystack }
      }
      .sortedBy { entry ->
        if (words.all { it in entry.label.lowercase(java.util.Locale.ROOT) }) 0 else 1
      }
}
