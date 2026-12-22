package foo.pilz.freaklog.data.webhook

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Per-key coroutine mutex with reference-counted cleanup so idle entries are evicted promptly.
 * [withLocks] acquires distinct keys in sorted order to prevent deadlocks across overlapping calls.
 */
internal class KeyedMutex<K : Comparable<K>> {
  private class Entry(val mutex: Mutex = Mutex(), var waiters: Int = 0)

  private val entries = mutableMapOf<K, Entry>()

  suspend fun <T> withLock(key: K, action: suspend () -> T): T {
    val entry = synchronized(entries) { entries.getOrPut(key) { Entry() }.also { it.waiters++ } }
    return try {
      entry.mutex.withLock { action() }
    } finally {
      synchronized(entries) {
        entry.waiters--
        if (entry.waiters == 0 && entries[key] === entry) {
          entries.remove(key)
        }
      }
    }
  }

  suspend fun <T> withLocks(keys: Collection<K>, action: suspend () -> T): T {
    val ordered = keys.distinct().sorted()
    suspend fun acquire(index: Int): T =
        if (index >= ordered.size) action() else withLock(ordered[index]) { acquire(index + 1) }
    return acquire(0)
  }
}
