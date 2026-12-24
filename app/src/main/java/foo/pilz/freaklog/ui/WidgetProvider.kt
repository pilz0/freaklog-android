package foo.pilz.freaklog.ui

import android.annotation.SuppressLint
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.lazy.LazyColumn
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import foo.pilz.freaklog.MainActivity
import foo.pilz.freaklog.data.room.AppDatabase
import foo.pilz.freaklog.data.room.experiences.CustomSubstanceProfiles
import foo.pilz.freaklog.data.room.experiences.entities.AdaptiveColor
import foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanionAndCustomUnit
import foo.pilz.freaklog.data.substances.AdministrationRoute
import foo.pilz.freaklog.data.substances.classes.Substance
import foo.pilz.freaklog.data.substances.classes.roa.RoaDose
import foo.pilz.freaklog.data.substances.classes.roa.RoaDuration
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.ui.tabs.journal.experience.components.IngestionDoseKey
import foo.pilz.freaklog.ui.tabs.journal.experience.components.getStrengthRelativeToCommonDose
import foo.pilz.freaklog.ui.tabs.journal.experience.components.precomputeAverageDoses
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import java.time.Duration
import java.time.Instant
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import org.json.JSONException
import org.json.JSONObject

@EntryPoint
@InstallIn(SingletonComponent::class)
interface WidgetEntryPoint {
  fun appDatabase(): AppDatabase

  fun substanceRepository(): SubstanceRepository

  fun customSubstanceProfiles(): CustomSubstanceProfiles

  fun userPreferences(): UserPreferences
}

object WidgetKeys {
  val INGESTIONS_TEXT = stringPreferencesKey("ingestionsText")
  val IS_LOADING = booleanPreferencesKey("isLoading")
  val HAS_DATA = booleanPreferencesKey("hasData")
  val TIMELINE_IMAGE_PATH = stringPreferencesKey("timelineImagePath")
  val TIMELINE_IMAGE_VERSION =
      androidx.datastore.preferences.core.longPreferencesKey("timelineImageVersion")
  val SUBSTANCE_COLORS =
      stringPreferencesKey("substanceColors") // JSON map of substance name to color name
  val MOST_RECENT_EXPERIENCE_ID =
      androidx.datastore.preferences.core.intPreferencesKey("mostRecentExperienceId")
}

private object WidgetConstants {
  const val REFRESH_BUTTON_ICON = "↻"
  const val ADD_BUTTON_ICON = "+"
}

private object WorkerInput {
  const val APP_WIDGET_ID = "appWidgetId"
}

class MyWidgetProvider : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = MyAppWidget()

  override fun onUpdate(
      context: Context,
      appWidgetManager: android.appwidget.AppWidgetManager,
      appWidgetIds: IntArray,
  ) {
    val registeredIds =
        appWidgetIds
            .filter { isRegisteredWidget(context, MyWidgetProvider::class.java, it) }
            .toIntArray()
    super.onUpdate(context, appWidgetManager, registeredIds)
    registeredIds.forEach { appWidgetId -> enqueueRefresh(context, appWidgetId) }
    if (registeredIds.isNotEmpty()) {
      schedulePeriodicWidgetUpdates(context)
    }
  }

  override fun onEnabled(context: Context) {
    super.onEnabled(context)
    // Start periodic widget updates when widget is enabled
    schedulePeriodicWidgetUpdates(context)
  }

  override fun onDeleted(context: Context, appWidgetIds: IntArray) {
    super.onDeleted(context, appWidgetIds)
    appWidgetIds.forEach { deleteWidgetCacheFiles(context, "widget_timeline", it) }
  }

  override fun onDisabled(context: Context) {
    super.onDisabled(context)
    // Cancel periodic updates when all widgets are removed
    WorkManager.getInstance(context).cancelUniqueWork("timeline-widget-periodic-refresh")
  }
}

class MyAppWidget : GlanceAppWidget() {

  companion object {
    private val SMALL_RECTANGLE = DpSize(250.dp, 50.dp)
    private val MEDIUM_RECTANGLE = DpSize(250.dp, 200.dp)
    private val BIG_RECTANGLE = DpSize(350.dp, 300.dp)
  }

  override val sizeMode =
      SizeMode.Responsive(
          setOf(
              SMALL_RECTANGLE,
              MEDIUM_RECTANGLE,
              BIG_RECTANGLE,
          )
      )

  override val stateDefinition = PreferencesGlanceStateDefinition

  @SuppressLint("RestrictedApi")
  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val preferences =
        EntryPointAccessors.fromApplication(
                context.applicationContext,
                WidgetEntryPoint::class.java,
            )
            .userPreferences()
    val themeFlow = preferences.widgetThemeFlow
    val theme = themeFlow.first()
    if (preferences.isLockEnabledFlow.first()) {
      provideContent {
        WidgetGlanceTheme(context, themeFlow, theme) { LockedTimelineWidget(context) }
      }
    }
    provideContent {
      WidgetGlanceTheme(context, themeFlow, theme) {
        val prefs = currentState<Preferences>()
        TimelineWidgetBody(
            context = context,
            size = LocalSize.current,
            prefs = prefs,
        )
      }
    }
  }

  @androidx.compose.runtime.Composable
  private fun LockedTimelineWidget(context: Context) {
    Column(
        modifier =
            GlanceModifier.appWidgetBackground()
                .background(GlanceTheme.colors.background)
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .clickable(actionStartActivity(Intent(context, MainActivity::class.java))),
        verticalAlignment = Alignment.Vertical.CenterVertically,
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
    ) {
      Text(
          text = "Journal locked",
          style =
              TextStyle(
                  fontSize = 14.sp,
                  fontWeight = FontWeight.Medium,
                  color = GlanceTheme.colors.onBackground,
              ),
      )
    }
  }

  @androidx.compose.runtime.Composable
  private fun TimelineWidgetBody(
      context: Context,
      size: DpSize,
      prefs: Preferences,
  ) {
    val ingestionsText = prefs[WidgetKeys.INGESTIONS_TEXT] ?: ""
    val isLoading = prefs[WidgetKeys.IS_LOADING] ?: false
    val hasData = prefs[WidgetKeys.HAS_DATA] ?: false
    val timelineImagePath = prefs[WidgetKeys.TIMELINE_IMAGE_PATH]
    val imageVersion = prefs[WidgetKeys.TIMELINE_IMAGE_VERSION] ?: 0L
    val substanceColorsJson = prefs[WidgetKeys.SUBSTANCE_COLORS] ?: "{}"
    val substanceColors =
        remember(substanceColorsJson) { parseSubstanceColors(substanceColorsJson) }
    val addIngestionIntent =
        Intent(context, MainActivity::class.java).apply {
          action = "${context.packageName}.ADD_INGESTION"
          flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
    val openIntent = buildOpenIntent(context, prefs[WidgetKeys.MOST_RECENT_EXPERIENCE_ID])

    Column(
        modifier =
            GlanceModifier.appWidgetBackground()
                .background(GlanceTheme.colors.background)
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.Vertical.Top,
    ) {
      if (size.width >= SMALL_RECTANGLE.width && size.height >= SMALL_RECTANGLE.height) {
        WidgetHeader(addIngestionIntent)
      }
      when {
        isLoading -> {
          Spacer(modifier = GlanceModifier.height(16.dp))
          Text(
              text = "Loading…",
              style = TextStyle(fontSize = 16.sp, color = GlanceTheme.colors.secondary),
          )
        }
        !hasData -> {
          Spacer(modifier = GlanceModifier.height(16.dp))
          Column(
              horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
              modifier = GlanceModifier.fillMaxWidth(),
          ) {
            Text(
                text = "No active ingestions",
                style = TextStyle(fontSize = 13.sp, color = GlanceTheme.colors.secondary),
            )
          }
        }
        else ->
            ActiveTimelineContent(
                size = size,
                timelineImagePath = timelineImagePath,
                imageVersion = imageVersion,
                ingestionsText = ingestionsText,
                substanceColors = substanceColors,
                openIntent = openIntent,
            )
      }
    }
  }

  private fun buildOpenIntent(context: Context, mostRecentExperienceId: Int?): Intent =
      if (mostRecentExperienceId != null) {
        Intent(context, MainActivity::class.java).apply {
          action = "${context.packageName}.OPEN_EXPERIENCE"
          putExtra("experienceId", mostRecentExperienceId)
          flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
      } else {
        Intent(context, MainActivity::class.java).apply {
          action = "${context.packageName}.JOURNAL_SCREEN"
          flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
      }

  @androidx.compose.runtime.Composable
  private fun WidgetHeader(addIngestionIntent: Intent) {
    Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
      Text(
          text = WidgetConstants.ADD_BUTTON_ICON,
          style =
              TextStyle(
                  color = GlanceTheme.colors.primary,
                  fontSize = 22.sp,
                  fontWeight = FontWeight.Bold,
              ),
          modifier =
              GlanceModifier.padding(horizontal = 8.dp, vertical = 0.dp)
                  .clickable(onClick = actionStartActivity(addIngestionIntent)),
      )
      Text(
          text = WidgetConstants.REFRESH_BUTTON_ICON,
          style = TextStyle(color = GlanceTheme.colors.secondary, fontSize = 20.sp),
          modifier =
              GlanceModifier.padding(horizontal = 6.dp, vertical = 0.dp)
                  .clickable(onClick = actionRunCallback<RefreshAction>()),
      )
    }
  }

  @androidx.compose.runtime.Composable
  private fun androidx.glance.layout.ColumnScope.ActiveTimelineContent(
      size: DpSize,
      timelineImagePath: String?,
      imageVersion: Long,
      ingestionsText: String,
      substanceColors: Map<String, Int>,
      openIntent: Intent,
  ) {
    val graphBitmap =
        if (timelineImagePath != null) {
          WidgetBitmapCache.get(timelineImagePath, imageVersion)
        } else {
          null
        }
    if (graphBitmap != null) {
      val graphHeightModifier =
          when {
            size.height >= BIG_RECTANGLE.height -> GlanceModifier.height(124.dp)
            size.height >= MEDIUM_RECTANGLE.height -> GlanceModifier.height(100.dp)
            else -> GlanceModifier.defaultWeight()
          }
      Image(
          provider = ImageProvider(graphBitmap),
          contentDescription = "Timeline graph",
          modifier =
              GlanceModifier.clickable(onClick = actionStartActivity(openIntent))
                  .fillMaxWidth()
                  .then(graphHeightModifier),
          contentScale = ContentScale.Fit,
      )
    }

    if (size.width >= MEDIUM_RECTANGLE.width && size.height >= MEDIUM_RECTANGLE.height) {
      if (graphBitmap != null) {
        Spacer(modifier = GlanceModifier.height(4.dp))
      }
      val lines =
          remember(ingestionsText) {
            ingestionsText.split("\n").filter { it.isNotBlank() }.take(20)
          }
      LazyColumn {
        lines.forEach { line ->
          item { TimelineIngestionRow(line, substanceColors, 16.sp, openIntent) }
        }
      }
    } else if (graphBitmap == null && ingestionsText.isNotBlank()) {
      val firstLine = remember(ingestionsText) { ingestionsText.lineSequence().first() }
      TimelineIngestionRow(firstLine, substanceColors, 14.sp, openIntent)
    }
  }

  @androidx.compose.runtime.Composable
  private fun TimelineIngestionRow(
      line: String,
      substanceColors: Map<String, Int>,
      fontSize: androidx.compose.ui.unit.TextUnit,
      openIntent: Intent,
  ) {
    val color = substanceColors[extractSubstanceName(line)]
    val textColor =
        if (color != null) {
          androidx.glance.unit.ColorProvider(androidx.compose.ui.graphics.Color(color))
        } else {
          GlanceTheme.colors.onBackground
        }
    Text(
        text = line,
        style = TextStyle(fontSize = fontSize, color = textColor),
        maxLines = 1,
        modifier =
            GlanceModifier.fillMaxWidth().clickable(onClick = actionStartActivity(openIntent)),
    )
  }
}

/** Parses a JSON object mapping substance names to ARGB color integers. */
internal fun parseSubstanceColors(json: String): Map<String, Int> {
  if (json.isBlank()) return emptyMap()
  return try {
    val obj = JSONObject(json)
    val result = LinkedHashMap<String, Int>(obj.length())
    val keys = obj.keys()
    while (keys.hasNext()) {
      val key = keys.next()
      val value = obj.opt(key)
      if (value is Number) {
        result[key] = value.toInt()
      }
    }
    result
  } catch (_: JSONException) {
    emptyMap()
  }
}

/** Extract substance name from line format: "SubstanceName • elapsed • ..." */
internal fun extractSubstanceName(line: String): String? {
  return try {
    // Look for bullet separator (•) used in new format
    val bulletIndex = line.indexOf(" • ")
    if (bulletIndex > 0) {
      line.take(bulletIndex).trim()
    } else {
      // Fallback to asterisk separator
      val starIndex = line.indexOf(" * ")
      if (starIndex > 0) {
        line.take(starIndex).trim()
      } else {
        // Fallback to old format with parentheses
        val parenIndex = line.indexOf('(')
        if (parenIndex > 0) {
          line.take(parenIndex).trim()
        } else {
          null
        }
      }
    }
  } catch (_: Exception) {
    null
  }
}

class RefreshAction : ActionCallback {
  override suspend fun onAction(
      context: Context,
      glanceId: GlanceId,
      parameters: ActionParameters,
  ) {
    // 1) Immediately show loading for this widget instance
    updateAppWidgetState(
        context = context,
        definition = PreferencesGlanceStateDefinition,
        glanceId = glanceId,
    ) { prefs ->
      prefs.toMutablePreferences().apply {
        this[WidgetKeys.IS_LOADING] = true
      }
    }
    MyAppWidget().update(context, glanceId)

    // 2) Get the app widget ID and enqueue worker for this widget instance
    val appWidgetId = GlanceAppWidgetManager(context).getAppWidgetId(glanceId)
    enqueueRefresh(context, appWidgetId)
  }
}

class TimelineWidgetWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  companion object {
    private const val TAG = "TimelineWidgetWorker"
    private val EMPTY_COMMIT =
        WidgetStateCommit(
            ingestionsText = "",
            hasData = false,
            substanceColorsJson = "{}",
            timelineModel = null,
            theme = WidgetTheme(accentColor = null, nightMode = UiModeManager.MODE_NIGHT_AUTO),
            mostRecentExperienceId = null,
        )
  }

  override suspend fun doWork(): Result {
    val appWidgetId = inputData.getInt(WorkerInput.APP_WIDGET_ID, -1)
    if (!isRegisteredWidget(applicationContext, MyWidgetProvider::class.java, appWidgetId)) {
      return Result.failure()
    }

    val entryPoint =
        EntryPointAccessors.fromApplication(applicationContext, WidgetEntryPoint::class.java)
    WidgetPrivacy.mutex.withLock {
      if (entryPoint.userPreferences().isLockEnabledFlow.first()) {
        MyAppWidget().updateAllPrivate(applicationContext)
        return Result.success()
      }
    }
    return try {
      updateTimelineWidget(entryPoint, appWidgetId)
    } catch (e: CancellationException) {
      throw e
    } catch (t: Exception) {
      Log.e(TAG, "Error updating widget", t)
      if (runAttemptCount < 2) {
        Result.retry()
      } else {
        clearLoadingStateSafely(entryPoint, appWidgetId)
        Result.failure()
      }
    }
  }

  private suspend fun clearLoadingStateSafely(entryPoint: WidgetEntryPoint, appWidgetId: Int) {
    try {
      WidgetPrivacy.mutex.withLock {
        if (entryPoint.userPreferences().isLockEnabledFlow.first()) {
          MyAppWidget().updateAllPrivate(applicationContext)
          return
        }
        val glanceId = GlanceAppWidgetManager(applicationContext).getGlanceIdBy(appWidgetId)
        updateAppWidgetState(
            context = applicationContext,
            definition = PreferencesGlanceStateDefinition,
            glanceId = glanceId,
        ) { prefs ->
          prefs.toMutablePreferences().apply { this[WidgetKeys.IS_LOADING] = false }
        }
        MyAppWidget().update(applicationContext, glanceId)
      }
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      Log.w(TAG, "Failed to clear loading state for widget $appWidgetId", e)
    }
  }

  private suspend fun updateTimelineWidget(
      entryPoint: WidgetEntryPoint,
      appWidgetId: Int,
  ): Result {
    val experienceDao = entryPoint.appDatabase().experienceDao()
    val now = Instant.now()
    // Fetch 48h back and 12h forward so long-acting substances are evaluated by the model.
    val allRecentIngestionsWithCompanions =
        experienceDao.getOwnIngestionsWithCompanionsAndCustomUnits(
            fromInstant = now.minus(Duration.ofHours(48)),
            toInstant = now.plus(Duration.ofHours(12)),
        )
    if (allRecentIngestionsWithCompanions.isEmpty()) {
      return commitWidgetState(entryPoint, appWidgetId, EMPTY_COMMIT)
    }

    val distinctNames =
        allRecentIngestionsWithCompanions.mapTo(HashSet()) { it.ingestion.substanceName }
    val userPreferences = entryPoint.userPreferences()
    val useIntranasalForRectal = userPreferences.useIntranasalForRectalFlow.first()
    val areSubstanceHeightsIndependent = userPreferences.areSubstanceHeightsIndependentFlow.first()
    val roaData = loadSubstanceRoaData(entryPoint, distinctNames, useIntranasalForRectal)
    val substanceDurations = roaData.durations
    val normalizedDurationIndex =
        WidgetTimelineModel.buildNormalizedDurationIndex(substanceDurations)
    val theme = userPreferences.widgetThemeFlow.first()

    val averageDoses = precomputeAverageDoses(allRecentIngestionsWithCompanions)
    val horizontalWeights = HashMap<Int, Float>(allRecentIngestionsWithCompanions.size)
    val modelInputs =
        buildModelInputs(
            ingestions = allRecentIngestionsWithCompanions,
            roaData = roaData,
            averageDoses = averageDoses,
            horizontalWeightsOut = horizontalWeights,
        )
    val timelineModel =
        WidgetTimelineModel.build(
            now = now,
            ingestions = modelInputs,
            durationsBySubstance = substanceDurations,
            areSubstanceHeightsIndependent = areSubstanceHeightsIndependent,
        )

    val sortedRecent = allRecentIngestionsWithCompanions.sortedByDescending { it.ingestion.time }
    val display =
        buildActiveIngestionDisplay(
            sortedRecent = sortedRecent,
            substanceDurations = substanceDurations,
            normalizedIndex = normalizedDurationIndex,
            horizontalWeights = horizontalWeights,
            now = now,
            isDarkMode = theme.isDark(applicationContext),
        )
    val hasData = timelineModel.hasContent || display.lines.isNotEmpty()
    val substanceColorsJson =
        JSONObject()
            .apply { display.colorsMap.forEach { (name, color) -> put(name, color) } }
            .toString()

    return commitWidgetState(
        entryPoint = entryPoint,
        appWidgetId = appWidgetId,
        state =
            WidgetStateCommit(
                ingestionsText = display.lines.joinToString("\n"),
                hasData = hasData,
                substanceColorsJson = substanceColorsJson,
                timelineModel = timelineModel,
                theme = theme,
                mostRecentExperienceId = if (hasData) display.mostRecentExperienceId else null,
            ),
    )
  }

  private fun buildModelInputs(
      ingestions: List<IngestionWithCompanionAndCustomUnit>,
      roaData: SubstanceRoaData,
      averageDoses: Map<IngestionDoseKey, Double>,
      horizontalWeightsOut: MutableMap<Int, Float>,
  ): List<WidgetTimelineModel.IngestionInput> = ingestions.map { iwc ->
    val ingestion = iwc.ingestion
    val roaDose = roaData.findRoaDose(ingestion.substanceName, ingestion.administrationRoute)
    val doseKey =
        IngestionDoseKey(
            ingestion.substanceName.trim().lowercase(Locale.ROOT),
            ingestion.administrationRoute,
            RoaDose.normalizeUnitString(iwc.originalUnit),
        )
    val avgDose = averageDoses[doseKey] ?: 0.0
    val numDots = roaDose?.getNumDots(iwc.pureDose, iwc.originalUnit)
    val horizontalWeight =
        when {
          numDots == null -> 0.5f
          numDots > 4 -> 1f
          else -> numDots.toFloat() / 4f
        }
    horizontalWeightsOut[ingestion.id] = horizontalWeight
    val relativeHeight =
        getStrengthRelativeToCommonDose(
                ingestion = iwc,
                averageDose = avgDose,
                roaDose = roaDose,
            )
            .toFloat()
    WidgetTimelineModel.IngestionInput(
        substanceName = ingestion.substanceName,
        route = ingestion.administrationRoute,
        time = ingestion.time,
        color = iwc.substanceCompanion?.color ?: AdaptiveColor.BLUE,
        endTime = ingestion.endTime,
        height = relativeHeight,
        horizontalWeight = horizontalWeight,
    )
  }

  private class SubstanceRoaData(
      val durations: Map<String, Map<AdministrationRoute, RoaDuration?>>,
      private val dosesByNormalizedName: Map<String, Map<AdministrationRoute, RoaDose?>>,
  ) {
    fun findRoaDose(substanceName: String, route: AdministrationRoute): RoaDose? =
        dosesByNormalizedName[substanceName.trim().lowercase(Locale.ROOT)]?.get(route)
  }

  private suspend fun loadSubstanceRoaData(
      entryPoint: WidgetEntryPoint,
      distinctNames: Set<String>,
      useIntranasalForRectal: Boolean,
  ): SubstanceRoaData {
    val substanceRepo = entryPoint.substanceRepository()
    val matchedBuiltIn = mutableListOf<Substance>()
    var builtInByLower: Map<String, Substance>? = null
    for (name in distinctNames) {
      val direct = substanceRepo.getSubstance(name)
      if (direct != null) {
        matchedBuiltIn.add(direct)
      } else {
        val lookup =
            builtInByLower
                ?: substanceRepo
                    .getAllSubstances()
                    .associateBy { it.name.trim().lowercase(Locale.ROOT) }
                    .also { builtInByLower = it }
        val ciMatch = lookup[name.trim().lowercase(Locale.ROOT)]
        if (ciMatch != null) {
          matchedBuiltIn.add(ciMatch)
        }
      }
    }
    val customProfilesMap =
        if (distinctNames.isEmpty()) {
          emptyMap()
        } else {
          val customProfiles = entryPoint.customSubstanceProfiles()
          val allProfiles =
              customProfiles.byNameFlow.value.ifEmpty {
                entryPoint
                    .appDatabase()
                    .experienceDao()
                    .getAllCustomSubstancesWithEverything()
                    .associateBy { it.substance.name }
              }
          val lowerKeys = distinctNames.mapTo(HashSet()) { it.trim().lowercase(Locale.ROOT) }
          allProfiles.filterKeys { it.trim().lowercase(Locale.ROOT) in lowerKeys }
        }
    val durations =
        WidgetTimelineModel.buildSubstanceDurations(
            substances = matchedBuiltIn,
            customProfiles = customProfilesMap,
            useIntranasalForRectal = useIntranasalForRectal,
        )
    val doses = LinkedHashMap<String, Map<AdministrationRoute, RoaDose?>>()
    for (substance in matchedBuiltIn) {
      val byRoute = substance.roas.associate { it.route to it.roaDose }.toMutableMap()
      if (useIntranasalForRectal) {
        substance.getEffectiveRoa(AdministrationRoute.RECTAL, true)?.roaDose?.let {
          byRoute[AdministrationRoute.RECTAL] = it
        }
      }
      doses[substance.name.trim().lowercase(Locale.ROOT)] = byRoute
    }
    for ((name, profile) in customProfilesMap) {
      val byRoute = profile.roasByRoute.mapValues { (_, roa) -> roa.roaDose }.toMutableMap()
      if (useIntranasalForRectal) {
        val candidate =
            profile.roasByRoute[AdministrationRoute.INSUFFLATED]
                ?: profile.roasByRoute[AdministrationRoute.RECTAL]
        candidate?.roaDose?.let { byRoute[AdministrationRoute.RECTAL] = it }
      }
      doses.putIfAbsent(name.trim().lowercase(Locale.ROOT), byRoute)
    }
    return SubstanceRoaData(durations = durations, dosesByNormalizedName = doses)
  }

  private class ActiveIngestionDisplay(
      val lines: List<String>,
      val colorsMap: Map<String, Int>,
      val mostRecentExperienceId: Int?,
  )

  private fun buildActiveIngestionDisplay(
      sortedRecent: List<IngestionWithCompanionAndCustomUnit>,
      substanceDurations: Map<String, Map<AdministrationRoute, RoaDuration?>>,
      normalizedIndex: Map<String, Map<AdministrationRoute, RoaDuration?>>,
      horizontalWeights: Map<Int, Float>,
      now: Instant,
      isDarkMode: Boolean,
  ): ActiveIngestionDisplay {
    val maxLines = 20
    val colorsMap = mutableMapOf<String, Int>()
    val lines = mutableListOf<String>()
    var mostRecentExperienceId: Int? = null

    sortedRecent
        .asSequence()
        .map { iwc ->
          val ingestion = iwc.ingestion
          val elapsedSeconds = Duration.between(ingestion.time, now).seconds.toFloat()
          val endTimeOffsetSeconds =
              ingestion.endTime
                  ?.takeIf { it.isAfter(ingestion.time) }
                  ?.let { Duration.between(ingestion.time, it).seconds.toFloat() } ?: 0f
          val roa =
              WidgetTimelineModel.findRoaDuration(
                  substanceDurations,
                  ingestion.substanceName,
                  ingestion.administrationRoute,
                  normalizedIndex,
              )
          iwc to
              WidgetTimelineModel.resolveIngestionPhase(
                  elapsedSeconds = elapsedSeconds,
                  roa = roa,
                  horizontalWeight = horizontalWeights[ingestion.id] ?: 0.5f,
                  endTimeOffsetSeconds = endTimeOffsetSeconds,
              )
        }
        .filter { (_, phase) -> phase !is IngestionPhase.Finished }
        .take(maxLines)
        .forEach { (iwc, phase) ->
          val ingestion = iwc.ingestion
          if (mostRecentExperienceId == null) {
            mostRecentExperienceId = ingestion.experienceId
          }
          val timeText = formatWidgetElapsedTime(ingestion.time, now)
          lines +=
              if (phase is IngestionPhase.UnknownDuration) {
                "${ingestion.substanceName} • $timeText"
              } else {
                "${ingestion.substanceName} • $timeText • ${formatPhaseText(phase)}"
              }
          colorsMap.putIfAbsent(
              ingestion.substanceName,
              getAndroidColor(iwc.substanceCompanion?.color ?: AdaptiveColor.BLUE, isDarkMode),
          )
        }
    return ActiveIngestionDisplay(lines, colorsMap, mostRecentExperienceId)
  }

  private fun formatPhaseText(phase: IngestionPhase): String =
      when (phase) {
        is IngestionPhase.NotStarted -> "not started"
        is IngestionPhase.Onset ->
            "onset • peak in ${formatSecondsToTime(phase.peakInSeconds.toLong())}"
        is IngestionPhase.Comeup ->
            "↑ comeup • peak in ${formatSecondsToTime(phase.peakInSeconds.toLong())}"
        is IngestionPhase.Peak ->
            "peak • ${formatSecondsToTime(phase.remainingSeconds.toLong())} left"
        is IngestionPhase.Offset ->
            if (phase.remainingSeconds > 0) {
              "↓ offset • ${formatSecondsToTime(phase.remainingSeconds.toLong())} left"
            } else {
              "↓ offset • finishing"
            }
        is IngestionPhase.Active ->
            if (phase.remainingSeconds > 0) {
              "${formatSecondsToTime(phase.remainingSeconds.toLong())} left"
            } else {
              "finishing"
            }
        is IngestionPhase.UnknownDuration -> ""
        is IngestionPhase.Finished -> "finished"
      }

  private fun resolveWidgetGraphPath(
      timelineModel: WidgetTimelineModel,
      appWidgetId: Int,
      theme: WidgetTheme,
  ): String? {
    if (timelineModel.hasContent) {
      return TimelineWidgetGraphRenderer.render(
          context = applicationContext,
          model = timelineModel,
          appWidgetId = appWidgetId,
          isDarkMode = theme.isDark(applicationContext),
          accentColor = theme.colorScheme(applicationContext).primary.toArgb(),
      )
    }
    deleteWidgetCacheFiles(applicationContext, "widget_timeline", appWidgetId)
    return null
  }

  private data class WidgetStateCommit(
      val ingestionsText: String,
      val hasData: Boolean,
      val substanceColorsJson: String,
      val timelineModel: WidgetTimelineModel?,
      val theme: WidgetTheme,
      val mostRecentExperienceId: Int?,
  )

  private suspend fun commitWidgetState(
      entryPoint: WidgetEntryPoint,
      appWidgetId: Int,
      state: WidgetStateCommit,
  ): Result {
    WidgetPrivacy.mutex.withLock {
      if (entryPoint.userPreferences().isLockEnabledFlow.first()) {
        MyAppWidget().updateAllPrivate(applicationContext)
        return Result.success()
      }
      val glanceId = GlanceAppWidgetManager(applicationContext).getGlanceIdBy(appWidgetId)
      if (!state.hasData) {
        val currentPrefs =
            getAppWidgetState(
                context = applicationContext,
                definition = PreferencesGlanceStateDefinition,
                glanceId = glanceId,
            )
        val alreadyEmpty =
            currentPrefs[WidgetKeys.HAS_DATA] == false &&
                currentPrefs[WidgetKeys.IS_LOADING] == false &&
                currentPrefs[WidgetKeys.INGESTIONS_TEXT] == "" &&
                currentPrefs[WidgetKeys.TIMELINE_IMAGE_PATH] == null &&
                currentPrefs[WidgetKeys.MOST_RECENT_EXPERIENCE_ID] == null
        if (alreadyEmpty) {
          deleteWidgetCacheFiles(applicationContext, "widget_timeline", appWidgetId)
          return Result.success()
        }
      }
      val imagePath =
          if (state.timelineModel != null) {
            resolveWidgetGraphPath(
                timelineModel = state.timelineModel,
                appWidgetId = appWidgetId,
                theme = state.theme,
            )
          } else {
            deleteWidgetCacheFiles(applicationContext, "widget_timeline", appWidgetId)
            null
          }
      updateAppWidgetState(
          context = applicationContext,
          definition = PreferencesGlanceStateDefinition,
          glanceId = glanceId,
      ) { prefs: Preferences ->
        prefs.toMutablePreferences().apply {
          this[WidgetKeys.INGESTIONS_TEXT] = state.ingestionsText
          this[WidgetKeys.HAS_DATA] = state.hasData
          this[WidgetKeys.IS_LOADING] = false
          this[WidgetKeys.SUBSTANCE_COLORS] = state.substanceColorsJson
          if (imagePath != null) {
            this[WidgetKeys.TIMELINE_IMAGE_PATH] = imagePath
            this[WidgetKeys.TIMELINE_IMAGE_VERSION] = System.nanoTime()
          } else {
            this.remove(WidgetKeys.TIMELINE_IMAGE_PATH)
            this.remove(WidgetKeys.TIMELINE_IMAGE_VERSION)
          }
          if (state.mostRecentExperienceId != null) {
            this[WidgetKeys.MOST_RECENT_EXPERIENCE_ID] = state.mostRecentExperienceId
          } else {
            this.remove(WidgetKeys.MOST_RECENT_EXPERIENCE_ID)
          }
        }
      }
      MyAppWidget().update(applicationContext, glanceId)
    }
    return Result.success()
  }

  private fun getAndroidColor(color: AdaptiveColor, isDarkTheme: Boolean): Int {
    // Delegate to the single source of truth in AdaptiveColor (also handles AdaptiveColor.Custom)
    return color.getComposeColor(isDarkTheme).toArgb()
  }

  /** Formats seconds to a compact time string (e.g., "23m" or "1h 30m") */
  private fun formatSecondsToTime(totalSeconds: Long): String {
    if (totalSeconds <= 0) return "<1m"

    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60

    return when {
      hours > 0 && minutes > 0 -> "${hours}h ${minutes}m"
      hours > 0 -> "${hours}h"
      minutes > 0 -> "${minutes}m"
      else -> "<1m"
    }
  }
}

/**
 * Formats elapsed time since ingestion (or `"in Xm"` when [time] is in the future). Examples: `"23m
 * 21s"`, `"1h 5m"`, `"in 15m"`.
 */
internal fun formatWidgetElapsedTime(time: Instant, now: Instant): String {
  val isFuture = time.isAfter(now)
  val duration = if (isFuture) Duration.between(now, time) else Duration.between(time, now)
  val days = duration.toDays()
  val hours = duration.toHours() % 24
  val minutes = duration.toMinutes() % 60
  val seconds = duration.seconds % 60

  val formatted =
      when {
        days > 0 -> "${days}d ${hours}h"
        hours > 0 -> "${hours}h ${minutes}m"
        minutes > 0 -> if (isFuture) "${minutes}m" else "${minutes}m ${seconds}s"
        else -> "${seconds}s"
      }
  return if (isFuture) "in $formatted" else formatted
}

fun enqueueRefresh(context: Context, appWidgetId: Int) {
  if (!isRegisteredWidget(context, MyWidgetProvider::class.java, appWidgetId)) return
  val work =
      OneTimeWorkRequestBuilder<TimelineWidgetWorker>()
          .setInputData(workDataOf(WorkerInput.APP_WIDGET_ID to appWidgetId))
          .build()

  // Make the unique name per-widget, otherwise multiple widgets fight each other.
  WorkManager.getInstance(context)
      .enqueueUniqueWork(
          "timeline-widget-refresh-$appWidgetId",
          ExistingWorkPolicy.REPLACE,
          work,
      )
}

/**
 * Schedule periodic widget updates every 15 minutes (minimum interval for WorkManager). This
 * ensures the widget automatically refreshes without user interaction.
 */
fun schedulePeriodicWidgetUpdates(context: Context) {
  val periodicWork =
      PeriodicWorkRequestBuilder<PeriodicWidgetRefreshWorker>(
              15,
              TimeUnit.MINUTES,
          )
          .build()

  WorkManager.getInstance(context)
      .enqueueUniquePeriodicWork(
          "timeline-widget-periodic-refresh",
          ExistingPeriodicWorkPolicy.KEEP,
          periodicWork,
      )
}

/** Worker that refreshes all widget instances periodically. */
class PeriodicWidgetRefreshWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    return try {
      val manager = GlanceAppWidgetManager(applicationContext)
      val glanceIds = manager.getGlanceIds(MyAppWidget::class.java)

      for (glanceId in glanceIds) {
        val appWidgetId = manager.getAppWidgetId(glanceId)
        enqueueRefresh(applicationContext, appWidgetId)
      }
      Result.success()
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      Log.w("PeriodicWidgetRefreshWorker", "Widget refresh failed", e)
      Result.retry()
    }
  }
}
