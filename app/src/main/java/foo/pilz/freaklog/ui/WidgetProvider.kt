package foo.pilz.freaklog.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.util.Log
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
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
import foo.pilz.freaklog.data.substances.repositories.SubstanceRepository
import foo.pilz.freaklog.ui.graph.style.DefaultGraphStyle
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import foo.pilz.freaklog.ui.theme.md_theme_dark_primary
import foo.pilz.freaklog.ui.theme.md_theme_light_primary
import java.io.File
import java.io.FileOutputStream
import java.time.Duration
import java.time.Instant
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
  val SUBSTANCE_COLORS =
      stringPreferencesKey("substanceColors") // JSON map of substance name to color name
  val MOST_RECENT_EXPERIENCE_ID =
      androidx.datastore.preferences.core.intPreferencesKey("mostRecentExperienceId")
}

private object WidgetConstants {
  const val REFRESH_BUTTON_ICON = "↻"
  const val ADD_BUTTON_ICON = "+"
  const val PEAK_HEIGHT_FRACTION = 0.85f
  const val STROKE_WIDTH = 3f
  const val CORNER_PATH_EFFECT_RADIUS = 9f
  const val INGESTION_DOT_RADIUS = 4.5f
}

private object WorkerInput {
  const val APP_WIDGET_ID = "appWidgetId"
}

class MyWidgetProvider : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = MyAppWidget()

  override fun onEnabled(context: Context) {
    super.onEnabled(context)
    // Start periodic widget updates when widget is enabled
    schedulePeriodicWidgetUpdates(context)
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
    val privateJournal =
        EntryPointAccessors.fromApplication(
                context.applicationContext,
                WidgetEntryPoint::class.java,
            )
            .userPreferences()
            .isLockEnabledFlow
            .first()
    if (privateJournal) {
      provideContent {
        Text(
            "Journal locked",
            modifier =
                GlanceModifier.clickable(
                    actionStartActivity(Intent(context, MainActivity::class.java))
                ),
        )
      }
    }
    provideContent {
      val size = LocalSize.current
      val prefs = currentState<Preferences>()
      val ingestionsText = prefs[WidgetKeys.INGESTIONS_TEXT] ?: ""
      val isLoading = prefs[WidgetKeys.IS_LOADING] ?: false
      val hasData = prefs[WidgetKeys.HAS_DATA] ?: false
      val timelineImagePath = prefs[WidgetKeys.TIMELINE_IMAGE_PATH]
      val substanceColorsJson = prefs[WidgetKeys.SUBSTANCE_COLORS] ?: "{}"

      // Parse substance colors from JSON
      val substanceColors =
          remember(substanceColorsJson) { parseSubstanceColors(substanceColorsJson) }

      // Create intent to open the app with add ingestion action
      val addIngestionIntent =
          Intent(context, MainActivity::class.java).apply {
            action = "${context.packageName}.ADD_INGESTION"
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
          }

      val mostRecentExperienceId = prefs[WidgetKeys.MOST_RECENT_EXPERIENCE_ID]
      val addJournalScreenIntent =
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
      Column(
          modifier =
              GlanceModifier.background(GlanceTheme.colors.background)
                  .fillMaxSize()
                  .padding(horizontal = 12.dp, vertical = 8.dp),
          verticalAlignment = Alignment.Vertical.Top,
      ) {
        if (size.width >= SMALL_RECTANGLE.width && size.height >= SMALL_RECTANGLE.height) {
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
            // Compact refresh button
            Text(
                text = WidgetConstants.REFRESH_BUTTON_ICON,
                style =
                    TextStyle(
                        color = GlanceTheme.colors.secondary,
                        fontSize = 20.sp,
                    ),
                modifier =
                    GlanceModifier.padding(horizontal = 6.dp, vertical = 0.dp)
                        .clickable(onClick = actionRunCallback<RefreshAction>()),
            )
          }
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
          else -> {
            // Timeline graph
            if (timelineImagePath != null) {
              val file = File(timelineImagePath)
              if (file.exists()) {
                android.graphics.BitmapFactory.decodeFile(timelineImagePath)?.let { bitmap ->
                  Image(
                      provider = ImageProvider(bitmap),
                      contentDescription = "Timeline graph",
                      modifier =
                          GlanceModifier.clickable(
                                  onClick = actionStartActivity(addJournalScreenIntent)
                              )
                              .fillMaxWidth()
                              .height(100.dp),
                      contentScale = ContentScale.Fit,
                  )
                }
              }
            }

            if (size.width >= MEDIUM_RECTANGLE.width && size.height >= MEDIUM_RECTANGLE.height) {
              Spacer(modifier = GlanceModifier.height(4.dp))
              val lines = remember(ingestionsText) { ingestionsText.split("\n").take(20) }
              LazyColumn {
                lines.forEach { line ->
                  item {
                    val substanceName = extractSubstanceName(line)
                    val color = substanceColors[substanceName]
                    if (color != null) {
                      Text(
                          text = line,
                          style =
                              TextStyle(
                                  fontSize = 16.sp,
                                  color =
                                      androidx.glance.unit.ColorProvider(
                                          androidx.compose.ui.graphics.Color(color)
                                      ),
                              ),
                          maxLines = 1,
                      )
                    } else {
                      Text(
                          text = line,
                          style =
                              TextStyle(
                                  fontSize = 16.sp,
                                  color = GlanceTheme.colors.onBackground,
                              ),
                          maxLines = 1,
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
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
      if (runAttemptCount < 2) Result.retry() else Result.failure()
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
        experienceDao.getIngestionsWithCompanions(
            fromInstant = now.minus(Duration.ofHours(48)),
            toInstant = now.plus(Duration.ofHours(12)),
        )
    if (allRecentIngestionsWithCompanions.isEmpty()) {
      return commitWidgetState(
          entryPoint = entryPoint,
          appWidgetId = appWidgetId,
          state =
              WidgetStateCommit(
                  ingestionsText = "",
                  hasData = false,
                  substanceColorsJson = "{}",
                  timelineModel = null,
                  isDarkMode = false,
                  mostRecentExperienceId = null,
              ),
      )
    }

    val distinctNames =
        allRecentIngestionsWithCompanions.mapTo(HashSet()) { it.ingestion.substanceName }
    val substanceDurations = loadSubstanceDurationsForNames(entryPoint, distinctNames)
    val normalizedIndex = WidgetTimelineModel.buildNormalizedDurationIndex(substanceDurations)
    val nightModeFlags =
        applicationContext.resources.configuration.uiMode and
            android.content.res.Configuration.UI_MODE_NIGHT_MASK
    val isDarkMode = nightModeFlags == android.content.res.Configuration.UI_MODE_NIGHT_YES

    val modelInputs = allRecentIngestionsWithCompanions.map { iwc ->
      WidgetTimelineModel.IngestionInput(
          substanceName = iwc.ingestion.substanceName,
          route = iwc.ingestion.administrationRoute,
          time = iwc.ingestion.time,
          color = iwc.substanceCompanion?.color ?: AdaptiveColor.BLUE,
      )
    }
    val timelineModel =
        WidgetTimelineModel.build(
            now = now,
            ingestions = modelInputs,
            durationsBySubstance = substanceDurations,
        )

    val sortedRecent = allRecentIngestionsWithCompanions.sortedByDescending { it.ingestion.time }
    val display =
        buildActiveIngestionDisplay(
            sortedRecent = sortedRecent,
            substanceDurations = substanceDurations,
            normalizedIndex = normalizedIndex,
            now = now,
            isDarkMode = isDarkMode,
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
                isDarkMode = isDarkMode,
                mostRecentExperienceId = if (hasData) display.mostRecentExperienceId else null,
            ),
    )
  }

  private suspend fun loadSubstanceDurationsForNames(
      entryPoint: WidgetEntryPoint,
      distinctNames: Set<String>,
  ): Map<
      String,
      Map<
          foo.pilz.freaklog.data.substances.AdministrationRoute,
          foo.pilz.freaklog.data.substances.classes.roa.RoaDuration?,
      >,
  > {
    val substanceRepo = entryPoint.substanceRepository()
    val useIntranasalForRectal = entryPoint.userPreferences().useIntranasalForRectalFlow.first()
    val matchedBuiltIn = mutableListOf<foo.pilz.freaklog.data.substances.classes.Substance>()
    var builtInByLower: Map<String, foo.pilz.freaklog.data.substances.classes.Substance>? = null
    for (name in distinctNames) {
      val direct = substanceRepo.getSubstance(name)
      if (direct != null) {
        matchedBuiltIn.add(direct)
      } else {
        val lookup =
            builtInByLower
                ?: substanceRepo
                    .getAllSubstances()
                    .associateBy { it.name.trim().lowercase(java.util.Locale.ROOT) }
                    .also { builtInByLower = it }
        val ciMatch = lookup[name.trim().lowercase(java.util.Locale.ROOT)]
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
          val lowerKeys =
              distinctNames.mapTo(HashSet()) { it.trim().lowercase(java.util.Locale.ROOT) }
          allProfiles.filterKeys { it.trim().lowercase(java.util.Locale.ROOT) in lowerKeys }
        }
    return WidgetTimelineModel.buildSubstanceDurations(
        substances = matchedBuiltIn,
        customProfiles = customProfilesMap,
        useIntranasalForRectal = useIntranasalForRectal,
    )
  }

  private class ActiveIngestionDisplay(
      val lines: List<String>,
      val colorsMap: Map<String, Int>,
      val mostRecentExperienceId: Int?,
  )

  private fun buildActiveIngestionDisplay(
      sortedRecent: List<foo.pilz.freaklog.data.room.experiences.relations.IngestionWithCompanion>,
      substanceDurations:
          Map<
              String,
              Map<
                  foo.pilz.freaklog.data.substances.AdministrationRoute,
                  foo.pilz.freaklog.data.substances.classes.roa.RoaDuration?,
              >,
          >,
      normalizedIndex:
          Map<
              String,
              Map<
                  foo.pilz.freaklog.data.substances.AdministrationRoute,
                  foo.pilz.freaklog.data.substances.classes.roa.RoaDuration?,
              >,
          >,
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
          val roa =
              WidgetTimelineModel.findRoaDuration(
                  substanceDurations,
                  ingestion.substanceName,
                  ingestion.administrationRoute,
                  normalizedIndex,
              )
          iwc to WidgetTimelineModel.resolveIngestionPhase(elapsedSeconds, roa)
        }
        .filter { (_, phase) -> phase !is IngestionPhase.Finished }
        .take(maxLines)
        .forEach { (iwc, phase) ->
          val ingestion = iwc.ingestion
          if (mostRecentExperienceId == null) {
            mostRecentExperienceId = ingestion.experienceId
          }
          val timeText = formatElapsedTime(ingestion.time, now)
          lines += "${ingestion.substanceName} • $timeText • ${formatPhaseText(phase)}"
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
        is IngestionPhase.Finished -> "finished"
      }

  private fun resolveWidgetGraphPath(
      timelineModel: WidgetTimelineModel,
      appWidgetId: Int,
      isDarkMode: Boolean,
  ): String? {
    if (timelineModel.hasContent) {
      return generateTimelineGraph(
          context = applicationContext,
          model = timelineModel,
          appWidgetId = appWidgetId,
          isDarkMode = isDarkMode,
      )
    }
    val staleFile = File(applicationContext.cacheDir, "widget_timeline_$appWidgetId.png")
    if (staleFile.exists()) staleFile.delete()
    return null
  }

  private data class WidgetStateCommit(
      val ingestionsText: String,
      val hasData: Boolean,
      val substanceColorsJson: String,
      val timelineModel: WidgetTimelineModel?,
      val isDarkMode: Boolean,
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
          val staleFile = File(applicationContext.cacheDir, "widget_timeline_$appWidgetId.png")
          if (staleFile.exists()) staleFile.delete()
          return Result.success()
        }
      }
      val imagePath =
          if (state.timelineModel != null) {
            resolveWidgetGraphPath(
                timelineModel = state.timelineModel,
                appWidgetId = appWidgetId,
                isDarkMode = state.isDarkMode,
            )
          } else {
            val staleFile = File(applicationContext.cacheDir, "widget_timeline_$appWidgetId.png")
            if (staleFile.exists()) staleFile.delete()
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
          } else {
            this.remove(WidgetKeys.TIMELINE_IMAGE_PATH)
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

  private class TimelineGraphLayout(
      val width: Int,
      val height: Int,
      val widthInSeconds: Float,
      val paddingHorizontal: Float = 14f,
      val paddingTop: Float = 12f,
      val labelHeight: Float = 24f,
  ) {
    val graphLeft: Float = paddingHorizontal
    val graphRight: Float = width - paddingHorizontal
    val graphTop: Float = paddingTop
    val baselineY: Float = height - paddingTop - labelHeight
    val graphHeight: Float = baselineY - graphTop
    val graphWidth: Float = width - 2 * paddingHorizontal

    fun secToPixel(sec: Float): Float =
        TimelineGraphGeometry.secToPixel(sec, widthInSeconds, graphLeft, graphWidth)
  }

  private class HourTick(val x: Float, val label: String)

  private fun generateTimelineGraph(
      context: Context,
      model: WidgetTimelineModel,
      appWidgetId: Int,
      isDarkMode: Boolean,
  ): String? {
    if (!model.hasContent) return null
    val width = 720
    val height = 200
    val layout =
        TimelineGraphLayout(width = width, height = height, widthInSeconds = model.widthInSeconds)
    if (
        !TimelineGraphGeometry.canRender(
            layout.widthInSeconds,
            layout.graphWidth,
            layout.graphHeight,
        )
    ) {
      return null
    }

    val hourTicks = computeHourTicks(layout, model)
    val bitmap = createBitmap(width, height)
    val canvas = Canvas(bitmap)
    drawTimelineGrid(canvas, layout, hourTicks, isDarkMode)
    drawTimelineCurves(canvas, layout, model, isDarkMode)
    drawNowIndicatorAndLabels(canvas, layout, model, hourTicks, isDarkMode)
    return writeBitmapToCache(context, bitmap, appWidgetId)
  }

  private fun computeHourTicks(
      layout: TimelineGraphLayout,
      model: WidgetTimelineModel,
  ): List<HourTick> {
    val axis =
        foo.pilz.freaklog.ui.tabs.journal.experience.timeline.drawables.AxisDrawable(
            startTime = model.windowStart,
            widthInSeconds = layout.widthInSeconds,
        )
    val fullHours =
        axis.getFullHours(
            pixelsPerSec = layout.graphWidth / layout.widthInSeconds,
            widthInPixels = layout.graphWidth,
        )
    return fullHours.map { HourTick(layout.graphLeft + it.distanceFromStart, it.label) }
  }

  private fun drawTimelineGrid(
      canvas: Canvas,
      layout: TimelineGraphLayout,
      hourTicks: List<HourTick>,
      isDarkMode: Boolean,
  ) {
    val gridColor =
        if (isDarkMode) md_theme_dark_primary.toArgb() else md_theme_light_primary.toArgb()
    val gridPaint =
        Paint().apply {
          color =
              Color.argb(45, Color.red(gridColor), Color.green(gridColor), Color.blue(gridColor))
          strokeWidth = 1f
          style = Paint.Style.STROKE
        }
    val baselinePaint =
        Paint().apply {
          color =
              Color.argb(120, Color.red(gridColor), Color.green(gridColor), Color.blue(gridColor))
          strokeWidth = 1.5f
          style = Paint.Style.STROKE
        }
    hourTicks.forEach { tick ->
      canvas.drawLine(tick.x, layout.graphTop, tick.x, layout.baselineY, gridPaint)
    }
    canvas.drawLine(
        layout.graphLeft,
        layout.baselineY,
        layout.graphRight,
        layout.baselineY,
        baselinePaint,
    )
  }

  private fun drawTimelineCurves(
      canvas: Canvas,
      layout: TimelineGraphLayout,
      model: WidgetTimelineModel,
      isDarkMode: Boolean,
  ) {
    val peakHeight = layout.graphHeight * WidgetConstants.PEAK_HEIGHT_FRACTION
    val path = Path()
    val fillPath = Path()
    val cornerPathEffect =
        android.graphics.CornerPathEffect(WidgetConstants.CORNER_PATH_EFFECT_RADIUS)
    val dashLength = WidgetConstants.STROKE_WIDTH * 4
    val gapLength = WidgetConstants.STROKE_WIDTH * 3
    val dashPathEffect = android.graphics.DashPathEffect(floatArrayOf(dashLength, gapLength), 0f)
    val strokePaint =
        Paint().apply {
          style = Paint.Style.STROKE
          strokeWidth = WidgetConstants.STROKE_WIDTH
          isAntiAlias = true
          strokeCap = Paint.Cap.ROUND
          strokeJoin = Paint.Join.ROUND
        }
    val fillPaint =
        Paint().apply {
          style = Paint.Style.FILL
          isAntiAlias = true
        }
    val dotPaint =
        Paint().apply {
          style = Paint.Style.FILL
          isAntiAlias = true
        }
    val dotOutlinePaint =
        Paint().apply {
          color = if (isDarkMode) Color.argb(180, 0, 0, 0) else Color.argb(180, 255, 255, 255)
          style = Paint.Style.STROKE
          strokeWidth = 1.5f
          isAntiAlias = true
        }
    val fillAlpha = (DefaultGraphStyle.shapeAlpha * 255).toInt()

    model.groups
        .filter { it.points.size >= 2 }
        .forEach { group ->
          val androidColor = getAndroidColor(group.color, isDarkMode)
          val span = buildCurvePath(path, group.points, layout, peakHeight)
          strokePaint.color = androidColor
          strokePaint.pathEffect = if (group.isComplete) cornerPathEffect else dashPathEffect
          fillPaint.color =
              Color.argb(
                  fillAlpha,
                  Color.red(androidColor),
                  Color.green(androidColor),
                  Color.blue(androidColor),
              )
          fillPath.set(path)
          fillPath.lineTo(span.second, layout.baselineY + strokePaint.strokeWidth / 2f)
          fillPath.lineTo(span.first, layout.baselineY + strokePaint.strokeWidth / 2f)
          fillPath.close()
          canvas.drawPath(fillPath, fillPaint)
          canvas.drawPath(path, strokePaint)

          dotPaint.color = androidColor
          group.ingestionDotsSecondsFromStart
              .filter { it in 0f..layout.widthInSeconds }
              .forEach { sec ->
                val dx = layout.secToPixel(sec).coerceIn(layout.graphLeft, layout.graphRight)
                canvas.drawCircle(
                    dx,
                    layout.baselineY,
                    WidgetConstants.INGESTION_DOT_RADIUS,
                    dotPaint,
                )
                canvas.drawCircle(
                    dx,
                    layout.baselineY,
                    WidgetConstants.INGESTION_DOT_RADIUS,
                    dotOutlinePaint,
                )
              }
        }
  }

  private fun buildCurvePath(
      path: Path,
      points: List<WidgetTimelineModel.SamplePoint>,
      layout: TimelineGraphLayout,
      peakHeight: Float,
  ): Pair<Float, Float> {
    path.reset()
    var firstX = layout.graphLeft
    var lastX = layout.graphLeft
    points.forEachIndexed { index, point ->
      val x =
          layout.secToPixel(point.secondsFromStart).coerceIn(layout.graphLeft, layout.graphRight)
      val y = layout.baselineY - point.height * peakHeight
      if (index == 0) {
        path.moveTo(x, y)
        firstX = x
      } else {
        path.lineTo(x, y)
      }
      lastX = x
    }
    return firstX to lastX
  }

  private fun drawNowIndicatorAndLabels(
      canvas: Canvas,
      layout: TimelineGraphLayout,
      model: WidgetTimelineModel,
      hourTicks: List<HourTick>,
      isDarkMode: Boolean,
  ) {
    val nowSec = model.nowSecondsFromStart
    val nowX = if (nowSec in 0f..layout.widthInSeconds) layout.secToPixel(nowSec) else null
    if (nowX != null) {
      val nowPaint =
          Paint().apply {
            color = if (isDarkMode) Color.WHITE else Color.BLACK
            strokeWidth = 2.5f
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            isAntiAlias = true
          }
      canvas.drawLine(nowX, layout.graphTop, nowX, layout.baselineY, nowPaint)
    }

    val textPaint =
        Paint().apply {
          color = if (isDarkMode) Color.argb(200, 255, 255, 255) else Color.argb(200, 0, 0, 0)
          textSize = 16f
          textAlign = Paint.Align.CENTER
          isAntiAlias = true
        }
    val labelY = (layout.height - layout.paddingTop / 2f).coerceAtMost(layout.height - 4f)
    val nowLabelClearance = textPaint.measureText("now") * 0.75f
    hourTicks
        .filter { tick -> nowX == null || kotlin.math.abs(tick.x - nowX) >= nowLabelClearance }
        .forEach { tick -> canvas.drawText(tick.label, tick.x, labelY, textPaint) }

    if (nowX != null) {
      val nowLabelPaint =
          Paint(textPaint).apply {
            color = if (isDarkMode) Color.WHITE else Color.BLACK
            isFakeBoldText = true
          }
      canvas.drawText("now", nowX, labelY, nowLabelPaint)
    }
  }

  private fun writeBitmapToCache(context: Context, bitmap: Bitmap, appWidgetId: Int): String {
    val file = File(context.cacheDir, "widget_timeline_$appWidgetId.png")
    val tmpFile = File(context.cacheDir, "widget_timeline_${appWidgetId}_tmp.png")
    try {
      FileOutputStream(tmpFile).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, 100, out) }
      if (!tmpFile.renameTo(file)) {
        tmpFile.copyTo(file, overwrite = true)
        tmpFile.delete()
      }
    } finally {
      bitmap.recycle()
    }
    return file.absolutePath
  }

  private fun getAndroidColor(color: AdaptiveColor, isDarkTheme: Boolean): Int {
    // Delegate to the single source of truth in AdaptiveColor (also handles AdaptiveColor.Custom)
    return color.getComposeColor(isDarkTheme).toArgb()
  }

  /** Formats elapsed time since ingestion (without "ago" suffix) Format: "23m 21s" or "1h 5m" */
  private fun formatElapsedTime(time: Instant, now: Instant): String {
    val duration = Duration.between(time, now)
    val days = duration.toDays()
    val hours = duration.toHours() % 24
    val minutes = duration.toMinutes() % 60
    val seconds = duration.seconds % 60

    return when {
      days > 0 -> "${days}d ${hours}h"
      hours > 0 -> "${hours}h ${minutes}m"
      minutes > 0 -> "${minutes}m ${seconds}s"
      else -> "${seconds}s"
    }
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

/** Pure geometry helpers for the timeline graph, kept free of Android types for unit tests. */
internal object TimelineGraphGeometry {
  /** False when the time span or graph area would make the pixel mapping degenerate. */
  fun canRender(widthInSeconds: Float, graphWidth: Float, graphHeight: Float): Boolean =
      widthInSeconds.isPositiveFinite() &&
          graphWidth.isPositiveFinite() &&
          graphHeight.isPositiveFinite()

  fun secToPixel(sec: Float, widthInSeconds: Float, graphLeft: Float, graphWidth: Float): Float =
      if (widthInSeconds.isPositiveFinite()) graphLeft + (sec / widthInSeconds) * graphWidth
      else graphLeft

  private fun Float.isPositiveFinite(): Boolean = isFinite() && this > 0f
}

fun enqueueRefresh(context: Context, appWidgetId: Int) {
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
