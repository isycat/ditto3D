package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MAT_GRAPH_INPUT_SLOTS
import com.isycat.ditto3d.kernel.MAT_GRAPH_OUTPUT_SLOTS
import com.isycat.ditto3d.kernel.MAT_GRAPH_PARAM_SLOTS
import com.isycat.ditto3d.kernel.MatGraphEvalRequest
import com.isycat.ditto3d.kernel.MatGraphEvalResult
import com.isycat.ditto3d.kernel.MatGraphEvalStats
import com.isycat.ditto3d.kernel.MatGraphNodeSpec
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D

private const val FALLBACK_BASE_ARGB = 0xFF888888.toInt()
private const val FALLBACK_AORM_ARGB = 0xFFFF8000.toInt()

/**
 * Compiles [DittoMatGraphData] into dense indices for `dittomesh`'s incremental 16-core
 * `MaterialGraphRunner` (`dm_mat_graph_eval_sync`), returning live [PbrTextureSet] textures.
 */
object DittoMatGraphEvaluator {
    fun evaluate(graph: DittoMatGraphData, size: Int = DittoMatEvaluator.DEFAULT_PREVIEW_SIZE): PbrTextureSet {
        val req = buildRequest(graph, size)
        val native = evaluateNativeMatGraph(req)
        return if (native != null) toPbrTextures(native) else fallbackTextures(size)
    }

    fun clearCache() = clearNativeMatGraphCache()

    fun stats(reset: Boolean = false): MatGraphEvalStats = nativeMatGraphStats(reset) ?: MatGraphEvalStats()

    internal fun buildRequest(graph: DittoMatGraphData, size: Int): MatGraphEvalRequest {
        val idToIndex = HashMap<Int, Int>(graph.nodes.size)
        graph.nodes.forEachIndexed { idx, node -> idToIndex[node.id] = idx }
        val specs = graph.nodes.map { node ->
            val inputs = IntArray(MAT_GRAPH_INPUT_SLOTS) { slot ->
                val raw = node.inputs.getOrElse(slot) { -1 }
                if (raw >= 0) (idToIndex[raw] ?: -1) else -1
            }
            val params = FloatArray(MAT_GRAPH_PARAM_SLOTS) { idx -> node.params.getOrElse(idx) { 0f } }
            MatGraphNodeSpec(kind = node.kind.code, inputs = inputs, params = params)
        }
        val outputs = IntArray(MAT_GRAPH_OUTPUT_SLOTS) { slot ->
            val raw = graph.outputs.getOrElse(slot) { -1 }
            if (raw >= 0) (idToIndex[raw] ?: -1) else -1
        }
        return MatGraphEvalRequest(size = size, nodes = specs, outputs = outputs)
    }

    private fun toPbrTextures(res: MatGraphEvalResult): PbrTextureSet = PbrTextureSet(
        baseColor = Texture2D(res.size, res.size, res.basePixels),
        aorm = Texture2D(res.size, res.size, res.aormPixels),
        normal = res.normalPixels?.let { Texture2D(res.size, res.size, it) },
        emissive = res.emissivePixels?.let { Texture2D(res.size, res.size, it) },
    )

    private fun fallbackTextures(size: Int): PbrTextureSet {
        val n = size * size
        return PbrTextureSet(
            baseColor = Texture2D(size, size, IntArray(n) { FALLBACK_BASE_ARGB }),
            aorm = Texture2D(size, size, IntArray(n) { FALLBACK_AORM_ARGB }),
        )
    }
}
