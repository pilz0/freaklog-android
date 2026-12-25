package foo.pilz.freaklog.ui

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

object WidgetPrivacy {
  val mutex = Mutex()
}

/**
 * Shows [locked] while app lock is on. Collects [lockFlow] because a running Glance session
 * recomposes instead of starting over, so a lock changed during a session would go unnoticed.
 */
@Composable
internal fun WidgetLockGate(
    lockFlow: Flow<Boolean>,
    initiallyLocked: Boolean,
    locked: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
  val isLocked by produceState(initiallyLocked, lockFlow) { lockFlow.collect { value = it } }
  if (isLocked) locked() else content()
}

/**
 * Process-local single-entry-per-path cache so `SizeMode.Responsive` buckets share one [Bitmap]
 * instance (allowing Android 12+ `RemoteViews.BitmapCache` to serialize it once across layouts)
 * while keying by `(version, path)` to prevent stale images.
 */
internal object WidgetBitmapCache {
  private class Entry(val version: Long, val bitmap: Bitmap)

  private val entries = ConcurrentHashMap<String, Entry>()

  fun get(path: String, version: Long): Bitmap? {
    val existing = entries[path]
    if (existing != null && existing.version == version && !existing.bitmap.isRecycled) {
      return existing.bitmap
    }
    val file = File(path)
    if (!file.exists()) {
      entries.remove(path)
      return null
    }
    val effectiveVersion = if (version != 0L) version else file.lastModified()
    if (existing != null && existing.version == effectiveVersion && !existing.bitmap.isRecycled) {
      return existing.bitmap
    }
    val decoded = BitmapFactory.decodeFile(path) ?: return null
    entries[path] = Entry(effectiveVersion, decoded)
    return decoded
  }

  fun evict(path: String) {
    entries.remove(path)
  }
}

internal fun deleteWidgetCacheFiles(context: Context, prefix: String, widgetId: Int) {
  val main = File(context.cacheDir, "${prefix}_$widgetId.png")
  val tmp = File(context.cacheDir, "${prefix}_${widgetId}_tmp.png")
  WidgetBitmapCache.evict(main.absolutePath)
  if (main.exists()) main.delete()
  if (tmp.exists()) tmp.delete()
}

internal fun isRegisteredWidget(context: Context, provider: Class<*>, id: Int): Boolean =
    id > 0 &&
        id in
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, provider))

internal suspend fun GlanceAppWidget.updateAllPrivate(context: Context) {
  val manager = GlanceAppWidgetManager(context)
  for (id in manager.getGlanceIds(javaClass)) {
    updateAppWidgetState(context, PreferencesGlanceStateDefinition, id) {
      it.toMutablePreferences().apply { clear() }
    }
    val widgetId = manager.getAppWidgetId(id)
    deleteWidgetCacheFiles(context, "widget_heatmap", widgetId)
    deleteWidgetCacheFiles(context, "widget_timeline", widgetId)
    update(context, id)
  }
}

suspend fun refreshPrivateJournalPreviews(context: Context) {
  WidgetPrivacy.mutex.withLock {
    MyAppWidget().updateAllPrivate(context)
    HeatmapAppWidget().updateAllPrivate(context)
  }
}

suspend fun refreshJournalWidgets(context: Context) {
  try {
    val manager = GlanceAppWidgetManager(context)
    for (id in manager.getGlanceIds(MyAppWidget::class.java)) {
      enqueueRefresh(context, manager.getAppWidgetId(id))
    }
    for (id in manager.getGlanceIds(HeatmapAppWidget::class.java)) {
      enqueueHeatmapRefresh(context, manager.getAppWidgetId(id))
    }
  } catch (ce: CancellationException) {
    throw ce
  } catch (e: Exception) {
    Log.w("WidgetPrivacy", "Failed to refresh journal widgets", e)
  }
}
