package foo.pilz.freaklog.data.ai.anodyne

import android.util.JsonReader
import android.util.JsonToken
import foo.pilz.freaklog.data.ai.provider.AiException
import foo.pilz.freaklog.data.ai.provider.AiHttp
import java.io.FilterInputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** One entry of the anodyne.wiki substance index. */
data class AnodyneIndexEntry(
    val title: String,
    val aliases: List<String>,
    val classes: List<String>,
)

/**
 * Client for the AnodyneWiki API (https://anodyne.wiki/api), or any server that offers the same
 * endpoints. Substance pages can be several megabytes (mostly embedded experience reports), so they
 * are read with a streaming parser that keeps only the fields useful for harm reduction.
 */
@Singleton
class AnodyneWikiClient @Inject constructor() {
  companion object {
    private const val MAX_RESPONSE_BYTES = 16L * 1024 * 1024
    private const val MAX_TEXT_CHARS = 1500
    private const val MAX_CLEAN_INPUT_CHARS = 12_000
    private const val MAX_STRUCTURED_CHARS = 6000
    private const val MAX_LIST_ITEMS = 10
    private const val MAX_USER_SUBSTANCES = 2000
    private const val MAX_PROFILE_FIELDS = 100
    private const val MAX_USER_LIST_ITEMS = 200
    private const val MAX_USER_TEXT_CHARS = 4000
    private const val INDEX_TTL_MS = 24L * 60 * 60 * 1000
    private const val MAX_CACHED_PAGES = 32
    private const val MAX_JSON_DEPTH = 64

    private val USER_PAGE_IGNORED_KEYS =
        setOf("NoBuild", "SubstanceMatrixMaxCols", "SubstanceMatrixCellW", "SubstanceMatrixCellH")

    private val USER_SUBSTANCE_LIST_FIELDS =
        mapOf(
            "Classes" to "classes",
            "Forms" to "forms",
            "Salts" to "salts",
            "Sources" to "sources",
            "Source" to "sources",
            "Indication" to "indications",
            "Indications" to "indications",
            "Effects" to "effects",
            "Adverse" to "adverse",
            "After" to "after_effects",
            "After Effects" to "after_effects",
            "Tolerance" to "tolerance",
            "Odor" to "odor",
            "Notes" to "notes",
            "Note" to "notes",
        )

    /** Free-text fields that are kept, with the key they get in the tool result. */
    private val TEXT_FIELDS =
        mapOf(
            "DurationOfAction" to "duration_of_action",
            "Biological Half-Life" to "biological_half_life",
            "Interactions" to "interactions",
            "Adverse Effects" to "adverse_effects",
            "Drug Warnings" to "drug_warnings",
            "Health Effects" to "health_effects",
            "Reported Fatal Dose" to "reported_fatal_dose",
            "Chemical Classes" to "chemical_class",
        )
    private val LIST_FIELDS =
        mapOf(
            "Abbreviation" to "abbreviations",
            "Aliases" to "aliases",
            "Classes" to "classes",
        )
    private val WHITESPACE = Regex("""\s+""")

    private fun stripHtml(text: String): String = buildString {
      var start = 0
      while (start < text.length) {
        val opening = text.indexOf('<', start)
        val closing = if (opening >= 0) text.indexOf('>', opening + 1) else -1
        if (closing < 0) {
          append(text, start, text.length)
          break
        }
        // "light <10 mg, strong >50 mg" has no tag; dropping that text would change the dose.
        val next = text[opening + 1]
        val isTag = next in 'a'..'z' || next in 'A'..'Z' || next == '/' || next == '!'
        append(text, start, if (isTag) opening else opening + 1)
        start = if (isTag) closing + 1 else opening + 1
      }
    }

    /** Removes HTML tags, wiki macros and entities from a field. */
    fun clean(text: String): String =
        stripHtml(text.take(MAX_CLEAN_INPUT_CHARS))
            .let(foo.pilz.freaklog.data.anodyne.AnodyneTextCleaner::expandMacros)
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace(WHITESPACE, " ")
            .trim()
  }

  private val indexLock = Mutex()
  private var cachedIndex: Pair<String, List<AnodyneIndexEntry>>? = null
  private var cachedAt = 0L

  private val userIndexLock = Mutex()
  private var cachedUserIndex: Pair<String, List<String>>? = null
  private var cachedUserIndexAt = 0L

  /** A cleaned page (or null for "no such page") as JSON text, so callers get their own copy. */
  private class CachedPage(val json: String?, val fetchedAt: Long)

  /** Pages are megabytes on the wire but a few KB cleaned; the assistant often asks twice. */
  private val pages =
      object : LinkedHashMap<String, CachedPage>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedPage>) =
            size > MAX_CACHED_PAGES
      }

  /** Returns the cleaned substance page, or null when the wiki has no page with that name. */
  suspend fun substance(baseUrl: String, name: String): JSONObject? {
    val key = baseUrl + "\n" + name.trim().lowercase(java.util.Locale.ROOT)
    val now = System.currentTimeMillis()
    synchronized(pages) { pages[key]?.takeIf { now - it.fetchedAt < INDEX_TTL_MS } }
        ?.let { cached ->
          return cached.json?.let(::JSONObject)
        }
    val url = AiHttp.join(baseUrl, "substance/" + encodePathSegment(name.trim()))
    val page =
        try {
          AiHttp.get(url, emptyMap()) { stream, _ -> parseSubstance(LimitedInputStream(stream)) }
        } catch (e: AiException) {
          if (e.httpCode == 404) null else throw e
        }
    synchronized(pages) { pages[key] = CachedPage(page?.toString(), now) }
    return page
  }

  /**
   * Resolves [requested] against the wiki's public user index, returning the canonical title or
   * null when no matching user page exists.
   */
  suspend fun resolveUsername(baseUrl: String, requested: String): String? {
    val q = requested.trim()
    if (q.isEmpty()) return null
    val users = userIndex(baseUrl)
    return users.firstOrNull { it.equals(q, ignoreCase = true) }
  }

  /** Returns the cleaned user page JSON, or null when the wiki has no page for [username]. */
  suspend fun userPage(baseUrl: String, username: String): JSONObject? {
    val trimmed = username.trim()
    if (trimmed.isEmpty()) return null
    val key = "user\n$baseUrl\n${trimmed.lowercase(java.util.Locale.ROOT)}"
    val now = System.currentTimeMillis()
    synchronized(pages) { pages[key]?.takeIf { now - it.fetchedAt < INDEX_TTL_MS } }
        ?.let { cached ->
          return cached.json?.let(::JSONObject)
        }
    val url = AiHttp.join(baseUrl, "user/" + encodePathSegment(trimmed))
    val page =
        try {
          AiHttp.get(url, emptyMap()) { stream, _ -> parseUserPage(LimitedInputStream(stream)) }
        } catch (e: AiException) {
          if (e.httpCode == 404) null else throw e
        }
    synchronized(pages) { pages[key] = CachedPage(page?.toString(), now) }
    return page
  }

  /** Searches titles and alternative names in the substance index. */
  suspend fun search(baseUrl: String, query: String, limit: Int): List<AnodyneIndexEntry> {
    val entries = index(baseUrl)
    return withContext(Dispatchers.Default) {
      val q = query.trim().lowercase(java.util.Locale.ROOT)
      val cap = limit.coerceIn(0, 50)
      val exact = mutableListOf<AnodyneIndexEntry>()
      val partial = mutableListOf<AnodyneIndexEntry>()
      for (entry in entries) {
        val names = listOf(entry.title) + entry.aliases
        if (names.any { it.equals(q, ignoreCase = true) }) {
          if (exact.size < cap) exact.add(entry)
        } else if (partial.size < cap && names.any { it.contains(q, ignoreCase = true) }) {
          partial.add(entry)
        }
      }
      (exact + partial).take(cap)
    }
  }

  /** Concurrent callers wait for one download instead of each fetching the whole index. */
  private suspend fun index(baseUrl: String): List<AnodyneIndexEntry> = indexLock.withLock {
    val now = System.currentTimeMillis()
    cachedIndex?.let { (url, entries) ->
      if (url == baseUrl && now - cachedAt < INDEX_TTL_MS) return@withLock entries
    }
    val json = AiHttp.getJson(AiHttp.join(baseUrl, "index/substance"), emptyMap())
    val entries = withContext(Dispatchers.Default) { parseIndex(json) }
    cachedIndex = baseUrl to entries
    cachedAt = now
    entries
  }

  private suspend fun userIndex(baseUrl: String): List<String> = userIndexLock.withLock {
    val now = System.currentTimeMillis()
    cachedUserIndex?.let { (url, entries) ->
      if (url == baseUrl && now - cachedUserIndexAt < INDEX_TTL_MS) return@withLock entries
    }
    val json = AiHttp.getJson(AiHttp.join(baseUrl, "index/user"), emptyMap())
    val entries = withContext(Dispatchers.Default) { parseUserIndex(json) }
    cachedUserIndex = baseUrl to entries
    cachedUserIndexAt = now
    entries
  }

  internal fun parseUserIndex(json: JSONObject): List<String> {
    val array =
        json.optJSONArray("Entries")
            ?: throw AiException("The wiki user index has an unexpected format.")
    if (array.length() > 50_000) throw AiException("The wiki user index has too many entries.")
    return (0 until array.length()).mapNotNull { i ->
      val obj = array.optJSONObject(i) ?: return@mapNotNull null
      if (obj.optBoolean("NoBuild", false)) return@mapNotNull null
      obj.optString("Title").takeIf { it.isNotBlank() }
    }
  }

  internal fun parseIndex(json: JSONObject): List<AnodyneIndexEntry> {
    val array =
        json.optJSONArray("Entries")
            ?: throw AiException("The wiki index has an unexpected format.")
    if (array.length() > 50_000) throw AiException("The wiki index has too many entries.")
    return (0 until array.length()).mapNotNull { i ->
      val entry = array.optJSONObject(i) ?: return@mapNotNull null
      val title = entry.optString("Title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
      val aliases = listOf("Abr", "DTitle", "LTitle").flatMap { stringsOf(entry.opt(it)) }
      AnodyneIndexEntry(title, aliases, stringsOf(entry.opt("Classes")))
    }
  }

  private fun stringsOf(value: Any?): List<String> =
      when (value) {
        is String -> listOf(value)
        is JSONArray -> (0 until value.length()).map { value.optString(it) }
        else -> emptyList()
      }.filter { it.isNotBlank() }

  /** Streams the substance object, keeping only whitelisted fields. */
  internal fun parseSubstance(stream: InputStream): JSONObject? {
    val out = JSONObject()
    var notFound = false
    JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
      reader.beginObject()
      while (reader.hasNext()) {
        val key = reader.nextName()
        when {
          key == "NotFound" -> notFound = readText(reader) == "true"
          key == "Title" -> out.put("name", readText(reader))
          key in TEXT_FIELDS ->
              readText(reader)
                  .let(::clean)
                  .takeIf { it.isNotBlank() }
                  ?.let { out.put(TEXT_FIELDS.getValue(key), it.take(MAX_TEXT_CHARS)) }
          key in LIST_FIELDS ->
              readStrings(reader)
                  .take(MAX_LIST_ITEMS)
                  .takeIf { it.isNotEmpty() }
                  ?.let { out.put(LIST_FIELDS.getValue(key), JSONArray(it)) }
          key == "Dosing Info" -> out.put("dosing", capped(readValue(reader)))
          key == "Subjective Effects" -> out.put("subjective_effects", capped(readValue(reader)))
          else -> reader.skipValue()
        }
      }
    }
    return if (notFound) null else out
  }

  /** Streams a user page JSON, preserving all profile sections and cleaned substance notes. */
  internal fun parseUserPage(stream: InputStream): JSONObject? {
    val out = JSONObject()
    val profile = JSONObject()
    val substances = JSONArray()
    var notFound = false
    JsonReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
      reader.beginObject()
      while (reader.hasNext()) {
        val key = reader.nextName()
        when (key) {
          "NotFound" -> notFound = readText(reader) == "true"
          "Title" -> out.put("username", clean(readText(reader)))
          in USER_PAGE_IGNORED_KEYS -> reader.skipValue()
          "TriedSubstances",
          "Substances" -> readUserSubstances(reader, substances)
          else -> readProfileField(reader, key, profile)
        }
      }
      reader.endObject()
    }
    if (notFound) return null
    if (profile.length() > 0) out.put("profile", profile)
    out.put("substances", substances)
    return out
  }

  private fun readProfileField(reader: JsonReader, key: String, profile: JSONObject) {
    if (profile.length() >= MAX_PROFILE_FIELDS) {
      reader.skipValue()
      return
    }
    readCleanedUserValue(reader)?.let { profile.put(key, it) }
  }

  private fun readCleanedUserValue(reader: JsonReader, depth: Int = 0): Any? {
    if (depth > MAX_JSON_DEPTH) throw AiException("The wiki page is too deeply nested.")
    return when (reader.peek()) {
      JsonToken.STRING ->
          clean(reader.nextString()).take(MAX_USER_TEXT_CHARS).takeIf { it.isNotBlank() }
      JsonToken.NUMBER -> {
        val raw = reader.nextString()
        raw.toLongOrNull() ?: raw.toDoubleOrNull()
      }
      JsonToken.BOOLEAN -> reader.nextBoolean()
      JsonToken.NULL -> {
        reader.nextNull()
        null
      }
      JsonToken.BEGIN_OBJECT -> readCleanedUserObject(reader, depth + 1)
      JsonToken.BEGIN_ARRAY -> readCleanedUserArray(reader, depth + 1)
      else -> {
        reader.skipValue()
        null
      }
    }
  }

  private fun readCleanedUserObject(reader: JsonReader, depth: Int): JSONObject? {
    val obj = JSONObject()
    reader.beginObject()
    while (reader.hasNext()) {
      val key = reader.nextName()
      if (obj.length() >= MAX_USER_LIST_ITEMS) {
        reader.skipValue()
        continue
      }
      readCleanedUserValue(reader, depth)?.let { obj.put(key, it) }
    }
    reader.endObject()
    return obj.takeIf { it.length() > 0 }
  }

  private fun readCleanedUserArray(reader: JsonReader, depth: Int): JSONArray? {
    val arr = JSONArray()
    reader.beginArray()
    while (reader.hasNext()) {
      if (arr.length() >= MAX_USER_LIST_ITEMS) {
        reader.skipValue()
        continue
      }
      readCleanedUserValue(reader, depth)?.let { arr.put(it) }
    }
    reader.endArray()
    return arr.takeIf { it.length() > 0 }
  }

  private fun readUserSubstances(reader: JsonReader, target: JSONArray) {
    if (reader.peek() != JsonToken.BEGIN_ARRAY) {
      reader.skipValue()
      return
    }
    reader.beginArray()
    while (reader.hasNext()) {
      if (target.length() >= MAX_USER_SUBSTANCES || reader.peek() != JsonToken.BEGIN_OBJECT) {
        reader.skipValue()
        continue
      }
      readSingleUserSubstance(reader)?.let { target.put(it) }
    }
    reader.endArray()
  }

  private fun readSingleUserSubstance(reader: JsonReader): JSONObject? {
    var name = ""
    val routes = JSONArray()
    val doseEffects = JSONArray()
    val listBuckets = linkedMapOf<String, MutableList<String>>()
    val extraFields = linkedMapOf<String, Any>()
    reader.beginObject()
    while (reader.hasNext()) {
      val key = reader.nextName()
      when {
        key == "Name" -> name = clean(readText(reader))
        key == "Routes" || key == "Dosage" || key == "Dosages" ->
            readUserRoutesOrDosages(
                reader,
                routes,
                listBuckets.getOrPut("dosages") { mutableListOf() },
            )
        key == "DEffects" -> readDoseEffects(reader, doseEffects)
        key in USER_SUBSTANCE_LIST_FIELDS -> {
          val outKey = USER_SUBSTANCE_LIST_FIELDS.getValue(key)
          val bucket = listBuckets.getOrPut(outKey) { mutableListOf() }
          readStrings(reader)
              .map { clean(it).take(MAX_USER_TEXT_CHARS) }
              .filter { it.isNotBlank() }
              .forEach { if (bucket.size < MAX_USER_LIST_ITEMS) bucket.add(it) }
        }
        key == "Composite" -> {
          val value = readCleanedUserValue(reader)
          if (value != null && value != false) extraFields["composite"] = value
        }
        else -> readCleanedUserValue(reader)?.let { extraFields[key] = it }
      }
    }
    reader.endObject()
    if (name.isBlank()) return null
    val item = JSONObject().put("name", name)
    if (routes.length() > 0) item.put("routes", routes)
    if (doseEffects.length() > 0) item.put("dose_effects", doseEffects)
    listBuckets.forEach { (k, values) -> if (values.isNotEmpty()) item.put(k, JSONArray(values)) }
    extraFields.forEach { (k, value) -> if (!item.has(k)) item.put(k, value) }
    return item
  }

  private fun readUserRoutesOrDosages(
      reader: JsonReader,
      routesTarget: JSONArray,
      dosagesTarget: MutableList<String>,
  ) {
    if (reader.peek() != JsonToken.BEGIN_ARRAY) {
      clean(readText(reader))
          .take(MAX_USER_TEXT_CHARS)
          .takeIf { it.isNotBlank() && dosagesTarget.size < MAX_USER_LIST_ITEMS }
          ?.let(dosagesTarget::add)
      return
    }
    reader.beginArray()
    while (reader.hasNext()) {
      when (reader.peek()) {
        JsonToken.BEGIN_OBJECT ->
            if (routesTarget.length() < MAX_USER_LIST_ITEMS) {
              readSingleRoute(reader)?.let { routesTarget.put(it) }
            } else {
              reader.skipValue()
            }
        JsonToken.STRING,
        JsonToken.NUMBER ->
            clean(reader.nextString())
                .take(MAX_USER_TEXT_CHARS)
                .takeIf { it.isNotBlank() && dosagesTarget.size < MAX_USER_LIST_ITEMS }
                ?.let(dosagesTarget::add)
        else -> reader.skipValue()
      }
    }
    reader.endArray()
  }

  private fun readSingleRoute(reader: JsonReader): JSONObject? {
    val route = JSONObject()
    var name = ""
    reader.beginObject()
    while (reader.hasNext()) {
      val key = reader.nextName()
      when (key) {
        "Name" -> name = clean(readText(reader)).take(MAX_USER_TEXT_CHARS)
        "Dosage",
        "Dosages",
        "Dose" -> putCleanedText(route, "dosage", reader)
        "Onset" -> putCleanedText(route, "onset", reader)
        "Comeup" -> putCleanedText(route, "comeup", reader)
        "Peak" -> putCleanedText(route, "peak", reader)
        "Offset" -> putCleanedText(route, "offset", reader)
        "Duration",
        "Active" -> putCleanedText(route, "duration", reader)
        "After" -> putCleanedText(route, "after", reader)
        "Notes",
        "Note" -> putCleanedText(route, "notes", reader)
        else -> readCleanedUserValue(reader)?.let { route.put(key, it) }
      }
    }
    reader.endObject()
    return if (name.isBlank()) null else route.put("name", name)
  }

  private fun putCleanedText(target: JSONObject, outKey: String, reader: JsonReader) {
    clean(readText(reader))
        .take(MAX_USER_TEXT_CHARS)
        .takeIf { it.isNotBlank() }
        ?.let { target.put(outKey, it) }
  }

  private fun readDoseEffects(reader: JsonReader, target: JSONArray) {
    if (reader.peek() != JsonToken.BEGIN_ARRAY) {
      reader.skipValue()
      return
    }
    reader.beginArray()
    while (reader.hasNext()) {
      if (target.length() >= MAX_USER_LIST_ITEMS || reader.peek() != JsonToken.BEGIN_OBJECT) {
        reader.skipValue()
        continue
      }
      var dosage = ""
      val effects = mutableListOf<String>()
      val extras = linkedMapOf<String, Any>()
      reader.beginObject()
      while (reader.hasNext()) {
        when (val key = reader.nextName()) {
          "Dosage" -> dosage = clean(readText(reader)).take(MAX_USER_TEXT_CHARS)
          "Effects" ->
              readStrings(reader)
                  .map { clean(it).take(MAX_USER_TEXT_CHARS) }
                  .filter { it.isNotBlank() }
                  .take(MAX_USER_LIST_ITEMS)
                  .let(effects::addAll)
          else -> readCleanedUserValue(reader)?.let { extras[key] = it }
        }
      }
      reader.endObject()
      if (effects.isNotEmpty() || extras.isNotEmpty()) {
        val group = JSONObject().put("dosage", dosage).put("effects", JSONArray(effects))
        extras.forEach { (k, value) -> group.put(k, value) }
        target.put(group)
      }
    }
    reader.endArray()
  }

  /**
   * Tool results stay in the chat history and are re-sent with every request, so a huge structured
   * block becomes truncated text instead.
   */
  private fun capped(value: Any): Any {
    val text = value.toString()
    return if (text.length <= MAX_STRUCTURED_CHARS) {
      value
    } else {
      text.take(MAX_STRUCTURED_CHARS) + "… (truncated)"
    }
  }

  /** Reads a string, number, boolean or array of strings as one string. */
  private fun readText(reader: JsonReader): String =
      when (reader.peek()) {
        JsonToken.STRING,
        JsonToken.NUMBER -> reader.nextString()
        JsonToken.BOOLEAN -> reader.nextBoolean().toString()
        JsonToken.BEGIN_ARRAY -> readStrings(reader).joinToString("; ")
        else -> {
          reader.skipValue()
          ""
        }
      }

  private fun readStrings(reader: JsonReader): List<String> {
    if (reader.peek() != JsonToken.BEGIN_ARRAY)
        return listOf(readText(reader)).filter { it.isNotBlank() }
    val result = mutableListOf<String>()
    reader.beginArray()
    while (reader.hasNext()) {
      if (reader.peek() == JsonToken.STRING) result += reader.nextString() else reader.skipValue()
    }
    reader.endArray()
    return result.filter { it.isNotBlank() }
  }

  /** Reads any small JSON value into org.json types with bounded recursion depth. */
  private fun readValue(reader: JsonReader, depth: Int = 0): Any {
    if (depth > MAX_JSON_DEPTH) throw AiException("The wiki page is too deeply nested.")
    return when (reader.peek()) {
      JsonToken.BEGIN_OBJECT ->
          JSONObject().also { obj ->
            reader.beginObject()
            while (reader.hasNext()) obj.put(reader.nextName(), readValue(reader, depth + 1))
            reader.endObject()
          }
      JsonToken.BEGIN_ARRAY ->
          JSONArray().also { arr ->
            reader.beginArray()
            while (reader.hasNext()) arr.put(readValue(reader, depth + 1))
            reader.endArray()
          }
      JsonToken.NUMBER -> reader.nextDouble()
      JsonToken.BOOLEAN -> reader.nextBoolean()
      JsonToken.NULL -> {
        reader.nextNull()
        JSONObject.NULL
      }
      else -> clean(reader.nextString())
    }
  }

  private fun encodePathSegment(segment: String): String =
      URLEncoder.encode(segment, Charsets.UTF_8.name()).replace("+", "%20")

  /** Fails instead of reading an unexpectedly huge response to the end. */
  private class LimitedInputStream(input: InputStream) : FilterInputStream(input) {
    private var count = 0L

    override fun read(): Int = super.read().also { if (it >= 0) add(1) }

    override fun read(b: ByteArray, off: Int, len: Int): Int =
        super.read(b, off, len).also { if (it > 0) add(it) }

    private fun add(n: Int) {
      count += n
      if (count > MAX_RESPONSE_BYTES) throw AiException("The wiki page is too large.")
    }
  }
}
