package com.isycat.dittomat

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log2
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.truncate

/** The value of a parameter, which Substance can also calculate from the inputs of the graph. */
internal class SbsParameter(private val constant: List<Float>?, private val function: SbsFunction?, val text: String? = null) {
    /** The input of the graph that this parameter takes over as it is. */
    val variable: String? get() = function?.variable

    /** Null if the calculation needs something that ditto3D cannot do. */
    fun value(variables: Map<String, List<Float>>): List<Float>? = constant ?: function?.let { SbsCalculation(it, variables).result() }
}

/** The steps of a calculation by their uid. */
internal class SbsFunction(val root: String, val steps: Map<String, SbsStep>) {
    val variable: String? get() = steps[root]?.takeIf { it.operation.startsWith("get_") }?.text
}

internal class SbsStep(val operation: String, val inputs: Map<String, String>, val constant: List<Float>, val text: String?)

internal fun readSbsParameter(owner: SbsElement?): SbsParameter? {
    val value = owner?.children?.firstOrNull() ?: return null
    return if (value.name == "dynamicValue") SbsParameter(null, readFunction(value)) else SbsParameter(numbers(value), null, value.value)
}

private fun numbers(constant: SbsElement): List<Float> = constant.value.orEmpty().split(' ').mapNotNull { it.toFloatOrNull() }

private fun readFunction(value: SbsElement) = SbsFunction(
    root = value.valueOf("rootnode").orEmpty(),
    steps = value.all("paramNodes", "paramNode").associate { node ->
        val constant = node.all("funcDatas", "funcData").firstOrNull()?.get("constantValue")?.children?.firstOrNull()
        node.valueOf("uid").orEmpty() to SbsStep(
            operation = node.valueOf("function").orEmpty(),
            inputs = node.all("connections", "connection").associate {
                it.valueOf("identifier").orEmpty() to it.valueOf("connRef").orEmpty()
            },
            constant = constant?.let(::numbers).orEmpty(),
            text = constant?.value,
        )
    },
)

private const val TRUE = 1f
private const val MAX_STEPS = 512

private fun truth(value: Boolean) = if (value) TRUE else 0f

private val ONE_VALUE = mapOf<String, (Float) -> Float>(
    "abs" to { abs(it) },
    "ceil" to { ceil(it) },
    "cos" to { cos(it) },
    "floor" to { floor(it) },
    "log2" to { log2(it) },
    "neg" to { -it },
    "not" to { truth(it == 0f) },
    "pow2" to { 2f.pow(it) },
    "sin" to { sin(it) },
    "sqrt" to { sqrt(it) },
)

private val TWO_VALUES = mapOf<String, (Float, Float) -> Float>(
    "add" to { a, b -> a + b },
    "and" to { a, b -> truth(a != 0f && b != 0f) },
    "div" to { a, b -> a / b },
    "eq" to { a, b -> truth(a == b) },
    "gt" to { a, b -> truth(a > b) },
    "gteq" to { a, b -> truth(a >= b) },
    "lr" to { a, b -> truth(a < b) },
    "lreq" to { a, b -> truth(a <= b) },
    "max" to { a, b -> maxOf(a, b) },
    "min" to { a, b -> minOf(a, b) },
    "mod" to { a, b -> a % b },
    "mul" to { a, b -> a * b },
    "noteq" to { a, b -> truth(a != b) },
    "or" to { a, b -> truth(a != 0f || b != 0f) },
    "sub" to { a, b -> a - b },
)

private class SbsCalculation(private val function: SbsFunction, private val variables: Map<String, List<Float>>) {
    private val results = HashMap<String, List<Float>?>()

    fun result(): List<Float>? {
        if (function.steps.size > MAX_STEPS) return null
        return step(function.root)?.takeIf { values -> values.isNotEmpty() && values.all { it.isFinite() } }
    }

    private fun step(uid: String?): List<Float>? {
        if (uid == null || uid in results) return results[uid]
        // A calculation that leads back to itself has no result.
        results[uid] = null
        return function.steps[uid]?.let(::calculate).also { results[uid] = it }
    }

    private fun calculate(step: SbsStep): List<Float>? {
        fun input(name: String) = step(step.inputs[name])
        val operation = step.operation
        val one = ONE_VALUE[operation]
        val two = TWO_VALUES[operation]
        return when {
            one != null -> input("a")?.map(one)
            two != null -> input("b")?.let { b -> input("a")?.zip(b, two) }
            operation.startsWith("const_") -> step.constant
            operation.startsWith("get_") -> variables[step.text]
            operation.startsWith("swizzle") -> input("vector")?.let { vector ->
                val picked = step.constant.map { it.toInt() }.ifEmpty { List(operation.last().digitToInt()) { it } }
                picked.mapNotNull(vector::getOrNull).takeIf { it.size == picked.size }
            }
            operation.startsWith("vector") -> input("componentsin")?.let { first -> input("componentslast")?.let { first + it } }
            operation.startsWith("tofloat") -> input("value")
            operation.startsWith("toint") -> input("value")?.map { truncate(it) }
            operation == "mulscalar" -> input("scalar")?.firstOrNull()?.let { scalar -> input("a")?.map { it * scalar } }
            operation == "ifelse" -> input("condition")?.let { input(if (it.firstOrNull() == TRUE) "ifpath" else "elsepath") }
            else -> null
        }
    }
}
