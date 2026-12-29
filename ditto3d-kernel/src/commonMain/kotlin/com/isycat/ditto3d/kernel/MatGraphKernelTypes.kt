package com.isycat.ditto3d.kernel

import kotlin.concurrent.Volatile

const val MAT_GRAPH_INPUT_SLOTS = 5
const val MAT_GRAPH_PARAM_SLOTS = 12
const val MAT_GRAPH_OUTPUT_SLOTS = 7

object MatGraphKernelFlags {
    const val HAS_EMISSIVE: Int = 1 shl 0
    const val HAS_NORMAL: Int = 1 shl 1
}

class MatGraphNodeSpec(
    val kind: Int,
    val inputs: IntArray = IntArray(MAT_GRAPH_INPUT_SLOTS) { -1 },
    val params: FloatArray = FloatArray(MAT_GRAPH_PARAM_SLOTS),
)

/** Operations of a function node's program. Each one is a number, followed by its operands. */
object MatGraphOp {
    const val U = 0f
    const val V = 1f
    const val CONSTANT = 2f

    /** Pops V, then U, and reads channel (second operand) of an input (first operand) there. */
    const val SAMPLE = 3f
    const val ADD = 4f
    const val SUBTRACT = 5f
    const val MULTIPLY = 6f
    const val DIVIDE = 7f
    const val MIN = 8f
    const val MAX = 9f
    const val SIN = 10f
    const val COS = 11f
    const val ABS = 12f
    const val SQRT = 13f
    const val POWER = 14f
    const val SATURATE = 15f
    const val MIX = 16f
    const val FLOOR = 17f
    const val FRACT = 18f

    /** 1 where the first value is at least the second, otherwise 0. */
    const val STEP = 19f
    const val EXP = 20f
}

/** A baked map as linear RGBA floats, with row 0 at V = 0. */
class MatGraphMeshMap(val kind: Int, val width: Int, val height: Int, val rgba: FloatArray) {
    /** Turns a map with its first row at the bottom, as a paint stack keeps it, into one with its first row at the top. */
    fun flipped(): MatGraphMeshMap {
        val row = rgba.size / height
        val out = FloatArray(rgba.size)
        for (y in 0 until height) rgba.copyInto(out, y * row, (height - 1 - y) * row, (height - y) * row)
        return MatGraphMeshMap(kind, width, height, out)
    }

    /** Like [flipped], swapping rows in place on an unshared [rgba] buffer without allocating a second full image. */
    fun flippedInPlace(): MatGraphMeshMap {
        if (height <= 1 || rgba.isEmpty()) return this
        val row = rgba.size / height
        val scratch = FloatArray(row)
        val half = height / 2
        for (y in 0 until half) {
            val top = y * row
            val bot = (height - 1 - y) * row
            rgba.copyInto(scratch, 0, top, top + row)
            rgba.copyInto(rgba, top, bot, bot + row)
            scratch.copyInto(rgba, bot, 0, row)
        }
        return this
    }
}

/** Lets another thread stop an evaluation before its next node. */
class MatGraphCancel {
    @Volatile
    var cancelled: Boolean = false
        private set

    @Volatile
    private var stop: (() -> Unit)? = null

    fun cancel() {
        cancelled = true
        stop?.invoke()
    }

    /** Calls [stop] on [cancel], at once if that already happened. */
    fun onCancel(stop: () -> Unit) {
        this.stop = stop
        if (cancelled) stop()
    }
}

class MatGraphEvalRequest(
    val size: Int,
    val nodes: List<MatGraphNodeSpec>,
    val outputs: IntArray,
    /** Programs of all function nodes, one after another. Each node's first two parameters are its start and length. */
    val programs: FloatArray = FloatArray(0),
    val meshMaps: List<MatGraphMeshMap> = emptyList(),
    val cancel: MatGraphCancel? = null,
)

class MatGraphEvalResult(
    val size: Int,
    val basePixels: IntArray,
    val aormPixels: IntArray,
    val emissivePixels: IntArray?,
    val normalPixels: IntArray?,
)

data class MatGraphEvalStats(
    val cacheHits: Long = 0L,
    val nodesEvaluated: Long = 0L,
    val nodesReused: Long = 0L,
    val packsComputed: Long = 0L,
)
