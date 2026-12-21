package io.github.acatnight.aetheritem.core.script

/**
 * Recursive descent parser for the Aether JS subset runtime.
 */
class JsParser(private val tokens: List<JsToken>) {

    private var pos = 0

    fun parseProgram(): JsProgram {
        val stmts = mutableListOf<JsStmt>()
        while (!isAtEnd()) {
            stmts += parseStatement()
        }
        return JsProgram(stmts)
    }

    private fun parseStatement(): JsStmt {
        val tok = peek()
        return when {
            tok.type == JsTokenType.KEYWORD && tok.lexeme == "function" -> parseFunctionDecl()
            tok.type == JsTokenType.KEYWORD && (tok.lexeme == "let" || tok.lexeme == "const" || tok.lexeme == "var") -> parseVarDecl()
            tok.type == JsTokenType.KEYWORD && tok.lexeme == "if" -> parseIfStmt()
            tok.type == JsTokenType.KEYWORD && tok.lexeme == "while" -> parseWhileStmt()
            tok.type == JsTokenType.KEYWORD && tok.lexeme == "for" -> parseForStmt()
            tok.type == JsTokenType.KEYWORD && tok.lexeme == "return" -> parseReturnStmt()
            tok.type == JsTokenType.KEYWORD && tok.lexeme == "break" -> {
                advance()
                consumeOptionalSemicolon()
                JsBreakStmt(tok.line)
            }
            tok.type == JsTokenType.KEYWORD && tok.lexeme == "continue" -> {
                advance()
                consumeOptionalSemicolon()
                JsContinueStmt(tok.line)
            }
            tok.lexeme == "{" -> parseBlock()
            else -> {
                val expr = parseExpression()
                consumeOptionalSemicolon()
                JsExprStmt(expr, tok.line)
            }
        }
    }

    private fun parseBlock(): JsBlockStmt {
        val open = expectSymbol("{")
        val stmts = mutableListOf<JsStmt>()
        while (!isAtEnd() && peek().lexeme != "}") {
            stmts += parseStatement()
        }
        expectSymbol("}")
        return JsBlockStmt(stmts, open.line)
    }

    private fun parseFunctionDecl(): JsFunctionDecl {
        val kw = advance()
        val nameTok = expectIdent("Expected function name")
        expectSymbol("(")
        val params = parseParamList()
        expectSymbol(")")
        val body = parseBlock()
        return JsFunctionDecl(nameTok.lexeme, params, body, kw.line)
    }

    private fun parseParamList(): List<String> {
        val params = mutableListOf<String>()
        if (peek().lexeme != ")") {
            do {
                params += expectIdent("Expected parameter name").lexeme
            } while (matchSymbol(","))
        }
        return params
    }

    private fun parseVarDecl(): JsVarDecl {
        val kw = advance()
        val name = expectIdent("Expected variable name").lexeme
        val init = if (matchSymbol("=")) parseExpression() else null
        consumeOptionalSemicolon()
        return JsVarDecl(name, kw.lexeme == "const", init, kw.line)
    }

    private fun parseReturnStmt(): JsReturnStmt {
        val kw = advance()
        val value = if (peek().lexeme == ";" || peek().lexeme == "}" || isAtEnd()) {
            null
        } else {
            parseExpression()
        }
        consumeOptionalSemicolon()
        return JsReturnStmt(value, kw.line)
    }

    private fun parseIfStmt(): JsIfStmt {
        val kw = advance()
        expectSymbol("(")
        val cond = parseExpression()
        expectSymbol(")")
        val thenBranch = parseStatement()
        val elseBranch = if (matchKeyword("else")) parseStatement() else null
        return JsIfStmt(cond, thenBranch, elseBranch, kw.line)
    }

    private fun parseWhileStmt(): JsWhileStmt {
        val kw = advance()
        expectSymbol("(")
        val cond = parseExpression()
        expectSymbol(")")
        val body = parseStatement()
        return JsWhileStmt(cond, body, kw.line)
    }

    private fun parseForStmt(): JsStmt {
        val kw = advance()
        expectSymbol("(")
        // Check `for (const x of arr)` / `for (let x of arr)`
        if ((peek().lexeme == "const" || peek().lexeme == "let" || peek().lexeme == "var") &&
            peek(1).type == JsTokenType.IDENT &&
            peek(2).lexeme == "of"
        ) {
            advance() // const/let/var
            val varName = advance().lexeme
            advance() // of
            val iterable = parseExpression()
            expectSymbol(")")
            val body = parseStatement()
            return JsForOfStmt(varName, iterable, body, kw.line)
        }
        val init: JsStmt? = when {
            matchSymbol(";") -> null
            peek().lexeme == "let" || peek().lexeme == "const" || peek().lexeme == "var" -> parseVarDecl()
            else -> {
                val e = parseExpression()
                expectSymbol(";")
                JsExprStmt(e, e.line)
            }
        }
        val cond = if (peek().lexeme == ";") null else parseExpression()
        expectSymbol(";")
        val update = if (peek().lexeme == ")") null else parseExpression()
        expectSymbol(")")
        val body = parseStatement()
        return JsForStmt(init, cond, update, body, kw.line)
    }

    private fun parseExpression(): JsExpr = parseAssignment()

    private fun parseAssignment(): JsExpr {
        val left = parseTernary()
        val tok = peek()
        if (tok.type == JsTokenType.SYMBOL && tok.lexeme in ASSIGN_OPS) {
            advance()
            val right = parseAssignment()
            return JsAssignExpr(left, tok.lexeme, right, tok.line)
        }
        return left
    }

    private fun parseTernary(): JsExpr {
        val cond = parseLogicalOr()
        if (matchSymbol("?")) {
            val whenTrue = parseAssignment()
            expectSymbol(":")
            val whenFalse = parseAssignment()
            return JsTernaryExpr(cond, whenTrue, whenFalse, cond.line)
        }
        return cond
    }

    private fun parseLogicalOr(): JsExpr {
        var expr = parseLogicalAnd()
        while (matchSymbol("||")) {
            val right = parseLogicalAnd()
            expr = JsBinaryExpr("||", expr, right, expr.line)
        }
        return expr
    }

    private fun parseLogicalAnd(): JsExpr {
        var expr = parseEquality()
        while (matchSymbol("&&")) {
            val right = parseEquality()
            expr = JsBinaryExpr("&&", expr, right, expr.line)
        }
        return expr
    }

    private fun parseEquality(): JsExpr {
        var expr = parseComparison()
        while (true) {
            val tok = peek()
            if (tok.lexeme == "===" || tok.lexeme == "!==" || tok.lexeme == "==" || tok.lexeme == "!=") {
                advance()
                expr = JsBinaryExpr(tok.lexeme, expr, parseComparison(), tok.line)
            } else {
                break
            }
        }
        return expr
    }

    private fun parseComparison(): JsExpr {
        var expr = parseAdditive()
        while (true) {
            val tok = peek()
            if (tok.lexeme == "<" || tok.lexeme == "<=" || tok.lexeme == ">" || tok.lexeme == ">=") {
                advance()
                expr = JsBinaryExpr(tok.lexeme, expr, parseAdditive(), tok.line)
            } else {
                break
            }
        }
        return expr
    }

    private fun parseAdditive(): JsExpr {
        var expr = parseMultiplicative()
        while (true) {
            val tok = peek()
            if (tok.lexeme == "+" || tok.lexeme == "-") {
                advance()
                expr = JsBinaryExpr(tok.lexeme, expr, parseMultiplicative(), tok.line)
            } else {
                break
            }
        }
        return expr
    }

    private fun parseMultiplicative(): JsExpr {
        var expr = parseUnary()
        while (true) {
            val tok = peek()
            if (tok.lexeme == "*" || tok.lexeme == "/" || tok.lexeme == "%") {
                advance()
                expr = JsBinaryExpr(tok.lexeme, expr, parseUnary(), tok.line)
            } else {
                break
            }
        }
        return expr
    }

    private fun parseUnary(): JsExpr {
        val tok = peek()
        if (tok.lexeme == "!" || tok.lexeme == "-" || tok.lexeme == "+") {
            advance()
            return JsUnaryExpr(tok.lexeme, parseUnary(), tok.line)
        }
        return parsePostfix()
    }

    private fun parsePostfix(): JsExpr {
        var expr = parsePrimary()
        while (true) {
            when {
                matchSymbol(".") -> {
                    val prop = expectIdentOrKeyword("Expected property name").lexeme
                    expr = JsMemberExpr(expr, prop, optional = false, line = expr.line)
                }
                matchSymbol("?.") -> {
                    val prop = expectIdentOrKeyword("Expected property name after '?.'").lexeme
                    expr = JsMemberExpr(expr, prop, optional = true, line = expr.line)
                }
                matchSymbol("[") -> {
                    val idx = parseExpression()
                    expectSymbol("]")
                    expr = JsIndexExpr(expr, idx, expr.line)
                }
                matchSymbol("(") -> {
                    val args = mutableListOf<JsExpr>()
                    if (peek().lexeme != ")") {
                        do {
                            args += parseAssignment()
                        } while (matchSymbol(","))
                    }
                    expectSymbol(")")
                    expr = JsCallExpr(expr, args, expr.line)
                }
                peek().lexeme == "++" || peek().lexeme == "--" -> {
                    val op = advance().lexeme
                    expr = JsPostfixExpr(expr, op, expr.line)
                }
                else -> break
            }
        }
        return expr
    }

    private fun parsePrimary(): JsExpr {
        val tok = peek()
        return when (tok.type) {
            JsTokenType.NUMBER -> {
                advance()
                JsNumberLit(tok.lexeme.toDouble(), tok.line)
            }
            JsTokenType.STRING -> {
                advance()
                JsStringLit(tok.lexeme, tok.line)
            }
            JsTokenType.KEYWORD -> when (tok.lexeme) {
                "true" -> { advance(); JsBoolLit(true, tok.line) }
                "false" -> { advance(); JsBoolLit(false, tok.line) }
                "null", "undefined" -> { advance(); JsNullLit(tok.line) }
                else -> throw JsSyntaxException(tok.line, "Unexpected keyword '${tok.lexeme}'")
            }
            JsTokenType.IDENT -> {
                if (peek(1).lexeme == "=>") {
                    val param = advance().lexeme
                    advance() // =>
                    val body = parseArrowBody(tok.line)
                    JsArrowFnExpr(listOf(param), body, tok.line)
                } else {
                    advance()
                    JsIdentExpr(tok.lexeme, tok.line)
                }
            }
            JsTokenType.SYMBOL -> when (tok.lexeme) {
                "(" -> parseParenOrArrow()
                "[" -> parseArrayLit()
                "{" -> parseObjectLit()
                else -> throw JsSyntaxException(tok.line, "Unexpected token '${tok.lexeme}'")
            }
            JsTokenType.EOF -> throw JsSyntaxException(tok.line, "Unexpected end of script")
        }
    }

    private fun parseParenOrArrow(): JsExpr {
        val start = pos
        val open = advance()
        // Try parsing as arrow function param list if `=>` follows matching `)`
        var depth = 1
        var cursor = pos
        while (cursor < tokens.size && depth > 0) {
            when (tokens[cursor].lexeme) {
                "(" -> depth++
                ")" -> depth--
            }
            cursor++
        }
        if (cursor < tokens.size && tokens[cursor].lexeme == "=>") {
            pos = start + 1
            val params = parseParamList()
            expectSymbol(")")
            expectSymbol("=>")
            return JsArrowFnExpr(params, parseArrowBody(open.line), open.line)
        }
        val inner = parseExpression()
        expectSymbol(")")
        return inner
    }

    private fun parseArrowBody(line: Int): JsStmt {
        return if (peek().lexeme == "{") {
            parseBlock()
        } else {
            JsReturnStmt(parseAssignment(), line)
        }
    }

    private fun parseArrayLit(): JsArrayLit {
        val open = expectSymbol("[")
        val elements = mutableListOf<JsExpr>()
        if (peek().lexeme != "]") {
            do {
                if (peek().lexeme == "]") break
                elements += parseAssignment()
            } while (matchSymbol(","))
        }
        expectSymbol("]")
        return JsArrayLit(elements, open.line)
    }

    private fun parseObjectLit(): JsObjectLit {
        val open = expectSymbol("{")
        val entries = mutableListOf<Pair<String, JsExpr>>()
        if (peek().lexeme != "}") {
            do {
                if (peek().lexeme == "}") break
                val keyTok = peek()
                val key = when (keyTok.type) {
                    JsTokenType.IDENT, JsTokenType.KEYWORD, JsTokenType.STRING -> advance().lexeme
                    else -> throw JsSyntaxException(keyTok.line, "Expected object property key")
                }
                expectSymbol(":")
                val value = parseAssignment()
                entries += key to value
            } while (matchSymbol(","))
        }
        expectSymbol("}")
        return JsObjectLit(entries, open.line)
    }

    private fun consumeOptionalSemicolon() {
        matchSymbol(";")
    }

    private fun matchSymbol(sym: String): Boolean {
        if (!isAtEnd() && peek().type == JsTokenType.SYMBOL && peek().lexeme == sym) {
            advance()
            return true
        }
        return false
    }

    private fun matchKeyword(kw: String): Boolean {
        if (!isAtEnd() && peek().type == JsTokenType.KEYWORD && peek().lexeme == kw) {
            advance()
            return true
        }
        return false
    }

    private fun expectSymbol(sym: String): JsToken {
        val tok = peek()
        if (tok.type == JsTokenType.SYMBOL && tok.lexeme == sym) return advance()
        throw JsSyntaxException(tok.line, "Expected '$sym', got '${tok.lexeme}'")
    }

    private fun expectIdent(msg: String): JsToken {
        val tok = peek()
        if (tok.type == JsTokenType.IDENT) return advance()
        throw JsSyntaxException(tok.line, "$msg, got '${tok.lexeme}'")
    }

    private fun expectIdentOrKeyword(msg: String): JsToken {
        val tok = peek()
        if (tok.type == JsTokenType.IDENT || tok.type == JsTokenType.KEYWORD) return advance()
        throw JsSyntaxException(tok.line, "$msg, got '${tok.lexeme}'")
    }

    private fun peek(offset: Int = 0): JsToken = tokens.getOrElse(pos + offset) { tokens.last() }
    private fun advance(): JsToken = tokens[pos++]
    private fun isAtEnd(): Boolean = peek().type == JsTokenType.EOF

    private companion object {
        val ASSIGN_OPS = setOf("=", "+=", "-=", "*=", "/=")
    }
}
