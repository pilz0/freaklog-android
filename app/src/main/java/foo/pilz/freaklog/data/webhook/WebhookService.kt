/*
 * Copyright (c) 2022-2023. Isaak Hanimann.
 * This file is part of PsychonautWiki Journal.
 *
 * PsychonautWiki Journal is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or (at
 * your option) any later version.
 *
 * PsychonautWiki Journal is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with PsychonautWiki Journal.  If not, see https://www.gnu.org/licenses/gpl-3.0.en.html.
 */

package foo.pilz.freaklog.data.webhook

import com.ndm4.freakquery.Aliases
import com.ndm4.freakquery.AnodyneAliases
import com.ndm4.freakquery.DefaultAliases
import com.ndm4.freakquery.FreakQueryConfig
import foo.pilz.freaklog.data.anodyne.AnodyneInstance
import foo.pilz.freaklog.data.freakquery.FreakQueryRepository
import foo.pilz.freaklog.ui.tabs.settings.combinations.UserPreferences
import java.io.IOException
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.URI
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

data class WebhookResult(
    val success: Boolean,
    val messageId: String?,
    val error: Exception?,
)

data class TimedNoteWebhookRequest(
    val user: String,
    val note: String,
    val experienceTitle: String? = null,
    val time: String? = null,
    val template: String = WebhookService.DEFAULT_TIMED_NOTE_TEMPLATE,
    val isHyperlinked: Boolean = false,
    val substanceInfoUrl: String = AnodyneInstance.baseUrl + "/substance/",
)

data class BloodPressureWebhookRequest(
    val user: String,
    val systolic: Double,
    val diastolic: Double,
    val experienceTitle: String? = null,
    val time: String? = null,
    val template: String = WebhookService.DEFAULT_BLOOD_PRESSURE_TEMPLATE,
    val isHyperlinked: Boolean = false,
    val substanceInfoUrl: String = AnodyneInstance.baseUrl + "/substance/",
)

/** Minimal logger seam so unit tests can avoid the Android framework. */
internal fun interface WebhookLogger {
  fun warn(tag: String, message: String)
}

private object AndroidWebhookLogger : WebhookLogger {
  override fun warn(tag: String, message: String) {
    android.util.Log.w(tag, message)
  }
}

@Singleton
class WebhookService
internal constructor(
    private val freakQueryRepository: FreakQueryRepository? = null,
    private val userPreferences: UserPreferences? = null,
    private val logger: WebhookLogger = AndroidWebhookLogger,
    private val delayMillis: suspend (Long) -> Unit = ::delay,
) {

  @Inject
  constructor(
      freakQueryRepository: FreakQueryRepository,
      userPreferences: UserPreferences,
  ) : this(freakQueryRepository, userPreferences, AndroidWebhookLogger, ::delay)

  private val sortedSubstances: List<String> by lazy {
    AnodyneAliases.map.keys.sortedByDescending { it.length }
  }
  private val sortedSubstancesSet: HashSet<String> by lazy { sortedSubstances.toHashSet() }
  private val baseHyperlinkRegex: Regex? by lazy { buildHyperlinkRegex(sortedSubstances) }
  private val webhookAliases: Map<String, Map<String, String>> by lazy {
    mapOf(
        "route" to DefaultAliases.route,
        "site" to DefaultAliases.site,
        "unit" to DefaultAliases.unit,
        "substance" to AnodyneAliases.normalizedMap,
    )
  }

  private data class WebhookDeliveryRequest(
      val url: String,
      val user: String,
      val substance: String,
      val dose: Double?,
      val units: String?,
      val isEstimate: Boolean,
      val route: String,
      val site: String?,
      val note: String?,
      val template: String,
      val isHyperlinked: Boolean,
      val substanceInfoUrl: String,
      val isEdit: Boolean,
      val messageId: String?,
      val formulation: String? = null,
      val saltForm: String? = null,
  )

  companion object {
    const val DEFAULT_TEMPLATE =
        "{user}: [{dose} {units} ]{substance}[{formulation}] via {route}[ at {site}][\n> {note}]"
    const val DEFAULT_TIMED_NOTE_TEMPLATE = "{user}[ ({experience})][ at {time}]:\n> {note}"
    const val DEFAULT_BLOOD_PRESSURE_TEMPLATE =
        "{user}[ ({experience})][ at {time}]: {systolic}/{diastolic} mmHg"
    private const val MAX_RETRIES = 3
    private const val MAX_RETRY_AFTER_MS = 15_000L
    private val TEMPLATE_BRACKET_REGEX = Regex("\\[([^\\[\\]]+)\\]")
    private val PLACEHOLDER_REGEX = Regex("\\{([a-zA-Z]+)\\}")
  }

  suspend fun sendWebhook(
      url: String,
      user: String,
      substance: String,
      dose: Double?,
      units: String?,
      isEstimate: Boolean,
      route: String,
      site: String?,
      note: String?,
      template: String,
      isHyperlinked: Boolean,
      substanceInfoUrl: String = AnodyneInstance.baseUrl + "/substance/",
      formulation: String? = null,
      saltForm: String? = null,
  ): WebhookResult {
    return sendWebhookWithRetry(
        WebhookDeliveryRequest(
            url = url,
            user = user,
            substance = substance,
            dose = dose,
            units = units,
            isEstimate = isEstimate,
            route = route,
            site = site,
            note = note,
            template = template,
            isHyperlinked = isHyperlinked,
            substanceInfoUrl = substanceInfoUrl,
            isEdit = false,
            messageId = null,
            formulation = formulation,
            saltForm = saltForm,
        )
    )
  }

  suspend fun editWebhook(
      url: String,
      messageId: String,
      user: String,
      substance: String,
      dose: Double?,
      units: String?,
      isEstimate: Boolean,
      route: String,
      site: String?,
      note: String?,
      template: String,
      isHyperlinked: Boolean,
      substanceInfoUrl: String = AnodyneInstance.baseUrl + "/substance/",
      formulation: String? = null,
      saltForm: String? = null,
  ): WebhookResult {
    return sendWebhookWithRetry(
        WebhookDeliveryRequest(
            url = url,
            user = user,
            substance = substance,
            dose = dose,
            units = units,
            isEstimate = isEstimate,
            route = route,
            site = site,
            note = note,
            template = template,
            isHyperlinked = isHyperlinked,
            substanceInfoUrl = substanceInfoUrl,
            isEdit = true,
            messageId = messageId,
            formulation = formulation,
            saltForm = saltForm,
        )
    )
  }

  suspend fun sendTimedNoteWebhook(
      url: String,
      request: TimedNoteWebhookRequest,
  ): WebhookResult {
    val payload = buildTimedNotePayload(request)
    return sendPayloadWithRetry(
        url = url,
        payload = payload,
        isEdit = false,
        messageId = null,
    )
  }

  suspend fun editTimedNoteWebhook(
      url: String,
      messageId: String,
      request: TimedNoteWebhookRequest,
  ): WebhookResult {
    val payload = buildTimedNotePayload(request)
    return sendPayloadWithRetry(
        url = url,
        payload = payload,
        isEdit = true,
        messageId = messageId,
    )
  }

  suspend fun sendBloodPressureWebhook(
      url: String,
      request: BloodPressureWebhookRequest,
  ): WebhookResult {
    val payload = buildBloodPressurePayload(request)
    return sendPayloadWithRetry(
        url = url,
        payload = payload,
        isEdit = false,
        messageId = null,
    )
  }

  suspend fun editBloodPressureWebhook(
      url: String,
      messageId: String,
      request: BloodPressureWebhookRequest,
  ): WebhookResult {
    val payload = buildBloodPressurePayload(request)
    return sendPayloadWithRetry(
        url = url,
        payload = payload,
        isEdit = true,
        messageId = messageId,
    )
  }

  suspend fun deleteWebhookMessage(url: String, messageId: String): Boolean =
      try {
        val requestUrl = messageUrl(checkedWebhookUrl(url), messageId)
        withRetries { performDeleteRequest(requestUrl) }
        true
      } catch (ce: CancellationException) {
        throw ce
      } catch (_: Exception) {
        false
      }

  private suspend fun performDeleteRequest(requestUrl: String) =
      withContext(Dispatchers.IO) {
        val connection = URI(requestUrl).toURL().openConnection() as HttpURLConnection
        try {
          connection.instanceFollowRedirects = false
          connection.requestMethod = "DELETE"
          connection.connectTimeout = 10000
          connection.readTimeout = 10000
          if (connection.responseCode !in 200..299) throw httpError(connection)
        } finally {
          connection.disconnect()
        }
      }

  private suspend fun sendWebhookWithRetry(request: WebhookDeliveryRequest): WebhookResult {
    val payload = buildWebhookPayload(request)
    return sendPayloadWithRetry(
        url = request.url,
        payload = payload,
        isEdit = request.isEdit,
        messageId = request.messageId,
    )
  }

  private suspend fun sendPayloadWithRetry(
      url: String,
      payload: JsonObject,
      isEdit: Boolean,
      messageId: String?,
  ): WebhookResult {
    // An insecure or malformed destination won't get better by retrying.
    val webhookUrl =
        try {
          checkedWebhookUrl(url)
        } catch (e: IllegalArgumentException) {
          return WebhookResult(success = false, messageId = null, error = e)
        }
    if (isEdit && (messageId == null || !isValidMessageId(messageId))) {
      return WebhookResult(
          success = false,
          messageId = null,
          error = IllegalArgumentException("Invalid webhook message id"),
      )
    }

    return try {
      val newMessageId = withRetries {
        performWebhookRequest(
            webhookUrl = webhookUrl,
            payload = payload,
            isEdit = isEdit,
            messageId = messageId,
        )
      }
      WebhookResult(success = true, messageId = newMessageId, error = null)
    } catch (ce: CancellationException) {
      throw ce
    } catch (e: Exception) {
      WebhookResult(success = false, messageId = null, error = e)
    }
  }

  /**
   * Runs [request] up to [MAX_RETRIES] times and throws its last error. Waits 1 s, then 2 s, or as
   * long as a rate-limited server asks for.
   */
  private suspend fun <T> withRetries(request: suspend () -> T): T {
    var attempt = 0
    while (true) {
      try {
        return request()
      } catch (ce: CancellationException) {
        throw ce
      } catch (e: Exception) {
        logger.warn("WebhookService", "Got error: $e")
        val canRetry =
            when (e) {
              // The server may already have posted the message; another attempt would duplicate it.
              is DeliveryUnknownException -> false
              is WebhookHttpException -> e.isTemporary
              else -> true
            }
        if (!canRetry || attempt == MAX_RETRIES - 1) throw e
        val retryAfter = (e as? WebhookHttpException)?.retryAfterMillis ?: 0L
        delayMillis(maxOf((1L shl attempt) * 1000L, retryAfter.coerceAtMost(MAX_RETRY_AFTER_MS)))
        attempt++
      }
    }
  }

  private suspend fun buildTimedNotePayload(request: TimedNoteWebhookRequest): JsonObject {
    val values =
        mapOf(
            "user" to request.user,
            "note" to request.note,
            "experience" to (request.experienceTitle ?: ""),
            "time" to (request.time ?: ""),
        )
    val finalContent =
        renderWebhookTemplate(
            template = request.template,
            values = values,
            isHyperlinked = request.isHyperlinked,
            substanceInfoUrl = request.substanceInfoUrl,
            substance = "",
        )
    return buildJsonObject { put("content", finalContent) }
  }

  private suspend fun buildBloodPressurePayload(request: BloodPressureWebhookRequest): JsonObject {
    val values =
        mapOf(
            "user" to request.user,
            "systolic" to formatNumericValue(request.systolic),
            "diastolic" to formatNumericValue(request.diastolic),
            "experience" to (request.experienceTitle ?: ""),
            "time" to (request.time ?: ""),
        )
    val finalContent =
        renderWebhookTemplate(
            template = request.template,
            values = values,
            isHyperlinked = request.isHyperlinked,
            substanceInfoUrl = request.substanceInfoUrl,
            substance = "",
        )
    return buildJsonObject { put("content", finalContent) }
  }

  private fun formatNumericValue(value: Double): String =
      if (value.isFinite() && value % 1.0 == 0.0 && value <= Long.MAX_VALUE.toDouble()) {
        value.toLong().toString()
      } else {
        value.toString()
      }

  private suspend fun buildWebhookPayload(request: WebhookDeliveryRequest): JsonObject {
    val (doseString, unitString) =
        if (request.dose != null && request.dose >= 0) {
          val formattedDose = formatNumericValue(request.dose)
          val formatted = if (request.isEstimate) "~$formattedDose" else formattedDose
          formatted to (request.units ?: "")
        } else {
          "" to ""
        }

    val displaySubstance =
        if (!request.saltForm.isNullOrBlank()) {
          "${request.substance}[${request.saltForm}]"
        } else {
          request.substance
        }
    val displayFormulation =
        if (!request.formulation.isNullOrBlank()) "[${request.formulation}]" else ""

    val values =
        mapOf(
            "user" to request.user,
            "substance" to displaySubstance,
            "dose" to doseString,
            "units" to unitString,
            "route" to request.route,
            "site" to (request.site ?: ""),
            "note" to (request.note ?: ""),
            "formulation" to displayFormulation,
        )

    val finalContent =
        renderWebhookTemplate(
            request.template,
            values,
            request.isHyperlinked,
            request.substanceInfoUrl,
            request.substance,
        )
    return buildJsonObject { put("content", finalContent) }
  }

  private suspend fun performWebhookRequest(
      webhookUrl: String,
      payload: JsonObject,
      isEdit: Boolean,
      messageId: String?,
  ): String? =
      withContext(Dispatchers.IO) {
        val requestUrl =
            if (isEdit && messageId != null) {
              URI(messageUrl(webhookUrl, messageId)).toURL()
            } else {
              val separator = if (webhookUrl.contains("?")) "&" else "?"
              URI("$webhookUrl${separator}wait=true").toURL()
            }

        val connection = requestUrl.openConnection() as HttpURLConnection
        var bodySent = false
        try {
          connection.instanceFollowRedirects = false
          if (isEdit) {
            setPatchMethod(connection)
          } else {
            connection.requestMethod = "POST"
          }
          connection.doOutput = true
          connection.connectTimeout = 10000
          connection.readTimeout = 10000
          connection.setRequestProperty("Content-Type", "application/json")

          val jsonString = payload.toString()
          connection.outputStream.use { os ->
            os.write(jsonString.toByteArray())
          }
          bodySent = true

          if (connection.responseCode !in 200..299) throw httpError(connection)

          if (!isEdit) {
            // The message is posted at this point. An unreadable reply only costs the id (so it
            // can't be edited later); throwing would retry and post it again.
            try {
              val response =
                  connection.inputStream.use { readBoundedResponse(it, connection.contentEncoding) }
              Json.parseToJsonElement(response)
                  .jsonObject["id"]
                  ?.jsonPrimitive
                  ?.contentOrNull
                  ?.takeIf(::isValidMessageId)
            } catch (e: IOException) {
              logger.warn("WebhookService", "Sent, but could not read the message id: $e")
              null
            } catch (e: IllegalArgumentException) {
              // Also covers kotlinx.serialization's SerializationException.
              logger.warn("WebhookService", "Sent, but could not read the message id: $e")
              null
            }
          } else {
            try {
              connection.inputStream?.close()
            } catch (_: IOException) {}
            null
          }
        } catch (e: WebhookHttpException) {
          // Discord answered with an error, so nothing was posted and a retry is safe.
          throw e
        } catch (e: IOException) {
          // A new message is not idempotent: once the body went out, a timeout or reset may come
          // after Discord posted it. Edits (PATCH) are safe to repeat.
          if (bodySent && !isEdit) throw DeliveryUnknownException(e)
          throw e
        } finally {
          connection.disconnect()
        }
      }

  private fun httpError(connection: HttpURLConnection): WebhookHttpException {
    val errorBody =
        connection.errorStream?.use { readBoundedResponse(it, connection.contentEncoding) }
    val detail = if (!errorBody.isNullOrBlank()) ": $errorBody" else ""
    return WebhookHttpException(
        status = connection.responseCode,
        // Discord sends seconds. A date is ignored, and the usual backoff applies.
        retryAfterMillis =
            connection.getHeaderField("Retry-After")?.toDoubleOrNull()?.let {
              (it * 1000).toLong()
            },
        message = "HTTP error code ${connection.responseCode}$detail",
    )
  }

  private class WebhookHttpException(
      status: Int,
      val retryAfterMillis: Long?,
      message: String,
  ) : IOException(message) {
    /** Timeouts, rate limits and server errors; any other answer stays the same. */
    val isTemporary = status == 408 || status == 429 || status >= 500
  }

  private class DeliveryUnknownException(cause: IOException) :
      IOException("The webhook may have been delivered; not retrying (${cause.message})", cause)

  fun processTemplate(template: String, values: Map<String, String>): String {
    require(template.length <= 16_384) { "Webhook template is too large" }
    val blocks =
        TEMPLATE_BRACKET_REGEX.replace(template) { match ->
          val content = match.groupValues[1]
          if (PLACEHOLDER_REGEX.findAll(content).any { values[it.groupValues[1]] == "" }) ""
          else content
        }
    return buildString {
      var start = 0
      for (match in PLACEHOLDER_REGEX.findAll(blocks)) {
        val replacement = values[match.groupValues[1]] ?: match.value
        require(length.toLong() + match.range.first - start + replacement.length <= 32_768) {
          "Webhook message is too large"
        }
        append(blocks, start, match.range.first)
        append(replacement)
        start = match.range.last + 1
      }
      require(length + blocks.length - start <= 32_768) { "Webhook message is too large" }
      append(blocks, start, blocks.length)
    }
  }

  private suspend fun renderWebhookTemplate(
      template: String,
      values: Map<String, String>,
      isHyperlinked: Boolean,
      substanceInfoUrl: String,
      substance: String,
  ): String {
    require(template.length <= 16_384) { "Webhook template is too large" }
    val (templateWithTokens, fqTokens) = extractFreakQueryTokens(template)

    val freakQueryContent =
        if (fqTokens.isEmpty()) {
          processTemplate(template, values)
        } else if (userPreferences?.webhookUseFreakQueryFlow?.first() != false) {
          val separator = userPreferences?.webhookFreakQuerySeparatorFlow?.first() ?: ", "
          val config =
              FreakQueryConfig(
                  renderSeparator = separator,
                  aliases = webhookAliases,
                  maxOutputLength = 32_768,
              )
          val templateProcessed = processTemplate(templateWithTokens, values)
          val evaluatedTags =
              if (fqTokens.size == 1) {
                val rawTag = fqTokens[0].rawTag
                listOf(freakQueryRepository?.render(rawTag, config) ?: rawTag)
              } else {
                val rawTags = fqTokens.map { it.rawTag }
                freakQueryRepository?.renderTags(rawTags, config) ?: rawTags
              }
          var current = templateProcessed
          for (i in fqTokens.indices) {
            val evaluated = evaluatedTags[i]
            require(current.length.toLong() + evaluated.length <= 32_768) {
              "Webhook message is too large"
            }
            current = current.replace(fqTokens[i].token, evaluated)
          }
          current
        } else {
          processTemplate(template, values)
        }

    val finalContent =
        if (isHyperlinked) {
          hyperlinkSubstancesInText(
              text = freakQueryContent,
              substanceInfoUrl = substanceInfoUrl,
              primarySubstance = substance,
              sortedSubstances = sortedSubstances,
              sortedSubstancesSet = sortedSubstancesSet,
              baseHyperlinkRegex = baseHyperlinkRegex,
          )
        } else {
          freakQueryContent
        }
    require(finalContent.length <= 32_768) { "Webhook message is too large" }
    return finalContent
  }

  internal data class FreakQueryTagToken(val token: String, val rawTag: String)

  internal fun extractFreakQueryTokens(template: String): Pair<String, List<FreakQueryTagToken>> {
    val tokens = mutableListOf<FreakQueryTagToken>()
    val sb = StringBuilder()
    var start = 0
    var counter = 0
    while (start < template.length) {
      val open = template.indexOf("{{", start)
      val close = if (open >= 0) template.indexOf("}}", open + 2) else -1
      if (open < 0 || close < 0) {
        sb.append(template.substring(start))
        break
      }
      sb.append(template, start, open)
      val token = "\u0000FQ_TOKEN_${counter++}\u0000"
      val rawTag = template.substring(open, close + 2)
      tokens.add(FreakQueryTagToken(token, rawTag))
      sb.append(token)
      start = close + 2
    }
    return sb.toString() to tokens
  }

  internal fun isValidMessageId(id: String): Boolean =
      id.isNotBlank() &&
          id != "." &&
          id != ".." &&
          id.none { it == '/' || it == '\\' || it == '?' || it == '#' || it.isISOControl() }

  /**
   * Inserts `/messages/{id}` before the query string, so a thread webhook's `?thread_id=` stays a
   * query parameter. Appending it to the end would target the webhook itself: DELETE would remove
   * the webhook and PATCH would change it.
   */
  internal fun messageUrl(webhookUrl: String, messageId: String): String {
    require(isValidMessageId(messageId)) { "Invalid webhook message id" }
    require('#' !in webhookUrl) { "Webhook URL must not contain a fragment" }
    val queryStart = webhookUrl.indexOf('?').takeIf { it >= 0 } ?: webhookUrl.length
    val id = java.net.URLEncoder.encode(messageId, Charsets.UTF_8.name()).replace("+", "%20")
    return webhookUrl.substring(0, queryStart).trimEnd('/') +
        "/messages/$id" +
        webhookUrl.substring(queryStart)
  }
}

/**
 * Android's okhttp-backed [HttpURLConnection] accepts `PATCH`, but the JDK's implementation (used
 * by JVM unit tests) rejects it with a [ProtocolException]. There, write the protected `method`
 * field declared on [HttpURLConnection] directly; if reflection is not permitted, fall back to
 * `POST` with an `X-HTTP-Method-Override` header.
 */
internal fun setPatchMethod(connection: HttpURLConnection) {
  try {
    connection.requestMethod = "PATCH"
  } catch (_: ProtocolException) {
    try {
      val field =
          generateSequence<Class<*>>(connection.javaClass) { it.superclass }
              .firstNotNullOf { cls -> cls.declaredFields.firstOrNull { it.name == "method" } }
      field.isAccessible = true
      field.set(connection, "PATCH")
    } catch (_: Exception) {
      connection.requestMethod = "POST"
      connection.setRequestProperty("X-HTTP-Method-Override", "PATCH")
    }
  }
}

/**
 * Returns [url] without surrounding whitespace and a single trailing slash.
 *
 * @throws IllegalArgumentException for destinations [isSecureWebhookUrl] rejects
 */
internal fun checkedWebhookUrl(url: String): String {
  val cleanUrl = url.trim().removeSuffix("/")
  require('#' !in cleanUrl) { "Webhook URL must not contain a fragment" }
  require(isSecureWebhookUrl(cleanUrl)) { "HTTPS is required for remote webhook destinations" }
  return cleanUrl
}

internal fun readBoundedResponse(stream: java.io.InputStream, encoding: String?): String {
  val decoded =
      if (encoding.equals("gzip", ignoreCase = true)) java.util.zip.GZIPInputStream(stream)
      else stream
  return decoded.use { input ->
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(4096)
    while (true) {
      val read = input.read(buffer)
      if (read < 0) break
      if (out.size() + read > 65_536) throw IOException("Webhook response is too large")
      out.write(buffer, 0, read)
    }
    out.toString("UTF-8")
  }
}

internal fun buildHyperlinkRegex(names: List<String>): Regex? {
  val escapedAlternatives =
      names
          .asSequence()
          .filter { it.length >= 3 }
          .distinct()
          .sortedByDescending { it.length }
          .map { java.util.regex.Pattern.quote(it) }
          .toList()

  if (escapedAlternatives.isEmpty()) return null

  val combinedPattern = escapedAlternatives.joinToString("|")
  return "(?<!\\[|/|=)\\b(?:$combinedPattern)\\b(?!\\s*]\\(|>)".toRegex()
}

private fun markdownLinkRanges(text: String): List<IntRange> = buildList {
  var opening = -1
  var index = 0
  while (index < text.length) {
    when (text[index]) {
      '[' -> opening = index
      ']' ->
          if (opening >= 0 && text.startsWith("(<", index + 1)) {
            val end = text.indexOf(">)", index + 3)
            if (end < 0) break
            add(opening..end + 1)
            opening = -1
            index = end + 1
          }
    }
    index++
  }
}

private fun IntRange.isInsideMarkdownLink(linkRanges: List<IntRange>): Boolean =
    linkRanges.any { linkRange ->
      first >= linkRange.first && last <= linkRange.last
    }

internal fun hyperlinkSubstancesInText(
    text: String,
    substanceInfoUrl: String,
    primarySubstance: String,
    sortedSubstances: List<String>,
    sortedSubstancesSet: Set<String>,
    baseHyperlinkRegex: Regex?,
): String {
  val regex =
      if (
          primarySubstance.length < 3 ||
              primarySubstance in sortedSubstancesSet ||
              !text.contains(primarySubstance)
      ) {
        baseHyperlinkRegex
      } else {
        val names =
            (listOf(primarySubstance) + sortedSubstances)
                .filter { it.length >= 3 }
                .distinct()
                .sortedByDescending { it.length }
        buildHyperlinkRegex(names)
      } ?: return text
  val existingLinkRanges = markdownLinkRanges(text)
  val aliasMap = AnodyneAliases.normalizedMap

  return regex.replace(text) { match ->
    if (match.range.isInsideMarkdownLink(existingLinkRanges)) {
      match.value
    } else {
      val canonicalName =
          AnodyneAliases.map[match.value] ?: aliasMap[Aliases.norm(match.value)] ?: match.value
      val encodedSubstance = java.net.URLEncoder.encode(canonicalName, "UTF-8").replace("+", "%20")
      "[${match.value}](<$substanceInfoUrl$encodedSubstance>)"
    }
  }
}
