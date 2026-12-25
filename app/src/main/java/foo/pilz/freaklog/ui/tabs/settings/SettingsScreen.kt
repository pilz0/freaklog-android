/*
 * Copyright (c) 2022-2023. Isaak Hanimann.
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

package foo.pilz.freaklog.ui.tabs.settings

import android.app.UiModeManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.Celebration
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DeleteForever
import androidx.compose.material.icons.outlined.EmojiEvents
import androidx.compose.material.icons.outlined.HealthAndSafety
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Medication
import androidx.compose.material.icons.outlined.MonitorHeart
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.QuestionAnswer
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Timeline
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Webhook
import androidx.compose.material.icons.outlined.Workspaces
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberSliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import foo.pilz.freaklog.ui.VERSION_NAME
import foo.pilz.freaklog.ui.components.EmptyScreenDisclaimer
import foo.pilz.freaklog.ui.components.NavigateBackButton
import foo.pilz.freaklog.ui.components.SegmentedListGroup
import foo.pilz.freaklog.ui.components.SegmentedNavigationItem
import foo.pilz.freaklog.ui.tabs.journal.experience.components.CardWithTitle
import foo.pilz.freaklog.ui.tabs.settings.appicon.AppIcon
import foo.pilz.freaklog.ui.tabs.settings.appicon.AppIconDialog
import foo.pilz.freaklog.ui.tabs.settings.funny.FunnyConfig
import foo.pilz.freaklog.ui.tabs.settings.lock.BiometricAvailability
import foo.pilz.freaklog.ui.tabs.settings.lock.LockTimeOption
import foo.pilz.freaklog.ui.theme.LocalSpacing
import foo.pilz.freaklog.ui.theme.SearchBar
import foo.pilz.freaklog.ui.theme.horizontalPadding
import foo.pilz.freaklog.ui.utils.HapticType
import foo.pilz.freaklog.ui.utils.rememberHaptic
import java.util.Locale
import kotlinx.coroutines.launch

@Preview
@Composable
fun SettingsMenuPreview() {
  SettingsMenu(
      openCategory = {},
      open = {},
      aiAssistantEnabled = false,
      isLockEnabled = true,
      isUltraFunModeEnabled = false,
  )
}

@Preview
@Composable
fun SettingsCategoryPreview() {
  SettingsCategoryScreen(
      category = SettingsCategory.DOSING,
      open = {},
      deleteEverything = {},
      snackbarHostState = remember { SnackbarHostState() },
      areDosageDotsHidden = false,
      saveDosageDotsAreHidden = {},
      isTimelineHidden = false,
      saveIsTimelineHidden = {},
      areSubstanceHeightsIndependent = false,
      saveAreSubstanceHeightsIndependent = {},
      activateSafer = true,
      saveActivateSafer = {},
      isRedoseShown = true,
      saveRedoseShown = {},
      redoseOnsetFraction = 1.0f,
      redoseComeupFraction = 1.0f,
      redosePeakFraction = 0.5f,
      saveRedoseFractions = { _, _, _ -> },
      isHapticFeedbackEnabled = true,
      isStatsHidden = false,
      saveIsStatsHidden = {},
      isDrugsHidden = false,
      saveIsDrugsHidden = {},
      saveHapticFeedbackEnabled = {},
      isLockEnabled = false,
      saveLockEnabled = {},
      lockTimeOption = LockTimeOption.IMMEDIATELY,
      saveLockTimeOption = {},
      biometricAvailability = BiometricAvailability.AVAILABLE,
  )
}

/** The settings tab: a searchable menu of [SettingsCategory] submenus. */
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel(),
    openCategory: (SettingsCategory) -> Unit,
    open: (SettingsLink) -> Unit,
) {
  SettingsMenu(
      openCategory = openCategory,
      open = open,
      aiAssistantEnabled = viewModel.aiAssistantEnabledFlow.collectAsStateWithLifecycle().value,
      isLockEnabled = viewModel.isLockEnabledFlow.collectAsStateWithLifecycle().value,
      isUltraFunModeEnabled =
          viewModel.funnyConfigFlow.collectAsStateWithLifecycle().value.isUltraFunModeEnabled,
  )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsMenu(
    openCategory: (SettingsCategory) -> Unit,
    open: (SettingsLink) -> Unit,
    aiAssistantEnabled: Boolean,
    isLockEnabled: Boolean,
    isUltraFunModeEnabled: Boolean,
) {
  val performHaptic = rememberHaptic()
  val spacing = LocalSpacing.current
  var query by rememberSaveable { mutableStateOf("") }
  // Back clears a search before it leaves the tab.
  BackHandler(enabled = query.isNotEmpty()) { query = "" }

  Scaffold(
      topBar = {
        TopAppBar(
            title = { Text("Settings", style = MaterialTheme.typography.titleLargeEmphasized) }
        )
      }
  ) { padding ->
    Column(
        modifier = Modifier.padding(padding).fillMaxSize().verticalScroll(rememberScrollState())
    ) {
      SearchBar(
          searchText = query,
          onChangeSearchText = { query = it },
          placeholder = "Search settings",
      )
      Column(
          modifier = Modifier.padding(horizontal = spacing.screenHorizontal),
          verticalArrangement = Arrangement.spacedBy(spacing.md),
      ) {
        SettingsMenuListContent(
            query = query,
            aiAssistantEnabled = aiAssistantEnabled,
            isLockEnabled = isLockEnabled,
            isUltraFunModeEnabled = isUltraFunModeEnabled,
            openCategory = { category ->
              performHaptic(HapticType.CLICK)
              category.directLink?.let(open) ?: openCategory(category)
            },
            openEntry = { entry ->
              performHaptic(HapticType.CLICK)
              entry.link?.let(open) ?: openCategory(entry.category)
            },
        )
        Spacer(modifier = Modifier.padding(bottom = spacing.md))
      }
    }
  }
}

@Composable
private fun SettingsMenuListContent(
    query: String,
    aiAssistantEnabled: Boolean,
    isLockEnabled: Boolean,
    isUltraFunModeEnabled: Boolean,
    openCategory: (SettingsCategory) -> Unit,
    openEntry: (SettingsSearchEntry) -> Unit,
) {
  if (query.isBlank()) {
    SettingsCategory.entries
        .groupBy { it.group }
        .values
        .forEach { categories ->
          SegmentedListGroup {
            categories.forEach { category ->
              item { shapes ->
                SegmentedNavigationItem(
                    shapes = shapes,
                    icon = category.icon,
                    text = category.title,
                    subtitle =
                        category.summary(
                            aiAssistantEnabled,
                            isLockEnabled,
                            isUltraFunModeEnabled,
                        ),
                    tint = MaterialTheme.colorScheme.primary,
                    onClick = { openCategory(category) },
                )
              }
            }
          }
        }
  } else {
    val results = searchSettings(query)
    if (results.isEmpty()) {
      EmptyScreenDisclaimer(
          title = "No settings found",
          description = "Try another word, like \"backup\", \"lock\" or \"discord\".",
          icon = Icons.Outlined.SearchOff,
      )
    } else {
      SegmentedListGroup {
        results.forEach { entry ->
          item { shapes ->
            SegmentedNavigationItem(
                shapes = shapes,
                icon = entry.category.icon,
                text = entry.label,
                subtitle = entry.category.title,
                tint = MaterialTheme.colorScheme.primary,
                onClick = { openEntry(entry) },
            )
          }
        }
      }
    }
  }
}

private val SettingsCategory.icon: ImageVector
  get() =
      when (this) {
        SettingsCategory.JOURNAL -> Icons.Outlined.Timeline
        SettingsCategory.DOSING -> Icons.Outlined.HealthAndSafety
        SettingsCategory.SUBSTANCES -> Icons.Outlined.Science
        SettingsCategory.APPEARANCE -> Icons.Outlined.Palette
        SettingsCategory.NOTIFICATIONS -> Icons.Outlined.Notifications
        SettingsCategory.INTEGRATIONS -> Icons.Outlined.Hub
        SettingsCategory.AI_ASSISTANT -> Icons.Outlined.SmartToy
        SettingsCategory.FUN -> Icons.Outlined.Celebration
        SettingsCategory.PRIVACY -> Icons.Outlined.Lock
        SettingsCategory.ABOUT -> Icons.Outlined.Info
      }

/** What the submenu holds, led by the state that matters most where there is one. */
private fun SettingsCategory.summary(
    aiAssistantEnabled: Boolean,
    isLockEnabled: Boolean,
    isUltraFunModeEnabled: Boolean,
): String =
    when (this) {
      SettingsCategory.JOURNAL -> "Timeline, dosage dots, substance heights"
      SettingsCategory.DOSING -> "Redose recommendations, intake limits, interactions"
      SettingsCategory.SUBSTANCES -> "Custom substances, custom units, substance groups"
      SettingsCategory.APPEARANCE ->
          "Theme, accent color, substance colors, visible tabs, app icon, haptics"
      SettingsCategory.NOTIFICATIONS -> "Reminders, live notification"
      SettingsCategory.INTEGRATIONS -> "Webhooks, AnodyneWiki, Health Connect, FreakQuery"
      SettingsCategory.AI_ASSISTANT ->
          (if (aiAssistantEnabled) "On" else "Off") + " · providers, models and tools"
      SettingsCategory.FUN ->
          if (isUltraFunModeEnabled) "Ultra fun mode on · Wrapped, achievements"
          else "Ultra fun mode, achievements"
      SettingsCategory.PRIVACY ->
          (if (isLockEnabled) "App lock on" else "App lock off") + " · journal access, backup"
      SettingsCategory.ABOUT -> "Version $VERSION_NAME · FAQ, source code"
    }

/** An untitled card of full-width rows. */
@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
  val spacing = LocalSpacing.current
  Surface(
      modifier = Modifier.fillMaxWidth().padding(vertical = spacing.xs),
      shape = MaterialTheme.shapes.large,
      color = MaterialTheme.colorScheme.surfaceContainer,
  ) {
    Column(modifier = Modifier.padding(vertical = spacing.xs), content = content)
  }
}

/** One submenu of the settings tab. */
@Composable
fun SettingsCategoryScreen(
    category: SettingsCategory,
    open: (SettingsLink) -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
  SettingsCategoryScreen(
      category = category,
      open = open,
      deleteEverything = viewModel::deleteEverything,
      snackbarHostState = viewModel.snackbarHostState,
      areDosageDotsHidden = viewModel.areDosageDotsHiddenFlow.collectAsStateWithLifecycle().value,
      saveDosageDotsAreHidden = viewModel::saveDosageDotsAreHidden,
      isTimelineHidden = viewModel.isTimelineHiddenFlow.collectAsStateWithLifecycle().value,
      saveIsTimelineHidden = viewModel::saveIsTimelineHidden,
      timelineNotificationAutoStart =
          viewModel.isTimelineNotificationAutoStartFlow.collectAsStateWithLifecycle().value,
      saveTimelineNotificationAutoStart = viewModel::saveTimelineNotificationAutoStart,
      isUltraFunModeEnabled =
          viewModel.funnyConfigFlow.collectAsStateWithLifecycle().value.isUltraFunModeEnabled,
      saveUltraFunModeEnabled = {
        viewModel.saveFunnyConfig(FunnyConfig(enableFunny = it, teamsSkin = it))
      },
      areSubstanceHeightsIndependent =
          viewModel.areSubstanceHeightsIndependentFlow.collectAsStateWithLifecycle().value,
      saveAreSubstanceHeightsIndependent = viewModel::saveAreSubstanceHeightsIndependent,
      isStatsHidden = viewModel.isStatsHiddenFlow.collectAsStateWithLifecycle().value,
      saveIsStatsHidden = viewModel::saveIsStatsHidden,
      isDrugsHidden = viewModel.isDrugsHiddenFlow.collectAsStateWithLifecycle().value,
      saveIsDrugsHidden = viewModel::saveIsDrugsHidden,
      activateSafer = viewModel.activateSaferFlow.collectAsStateWithLifecycle().value,
      saveActivateSafer = viewModel::saveActivateSafer,
      isRedoseShown = viewModel.isRedoseShownFlow.collectAsStateWithLifecycle().value,
      saveRedoseShown = viewModel::saveRedoseShown,
      redoseOnsetFraction = viewModel.redoseOnsetFractionFlow.collectAsStateWithLifecycle().value,
      redoseComeupFraction = viewModel.redoseComeupFractionFlow.collectAsStateWithLifecycle().value,
      redosePeakFraction = viewModel.redosePeakFractionFlow.collectAsStateWithLifecycle().value,
      saveRedoseFractions = viewModel::saveRedoseFractions,
      isHapticFeedbackEnabled =
          viewModel.isHapticFeedbackEnabledFlow.collectAsStateWithLifecycle().value,
      saveHapticFeedbackEnabled = viewModel::saveHapticFeedbackEnabled,
      useIntranasalForRectal =
          viewModel.useIntranasalForRectalFlow.collectAsStateWithLifecycle().value,
      saveUseIntranasalForRectal = viewModel::saveUseIntranasalForRectal,
      isLockEnabled = viewModel.isLockEnabledFlow.collectAsStateWithLifecycle().value,
      saveLockEnabled = viewModel::saveLockEnabled,
      lockTimeOption = viewModel.lockTimeOptionFlow.collectAsStateWithLifecycle().value,
      saveLockTimeOption = viewModel::saveLockTimeOption,
      biometricAvailability = viewModel.biometricAvailability(),
      currentAppIcon = viewModel.currentAppIconFlow.collectAsStateWithLifecycle().value,
      selectAppIcon = viewModel::selectAppIcon,
      accentColor = viewModel.accentColorFlow.collectAsStateWithLifecycle().value,
      saveAccentColor = viewModel::saveAccentColor,
      nightMode = viewModel.nightModeFlow.collectAsStateWithLifecycle().value,
      saveNightMode = viewModel::saveNightMode,
  )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Suppress("LongParameterList", "LongMethod", "CyclomaticComplexMethod")
@Composable
fun SettingsCategoryScreen(
    category: SettingsCategory,
    open: (SettingsLink) -> Unit,
    deleteEverything: () -> Unit,
    snackbarHostState: SnackbarHostState,
    areDosageDotsHidden: Boolean,
    saveDosageDotsAreHidden: (Boolean) -> Unit,
    isTimelineHidden: Boolean,
    saveIsTimelineHidden: (Boolean) -> Unit,
    timelineNotificationAutoStart: Boolean = false,
    saveTimelineNotificationAutoStart: (Boolean) -> Unit = {},
    isUltraFunModeEnabled: Boolean = false,
    saveUltraFunModeEnabled: (Boolean) -> Unit = {},
    areSubstanceHeightsIndependent: Boolean,
    saveAreSubstanceHeightsIndependent: (Boolean) -> Unit,
    isStatsHidden: Boolean,
    saveIsStatsHidden: (Boolean) -> Unit,
    isDrugsHidden: Boolean,
    saveIsDrugsHidden: (Boolean) -> Unit,
    activateSafer: Boolean,
    saveActivateSafer: (Boolean) -> Unit,
    isRedoseShown: Boolean,
    saveRedoseShown: (Boolean) -> Unit,
    redoseOnsetFraction: Float,
    redoseComeupFraction: Float,
    redosePeakFraction: Float,
    saveRedoseFractions: (Float, Float, Float) -> Unit,
    isHapticFeedbackEnabled: Boolean,
    saveHapticFeedbackEnabled: (Boolean) -> Unit,
    useIntranasalForRectal: Boolean = false,
    saveUseIntranasalForRectal: (Boolean) -> Unit = {},
    isLockEnabled: Boolean,
    saveLockEnabled: (Boolean) -> Unit,
    lockTimeOption: LockTimeOption,
    saveLockTimeOption: (LockTimeOption) -> Unit,
    biometricAvailability: BiometricAvailability,
    currentAppIcon: AppIcon = AppIcon.DEFAULT,
    selectAppIcon: (AppIcon) -> Boolean = { false },
    accentColor: Int? = null,
    saveAccentColor: (Int?) -> Unit = {},
    nightMode: Int = UiModeManager.MODE_NIGHT_AUTO,
    saveNightMode: (Int) -> Unit = {},
) {
  val performHaptic = rememberHaptic()
  val openLink: (SettingsLink) -> Unit = { link ->
    performHaptic(HapticType.CLICK)
    open(link)
  }

  Scaffold(
      topBar = {
        TopAppBar(
            title = {
              Text(category.title, style = MaterialTheme.typography.titleLargeEmphasized)
            },
            navigationIcon = { NavigateBackButton() },
        )
      },
      snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { padding ->
    Column(
        modifier =
            Modifier.padding(padding)
                .padding(horizontal = horizontalPadding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
    ) {
      var isShowingVisibleTabsDialog by remember { mutableStateOf(false) }
      var isShowingAppIconDialog by remember { mutableStateOf(false) }
      var isShowingDeleteDialog by remember { mutableStateOf(false) }
      val scope = rememberCoroutineScope()
      val uriHandler = LocalUriHandler.current

      when (category) {
        SettingsCategory.JOURNAL ->
            SettingsCard {
              SettingsSwitchRow(
                  text = "Hide timeline",
                  checked = isTimelineHidden,
                  onCheckedChange = {
                    performHaptic(HapticType.TOGGLE)
                    saveIsTimelineHidden(it)
                  },
              )
              HorizontalDivider()
              SettingsSwitchRow(
                  text = "Hide dosage dots",
                  checked = areDosageDotsHidden,
                  onCheckedChange = {
                    performHaptic(HapticType.TOGGLE)
                    saveDosageDotsAreHidden(it)
                  },
              )
              HorizontalDivider()
              SettingsSwitchRow(
                  text = "Independent substance heights",
                  checked = areSubstanceHeightsIndependent,
                  onCheckedChange = {
                    performHaptic(HapticType.TOGGLE)
                    saveAreSubstanceHeightsIndependent(it)
                  },
                  description = "Scale each substance and route independently in timelines.",
                  content = {
                    val sheetState =
                        rememberBottomSheetState(
                            SheetValue.Hidden,
                            setOf(SheetValue.Hidden, SheetValue.Expanded),
                        )
                    var showBottomSheet by remember { mutableStateOf(false) }
                    Icon(
                        Icons.Outlined.Info,
                        contentDescription = "Show more info",
                        modifier =
                            Modifier.clickable {
                                  performHaptic(HapticType.CLICK)
                                  showBottomSheet = true
                                }
                                .padding(8.dp),
                    )
                    if (showBottomSheet) {
                      ModalBottomSheet(
                          onDismissRequest = { showBottomSheet = false },
                          sheetState = sheetState,
                      ) {
                        Text(
                            text =
                                """
                                Enable this if you want timelines for different substances and
                                routes of administration to use their own height scale.

                                When disabled, timeline heights are relative across substances
                                and routes using average common doses.
                                """
                                    .trimIndent(),
                            modifier =
                                Modifier.padding(horizontal = horizontalPadding)
                                    .padding(bottom = 15.dp)
                                    .verticalScroll(state = rememberScrollState()),
                        )
                      }
                    }
                  },
              )
            }

        SettingsCategory.DOSING -> {
          CardWithTitle(title = "Recommendations", innerPaddingHorizontal = 0.dp) {
            SettingsSwitchRow(
                text = "Show redose recommendation",
                checked = isRedoseShown,
                onCheckedChange = {
                  performHaptic(HapticType.TOGGLE)
                  saveRedoseShown(it)
                },
            )
            if (isRedoseShown) {
              HorizontalDivider()
              RedoseFractionsSection(
                  onsetFraction = redoseOnsetFraction,
                  comeupFraction = redoseComeupFraction,
                  peakFraction = redosePeakFraction,
                  onSave = saveRedoseFractions,
              )
            }
            HorizontalDivider()
            SettingsSwitchRow(
                text = "Use intranasal for rectal",
                description =
                    "Uses intranasal dosing guidance, timeline effect curves, and duration for rectal administration.",
                checked = useIntranasalForRectal,
                onCheckedChange = {
                  performHaptic(HapticType.TOGGLE)
                  saveUseIntranasalForRectal(it)
                },
            )
          }
          CardWithTitle(title = "Limits & interactions", innerPaddingHorizontal = 0.dp) {
            SettingsButton(imageVector = Icons.Outlined.Speed, text = "Intake limits") {
              openLink(SettingsLink.INTAKE_LIMITS)
            }
            HorizontalDivider()
            SettingsButton(
                imageVector = Icons.Outlined.WarningAmber,
                text = "Interaction settings",
            ) {
              openLink(SettingsLink.INTERACTIONS)
            }
          }
        }

        SettingsCategory.SUBSTANCES ->
            SettingsCard {
              SettingsButton(imageVector = Icons.Outlined.Science, text = "Custom substances") {
                openLink(SettingsLink.CUSTOM_SUBSTANCES)
              }
              HorizontalDivider()
              SettingsButton(imageVector = Icons.Outlined.Medication, text = "Custom units") {
                openLink(SettingsLink.CUSTOM_UNITS)
              }
              HorizontalDivider()
              SettingsButton(imageVector = Icons.Outlined.Workspaces, text = "Substance groups") {
                openLink(SettingsLink.SUBSTANCE_GROUPS)
              }
            }

        SettingsCategory.APPEARANCE ->
            SettingsCard {
              ThemeModeRow(nightMode) {
                performHaptic(HapticType.CLICK)
                saveNightMode(it)
              }
              HorizontalDivider()
              AccentColorRow(accentColor, onSelect = saveAccentColor)
              HorizontalDivider()
              SettingsButton(imageVector = Icons.Outlined.Palette, text = "Substance colors") {
                openLink(SettingsLink.SUBSTANCE_COLORS)
              }
              HorizontalDivider()
              SettingsButton(imageVector = Icons.Outlined.Visibility, text = "Visible tabs") {
                performHaptic(HapticType.CLICK)
                isShowingVisibleTabsDialog = true
              }
              HorizontalDivider()
              SettingsButton(
                  imageVector = Icons.Outlined.Apps,
                  text = "App icon",
                  trailingText = currentAppIcon.displayName,
              ) {
                performHaptic(HapticType.CLICK)
                isShowingAppIconDialog = true
              }
              HorizontalDivider()
              SettingsSwitchRow(
                  text = "Haptic feedback",
                  checked = isHapticFeedbackEnabled,
                  onCheckedChange = {
                    performHaptic(HapticType.TOGGLE)
                    saveHapticFeedbackEnabled(it)
                  },
              )
            }

        SettingsCategory.NOTIFICATIONS ->
            SettingsCard {
              SettingsButton(imageVector = Icons.Outlined.Notifications, text = "Reminders") {
                openLink(SettingsLink.REMINDERS)
              }
              HorizontalDivider()
              SettingsSwitchRow(
                  text = "Live notification on new ingestion",
                  description = "Shows the timeline of the experience in an ongoing notification.",
                  checked = timelineNotificationAutoStart,
                  onCheckedChange = {
                    performHaptic(HapticType.TOGGLE)
                    saveTimelineNotificationAutoStart(it)
                  },
              )
            }

        SettingsCategory.INTEGRATIONS ->
            SettingsCard {
              SettingsButton(imageVector = Icons.Outlined.Webhook, text = "Webhooks") {
                openLink(SettingsLink.WEBHOOKS)
              }
              HorizontalDivider()
              SettingsButton(
                  imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                  text = "AnodyneWiki",
              ) {
                openLink(SettingsLink.ANODYNE)
              }
              HorizontalDivider()
              SettingsButton(imageVector = Icons.Outlined.MonitorHeart, text = "Health & vitals") {
                openLink(SettingsLink.HEALTH)
              }
              HorizontalDivider()
              SettingsButton(imageVector = Icons.Outlined.Code, text = "FreakQuery shell") {
                openLink(SettingsLink.FREAKQUERY)
              }
            }

        // The menu opens the AI screen directly; this only covers a stale back stack entry.
        SettingsCategory.AI_ASSISTANT ->
            SettingsCard {
              SettingsButton(imageVector = Icons.Outlined.SmartToy, text = "AI assistant") {
                openLink(SettingsLink.AI_ASSISTANT)
              }
            }

        SettingsCategory.FUN ->
            SettingsCard {
              SettingsSwitchRow(
                  text = "Ultra fun mode",
                  checked = isUltraFunModeEnabled,
                  description =
                      "Changes random elements of the UI during active psychedelic ingestions. " +
                          "Tap anywhere or press back to exit a skin. Also unlocks your annual Freaklog Wrapped.",
                  onCheckedChange = {
                    performHaptic(HapticType.TOGGLE)
                    saveUltraFunModeEnabled(it)
                  },
              )
              if (isUltraFunModeEnabled) {
                HorizontalDivider()
                SettingsButton(
                    imageVector = Icons.AutoMirrored.Outlined.MenuBook,
                    text = "Freaklog Wrapped",
                ) {
                  openLink(SettingsLink.WRAPPED)
                }
              }
              HorizontalDivider()
              SettingsButton(imageVector = Icons.Outlined.EmojiEvents, text = "Achievements") {
                openLink(SettingsLink.ACHIEVEMENTS)
              }
            }

        SettingsCategory.PRIVACY -> {
          CardWithTitle(title = "App lock") {
            LockSettingsSection(
                isLockEnabled = isLockEnabled,
                lockTimeOption = lockTimeOption,
                biometricAvailability = biometricAvailability,
                onLockEnabledChange = saveLockEnabled,
                onLockTimeOptionChange = saveLockTimeOption,
            )
          }
          CardWithTitle(title = "Other apps") { JournalClientsSection() }
          CardWithTitle(title = "Your data", innerPaddingHorizontal = 0.dp) {
            SettingsButton(imageVector = Icons.Outlined.Backup, text = "Export, import & backup") {
              openLink(SettingsLink.EXPORT_BACKUP)
            }
            HorizontalDivider()
            SettingsButton(imageVector = Icons.Outlined.DeleteForever, text = "Delete everything") {
              performHaptic(HapticType.CLICK)
              isShowingDeleteDialog = true
            }
          }
        }

        SettingsCategory.ABOUT -> {
          SettingsCard {
            SettingsButton(imageVector = Icons.Outlined.QuestionAnswer, text = "FAQ") {
              openLink(SettingsLink.FAQ)
            }
            HorizontalDivider()
            SettingsButton(imageVector = Icons.Outlined.Code, text = "Source code") {
              performHaptic(HapticType.CLICK)
              uriHandler.openUri("https://woof.rip/FreakLog/FreakLog-Android")
            }
            HorizontalDivider()
            Text(
                text = "Version $VERSION_NAME",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 15.dp).padding(vertical = 10.dp),
            )
          }
          CardWithTitle(title = "Attribution", innerPaddingHorizontal = 0.dp) {
            SettingsButton(
                imageVector = Icons.Outlined.Code,
                text = "Original repository (archived)",
            ) {
              performHaptic(HapticType.CLICK)
              uriHandler.openUri("https://github.com/isaakhanimann/psychonautwiki-journal-android")
            }
            Text(
                text =
                    "Some features and improvements (for example the whole achievement-code)" +
                        " were built for the fork on codeberg (codeberg.org/psychonaut-journal)",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 15.dp).padding(vertical = 10.dp),
            )
          }
        }
      }

      VisibleTabsDialog(
          visible = isShowingVisibleTabsDialog,
          onDismiss = { isShowingVisibleTabsDialog = false },
          isStatsHidden = isStatsHidden,
          saveIsStatsHidden = saveIsStatsHidden,
          isDrugsHidden = isDrugsHidden,
          saveIsDrugsHidden = saveIsDrugsHidden,
          activateSafer = activateSafer,
          saveActivateSafer = saveActivateSafer,
          performHaptic = performHaptic,
      )
      AppIconDialog(
          visible = isShowingAppIconDialog,
          selectedIcon = currentAppIcon,
          onSelectIcon = { icon ->
            val changed = selectAppIcon(icon)
            isShowingAppIconDialog = false
            if (changed) {
              scope.launch {
                snackbarHostState.showSnackbar(
                    message = "App icon set to ${icon.displayName}",
                    duration = SnackbarDuration.Short,
                )
              }
            }
          },
          onDismiss = { isShowingAppIconDialog = false },
          performHaptic = performHaptic,
      )
      ConfirmActionDialog(
          visible = isShowingDeleteDialog,
          title = "Delete everything?",
          text = "This will delete all experiences, ingestions and custom substances.",
          confirmText = "Delete",
          onDismiss = { isShowingDeleteDialog = false },
          onConfirm = {
            isShowingDeleteDialog = false
            deleteEverything()
          },
      )
    }
  }
}

private val themeModes =
    listOf(
        UiModeManager.MODE_NIGHT_AUTO to "System",
        UiModeManager.MODE_NIGHT_NO to "Light",
        UiModeManager.MODE_NIGHT_YES to "Dark",
    )

@Composable
private fun ThemeModeRow(nightMode: Int, onSelect: (Int) -> Unit) {
  Column(modifier = Modifier.padding(horizontal = horizontalPadding, vertical = 8.dp)) {
    Text(text = "Theme", style = MaterialTheme.typography.bodyLarge)
    SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
      themeModes.forEachIndexed { index, (mode, label) ->
        SegmentedButton(
            selected = nightMode == mode,
            onClick = { onSelect(mode) },
            shape = SegmentedButtonDefaults.itemShape(index = index, count = themeModes.size),
            label = { Text(label) },
        )
      }
    }
  }
}

@Composable
internal fun SettingsSwitchRow(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    description: String? = null,
    content: (@Composable () -> Unit)? = null,
) {
  Row(
      modifier =
          Modifier.fillMaxWidth()
              .toggleable(
                  value = checked,
                  role = Role.Switch,
                  onValueChange = onCheckedChange,
              )
              .padding(horizontal = horizontalPadding, vertical = 8.dp),
      horizontalArrangement = Arrangement.spacedBy(12.dp),
      verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(text = text, style = MaterialTheme.typography.bodyLarge)
      if (description != null) {
        Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    content?.invoke()
    // The row is the control; the switch only keeps the size it has when it is clickable itself.
    Switch(
        checked = checked,
        onCheckedChange = null,
        modifier = Modifier.minimumInteractiveComponentSize(),
    )
  }
}

@Suppress("LongParameterList")
@Composable
private fun VisibleTabsDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    isStatsHidden: Boolean,
    saveIsStatsHidden: (Boolean) -> Unit,
    isDrugsHidden: Boolean,
    saveIsDrugsHidden: (Boolean) -> Unit,
    activateSafer: Boolean,
    saveActivateSafer: (Boolean) -> Unit,
    performHaptic: (HapticType) -> Unit,
) {
  AnimatedVisibility(visible = visible) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Visible tabs") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            TabVisibilityRow(
                text = "Stats",
                checked = !isStatsHidden,
                onCheckedChange = {
                  performHaptic(HapticType.TOGGLE)
                  saveIsStatsHidden(!it)
                },
            )
            TabVisibilityRow(
                text = "Drugs",
                checked = !isDrugsHidden,
                onCheckedChange = {
                  performHaptic(HapticType.TOGGLE)
                  saveIsDrugsHidden(!it)
                },
            )
            TabVisibilityRow(
                text = "Safer use",
                checked = !activateSafer,
                onCheckedChange = {
                  performHaptic(HapticType.TOGGLE)
                  saveActivateSafer(!it)
                },
            )
          }
        },
        confirmButton = {
          TextButton(onClick = onDismiss) {
            Text("Done")
          }
        },
    )
  }
}

@Composable
private fun TabVisibilityRow(
    text: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
  Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier =
          Modifier.fillMaxWidth()
              .toggleable(
                  value = checked,
                  role = Role.Checkbox,
                  onValueChange = onCheckedChange,
              ),
  ) {
    Checkbox(
        checked = checked,
        onCheckedChange = null,
        modifier = Modifier.minimumInteractiveComponentSize(),
    )
    Text(text)
  }
}

@Composable
private fun ConfirmActionDialog(
    visible: Boolean,
    title: String,
    text: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
  AnimatedVisibility(visible = visible) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = {
          TextButton(onClick = onConfirm) {
            Text(confirmText)
          }
        },
        dismissButton = {
          TextButton(onClick = onDismiss) {
            Text("Cancel")
          }
        },
    )
  }
}

@Composable
fun SettingsButton(
    imageVector: ImageVector,
    text: String,
    trailingText: String? = null,
    onClick: () -> Unit,
) {
  TextButton(
      onClick = onClick,
      modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
  ) {
    Icon(
        imageVector,
        contentDescription = null, // decorative: the text says what the button does
        modifier = Modifier.size(ButtonDefaults.IconSize),
    )
    Spacer(Modifier.size(ButtonDefaults.IconSpacing))
    Text(text)
    Spacer(modifier = Modifier.weight(1f))
    if (trailingText != null) {
      Text(
          text = trailingText,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
private fun RedoseFractionsSection(
    onsetFraction: Float,
    comeupFraction: Float,
    peakFraction: Float,
    onSave: (Float, Float, Float) -> Unit,
) {
  // These are expressed as percentages in the UI (0–300%) for readability.
  // Internally they are multipliers on the average duration of each phase.
  Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = horizontalPadding, vertical = 4.dp)
  ) {
    Text(
        text = "Redose recommendation formula",
        style = MaterialTheme.typography.titleSmall,
    )
    Text(
        text =
            "redoseAt = ingestionTime + onset×${"%.2f".format(Locale.US, onsetFraction)}" +
                " + comeup×${"%.2f".format(Locale.US, comeupFraction)} + " +
                "peak×${"%.2f".format(Locale.US, peakFraction)}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    RedoseFractionSlider("Onset", onsetFraction) { onSave(it, comeupFraction, peakFraction) }
    RedoseFractionSlider("Comeup", comeupFraction) { onSave(onsetFraction, it, peakFraction) }
    RedoseFractionSlider("Peak", peakFraction) { onSave(onsetFraction, comeupFraction, it) }
    TextButton(onClick = { onSave(1.0f, 1.0f, 0.5f) }) {
      Text("Reset to defaults")
    }
  }
}

@Composable
private fun RedoseFractionSlider(label: String, value: Float, onChange: (Float) -> Unit) {
  // Sanitise the incoming value once so the label, slider, and onSave
  // callback all operate on the same in-range float (guards against
  // out-of-range or NaN values that may linger in preferences).
  val safe = if (value.isFinite()) value.coerceIn(0f, 3f) else 0f
  val sliderState = rememberSliderState(value = safe, steps = 29, trackRange = 0f..3f)
  LaunchedEffect(safe) {
    if (sliderState.value != safe) {
      sliderState.value = safe
    }
  }
  Row(verticalAlignment = Alignment.CenterVertically) {
    Text(text = label, modifier = Modifier.width(70.dp))
    Slider(
        state = sliderState,
        onValueChange = {
          val clamped = it.coerceIn(0f, 3f)
          sliderState.value = clamped
          onChange(clamped)
        },
        modifier = Modifier.weight(1f),
    )
    Text(text = "%.2f".format(Locale.US, safe), modifier = Modifier.width(48.dp))
  }
}
