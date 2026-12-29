@file:OptIn(ExperimentalWasmJsInterop::class, kotlin.js.ExperimentalJsExport::class)

package com.isycat.dittomat.worker

import com.isycat.ditto3d.core.toJsInts
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator

@JsExport
fun evaluateMaterial(material: String, channel: String?, size: Int): JsArray<JsAny?> {
    val textures = DittoMatEvaluator.evaluate(DittoMatData.fromJson(material), size = size, soloCustomChannel = channel)
    val channels = JsArray<JsAny?>()
    listOf(textures.baseColor, textures.aorm, textures.emissive, textures.normal, textures.openPbr).forEachIndexed { slot, texture ->
        channels[slot] = texture?.pixels?.toJsInts()
    }
    return channels
}
