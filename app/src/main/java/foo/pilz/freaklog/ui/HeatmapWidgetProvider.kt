package foo.pilz.freaklog.ui

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.appWidgetBackground
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.getAppWidgetState
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import dagger.hilt.android.EntryPointAccessors
import foo.pilz.freaklog.MainActivity
import java.io.File
import java.io.FileOutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock

private object HeatmapWidgetKeys {
  val HAS_DATA = booleanPreferencesKey("heatmap_hasData")
  val HEATMAP_IMAGE_PATH = stringPreferencesKey("heatmap_imagePath")
  val HEATMAP_IMAGE_VERSION = longPreferencesKey("heatmap_imageVersion")
  val IS_LOADING = booleanPreferencesKey("heatmap_isLoading")
  val INGESTION_COUNT = stringPreferencesKey("heatmap_ingestionCount")
  val HEATMAP_FINGERPRINT = stringPreferencesKey("heatmap_fingerprint")
}

private object HeatmapWorkerInput {
  const val APP_WIDGET_ID = "heatmapAppWidgetId"
}

class HeatmapWidgetProvider : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = HeatmapAppWidget()

  override fun onUpdate(
      context: Context,
      appWidgetManager: android.appwidget.AppWidgetManager,
      appWidgetIds: IntArray,
  ) {
    val registeredIds =
        appWidgetIds
            .filter {
              isRegisteredWidget(context, HeatmapWidgetProvider::class.java, it)
            }
            .toIntArray()
    super.onUpdate(context, appWidgetManager, registeredIds)
    // Trigger refresh for each registered widget.
    registeredIds.forEach { appWidgetId ->
      enqueueHeatmapRefresh(context, appWidgetId)
    }
  }

  override fun onDeleted(context: Context, appWidgetIds: IntArray) {
    super.onDeleted(context, appWidgetIds)
    appWidgetIds.forEach { deleteWidgetCacheFiles(context, "widget_heatmap", it) }
  }
}

class HeatmapAppWidget : GlanceAppWidget() {

  override val stateDefinition = PreferencesGlanceStateDefinition

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val preferences =
        EntryPointAccessors.fromApplication(
                context.applicationContext,
                WidgetEntryPoint::class.java,
            )
            .userPreferences()
    val themeFlow = preferences.widgetThemeFlow
    val theme = themeFlow.first()
    val lockFlow = preferences.isLockEnabledFlow
    val isLocked = lockFlow.first()
    provideContent {
      WidgetGlanceTheme(context, themeFlow, theme) {
        WidgetLockGate(lockFlow, isLocked, locked = { LockedHeatmapWidget(context) }) {
          HeatmapWidgetBody(context = context, prefs = currentState<Preferences>())
        }
      }
    }
  }

  @androidx.compose.runtime.Composable
  private fun LockedHeatmapWidget(context: Context) {
    Column(
        modifier =
            GlanceModifier.appWidgetBackground()
                .background(GlanceTheme.colors.background)
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .clickable(actionStartActivity(Intent(context, MainActivity::class.java))),
        verticalAlignment = Alignment.Vertical.CenterVertically,
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
    ) {
      Text(
          text = "Journal locked",
          style =
              TextStyle(
                  fontSize = 13.sp,
                  fontWeight = FontWeight.Medium,
                  color = GlanceTheme.colors.onBackground,
              ),
      )
    }
  }

  @androidx.compose.runtime.Composable
  private fun HeatmapWidgetBody(context: Context, prefs: Preferences) {
    val hasData = prefs[HeatmapWidgetKeys.HAS_DATA] ?: false
    val isLoading = prefs[HeatmapWidgetKeys.IS_LOADING] ?: true
    val heatmapImagePath = prefs[HeatmapWidgetKeys.HEATMAP_IMAGE_PATH]
    val imageVersion = prefs[HeatmapWidgetKeys.HEATMAP_IMAGE_VERSION] ?: 0L
    val openAppIntent =
        Intent(context, MainActivity::class.java).apply {
          action = "${context.packageName}.JOURNAL_SCREEN"
          flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }

    Column(
        modifier =
            GlanceModifier.appWidgetBackground()
                .background(GlanceTheme.colors.background)
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 6.dp)
                .clickable(onClick = actionStartActivity(openAppIntent)),
        verticalAlignment = Alignment.Vertical.CenterVertically,
        horizontalAlignment = Alignment.Horizontal.CenterHorizontally,
    ) {
      when {
        isLoading ->
            Text(
                text = "Loading…",
                style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.secondary),
            )
        !hasData ->
            Text(
                text = "No data",
                style = TextStyle(fontSize = 12.sp, color = GlanceTheme.colors.secondary),
            )
        heatmapImagePath != null -> {
          WidgetBitmapCache.get(heatmapImagePath, imageVersion)?.let { bitmap ->
            Image(
                provider = ImageProvider(bitmap),
                contentDescription = "Activity heatmap",
                modifier = GlanceModifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
            )
          }
        }
      }
    }
  }
}

class HeatmapWidgetWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  companion object {
    private const val TAG = "HeatmapWidgetWorker"
  }

  override suspend fun doWork(): Result {
    val appWidgetId = inputData.getInt(HeatmapWorkerInput.APP_WIDGET_ID, -1)
    if (!isRegisteredWidget(applicationContext, HeatmapWidgetProvider::class.java, appWidgetId))
        return Result.failure()

    val entryPoint =
        EntryPointAccessors.fromApplication(
            applicationContext,
            WidgetEntryPoint::class.java,
        )
    WidgetPrivacy.mutex.withLock {
      if (entryPoint.userPreferences().isLockEnabledFlow.first()) {
        HeatmapAppWidget().updateAllPrivate(applicationContext)
        return Result.success()
      }
    }
    return try {
      refreshHeatmap(entryPoint, appWidgetId)
    } catch (e: CancellationException) {
      throw e
    } catch (t: Exception) {
      Log.e(TAG, "Error updating heatmap widget", t)
      if (runAttemptCount < 2) {
        Result.retry()
      } else {
        clearLoadingStateSafely(entryPoint, appWidgetId)
        Result.failure()
      }
    }
  }

  private suspend fun refreshHeatmap(
      entryPoint: WidgetEntryPoint,
      appWidgetId: Int,
  ): Result {
    val experienceDao = entryPoint.appDatabase().experienceDao()
    // Fetch 371 days (53 full weeks) so the leftmost Sunday column is never truncated.
    val now = Instant.now()
    val ingestionTimes =
        experienceDao.getOwnIngestionTimesBetween(
            fromInstant = now.minus(371, ChronoUnit.DAYS),
            toInstant = now,
        )
    val zone = ZoneId.systemDefault()
    val today = LocalDate.now(zone)
    val theme = entryPoint.userPreferences().widgetThemeFlow.first()
    val isDarkMode = theme.isDark(applicationContext)
    // Null while the system's colors are used: the heatmap stays green then.
    val accentColor =
        theme.accentColor?.let { theme.colorScheme(applicationContext).primary.toArgb() }
    val fingerprint = computeFingerprint(today, isDarkMode, accentColor, ingestionTimes, zone)

    WidgetPrivacy.mutex.withLock {
      if (entryPoint.userPreferences().isLockEnabledFlow.first()) {
        HeatmapAppWidget().updateAllPrivate(applicationContext)
        return Result.success()
      }

      val manager = GlanceAppWidgetManager(applicationContext)
      val glanceId = manager.getGlanceIdBy(appWidgetId)
      val currentPrefs =
          getAppWidgetState(
              context = applicationContext,
              definition = PreferencesGlanceStateDefinition,
              glanceId = glanceId,
          )
      if (isCachedHeatmapValid(currentPrefs, fingerprint, ingestionTimes.isEmpty())) {
        return Result.success()
      }

      val (hasData, imagePath, ingestionCount) =
          renderOrDeleteHeatmap(
              ingestionTimes,
              today,
              zone,
              isDarkMode,
              accentColor,
              appWidgetId,
          )
      updateAppWidgetState(
          context = applicationContext,
          definition = PreferencesGlanceStateDefinition,
          glanceId = glanceId,
      ) { prefs ->
        prefs.toMutablePreferences().apply {
          this[HeatmapWidgetKeys.HAS_DATA] = hasData
          this[HeatmapWidgetKeys.IS_LOADING] = false
          this[HeatmapWidgetKeys.INGESTION_COUNT] = ingestionCount
          this[HeatmapWidgetKeys.HEATMAP_FINGERPRINT] = fingerprint
          if (imagePath != null) {
            this[HeatmapWidgetKeys.HEATMAP_IMAGE_PATH] = imagePath
            this[HeatmapWidgetKeys.HEATMAP_IMAGE_VERSION] = System.nanoTime()
          } else {
            remove(HeatmapWidgetKeys.HEATMAP_IMAGE_PATH)
            remove(HeatmapWidgetKeys.HEATMAP_IMAGE_VERSION)
          }
        }
      }
      HeatmapAppWidget().update(applicationContext, glanceId)
    }
    return Result.success()
  }

  private suspend fun clearLoadingStateSafely(entryPoint: WidgetEntryPoint, appWidgetId: Int) {
    try {
      WidgetPrivacy.mutex.withLock {
        if (entryPoint.userPreferences().isLockEnabledFlow.first()) {
          HeatmapAppWidget().updateAllPrivate(applicationContext)
          return
        }
        val glanceId = GlanceAppWidgetManager(applicationContext).getGlanceIdBy(appWidgetId)
        updateAppWidgetState(
            context = applicationContext,
            definition = PreferencesGlanceStateDefinition,
            glanceId = glanceId,
        ) { prefs ->
          prefs.toMutablePreferences().apply { this[HeatmapWidgetKeys.IS_LOADING] = false }
        }
        HeatmapAppWidget().update(applicationContext, glanceId)
      }
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      Log.w(TAG, "Failed to clear loading state for heatmap widget $appWidgetId", e)
    }
  }

  private fun isCachedHeatmapValid(
      currentPrefs: androidx.datastore.preferences.core.Preferences,
      fingerprint: String,
      isEmpty: Boolean,
  ): Boolean {
    val existingLoading = currentPrefs[HeatmapWidgetKeys.IS_LOADING] ?: true
    if (existingLoading || currentPrefs[HeatmapWidgetKeys.HEATMAP_FINGERPRINT] != fingerprint) {
      return false
    }
    val existingPath = currentPrefs[HeatmapWidgetKeys.HEATMAP_IMAGE_PATH]
    val existingHasData = currentPrefs[HeatmapWidgetKeys.HAS_DATA] ?: false
    return if (isEmpty) {
      !existingHasData && existingPath == null
    } else {
      existingHasData && existingPath != null && File(existingPath).exists()
    }
  }

  private fun renderOrDeleteHeatmap(
      ingestionTimes: List<Instant>,
      today: LocalDate,
      zone: ZoneId,
      isDarkMode: Boolean,
      accentColor: Int?,
      appWidgetId: Int,
  ): Triple<Boolean, String?, String> =
      if (ingestionTimes.isNotEmpty()) {
        val path =
            generateHeatmapGraph(
                applicationContext,
                ingestionTimes,
                today,
                zone,
                isDarkMode,
                accentColor,
                appWidgetId,
            )
        Triple(true, path, ingestionTimes.size.toString())
      } else {
        deleteWidgetCacheFiles(applicationContext, "widget_heatmap", appWidgetId)
        Triple(false, null, "0")
      }

  private fun computeFingerprint(
      today: LocalDate,
      isDarkMode: Boolean,
      accentColor: Int?,
      ingestionTimes: List<Instant>,
      zone: ZoneId,
      locale: java.util.Locale = java.util.Locale.getDefault(),
  ): String {
    var hash = 1125899906842597L
    for (time in ingestionTimes) {
      hash = hash * 31L + time.toEpochMilli()
    }
    return "v4_${today}_${zone.id}_${locale.toLanguageTag()}_${isDarkMode}_${accentColor}_${ingestionTimes.size}_$hash"
  }

  private fun generateHeatmapGraph(
      context: Context,
      ingestionTimes: List<Instant>,
      today: LocalDate,
      zone: ZoneId,
      isDarkMode: Boolean,
      accentColor: Int?,
      appWidgetId: Int,
  ): String {
    val model =
        WidgetHeatmapModel.build(
            today = today,
            ingestionDates = ingestionTimes.map { it.atZone(zone).toLocalDate() },
            weeks = 53,
        )

    // Render at ~1077×169 ARGB_8888 (≈ 728 KB), leaving healthy headroom under Binder 1 MB limit.
    val monthLabelHeight = 22f
    val cellSize = 17f
    val cellGap = 3f
    val cornerRadius = 3.5f
    val leftPadding = 10f
    val rightPadding = 10f
    val topPadding = monthLabelHeight + 4f
    val bottomPadding = 6f
    val gridWidth = model.weeks * cellSize + (model.weeks - 1).coerceAtLeast(0) * cellGap
    val width = kotlin.math.ceil((leftPadding + gridWidth + rightPadding).toDouble()).toInt()
    val gridHeight = topPadding + 7 * cellSize + 6 * cellGap + bottomPadding
    val height = kotlin.math.ceil(gridHeight.toDouble()).toInt().coerceAtLeast(120)
    val bitmap = createBitmap(width, height)
    val canvas = Canvas(bitmap)

    // Color palette: empty + INTENSITY_BUCKETS shades.
    val emptyColor = if (isDarkMode) Color.rgb(22, 27, 34) else Color.rgb(235, 237, 240)
    val palette = heatmapPalette(isDarkMode, emptyColor, accentColor)

    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val todayStrokePaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = if (isDarkMode) Color.argb(220, 255, 255, 255) else Color.argb(180, 24, 24, 28)
          style = Paint.Style.STROKE
          strokeWidth = 2f
        }

    // Draw cells (skip future days in the trailing week so they aren't mistaken for zero-activity).
    val cellRect = RectF()
    for (cell in model.cells) {
      if (cell.isFuture) continue
      val x = leftPadding + cell.column * (cellSize + cellGap)
      val y = topPadding + cell.row * (cellSize + cellGap)
      paint.color =
          if (cell.intensity == 0) {
            emptyColor
          } else {
            palette[(cell.intensity - 1).coerceIn(0, palette.size - 1)]
          }
      cellRect.set(x, y, x + cellSize, y + cellSize)
      canvas.drawRoundRect(cellRect, cornerRadius, cornerRadius, paint)
      if (cell.isToday) {
        cellRect.inset(1f, 1f)
        canvas.drawRoundRect(cellRect, cornerRadius, cornerRadius, todayStrokePaint)
      }
    }

    // Draw month labels along the top.
    val monthPaint =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = if (isDarkMode) Color.argb(210, 255, 255, 255) else Color.argb(200, 0, 0, 0)
          textSize = 19f
          textAlign = Paint.Align.LEFT
        }
    for (label in model.monthLabels) {
      val x = leftPadding + label.column * (cellSize + cellGap)
      val text =
          label.month.getDisplayName(
              java.time.format.TextStyle.SHORT,
              java.util.Locale.getDefault(),
          )
      canvas.drawText(text, x, monthLabelHeight - 3f, monthPaint)
    }

    return saveHeatmapBitmapAtomically(context, appWidgetId, bitmap)
  }

  private fun saveHeatmapBitmapAtomically(
      context: Context,
      appWidgetId: Int,
      bitmap: Bitmap,
  ): String {
    val file = File(context.cacheDir, "widget_heatmap_$appWidgetId.png")
    val tmpFile = File(context.cacheDir, "widget_heatmap_${appWidgetId}_tmp.png")
    try {
      FileOutputStream(tmpFile).use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
      }
      if (!tmpFile.renameTo(file)) {
        tmpFile.copyTo(file, overwrite = true)
        tmpFile.delete()
      }
    } finally {
      if (tmpFile.exists()) tmpFile.delete()
      bitmap.recycle()
    }
    return file.absolutePath
  }
}

fun enqueueHeatmapRefresh(context: Context, appWidgetId: Int) {
  if (!isRegisteredWidget(context, HeatmapWidgetProvider::class.java, appWidgetId)) return
  val work =
      OneTimeWorkRequestBuilder<HeatmapWidgetWorker>()
          .setInputData(workDataOf(HeatmapWorkerInput.APP_WIDGET_ID to appWidgetId))
          .build()

  WorkManager.getInstance(context)
      .enqueueUniqueWork(
          "heatmap-widget-refresh-$appWidgetId",
          ExistingWorkPolicy.REPLACE,
          work,
      )
}
