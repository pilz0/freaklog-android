package foo.pilz.freaklog.ui.tabs.settings.funny.condition

internal enum class TokType {
  NUMBER,
  STRING,
  IDENT,
  LPAREN,
  RPAREN,
  LBRACE,
  RBRACE,
  COMMA,
  DOT,
  ARROW,
  BANG,
  ANDAND,
  OROR,
  EQ,
  NEQ,
  LT,
  LE,
  GT,
  GE,
  IN,
  EOF,
}

internal data class Token(val type: TokType, val text: String)

internal class Lexer(private val src: String) {
  private var i = 0

  fun tokenize(): List<Token> {
    val tokens = mutableListOf<Token>()
    while (i < src.length) {
      val c = src[i]
      when {
        c.isWhitespace() -> i++
        c == '"' -> tokens.add(string())
        c.isDigit() -> tokens.add(number())
        c.isLetter() || c == '_' -> tokens.add(identifier())
        else -> tokenizeSymbol(tokens, c)
      }
    }
    tokens.add(Token(TokType.EOF, ""))
    return tokens
  }

  private fun tokenizeSymbol(tokens: MutableList<Token>, first: Char) {
    val next = peek(1)
    if (next != null) {
      val pairText = "$first$next"
      TWO_CHAR_TOKENS[pairText]?.let {
        pair(tokens, it, pairText)
        return
      }
    }
    val singleType = SINGLE_CHAR_TOKENS[first] ?: error("Unexpected character '$first' at index $i")
    single(tokens, singleType, first.toString())
  }

  private companion object {
    val TWO_CHAR_TOKENS =
        mapOf(
            "!=" to TokType.NEQ,
            "&&" to TokType.ANDAND,
            "||" to TokType.OROR,
            "==" to TokType.EQ,
            "<=" to TokType.LE,
            ">=" to TokType.GE,
            "->" to TokType.ARROW,
        )

    val SINGLE_CHAR_TOKENS =
        mapOf(
            '(' to TokType.LPAREN,
            ')' to TokType.RPAREN,
            '{' to TokType.LBRACE,
            '}' to TokType.RBRACE,
            ',' to TokType.COMMA,
            '.' to TokType.DOT,
            '!' to TokType.BANG,
            '<' to TokType.LT,
            '>' to TokType.GT,
        )
  }

  private fun single(tokens: MutableList<Token>, type: TokType, text: String) {
    tokens.add(Token(type, text))
    i++
  }

  private fun pair(tokens: MutableList<Token>, type: TokType, text: String) {
    tokens.add(Token(type, text))
    i += 2
  }

  private fun peek(offset: Int): Char? = src.getOrNull(i + offset)

  private fun string(): Token {
    i++
    val sb = StringBuilder()
    while (i < src.length && src[i] != '"') {
      sb.append(src[i])
      i++
    }
    require(i < src.length) { "Unterminated string literal" }
    i++
    return Token(TokType.STRING, sb.toString())
  }

  private fun number(): Token {
    val start = i
    while (i < src.length && (src[i].isDigit() || src[i] == '.')) i++
    return Token(TokType.NUMBER, src.substring(start, i))
  }

  private fun identifier(): Token {
    val start = i
    while (i < src.length && (src[i].isLetterOrDigit() || src[i] == '_')) i++
    val text = src.substring(start, i)
    return if (text == "in") Token(TokType.IN, text) else Token(TokType.IDENT, text)
  }
}
