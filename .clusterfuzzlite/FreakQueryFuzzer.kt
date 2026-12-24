package foo.pilz.freaklog.fuzz

import com.code_intelligence.jazzer.api.FuzzedDataProvider
import com.ndm4.freakquery.FreakQuery
import com.ndm4.freakquery.FreakQueryConfig

private const val MAX_TEMPLATE_CHARS = 500
private const val MAX_OUTPUT_LENGTH = 2_000

/** Webhook templates and imported journals reach FreakQuery unchecked: neither may crash it. */
object FreakQueryFuzzer {
  @JvmStatic
  fun fuzzerTestOneInput(data: FuzzedDataProvider) {
    val config = FreakQueryConfig(maxOutputLength = data.consumeInt(0, MAX_OUTPUT_LENGTH))
    val template = data.consumeString(MAX_TEMPLATE_CHARS)
    val json = data.consumeRemainingAsString()

    val rendered = FreakQuery.render(template, json, config)
    check(rendered.length <= (config.maxOutputLength ?: 0)) { "Output limit ignored" }
    FreakQuery.query(template, json, config)
  }
}
