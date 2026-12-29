@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.dittomat

import com.isycat.ditto3d.core.toInts
import com.isycat.ditto3d.core.toJsFloats
import com.isycat.ditto3d.core.toJsInts
import com.isycat.ditto3d.kernel.MAT_GRAPH_OUTPUT_SLOTS
import com.isycat.ditto3d.kernel.MatGraphEvalRequest
import com.isycat.ditto3d.kernel.MatGraphEvalResult
import com.isycat.ditto3d.kernel.MatGraphEvalStats

/** Works in the material worker, which loads the kernel first. Elsewhere there is no kernel to ask. */
internal actual fun evaluateNativeMatGraph(req: MatGraphEvalRequest, detail: Boolean): MatGraphEvalResult? {
    if (!hasMaterialGraphs()) return null
    val maps = JsArray<JsAny?>()
    req.meshMaps.forEachIndexed { index, map -> maps[index] = meshMap(map.kind, map.width, map.height, map.rgba.toJsFloats()) }
    val images = evaluate(
        size = req.size,
        count = req.nodes.size,
        ints = req.nodes.flatMap { listOf(it.kind) + it.inputs.toList() }.toIntArray().toJsInts(),
        floats = (req.nodes.flatMap { it.params.toList() }.toFloatArray() + req.programs).toJsFloats(),
        outputs = IntArray(MAT_GRAPH_OUTPUT_SLOTS) { req.outputs.getOrElse(it) { -1 } }.toJsInts(),
        maps = maps,
    ) ?: return null
    val pixelCount = req.size * req.size
    fun image(index: Int) = images[index]?.toInts(pixelCount)
    return MatGraphEvalResult(
        size = req.size,
        basePixels = image(BASE) ?: return null,
        aormPixels = image(AORM) ?: return null,
        emissivePixels = image(EMISSIVE),
        normalPixels = image(NORMAL),
    )
}

internal actual fun clearNativeMatGraphCache() = Unit

internal actual fun nativeMatGraphStats(reset: Boolean): MatGraphEvalStats? = null

private const val BASE = 0
private const val AORM = 1
private const val EMISSIVE = 2
private const val NORMAL = 3

private fun hasMaterialGraphs(): Boolean = js("globalThis.materialGraphs !== undefined")
private fun meshMap(kind: Int, width: Int, height: Int, rgba: JsAny): JsAny = js("({kind, width, height, rgba})")
private fun evaluate(size: Int, count: Int, ints: JsAny, floats: JsAny, outputs: JsAny, maps: JsArray<JsAny?>): JsArray<JsAny?>? =
    js("globalThis.materialGraphs.evaluate(size, count, ints, floats, outputs, maps)")
