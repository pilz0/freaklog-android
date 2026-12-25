package foo.pilz.freaklog.data.anodyne

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import foo.pilz.freaklog.data.ai.profiles.isInsecureRemoteUrl
import foo.pilz.freaklog.data.ai.provider.AiException
import foo.pilz.freaklog.data.ai.provider.AiHttp
import foo.pilz.freaklog.data.anodyne.model.AnodyneIndexEntry
import foo.pilz.freaklog.data.anodyne.model.AnodyneSubstance
import foo.pilz.freaklog.data.anodyne.model.AnodyneUserNote
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

@Singleton
class AnodyneRepository
@Inject
constructor(
    @ApplicationContext private val context: Context,
    private val userPreferences: UserPreferences,
) {
  private class CachedEntry<T>(
      val value: T,
      val cachedAtMs: Long,
      val fileLastModifiedMs: Long,
      val baseUrl: String = "",
  )

  private val substanceCacheLock = Any()
  private val substanceMemoryCache =
      object : LinkedHashMap<String, CachedEntry<AnodyneSubstance>>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, CachedEntry<AnodyneSubstance>>
        ) = size > MAX_SUBSTANCE_MEMORY_CACHE
      }
  @Volatile private var indexMemoryCache: CachedEntry<List<AnodyneIndexEntry>>? = null
  @Volatile private var userNotesMemoryCache: CachedEntry<List<AnodyneUserNote>>? = null

  companion object {
    const val DEFAULT_INSTANCE_URL = "https://anodyne.wiki"
    private const val MAX_USERNAME_LENGTH = 64
    private const val MAX_SUBSTANCE_MEMORY_CACHE = 64
    private const val MAX_USER_NOTES_USERS = 100
    private const val CACHE_KEY_PREFIX_LEN = 48
    private const val CACHE_KEY_HASH_BYTES = 6
    private const val SUBSTANCE_TTL_MS = 7L * 24 * 60 * 60 * 1000
    private const val INDEX_TTL_MS = 24L * 60 * 60 * 1000
    private const val USER_NOTES_TTL_MS = 24L * 60 * 60 * 1000
    private const val USER_NOTES_FETCH_CONCURRENCY = 4
    private val UNSAFE_CACHE_KEY_REGEX = Regex("[^a-z0-9]")

    fun normalizeUsername(raw: String): String? {
      val trimmed = raw.trim()
      if (trimmed.isEmpty() || trimmed.length > MAX_USERNAME_LENGTH) return null
      if (trimmed == "." || trimmed == ".." || trimmed.contains("..")) return null
      val hasForbidden = trimmed.any { ch ->
        ch.isISOControl() || ch == '/' || ch == '\\' || ch == '?' || ch == '#'
      }
      return if (hasForbidden) null else trimmed
    }

    /** Link to the user page of [username] on the instance at [baseUrl]. */
    fun userPageUrl(baseUrl: String, username: String): String =
        "$baseUrl/user/" + URLEncoder.encode(username.trim(), "UTF-8").replace("+", "%20")

    fun normalizeUrl(raw: String): String? {
      var text = raw.trim()
      if (text.isBlank()) return null
      if (!text.contains("://")) {
        text = "https://$text"
      }
      while (text.endsWith("/")) {
        text = text.dropLast(1)
      }
      return try {
        val uri = URI(text)
        val parsed = URL(text)
        val proto = parsed.protocol?.lowercase(Locale.ROOT)
        if (proto != "http" && proto != "https") return null
        if (
            parsed.host.isNullOrBlank() ||
                parsed.query != null ||
                uri.rawUserInfo != null ||
                parsed.userInfo != null ||
                uri.fragment != null
        ) {
          return null
        }
        if (isInsecureRemoteUrl(text)) return null
        text.removeSuffix("/api")
      } catch (_: Exception) {
        null
      }
    }

    /** What to tell the user after a [lookup] that found no page, or null if it found one. */
    fun lookupProblem(result: Result<AnodyneSubstance?>): String? =
        when {
          result.isFailure ->
              "Couldn't reach AnodyneWiki. Check your connection or the instance URL."
          result.getOrNull() == null -> "AnodyneWiki has no page for this substance."
          else -> null
        }

    /** Link to the wiki page of [title] on the instance at [baseUrl]. */
    fun substancePageUrl(baseUrl: String, title: String): String =
        "$baseUrl/substance/" + URLEncoder.encode(title.trim(), "UTF-8").replace("+", "%20")
  }

  private val cacheDir: File
    get() = File(context.cacheDir, "AnodyneWiki").apply { if (!exists()) mkdirs() }

  private val fileWriteLock = Any()

  suspend fun getBaseUrl(): String {
    return userPreferences.anodyneBaseUrlFlow.first().ifBlank { DEFAULT_INSTANCE_URL }
  }

  suspend fun isAutoLoadEnabled(): Boolean {
    return userPreferences.anodyneAutoLoadEnabledFlow.first()
  }

  fun cachedLookup(name: String): AnodyneSubstance? =
      readCachedSubstance(name, expectedBaseUrl = null, allowExpired = false)

  private fun readCachedSubstance(
      name: String,
      expectedBaseUrl: String?,
      allowExpired: Boolean,
  ): AnodyneSubstance? {
    val file = getSubstanceCacheFile(name)
    val key = safeCacheKey(name)
    val memKey = expectedBaseUrl?.let { "$it|$key" }
    if (!file.exists()) {
      synchronized(substanceCacheLock) {
        if (memKey != null) {
          substanceMemoryCache.remove(memKey)
        } else {
          substanceMemoryCache.keys.removeAll { it.endsWith("|$key") }
        }
      }
      return null
    }
    val now = System.currentTimeMillis()
    val lastMod = file.lastModified()
    if (!allowExpired && now - lastMod > SUBSTANCE_TTL_MS) return null
    if (memKey != null) {
      synchronized(substanceCacheLock) {
        substanceMemoryCache[memKey]?.let { entry ->
          if (
              entry.fileLastModifiedMs == lastMod &&
                  (allowExpired || now - entry.cachedAtMs <= SUBSTANCE_TTL_MS)
          ) {
            return entry.value
          }
        }
      }
    }
    return try {
      val json = JSONObject(file.readText())
      val parsed = AnodyneParser.parseSubstance(json)
      if (parsed != null && memKey != null) {
        synchronized(substanceCacheLock) {
          substanceMemoryCache[memKey] = CachedEntry(parsed, lastMod, lastMod, expectedBaseUrl)
        }
      }
      parsed
    } catch (_: Exception) {
      null
    }
  }

  suspend fun lookup(
      name: String,
      otherNames: List<String> = emptyList(),
  ): Result<AnodyneSubstance?> =
      withContext(Dispatchers.IO) {
        val baseUrl = getBaseUrl()
        readCachedSubstance(name, expectedBaseUrl = baseUrl, allowExpired = false)?.let {
          return@withContext Result.success(it)
        }
        try {
          Result.success(fetchAndCache(baseUrl, name, otherNames))
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          readCachedSubstance(name, expectedBaseUrl = baseUrl, allowExpired = true)?.let {
            return@withContext Result.success(it)
          }
          // Offline or a broken page: report it, don't claim the wiki has no page.
          Result.failure(e)
        }
      }

  private suspend fun fetchAndCache(
      baseUrl: String,
      name: String,
      otherNames: List<String>,
  ): AnodyneSubstance? {
    fetchSubstance(baseUrl, name)?.let { (json, sub) ->
      saveSubstanceToCache(baseUrl, name, json, sub)
      return sub
    }

    // Try the index for an alias match.
    val indexEntries = getIndexEntries().getOrThrow()
    val allSearchNames = listOf(name) + otherNames
    val match = indexEntries.firstOrNull { entry ->
      allSearchNames.any { entry.matches(it) }
    }

    if (match != null && !match.title.equals(name, ignoreCase = true)) {
      fetchSubstance(baseUrl, match.title)?.let { (json, sub) ->
        saveSubstanceToCache(baseUrl, name, json, sub)
        saveSubstanceToCache(baseUrl, match.title, json, sub)
        return sub
      }
    }

    return null
  }

  /** The raw page and its parsed form, or null when the wiki has no such page. */
  private suspend fun fetchSubstance(
      baseUrl: String,
      title: String,
  ): Pair<JSONObject, AnodyneSubstance>? {
    val encoded = URLEncoder.encode(title.trim(), "UTF-8").replace("+", "%20")
    val json =
        try {
          AiHttp.getJson("$baseUrl/api/substance/$encoded", emptyMap())
        } catch (e: AiException) {
          if (e.httpCode == 404) return null else throw e
        }
    return AnodyneParser.parseSubstance(json)?.let { json to it }
  }

  suspend fun getIndexEntries(): Result<List<AnodyneIndexEntry>> =
      withContext(Dispatchers.IO) {
        val baseUrl = getBaseUrl()
        val indexFile = File(cacheDir, "index.json")
        val now = System.currentTimeMillis()
        if (indexFile.exists() && now - indexFile.lastModified() < INDEX_TTL_MS) {
          val lastMod = indexFile.lastModified()
          indexMemoryCache?.let { entry ->
            if (
                entry.baseUrl == baseUrl &&
                    entry.fileLastModifiedMs == lastMod &&
                    now - entry.cachedAtMs < INDEX_TTL_MS
            ) {
              return@withContext Result.success(entry.value)
            }
          }
          readIndexFile(indexFile, baseUrl)?.let {
            return@withContext Result.success(it)
          }
        }

        try {
          val url = "$baseUrl/api/index/substance"
          val json = AiHttp.getJson(url, emptyMap())
          writeAtomic(indexFile, json.toString())
          val entries = AnodyneParser.parseIndex(json)
          val savedAt = System.currentTimeMillis()
          indexMemoryCache = CachedEntry(entries, savedAt, indexFile.lastModified(), baseUrl)
          Result.success(entries)
        } catch (ce: CancellationException) {
          throw ce
        } catch (e: Exception) {
          if (indexFile.exists()) {
            readIndexFile(indexFile, baseUrl)?.let {
              return@withContext Result.success(it)
            }
          }
          Result.failure(e)
        }
      }

  private fun readIndexFile(indexFile: File, baseUrl: String): List<AnodyneIndexEntry>? =
      try {
        val lastMod = indexFile.lastModified()
        val json = JSONObject(indexFile.readText())
        val entries = AnodyneParser.parseIndex(json)
        indexMemoryCache = CachedEntry(entries, lastMod, lastMod, baseUrl)
        entries
      } catch (_: Exception) {
        null
      }

  suspend fun getUserNotes(names: List<String>): Result<List<AnodyneUserNote>> =
      withContext(Dispatchers.IO) {
        val baseUrl = getBaseUrl()
        val notesFile = File(cacheDir, "user_notes.json")
        val now = System.currentTimeMillis()

        if (notesFile.exists() && now - notesFile.lastModified() < USER_NOTES_TTL_MS) {
          val lastMod = notesFile.lastModified()
          userNotesMemoryCache?.let { entry ->
            if (
                entry.baseUrl == baseUrl &&
                    entry.fileLastModifiedMs == lastMod &&
                    now - entry.cachedAtMs < USER_NOTES_TTL_MS
            ) {
              return@withContext Result.success(filterNotes(entry.value, names))
            }
          }
          readUserNotesFile(notesFile, baseUrl)?.let {
            return@withContext Result.success(filterNotes(it, names))
          }
        }

        try {
          val indexUrl = "$baseUrl/api/index/user"
          val indexJson = AiHttp.getJson(indexUrl, emptyMap())
          val entries = indexJson.optJSONArray("Entries") ?: JSONArray()
          val titles =
              (0 until entries.length())
                  .mapNotNull { i ->
                    val entryObj = entries.optJSONObject(i) ?: return@mapNotNull null
                    if (entryObj.optBoolean("NoBuild", false)) return@mapNotNull null
                    normalizeUsername(entryObj.optString("Title"))
                  }
                  .distinct()
                  .take(MAX_USER_NOTES_USERS)
          val semaphore = Semaphore(USER_NOTES_FETCH_CONCURRENCY)
          val fetchedUsers = coroutineScope {
            titles
                .map { userTitle ->
                  async {
                    semaphore.withPermit {
                      val encodedUser = URLEncoder.encode(userTitle, "UTF-8").replace("+", "%20")
                      val userUrl = "$baseUrl/api/user/$encodedUser"
                      try {
                        val userJson = AiHttp.getJson(userUrl, emptyMap())
                        userJson to AnodyneParser.parseUserNotes(userJson)
                      } catch (ce: CancellationException) {
                        throw ce
                      } catch (e: Exception) {
                        // Skip a user page the server can't deliver. Losing the connection fails
                        // the whole load instead, so a partial list isn't cached for a day.
                        if (e.cause is IOException || (e is IOException && e !is AiException)) {
                          throw e
                        }
                        null
                      }
                    }
                  }
                }
                .awaitAll()
                .filterNotNull()
          }
          if (titles.isNotEmpty() && fetchedUsers.isEmpty()) {
            throw AiException("The wiki delivered none of its user pages.")
          }
          val collectedUserJsons = JSONArray()
          val allNotes = mutableListOf<AnodyneUserNote>()
          for ((userJson, notes) in fetchedUsers) {
            collectedUserJsons.put(userJson)
            allNotes.addAll(notes)
          }

          writeAtomic(notesFile, collectedUserJsons.toString())
          val savedAt = System.currentTimeMillis()
          userNotesMemoryCache = CachedEntry(allNotes, savedAt, notesFile.lastModified(), baseUrl)
          Result.success(filterNotes(allNotes, names))
        } catch (ce: CancellationException) {
          throw ce
        } catch (e: Exception) {
          if (notesFile.exists()) {
            readUserNotesFile(notesFile, baseUrl)?.let {
              return@withContext Result.success(filterNotes(it, names))
            }
          }
          Result.failure(e)
        }
      }

  private fun readUserNotesFile(notesFile: File, baseUrl: String): List<AnodyneUserNote>? =
      try {
        val lastMod = notesFile.lastModified()
        val arr = JSONArray(notesFile.readText())
        val cachedNotes = mutableListOf<AnodyneUserNote>()
        for (i in 0 until arr.length()) {
          val obj = arr.optJSONObject(i) ?: continue
          cachedNotes.addAll(AnodyneParser.parseUserNotes(obj))
        }
        userNotesMemoryCache = CachedEntry(cachedNotes, lastMod, lastMod, baseUrl)
        cachedNotes
      } catch (_: Exception) {
        null
      }

  private fun filterNotes(
      notes: List<AnodyneUserNote>,
      names: List<String>,
  ): List<AnodyneUserNote> {
    val nameSet = names.map { it.lowercase(Locale.ROOT) }.toSet()
    return notes.filter { note ->
      note.hasDetails && nameSet.contains(note.substanceName.lowercase(Locale.ROOT))
    }
  }

  fun getCacheSizeBytes(): Long {
    val files = cacheDir.listFiles() ?: return 0L
    return files.sumOf { it.length() }
  }

  fun clearCache() {
    synchronized(substanceCacheLock) { substanceMemoryCache.clear() }
    indexMemoryCache = null
    userNotesMemoryCache = null
    synchronized(fileWriteLock) { cacheDir.listFiles()?.forEach { it.delete() } }
  }

  private fun safeCacheKey(name: String): String {
    val normalized = name.trim().lowercase(Locale.ROOT)
    val sanitized = normalized.replace(UNSAFE_CACHE_KEY_REGEX, "_").take(CACHE_KEY_PREFIX_LEN)
    val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
    val hashPrefix =
        digest.take(CACHE_KEY_HASH_BYTES).joinToString("") { b ->
          String.format(Locale.ROOT, "%02x", b.toInt() and 0xFF)
        }
    return "${sanitized}_$hashPrefix"
  }

  private fun getSubstanceCacheFile(name: String): File {
    // "page_": older "substance_" files held a lossy re-encoding of the page; ignore them.
    return File(cacheDir, "page_${safeCacheKey(name)}.json")
  }

  private fun writeAtomic(target: File, content: String) {
    synchronized(fileWriteLock) {
      target.parentFile?.mkdirs()
      val tmp = File(target.parentFile, "${target.name}.${System.nanoTime()}.tmp")
      try {
        tmp.writeText(content, Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
          tmp.copyTo(target, overwrite = true)
          tmp.delete()
        }
      } finally {
        if (tmp.exists()) tmp.delete()
      }
    }
  }

  /** Caches the raw page so a cached lookup parses exactly like a fresh one. */
  private fun saveSubstanceToCache(
      baseUrl: String,
      lookupKey: String,
      json: JSONObject,
      parsed: AnodyneSubstance,
  ) {
    try {
      val file = getSubstanceCacheFile(lookupKey)
      writeAtomic(file, json.toString())
      val modTime = file.lastModified()
      val memKey = "$baseUrl|${safeCacheKey(lookupKey)}"
      synchronized(substanceCacheLock) {
        substanceMemoryCache[memKey] = CachedEntry(parsed, modTime, modTime, baseUrl)
      }
    } catch (_: Exception) {
      // Best effort cache write
    }
  }
}
