@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.toJsInts
import com.isycat.ditto3d.viewport.Texture2D
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator

/** The maps of a `.sbsar` material, which are here already, in the order in which the material worker gives those of others. */
internal fun substanceStamps(material: DittoMatData, size: Int): JsArray<JsAny?> {
    val maps = DittoMatEvaluator.evaluate(material, size)
    val stamps = JsArray<JsAny?>()
    listOf(maps.baseColor, maps.aorm, maps.emissive, maps.normal, maps.openPbr).forEachIndexed { slot, texture ->
        stamps[slot] = texture?.pixelsOf(size)?.toJsInts()
    }
    return stamps
}

/** A plain color is a picture of one pixel, and the paint worker takes only whole ones. */
private fun Texture2D.pixelsOf(size: Int): IntArray = if (width == size) pixels else IntArray(size * size) { pixels[0] }
