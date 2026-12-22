package foo.pilz.freaklog.data.webhook

import java.net.URI
import java.util.Locale

fun isSecureWebhookUrl(url: String): Boolean {
  val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
  if (uri.host == null || uri.userInfo != null || uri.fragment != null) return false
  if (uri.port != -1 && uri.port !in 1..65535) return false
  return uri.scheme.equals("https", true) ||
      (uri.scheme.equals("http", true) &&
          uri.host.lowercase(Locale.ROOT) in setOf("localhost", "127.0.0.1", "::1", "[::1]"))
}
