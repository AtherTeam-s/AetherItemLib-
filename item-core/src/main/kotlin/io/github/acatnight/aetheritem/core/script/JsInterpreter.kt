package io.github.acatnight.aetheritem.core.script

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.round
import kotlin.math.sqrt

class JsRuntimeException(val line: Int, message: String) : RuntimeException("line $line: $message")
class JsBudgetExceededException(maxSteps: Int) : RuntimeException("Script exceeded instruction budget ($maxSteps steps)")

fun interface JsCallable {
    fun call(args: List<Any?>, line: Int): Any?
}

private class JsReturnSignal(val value: Any?) : RuntimeException(null, null, false, false)
private object JsBreakSignal : RuntimeException(null, null, false, false)
private object JsContinueSignal : RuntimeException(null, null, false, false)

class JsEnv(private val parent: JsEnv? = null) {
    private val values = HashMap<String, Any?>()
    private val consts = HashSet<String>()

    fun define(name: String, value: Any?, isConst: Boolean = false) {
        values[name] = value
        if (isConst) consts += name else consts -= name
    }

    fun get(name: String, line: Int): Any? {
        if (values.containsKey(name)) return values[name]
        return parent?.get(name, line)
    }

    fun has(name: String): Boolean {
        if (values.containsKey(name)) return true
        return parent?.has(name) ?: false
    }

    fun assign(name: String, value: Any?, line: Int) {
        if (values.containsKey(name)) {
            if (name in consts) throw JsRuntimeException(line, "Cannot reassign const '$name'")
            values[name] = value
            return
        }
        if (parent != null && parent.has(name)) {
            parent.assign(name, value, line)
            return
        }
        throw JsRuntimeException(line, "Undefined variable '$name'")
    }
}

/**
 * Sandboxed tree-walking interpreter for the Aether JS subset.
 * Enforces strict instruction step budget and provides zero Java reflection access.
 */
class JsInterpreter(private val maxSteps: Int = DEFAULT_MAX_STEPS) {

    private var steps = 0

    fun createRootEnv(): JsEnv {
        val env = JsEnv()
        env.define("Math", buildMathObject(), isConst = true)
        env.define("Object", buildObjectNamespace(), isConst = true)
        return env
    }

    fun load(program: JsProgram, env: JsEnv) {
        steps = 0
        for (stmt in program.statements) {
            execStmt(stmt, env)
        }
    }

    fun invokeFunction(name: String, args: List<Any?>, env: JsEnv, resetBudget: Boolean = true): Any? {
        if (resetBudget) steps = 0
        val fn = env.get(name, 0) as? JsCallable ?: return null
        return fn.call(args, 0)
    }

    private fun tick() {
        if (++steps > maxSteps) {
            throw JsBudgetExceededException(maxSteps)
        }
    }

    private fun execStmt(stmt: JsStmt, env: JsEnv) {
        tick()
        when (stmt) {
            is JsBlockStmt -> {
                val child = JsEnv(env)
                for (s in stmt.statements) execStmt(s, child)
            }
            is JsVarDecl -> {
                val value = stmt.initializer?.let { evalExpr(it, env) }
                env.define(stmt.name, value, stmt.isConst)
            }
            is JsFunctionDecl -> {
                val fn = makeUserFunction(stmt.params, stmt.body, env)
                env.define(stmt.name, fn, isConst = false)
            }
            is JsReturnStmt -> throw JsReturnSignal(stmt.value?.let { evalExpr(it, env) })
            is JsBreakStmt -> throw JsBreakSignal
            is JsContinueStmt -> throw JsContinueSignal
            is JsIfStmt -> {
                if (isTruthy(evalExpr(stmt.condition, env))) {
                    execStmt(stmt.thenBranch, env)
                } else if (stmt.elseBranch != null) {
                    execStmt(stmt.elseBranch, env)
                }
            }
            is JsWhileStmt -> {
                while (isTruthy(evalExpr(stmt.condition, env))) {
                    tick()
                    try {
                        execStmt(stmt.body, env)
                    } catch (_: JsContinueSignal) {
                        continue
                    } catch (_: JsBreakSignal) {
                        break
                    }
                }
            }
            is JsForStmt -> {
                val loopEnv = JsEnv(env)
                stmt.init?.let { execStmt(it, loopEnv) }
                while (stmt.condition == null || isTruthy(evalExpr(stmt.condition, loopEnv))) {
                    tick()
                    try {
                        execStmt(stmt.body, loopEnv)
                    } catch (_: JsContinueSignal) {
                        // run update below
                    } catch (_: JsBreakSignal) {
                        break
                    }
                    stmt.update?.let { evalExpr(it, loopEnv) }
                }
            }
            is JsForOfStmt -> {
                val iterVal = evalExpr(stmt.iterable, env)
                val items: List<Any?> = when (iterVal) {
                    is List<*> -> iterVal
                    is String -> iterVal.map { it.toString() }
                    else -> emptyList()
                }
                for (item in items) {
                    tick()
                    val loopEnv = JsEnv(env)
                    loopEnv.define(stmt.variableName, item, isConst = false)
                    try {
                        execStmt(stmt.body, loopEnv)
                    } catch (_: JsContinueSignal) {
                        continue
                    } catch (_: JsBreakSignal) {
                        break
                    }
                }
            }
            is JsExprStmt -> evalExpr(stmt.expr, env)
        }
    }

    private fun evalExpr(expr: JsExpr, env: JsEnv): Any? {
        tick()
        return when (expr) {
            is JsNumberLit -> expr.value
            is JsStringLit -> expr.value
            is JsBoolLit -> expr.value
            is JsNullLit -> null
            is JsIdentExpr -> env.get(expr.name, expr.line)
            is JsArrayLit -> expr.elements.mapTo(mutableListOf()) { evalExpr(it, env) }
            is JsObjectLit -> {
                val map = linkedMapOf<String, Any?>()
                for ((k, v) in expr.entries) {
                    map[k] = evalExpr(v, env)
                }
                map
            }
            is JsUnaryExpr -> evalUnary(expr, env)
            is JsBinaryExpr -> evalBinary(expr, env)
            is JsPostfixExpr -> evalPostfix(expr, env)
            is JsAssignExpr -> evalAssign(expr, env)
            is JsTernaryExpr -> {
                if (isTruthy(evalExpr(expr.condition, env))) {
                    evalExpr(expr.whenTrue, env)
                } else {
                    evalExpr(expr.whenFalse, env)
                }
            }
            is JsMemberExpr -> evalMember(expr, env)
            is JsIndexExpr -> evalIndex(expr, env)
            is JsCallExpr -> evalCall(expr, env)
            is JsArrowFnExpr -> makeUserFunction(expr.params, expr.body, env)
        }
    }

    private fun evalUnary(expr: JsUnaryExpr, env: JsEnv): Any? {
        val v = evalExpr(expr.operand, env)
        return when (expr.op) {
            "!" -> !isTruthy(v)
            "-" -> -toNumber(v)
            "+" -> toNumber(v)
            else -> throw JsRuntimeException(expr.line, "Unsupported unary op '${expr.op}'")
        }
    }

    private fun evalBinary(expr: JsBinaryExpr, env: JsEnv): Any? {
        if (expr.op == "&&") {
            val l = evalExpr(expr.left, env)
            return if (!isTruthy(l)) l else evalExpr(expr.right, env)
        }
        if (expr.op == "||") {
            val l = evalExpr(expr.left, env)
            return if (isTruthy(l)) l else evalExpr(expr.right, env)
        }
        val l = evalExpr(expr.left, env)
        val r = evalExpr(expr.right, env)
        return when (expr.op) {
            "+" -> if (l is String || r is String) "${toJsString(l)}${toJsString(r)}" else toNumber(l) + toNumber(r)
            "-" -> toNumber(l) - toNumber(r)
            "*" -> toNumber(l) * toNumber(r)
            "/" -> {
                val denom = toNumber(r)
                if (denom == 0.0) 0.0 else toNumber(l) / denom
            }
            "%" -> {
                val denom = toNumber(r)
                if (denom == 0.0) 0.0 else toNumber(l) % denom
            }
            "<" -> toNumber(l) < toNumber(r)
            "<=" -> toNumber(l) <= toNumber(r)
            ">" -> toNumber(l) > toNumber(r)
            ">=" -> toNumber(l) >= toNumber(r)
            "===", "==" -> jsEquals(l, r)
            "!==", "!=" -> !jsEquals(l, r)
            else -> throw JsRuntimeException(expr.line, "Unsupported binary op '${expr.op}'")
        }
    }

    private fun evalPostfix(expr: JsPostfixExpr, env: JsEnv): Any? {
        val delta = if (expr.op == "++") 1.0 else -1.0
        val current = toNumber(evalExpr(expr.target, env))
        assignTarget(expr.target, current + delta, env, expr.line)
        return current
    }

    private fun evalAssign(expr: JsAssignExpr, env: JsEnv): Any? {
        val rhs = evalExpr(expr.value, env)
        val next = when (expr.op) {
            "=" -> rhs
            "+=" -> {
                val cur = evalExpr(expr.target, env)
                if (cur is String || rhs is String) "${toJsString(cur)}${toJsString(rhs)}" else toNumber(cur) + toNumber(rhs)
            }
            "-=" -> toNumber(evalExpr(expr.target, env)) - toNumber(rhs)
            "*=" -> toNumber(evalExpr(expr.target, env)) * toNumber(rhs)
            "/=" -> {
                val d = toNumber(rhs)
                if (d == 0.0) 0.0 else toNumber(evalExpr(expr.target, env)) / d
            }
            else -> throw JsRuntimeException(expr.line, "Unsupported assign op '${expr.op}'")
        }
        assignTarget(expr.target, next, env, expr.line)
        return next
    }

    @Suppress("UNCHECKED_CAST")
    private fun assignTarget(target: JsExpr, value: Any?, env: JsEnv, line: Int) {
        when (target) {
            is JsIdentExpr -> env.assign(target.name, value, line)
            is JsMemberExpr -> {
                val obj = evalExpr(target.target, env) as? MutableMap<String, Any?>
                    ?: throw JsRuntimeException(line, "Cannot set property '${target.property}' on non-object")
                obj[target.property] = value
            }
            is JsIndexExpr -> {
                val obj = evalExpr(target.target, env)
                val idx = evalExpr(target.index, env)
                when (obj) {
                    is MutableList<*> -> {
                        val i = toNumber(idx).toInt()
                        val list = obj as MutableList<Any?>
                        if (i in list.indices) list[i] = value
                    }
                    is MutableMap<*, *> -> {
                        (obj as MutableMap<String, Any?>)[toJsString(idx)] = value
                    }
                    else -> throw JsRuntimeException(line, "Cannot index non-container")
                }
            }
            else -> throw JsRuntimeException(line, "Invalid assignment target")
        }
    }

    private fun evalMember(expr: JsMemberExpr, env: JsEnv): Any? {
        val target = evalExpr(expr.target, env)
        if (target == null) {
            if (expr.optional) return null
            throw JsRuntimeException(expr.line, "Cannot read property '${expr.property}' of null")
        }
        return readProperty(target, expr.property)
    }

    private fun evalIndex(expr: JsIndexExpr, env: JsEnv): Any? {
        val target = evalExpr(expr.target, env) ?: return null
        val key = evalExpr(expr.index, env)
        return when (target) {
            is List<*> -> {
                val i = toNumber(key).toInt()
                target.getOrNull(i)
            }
            is Map<*, *> -> target[toJsString(key)]
            is String -> target.getOrNull(toNumber(key).toInt())?.toString()
            else -> null
        }
    }

    private fun evalCall(expr: JsCallExpr, env: JsEnv): Any? {
        val callee = evalExpr(expr.callee, env)
            ?: throw JsRuntimeException(expr.line, "Attempted to call null/undefined")
        val fn = callee as? JsCallable
            ?: throw JsRuntimeException(expr.line, "Value is not callable")
        val args = expr.args.map { evalExpr(it, env) }
        return fn.call(args, expr.line)
    }

    @Suppress("UNCHECKED_CAST")
    private fun readProperty(target: Any, prop: String): Any? {
        return when (target) {
            is Map<*, *> -> target[prop]
            is MutableList<*> -> {
                val list = target as MutableList<Any?>
                when (prop) {
                    "length" -> list.size.toDouble()
                    "includes" -> JsCallable { args, _ ->
                        val needle = args.getOrNull(0)
                        list.any { jsEquals(it, needle) }
                    }
                    "push" -> JsCallable { args, _ ->
                        list.addAll(args)
                        list.size.toDouble()
                    }
                    "some" -> JsCallable { args, line ->
                        val pred = args.getOrNull(0) as? JsCallable ?: return@JsCallable false
                        list.any { isTruthy(pred.call(listOf(it), line)) }
                    }
                    "every" -> JsCallable { args, line ->
                        val pred = args.getOrNull(0) as? JsCallable ?: return@JsCallable false
                        list.all { isTruthy(pred.call(listOf(it), line)) }
                    }
                    else -> null
                }
            }
            is String -> when (prop) {
                "length" -> target.length.toDouble()
                "toLowerCase" -> JsCallable { _, _ -> target.lowercase() }
                "toUpperCase" -> JsCallable { _, _ -> target.uppercase() }
                "includes" -> JsCallable { args, _ -> target.contains(toJsString(args.getOrNull(0))) }
                else -> null
            }
            else -> null
        }
    }

    private fun makeUserFunction(params: List<String>, body: JsStmt, closure: JsEnv): JsCallable {
        return JsCallable { args, _ ->
            val callEnv = JsEnv(closure)
            for (i in params.indices) {
                callEnv.define(params[i], args.getOrNull(i), isConst = false)
            }
            try {
                if (body is JsBlockStmt) {
                    for (stmt in body.statements) execStmt(stmt, callEnv)
                } else {
                    execStmt(body, callEnv)
                }
                null
            } catch (ret: JsReturnSignal) {
                ret.value
            }
        }
    }

    private fun buildMathObject(): Map<String, Any?> = linkedMapOf(
        "min" to JsCallable { args, _ ->
            if (args.isEmpty()) Double.POSITIVE_INFINITY else args.minOf { toNumber(it) }
        },
        "max" to JsCallable { args, _ ->
            if (args.isEmpty()) Double.NEGATIVE_INFINITY else args.maxOf { toNumber(it) }
        },
        "abs" to JsCallable { args, _ -> abs(toNumber(args.getOrNull(0))) },
        "floor" to JsCallable { args, _ -> floor(toNumber(args.getOrNull(0))) },
        "ceil" to JsCallable { args, _ -> ceil(toNumber(args.getOrNull(0))) },
        "round" to JsCallable { args, _ -> round(toNumber(args.getOrNull(0))) },
        "pow" to JsCallable { args, _ -> toNumber(args.getOrNull(0)).pow(toNumber(args.getOrNull(1))) },
        "sqrt" to JsCallable { args, _ -> sqrt(toNumber(args.getOrNull(0))) },
        "clamp" to JsCallable { args, _ ->
            val v = toNumber(args.getOrNull(0))
            val lo = toNumber(args.getOrNull(1))
            val hi = toNumber(args.getOrNull(2))
            min(max(v, lo), hi)
        },
    )

    private fun buildObjectNamespace(): Map<String, Any?> = linkedMapOf(
        "keys" to JsCallable { args, _ ->
            val map = args.getOrNull(0) as? Map<*, *> ?: return@JsCallable mutableListOf<Any?>()
            map.keys.mapTo(mutableListOf()) { it?.toString() ?: "" }
        },
        "values" to JsCallable { args, _ ->
            val map = args.getOrNull(0) as? Map<*, *> ?: return@JsCallable mutableListOf<Any?>()
            map.values.toMutableList()
        },
        "hasOwn" to JsCallable { args, _ ->
            val map = args.getOrNull(0) as? Map<*, *> ?: return@JsCallable false
            map.containsKey(toJsString(args.getOrNull(1)))
        },
    )

    companion object {
        const val DEFAULT_MAX_STEPS = 50_000

        fun isTruthy(v: Any?): Boolean = when (v) {
            null -> false
            is Boolean -> v
            is Number -> {
                val d = v.toDouble()
                d != 0.0 && !d.isNaN()
            }
            is String -> v.isNotEmpty()
            else -> true
        }

        fun toNumber(v: Any?): Double = when (v) {
            null -> 0.0
            is Number -> v.toDouble()
            is Boolean -> if (v) 1.0 else 0.0
            is String -> v.toDoubleOrNull() ?: 0.0
            else -> 0.0
        }

        fun toJsString(v: Any?): String = when (v) {
            null -> "null"
            is Double -> if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()
            else -> v.toString()
        }

        fun jsEquals(a: Any?, b: Any?): Boolean {
            if (a === b) return true
            if (a == null || b == null) return false
            if (a is Number && b is Number) return a.toDouble() == b.toDouble()
            return a == b
        }
    }
}
