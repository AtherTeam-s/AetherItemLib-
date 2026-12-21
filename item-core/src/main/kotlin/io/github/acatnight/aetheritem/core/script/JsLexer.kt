package io.github.acatnight.aetheritem.core.script

enum class JsTokenType {
    NUMBER,
    STRING,
    IDENT,
    KEYWORD,
    SYMBOL,
    EOF,
}

data class JsToken(
    val type: JsTokenType,
    val lexeme: String,
    val line: Int,
)

class JsSyntaxException(val line: Int, message: String) : RuntimeException("line $line: $message")

/**
 * Lexer for the Aether JS subset runtime.
 */
class JsLexer(private val source: String) {

    private var pos = 0
    private var line = 1

    private val keywords = setOf(
        "let", "const", "var", "function", "return",
        "if", "else", "for", "of", "while",
        "break", "continue", "true", "false", "null", "undefined",
    )

    fun tokenize(): List<JsToken> {
        val tokens = mutableListOf<JsToken>()
        while (pos < source.length) {
            val ch = source[pos]
            when {
                ch == ' ' || ch == '\t' || ch == '\r' -> pos++
                ch == '\n' -> {
                    line++
                    pos++
                }
                ch == '/' && peek(1) == '/' -> skipLineComment()
                ch == '/' && peek(1) == '*' -> skipBlockComment()
                ch == '"' || ch == '\'' -> tokens += readString(ch)
                ch.isDigit() -> tokens += readNumber()
                ch.isLetter() || ch == '_' || ch == '$' -> tokens += readIdentOrKeyword()
                else -> tokens += readSymbol()
            }
        }
        tokens += JsToken(JsTokenType.EOF, "", line)
        return tokens
    }

    private fun peek(offset: Int): Char = source.getOrElse(pos + offset) { '\u0000' }

    private fun skipLineComment() {
        while (pos < source.length && source[pos] != '\n') pos++
    }

    private fun skipBlockComment() {
        pos += 2
        while (pos < source.length) {
            if (source[pos] == '\n') line++
            if (source[pos] == '*' && peek(1) == '/') {
                pos += 2
                return
            }
            pos++
        }
        throw JsSyntaxException(line, "Unterminated block comment")
    }

    private fun readString(quote: Char): JsToken {
        val startLine = line
        pos++
        val sb = StringBuilder()
        while (pos < source.length && source[pos] != quote) {
            val ch = source[pos++]
            if (ch == '\n') line++
            if (ch == '\\' && pos < source.length) {
                val esc = source[pos++]
                sb.append(
                    when (esc) {
                        'n' -> '\n'
                        'r' -> '\r'
                        't' -> '\t'
                        '\\' -> '\\'
                        '"' -> '"'
                        '\'' -> '\''
                        else -> esc
                    },
                )
            } else {
                sb.append(ch)
            }
        }
        if (pos >= source.length) throw JsSyntaxException(startLine, "Unterminated string literal")
        pos++
        return JsToken(JsTokenType.STRING, sb.toString(), startLine)
    }

    private fun readNumber(): JsToken {
        val startLine = line
        val start = pos
        var hasDot = false
        while (pos < source.length) {
            val ch = source[pos]
            if (ch.isDigit()) {
                pos++
            } else if (ch == '.' && !hasDot && peek(1).isDigit()) {
                hasDot = true
                pos++
            } else {
                break
            }
        }
        return JsToken(JsTokenType.NUMBER, source.substring(start, pos), startLine)
    }

    private fun readIdentOrKeyword(): JsToken {
        val startLine = line
        val start = pos
        while (pos < source.length) {
            val ch = source[pos]
            if (ch.isLetterOrDigit() || ch == '_' || ch == '$') pos++ else break
        }
        val text = source.substring(start, pos)
        val type = if (text in keywords) JsTokenType.KEYWORD else JsTokenType.IDENT
        return JsToken(type, text, startLine)
    }

    private fun readSymbol(): JsToken {
        val startLine = line
        val three = if (pos + 3 <= source.length) source.substring(pos, pos + 3) else ""
        if (three == "===" || three == "!==") {
            pos += 3
            return JsToken(JsTokenType.SYMBOL, three, startLine)
        }
        val two = if (pos + 2 <= source.length) source.substring(pos, pos + 2) else ""
        if (two in TWO_CHAR_SYMBOLS) {
            pos += 2
            return JsToken(JsTokenType.SYMBOL, two, startLine)
        }
        val one = source[pos++].toString()
        if (one !in ONE_CHAR_SYMBOLS) {
            throw JsSyntaxException(startLine, "Unexpected character '$one'")
        }
        return JsToken(JsTokenType.SYMBOL, one, startLine)
    }

    private companion object {
        val TWO_CHAR_SYMBOLS = setOf(
            "==", "!=", "<=", ">=", "&&", "||",
            "+=", "-=", "*=", "/=", "++", "--", "=>", "?.",
        )
        val ONE_CHAR_SYMBOLS = setOf(
            "(", ")", "{", "}", "[", "]",
            ",", ";", ":", ".", "?",
            "+", "-", "*", "/", "%",
            "=", "!", "<", ">",
        )
    }
}
