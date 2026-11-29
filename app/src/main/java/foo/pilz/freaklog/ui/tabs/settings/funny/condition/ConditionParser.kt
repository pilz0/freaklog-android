package foo.pilz.freaklog.ui.tabs.settings.funny.condition

internal class ConditionParser(private val tokens: List<Token>) {
  private var pos = 0

  private val comparisonOps =
      setOf(
          TokType.EQ,
          TokType.NEQ,
          TokType.LT,
          TokType.LE,
          TokType.GT,
          TokType.GE,
          TokType.IN,
      )

  fun parse(): Expr {
    val expr = parseOr(0)
    require(peek().type == TokType.EOF) { "Unexpected token '${peek().text}'" }
    return expr
  }

  private fun requireDepth(depth: Int) {
    require(depth <= MAX_PARSE_DEPTH) {
      "Condition nesting exceeds maximum depth of $MAX_PARSE_DEPTH"
    }
  }

  private fun peek(): Token = tokens[pos]

  private fun advance(): Token = tokens[pos++]

  private fun check(type: TokType): Boolean = peek().type == type

  private fun match(type: TokType): Boolean {
    if (check(type)) {
      pos++
      return true
    }
    return false
  }

  private fun expect(type: TokType): Token {
    require(check(type)) { "Expected $type but got '${peek().text}'" }
    return advance()
  }

  private fun parseOr(depth: Int): Expr {
    requireDepth(depth)
    var left = parseAnd(depth + 1)
    while (match(TokType.OROR)) left = Binary(TokType.OROR, left, parseAnd(depth + 1))
    return left
  }

  private fun parseAnd(depth: Int): Expr {
    requireDepth(depth)
    var left = parseComparison(depth + 1)
    while (match(TokType.ANDAND)) left = Binary(TokType.ANDAND, left, parseComparison(depth + 1))
    return left
  }

  private fun parseComparison(depth: Int): Expr {
    requireDepth(depth)
    val left = parseUnary(depth + 1)
    if (peek().type in comparisonOps) {
      val op = advance().type
      return Binary(op, left, parseUnary(depth + 1))
    }
    return left
  }

  private fun parseUnary(depth: Int): Expr {
    requireDepth(depth)
    if (match(TokType.BANG)) return Unary(TokType.BANG, parseUnary(depth + 1))
    return parsePostfix(depth + 1)
  }

  private fun parsePostfix(depth: Int): Expr {
    requireDepth(depth)
    var expr = parsePrimary(depth + 1)
    var done = false
    while (!done) {
      when (peek().type) {
        TokType.DOT -> {
          advance()
          val name = expect(TokType.IDENT).text
          expr = Member(expr, name)
        }

        TokType.LPAREN -> {
          advance()
          val args = mutableListOf<Expr>()
          if (!check(TokType.RPAREN)) {
            args.add(parseOr(depth + 1))
            while (match(TokType.COMMA)) args.add(parseOr(depth + 1))
          }
          expect(TokType.RPAREN)
          val lambda = if (check(TokType.LBRACE)) parseLambda(depth + 1) else null
          expr = Call(expr, args, lambda)
        }

        TokType.LBRACE -> expr = Call(expr, emptyList(), parseLambda(depth + 1))
        else -> done = true
      }
    }
    return expr
  }

  private fun parseLambda(depth: Int): Lambda {
    requireDepth(depth)
    expect(TokType.LBRACE)
    var param = "it"
    if (check(TokType.IDENT) && tokens.getOrNull(pos + 1)?.type == TokType.ARROW) {
      param = advance().text
      expect(TokType.ARROW)
    }
    val body = parseOr(depth + 1)
    expect(TokType.RBRACE)
    return Lambda(param, body)
  }

  private fun parsePrimary(depth: Int): Expr {
    requireDepth(depth)
    val token = peek()
    return when (token.type) {
      TokType.NUMBER -> {
        advance()
        NumLit(token.text.toDouble())
      }

      TokType.STRING -> {
        advance()
        StrLit(token.text)
      }

      TokType.IDENT -> {
        advance()
        Ident(token.text)
      }

      TokType.LPAREN -> {
        advance()
        val expr = parseOr(depth + 1)
        expect(TokType.RPAREN)
        expr
      }

      else -> error("Unexpected token '${token.text}'")
    }
  }

  private companion object {
    const val MAX_PARSE_DEPTH = 64
  }
}
