package com.isycat.ditto3d.kernel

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

class MatGraphEvalRequest(val size: Int, val nodes: List<MatGraphNodeSpec>, val outputs: IntArray)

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
