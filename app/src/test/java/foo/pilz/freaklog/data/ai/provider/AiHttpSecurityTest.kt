package foo.pilz.freaklog.data.ai.provider

import android.annotation.SuppressLint
import assertk.assertFailure
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isTrue
import assertk.assertions.messageContains
import foo.pilz.freaklog.data.ai.profiles.isInsecureRemoteUrl
import java.io.BufferedReader
import java.io.StringReader
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.Assert.assertThrows
import org.junit.Test

class AiHttpSecurityTest {
  @Test
  fun rejectsRemoteHttpBeforeSendingCredentialsOrJournalData() = runBlocking {
    for (url in
        listOf(
            "http://192.168.1.5:11434/v1",
            "http://example.com/v1",
            "http://example.com/path with spaces",
        )) {
      assertThat(isInsecureRemoteUrl(url)).isTrue()
      assertFailure {
            AiHttp.getJson(url, mapOf("Authorization" to "Bearer private-key"))
          }
          .messageContains("HTTPS is required")
      assertFailure {
            AiHttp.postSse(url, emptyMap(), JSONObject().put("message", "private journal")).toList()
          }
          .messageContains("HTTPS is required")
    }
  }

  @SuppressLint("AuthLeak")
  @Test
  fun rejectsUrlsWithEmbeddedCredentials() = runBlocking {
    val url = "http://user:pass@localhost:11434/v1"
    assertThat(isInsecureRemoteUrl(url)).isTrue()
    assertFailure { AiHttp.getJson(url, mapOf("Authorization" to "Bearer private-key")) }
        .messageContains("embedded credentials")
  }

  @Test
  fun doesNotFollowRedirectsOnAuthenticatedAiRequests() = runBlocking {
    val origin = MockWebServer().apply { start() }
    val target = MockWebServer().apply { start() }
    try {
      origin.enqueue(
          MockResponse().setResponseCode(302).addHeader("Location", target.url("/v1/steal"))
      )
      target.enqueue(MockResponse().setResponseCode(200).setBody("""{"ok":true}"""))

      assertFailure {
            AiHttp.getJson(
                origin.url("/v1/models").toString(),
                mapOf("Authorization" to "Bearer secret-key"),
            )
          }
          .messageContains("302")
      assertThat(target.requestCount).isEqualTo(0)

      origin.enqueue(
          MockResponse().setResponseCode(302).addHeader("Location", target.url("/v1/steal"))
      )
      assertFailure {
            AiHttp.postSse(
                    origin.url("/v1/chat/completions").toString(),
                    mapOf("Authorization" to "Bearer secret-key"),
                    JSONObject().put("model", "test"),
                )
                .toList()
          }
          .messageContains("302")
      assertThat(target.requestCount).isEqualTo(0)
    } finally {
      origin.shutdown()
      target.shutdown()
    }
  }

  @Test
  fun readBoundedLineHandlesLineEndingsAndRejectsOversizedLines() {
    val reader = BufferedReader(StringReader("first\r\nsecond\nthird\rfourth"))
    assertThat(AiHttp.readBoundedLine(reader, maxChars = 16)).isEqualTo("first")
    assertThat(AiHttp.readBoundedLine(reader, maxChars = 16)).isEqualTo("second")
    assertThat(AiHttp.readBoundedLine(reader, maxChars = 16)).isEqualTo("third")
    assertThat(AiHttp.readBoundedLine(reader, maxChars = 16)).isEqualTo("fourth")
    assertThat(AiHttp.readBoundedLine(reader, maxChars = 16)).isNull()

    val oversized = BufferedReader(StringReader("abcdef"))
    assertThrows(AiException::class.java) {
      AiHttp.readBoundedLine(oversized, maxChars = 5)
    }
  }

  @Test
  fun rejectsDeeplyNestedJsonInHttpAndToolArguments() {
    val validNested = "{\"a\":".repeat(64) + "1" + "}".repeat(64)
    AiHttp.validateJsonNesting(validNested, maxDepth = 64)

    val excessivelyNested = "{\"a\":".repeat(65) + "1" + "}".repeat(65)
    assertThrows(AiException::class.java) {
      AiHttp.validateJsonNesting(excessivelyNested, maxDepth = 64)
    }
    assertThat(AiJson.parseArguments(excessivelyNested).length()).isEqualTo(0)
  }

  @Test
  fun timeoutInTheMiddleOfAStreamIsReadable() = runBlocking {
    val conn = URL("https://provider.example/v1").openConnection() as HttpURLConnection
    assertFailure {
          AiHttp.withDisconnectOnCancel(conn) { throw SocketTimeoutException("timeout") }
        }
        .messageContains("provider.example didn't answer in time")
  }
}
