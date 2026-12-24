@file:Suppress("unused", "UNUSED_PARAMETER")

package android.util

/** Stands in for the only Android class FreakQuery uses, so it runs on a plain JVM. */
object Log {
  @JvmStatic fun w(tag: String, msg: String, tr: Throwable): Int = 0
}
