package io.github.acatnight.aetheritem.core.script

/**
 * Abstract Syntax Tree nodes for the zero-dependency Aether JS subset runtime.
 */
sealed interface JsStmt {
    val line: Int
}

data class JsProgram(val statements: List<JsStmt>)

data class JsBlockStmt(val statements: List<JsStmt>, override val line: Int) : JsStmt

data class JsVarDecl(
    val name: String,
    val isConst: Boolean,
    val initializer: JsExpr?,
    override val line: Int,
) : JsStmt

data class JsFunctionDecl(
    val name: String,
    val params: List<String>,
    val body: JsBlockStmt,
    override val line: Int,
) : JsStmt

data class JsReturnStmt(val value: JsExpr?, override val line: Int) : JsStmt

data class JsIfStmt(
    val condition: JsExpr,
    val thenBranch: JsStmt,
    val elseBranch: JsStmt?,
    override val line: Int,
) : JsStmt

data class JsWhileStmt(
    val condition: JsExpr,
    val body: JsStmt,
    override val line: Int,
) : JsStmt

data class JsForStmt(
    val init: JsStmt?,
    val condition: JsExpr?,
    val update: JsExpr?,
    val body: JsStmt,
    override val line: Int,
) : JsStmt

data class JsForOfStmt(
    val variableName: String,
    val iterable: JsExpr,
    val body: JsStmt,
    override val line: Int,
) : JsStmt

data class JsBreakStmt(override val line: Int) : JsStmt

data class JsContinueStmt(override val line: Int) : JsStmt

data class JsExprStmt(val expr: JsExpr, override val line: Int) : JsStmt

sealed interface JsExpr {
    val line: Int
}

data class JsNumberLit(val value: Double, override val line: Int) : JsExpr
data class JsStringLit(val value: String, override val line: Int) : JsExpr
data class JsBoolLit(val value: Boolean, override val line: Int) : JsExpr
data class JsNullLit(override val line: Int) : JsExpr
data class JsIdentExpr(val name: String, override val line: Int) : JsExpr
data class JsArrayLit(val elements: List<JsExpr>, override val line: Int) : JsExpr
data class JsObjectLit(val entries: List<Pair<String, JsExpr>>, override val line: Int) : JsExpr

data class JsUnaryExpr(val op: String, val operand: JsExpr, override val line: Int) : JsExpr
data class JsBinaryExpr(val op: String, val left: JsExpr, val right: JsExpr, override val line: Int) : JsExpr
data class JsPostfixExpr(val target: JsExpr, val op: String, override val line: Int) : JsExpr
data class JsAssignExpr(val target: JsExpr, val op: String, val value: JsExpr, override val line: Int) : JsExpr

data class JsTernaryExpr(
    val condition: JsExpr,
    val whenTrue: JsExpr,
    val whenFalse: JsExpr,
    override val line: Int,
) : JsExpr

data class JsMemberExpr(
    val target: JsExpr,
    val property: String,
    val optional: Boolean = false,
    override val line: Int,
) : JsExpr

data class JsIndexExpr(
    val target: JsExpr,
    val index: JsExpr,
    override val line: Int,
) : JsExpr

data class JsCallExpr(
    val callee: JsExpr,
    val args: List<JsExpr>,
    override val line: Int,
) : JsExpr

data class JsArrowFnExpr(
    val params: List<String>,
    val body: JsStmt,
    override val line: Int,
) : JsExpr
