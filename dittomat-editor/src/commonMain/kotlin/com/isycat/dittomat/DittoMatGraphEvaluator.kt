package com.isycat.dittomat

import com.isycat.ditto3d.kernel.MatGraphCancel
import com.isycat.ditto3d.kernel.MatGraphEvalRequest
import com.isycat.ditto3d.kernel.MatGraphEvalResult
import com.isycat.ditto3d.kernel.MatGraphEvalStats
import com.isycat.ditto3d.kernel.MatGraphMeshMap
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import kotlin.math.roundToInt

private const val FALLBACK_BASE_ARGB = 0xFF888888.toInt()
private const val FALLBACK_AORM_ARGB = 0xFFFF8000.toInt()

/**
 * Evaluates [DittoMatGraphData] in the kernel, which keeps the results of finished nodes and computes only
 * those that changed.
 */
object DittoMatGraphEvaluator {
    /** After [cancel] was cancelled, the returned textures are placeholders that must not be used. */
    fun evaluate(
        graph: DittoMatGraphData,
        size: Int = DittoMatEvaluator.DEFAULT_PREVIEW_SIZE,
        meshMaps: List<MatGraphMeshMap> = emptyList(),
        cancel: MatGraphCancel? = null,
    ): PbrTextureSet {
        val req = buildRequest(graph, size, meshMaps, cancel)
        val native = evaluateNativeMatGraph(req, detail = false)
        return if (native != null) toPbrTextures(native) else fallbackTextures(size)
    }

    /** Like [DittoMatEvaluator.evaluateDetail]. */
    internal fun evaluateDetail(graph: DittoMatGraphData, size: Int, meshMaps: List<MatGraphMeshMap>): PbrTextureSet {
        val native = evaluateNativeMatGraph(buildRequest(graph, size, meshMaps, null), detail = true)
        return if (native != null) toPbrTextures(native) else fallbackTextures(size)
    }

    fun clearCache() = clearNativeMatGraphCache()

    fun stats(reset: Boolean = false): MatGraphEvalStats = nativeMatGraphStats(reset) ?: MatGraphEvalStats()

    private fun buildRequest(
        graph: DittoMatGraphData,
        size: Int,
        meshMaps: List<MatGraphMeshMap>,
        cancel: MatGraphCancel?,
    ): MatGraphEvalRequest {
        val compiler = MatGraphCompiler()
        val outputs = compiler.outputs(graph)
        return MatGraphEvalRequest(size, compiler.nodes, outputs, compiler.programs, meshMaps, cancel)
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

/** The kinds of baked maps that a material reads from its mesh. If there are any, it looks different on every mesh. */
val DittoMatData.meshMapKinds: Set<Int>
    get() {
        val compiler = MatGraphCompiler()
        compiler.outputs(graph?.takeIf { useGraph } ?: return emptySet())
        return compiler.nodes.filter { it.kind == MatGraphNodeKind.MeshMap.code }.map { it.params[0].roundToInt() }.toSet()
    }
