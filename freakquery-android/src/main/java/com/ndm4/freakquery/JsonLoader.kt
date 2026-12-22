@file:Suppress("MatchingDeclarationName")

package com.ndm4.freakquery

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

object FreakQueryLoader {
  private const val MAX_JSON_DEPTH = 64
  private const val MAX_INPUT_BYTES = 50 * 1024 * 1024

  fun loadLogs(
      json: String,
      config: FreakQueryConfig = FreakQueryConfig(),
  ): List<Map<String, Any?>> {
    val trimmed = json.trim()
    if (trimmed.isEmpty() || exceedsMaxJsonDepth(trimmed)) return emptyList()

    return try {
      when (trimmed.first()) {
        '[' -> jsonArrayToRows(JSONArray(trimmed))
        '{' -> {
          val obj = JSONObject(trimmed)
          if (obj.has("experiences")) loadJournal(obj, config) else emptyList()
        }
        else -> emptyList()
      }
    } catch (e: JSONException) {
      android.util.Log.w("FreakQueryLoader", "Failed to parse JSON input", e)
      emptyList()
    } catch (e: StackOverflowError) {
      android.util.Log.w("FreakQueryLoader", "JSON input exceeded stack depth", e)
      emptyList()
    }
  }

  fun loadLogs(file: File, config: FreakQueryConfig = FreakQueryConfig()): List<Map<String, Any?>> =
      try {
        file.inputStream().use { loadLogs(it, config) }
      } catch (e: IllegalArgumentException) {
        android.util.Log.w("FreakQueryLoader", "Rejected oversized JSON input", e)
        emptyList()
      }

  fun loadLogs(
      inputStream: InputStream,
      config: FreakQueryConfig = FreakQueryConfig(),
  ): List<Map<String, Any?>> =
      try {
        loadLogs(readBoundedUtf8(inputStream), config)
      } catch (e: IllegalArgumentException) {
        android.util.Log.w("FreakQueryLoader", "Rejected oversized JSON input", e)
        emptyList()
      }

  internal fun exceedsMaxJsonDepth(json: String): Boolean {
    var depth = 0
    var quoteChar: Char? = null
    var escaped = false
    for (ch in json) {
      if (quoteChar != null) {
        if (escaped) {
          escaped = false
        } else if (ch == '\\') {
          escaped = true
        } else if (ch == quoteChar) {
          quoteChar = null
        }
        continue
      }
      when (ch) {
        '"',
        '\'' -> quoteChar = ch
        '{',
        '[' -> if (++depth > MAX_JSON_DEPTH) return true
        '}',
        ']' -> if (depth > 0) depth--
      }
    }
    return false
  }

  private fun readBoundedUtf8(inputStream: InputStream): String {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
    while (true) {
      val read = inputStream.read(buffer)
      if (read < 0) break
      require(out.size() + read <= MAX_INPUT_BYTES) {
        "FreakQuery JSON input exceeds maximum allowed size"
      }
      out.write(buffer, 0, read)
    }
    return out.toString(Charsets.UTF_8.name())
  }

  private fun loadJournal(data: JSONObject, config: FreakQueryConfig): List<Map<String, Any?>> {
    val rows = mutableListOf<MutableMap<String, Any?>>()
    val experiences = data.optJSONArray("experiences") ?: return emptyList()

    for (i in 0 until experiences.length()) {
      val exp = experiences.optJSONObject(i)
      val ingestions = exp?.optJSONArray("ingestions")
      if (ingestions != null) {
        appendExperienceIngestions(ingestions, config, rows)
      }
    }

    return rows
  }

  private fun appendExperienceIngestions(
      ingestions: JSONArray,
      config: FreakQueryConfig,
      rows: MutableList<MutableMap<String, Any?>>,
  ) {
    for (j in 0 until ingestions.length()) {
      val ing = ingestions.optJSONObject(j)
      if (ing != null) {
        val time = jsonValue(ing, "time")
        val id = time?.toString()?.toLongOrNull() ?: (rows.size + 1).toLong()

        val row =
            linkedMapOf<String, Any?>(
                "id" to id,
                "time" to time,
                "substance" to
                    Aliases.canonicalValue(
                        config,
                        "substance",
                        jsonValue(ing, "substanceName") ?: "",
                    ),
                "route" to
                    Aliases.canonicalValue(
                        config,
                        "route",
                        jsonValue(ing, "administrationRoute") ?: "",
                    ),
                "dose" to jsonValue(ing, "dose"),
                "unit" to Aliases.canonicalValue(config, "unit", jsonValue(ing, "units") ?: ""),
            )

        jsonValue(ing, "administrationSite")?.let {
          val site = it.toString()
          if (site.isNotBlank()) row["site"] = Aliases.canonicalValue(config, "site", site)
        }
        jsonValue(ing, "notes")?.let {
          if (it.toString().isNotBlank()) row["notes"] = it
        }
        if (ing.optBoolean("isDoseAnEstimate", false)) row["estimated"] = true
        rows += row
      }
    }
  }

  private fun jsonArrayToRows(array: JSONArray): List<Map<String, Any?>> {
    val rows = mutableListOf<Map<String, Any?>>()
    for (i in 0 until array.length()) {
      val obj = array.optJSONObject(i) ?: continue
      rows += jsonObjectToMap(obj)
    }
    return rows
  }

  internal fun jsonObjectToMap(obj: JSONObject, depth: Int = 0): MutableMap<String, Any?> {
    if (depth > MAX_JSON_DEPTH) {
      throw JSONException("JSON nesting exceeds maximum depth of $MAX_JSON_DEPTH")
    }
    val out = linkedMapOf<String, Any?>()
    val keys = obj.keys()
    while (keys.hasNext()) {
      val key = keys.next()
      out[key] = convertJson(obj.opt(key), depth + 1)
    }
    return out
  }

  private fun convertJson(value: Any?, depth: Int): Any? {
    if (depth > MAX_JSON_DEPTH) {
      throw JSONException("JSON nesting exceeds maximum depth of $MAX_JSON_DEPTH")
    }
    return when (value) {
      null,
      JSONObject.NULL -> null
      is JSONObject -> jsonObjectToMap(value, depth)
      is JSONArray -> {
        val list = mutableListOf<Any?>()
        for (i in 0 until value.length()) list += convertJson(value.opt(i), depth + 1)
        list
      }
      else -> value
    }
  }

  private fun jsonValue(obj: JSONObject, key: String): Any? {
    if (!obj.has(key) || obj.isNull(key)) return null
    return convertJson(obj.opt(key), depth = 1)
  }
}
