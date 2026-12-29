package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MatGraphOp
import kotlin.math.PI

/** The index of the first of the four values that a formula reads as `p1` to `p4`, in a node's parameters. */
internal const val FORMULA_VALUE_START = 2
internal const val FORMULA_VALUE_COUNT = 4

/** Values that the kernel can hold at once while it computes a formula. */
private const val MAX_STACK = 32

private const val INPUT_NAMES = "abcd"
private const val CHANNEL_NAMES = "rgba"

internal sealed interface MatFormulaResult {
    class Program(val code: FloatArray) : MatFormulaResult

    /** Reading stopped at the character [position]. */
    data class Invalid(val position: Int) : MatFormulaResult
}

/**
 * Translates a formula such as `mix(a, b, step(0.5, v)) * p1` to a program for the kernel.
 *
 * `a` to `d` are the node's inputs, `a.g` is one channel, and `a(u * 2, v)` reads an input somewhere else.
 * `u` and `v` are the position, `p1` to `p4` the node's own values.
 */
internal fun compileMatFormula(text: String, values: List<Float>): MatFormulaResult {
    val reader = FormulaReader(text, values)
    return try {
        MatFormulaResult.Program(reader.read().code.toFloatArray())
    } catch (invalid: InvalidFormula) {
        MatFormulaResult.Invalid(invalid.position)
    }
}

private class InvalidFormula(val position: Int) : Exception()

/** Code that leaves one value, and the most values it holds meanwhile. */
private class Code(val code: List<Float>, val stack: Int)

private class MatFunction(val arguments: Int, val build: (List<Code>) -> Code)

private fun constant(value: Float) = Code(listOf(MatGraphOp.CONSTANT, value), 1)

private fun apply(operation: Float, vararg arguments: Code) = apply(operation, arguments.asList())

private fun apply(operation: Float, arguments: List<Code>) = Code(
    code = arguments.flatMap { it.code } + operation,
    stack = arguments.withIndex().maxOf { (index, argument) -> index + argument.stack },
)

private fun simple(arguments: Int, operation: Float) = MatFunction(arguments) { apply(operation, it) }

private fun smoothStep(from: Code, to: Code, value: Code): Code {
    val t = apply(
        MatGraphOp.SATURATE,
        apply(MatGraphOp.DIVIDE, apply(MatGraphOp.SUBTRACT, value, from), apply(MatGraphOp.SUBTRACT, to, from)),
    )
    val slope = apply(MatGraphOp.SUBTRACT, constant(3f), apply(MatGraphOp.MULTIPLY, constant(2f), t))
    return apply(MatGraphOp.MULTIPLY, apply(MatGraphOp.MULTIPLY, t, t), slope)
}

private val FUNCTIONS = mapOf(
    "abs" to simple(1, MatGraphOp.ABS),
    "cos" to simple(1, MatGraphOp.COS),
    "exp" to simple(1, MatGraphOp.EXP),
    "floor" to simple(1, MatGraphOp.FLOOR),
    "fract" to simple(1, MatGraphOp.FRACT),
    "max" to simple(2, MatGraphOp.MAX),
    "min" to simple(2, MatGraphOp.MIN),
    "mix" to simple(3, MatGraphOp.MIX),
    "pow" to simple(2, MatGraphOp.POWER),
    "saturate" to simple(1, MatGraphOp.SATURATE),
    "sin" to simple(1, MatGraphOp.SIN),
    "smoothstep" to MatFunction(3) { (from, to, value) -> smoothStep(from, to, value) },
    "sqrt" to simple(1, MatGraphOp.SQRT),
    "step" to MatFunction(2) { (edge, value) -> apply(MatGraphOp.STEP, value, edge) },
)

private class FormulaReader(private val text: String, private val values: List<Float>) {
    private var at = 0

    fun read(): Code {
        val result = sum()
        skipSpaces()
        if (at < text.length || result.stack > MAX_STACK) fail()
        return result
    }

    private fun fail(position: Int = at): Nothing = throw InvalidFormula(position)

    private fun skipSpaces() {
        while (at < text.length && text[at].isWhitespace()) at++
    }

    private fun take(symbol: Char): Boolean {
        skipSpaces()
        val found = at < text.length && text[at] == symbol
        if (found) at++
        return found
    }

    private fun expect(symbol: Char) {
        if (!take(symbol)) fail()
    }

    private fun sum(): Code {
        var left = product()
        while (true) {
            left = when {
                take('+') -> apply(MatGraphOp.ADD, left, product())
                take('-') -> apply(MatGraphOp.SUBTRACT, left, product())
                else -> return left
            }
        }
    }

    private fun product(): Code {
        var left = signed()
        while (true) {
            left = when {
                take('*') -> apply(MatGraphOp.MULTIPLY, left, signed())
                take('/') -> apply(MatGraphOp.DIVIDE, left, signed())
                else -> return left
            }
        }
    }

    private fun signed(): Code = if (take('-')) apply(MatGraphOp.SUBTRACT, constant(0f), signed()) else power()

    private fun power(): Code {
        val base = value()
        return if (take('^')) apply(MatGraphOp.POWER, base, signed()) else base
    }

    private fun value(): Code {
        skipSpaces()
        val next = text.getOrNull(at) ?: fail()
        return when {
            take('(') -> sum().also { expect(')') }
            next.isDigit() || next == '.' -> number()
            next.isLetter() -> named()
            else -> fail()
        }
    }

    private fun number(): Code {
        val start = at
        while (at < text.length && (text[at].isDigit() || text[at] == '.')) at++
        return constant(text.substring(start, at).toFloatOrNull() ?: fail(start))
    }

    private fun named(): Code {
        val start = at
        while (at < text.length && text[at].isLetterOrDigit()) at++
        val name = text.substring(start, at).lowercase()
        val function = FUNCTIONS[name]
        val input = if (name.length == 1) INPUT_NAMES.indexOf(name) else -1
        return when {
            function != null -> function.build(arguments(function.arguments))
            input >= 0 -> sample(input)
            name == "u" -> Code(listOf(MatGraphOp.U), 1)
            name == "v" -> Code(listOf(MatGraphOp.V), 1)
            name == "pi" -> constant(PI.toFloat())
            else -> constant(ownValue(name) ?: fail(start))
        }
    }

    private fun ownValue(name: String): Float? = (1..FORMULA_VALUE_COUNT).firstOrNull {
        name == "p$it"
    }?.let { values.getOrElse(it - 1) { 0f } }

    private fun arguments(count: Int): List<Code> {
        expect('(')
        val arguments = List(count) { index ->
            if (index > 0) expect(',')
            sum()
        }
        expect(')')
        return arguments
    }

    private fun sample(input: Int): Code {
        val channel = if (take('.')) {
            val index = text.getOrNull(at)?.let { CHANNEL_NAMES.indexOf(it.lowercaseChar()) } ?: -1
            if (index < 0) fail()
            at++
            index
        } else {
            0
        }
        skipSpaces()
        val position = if (text.getOrNull(at) == '(') {
            arguments(2)
        } else {
            listOf(Code(listOf(MatGraphOp.U), 1), Code(listOf(MatGraphOp.V), 1))
        }
        val read = apply(MatGraphOp.SAMPLE, position)
        return Code(read.code + input.toFloat() + channel.toFloat(), read.stack)
    }
}
