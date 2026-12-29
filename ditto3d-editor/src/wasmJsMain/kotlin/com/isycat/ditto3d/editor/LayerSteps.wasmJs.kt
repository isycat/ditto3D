@file:OptIn(kotlin.js.ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.WasmSceneActor
import com.isycat.ditto3d.core.toBytes
import com.isycat.ditto3d.core.toJsBytes

/** How a layer or its mask was painted, in the kernel's bytes. Empty where that is not known. */
internal suspend fun readLayerSteps(actor: WasmSceneActor, set: PaintSet, layerId: Int, ofMask: Boolean): ByteArray =
    actor.paintCommand(set, "layerSteps", layerId, if (ofMask) 1 else 0).toBytes()

internal suspend fun writeLayerSteps(actor: WasmSceneActor, set: PaintSet, edit: LayerEdit.Steps) {
    val steps = edit.encode(readLayerSteps(actor, set, edit.layerId, edit.ofMask))
    for (picture in steps.pictures) {
        with(edit.pixelsOf(picture)) {
            val texels = JsArray<JsAny?>().also { it[0] = bytes.toJsBytes() }
            actor.paintCommand(set, "stepPicture", width, height, components, depth.ordinal, if (picture.srgb) 1 else 0, maps = texels)
        }
    }
    val bytes = JsArray<JsAny?>().also { it[0] = steps.bytes.toJsBytes() }
    val done = actor.paintCommand(set, "setLayerSteps", edit.layerId, if (edit.ofMask) 1 else 0, maps = bytes)
    check(asInt(done) != 0) { "The strokes could not be set" }
}
