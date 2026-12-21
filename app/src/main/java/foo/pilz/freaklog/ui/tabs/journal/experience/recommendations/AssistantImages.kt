package foo.pilz.freaklog.ui.tabs.journal.experience.recommendations

import android.content.Context
import coil3.ImageLoader
import coil3.intercept.Interceptor
import coil3.request.ErrorResult
import java.io.IOException

private val loaderLock = Any()
@Volatile private var cachedLoader: ImageLoader? = null

/** Intercept every Markdown/HTML image before Coil can fetch it or follow a redirect. */
internal fun assistantImageLoader(context: Context): ImageLoader {
  cachedLoader?.let {
    return it
  }
  return synchronized(loaderLock) {
    cachedLoader?.let {
      return@synchronized it
    }
    val appContext = context.applicationContext ?: context
    ImageLoader.Builder(appContext)
        .memoryCache(null)
        .diskCache(null)
        .components {
          add(
              Interceptor { chain ->
                ErrorResult(
                    null,
                    chain.request,
                    IOException("Images are disabled in assistant replies"),
                )
              }
          )
        }
        .build()
        .also { cachedLoader = it }
  }
}

internal fun clearAssistantImageLoaderForTest() {
  synchronized(loaderLock) {
    cachedLoader?.shutdown()
    cachedLoader = null
  }
}
