package foo.pilz.freaklog.data.webhook

import android.database.sqlite.SQLiteConstraintException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Per-key coroutine mutex with reference-counted cleanup so idle entries are evicted promptly. */
internal class KeyedMutex<K : Any> {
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
}

/**
 * Held while a message link is stored, and while the links of an entry are read and the entry is
 * deleted. Otherwise a link stored in between would vanish with the entry, and its message would
 * stay online. Never held during network requests.
 */
internal val webhookLinkMutex = Mutex()

/**
 * Stores the link to a message that was just posted. If its entry was deleted in the meantime, the
 * foreign key refuses the link, and the message is deleted again.
 */
internal suspend fun WebhookService.storeLinkOrDeleteMessage(
    url: String,
    messageId: String,
    storeLink: suspend () -> Unit,
) {
  try {
    webhookLinkMutex.withLock { storeLink() }
  } catch (_: SQLiteConstraintException) {
    deleteWebhookMessage(url, messageId)
  }
}
