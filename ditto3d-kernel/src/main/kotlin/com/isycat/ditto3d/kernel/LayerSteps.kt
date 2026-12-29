package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

/** How a layer or its mask was painted, as `docs/layer-steps.md` of the kernel describes it. Empty where that is not known. */
fun DittoSceneMaterialStack.layerSteps(layerId: Int, ofMask: Boolean): ByteArray = Arena.ofConfined().use { arena ->
    val size = arena.allocate(ValueLayout.JAVA_LONG)
    val data = scene.native.paintDepth.dmMatStackLayerSteps.invokeExact(stackPtr, layerId, if (ofMask) 1 else 0, size) as MemorySegment
    if (data.address() == 0L) return@use ByteArray(0)
    val length = size.get(ValueLayout.JAVA_LONG, 0)
    try {
        data.reinterpret(length).toArray(ValueLayout.JAVA_BYTE)
    } finally {
        scene.native.dmBytesFree.invokeExact(data, length)
    }
}

/** Hands over a picture, with the top row first, for the next [setLayerSteps]. */
fun DittoSceneMaterialStack.stageStepPicture(picture: LayerPixelBuffer) = with(picture) {
    val place = scene.native.paintDepth.dmMatStackStageStepPicture.invokeExact(
        stackPtr,
        width,
        height,
        components,
        depth,
        if (srgb) 1 else 0,
        texels,
    ) as Int
    check(place >= 0) { "The picture could not be handed over" }
}

/** Gives a paint layer, or the mask of any layer, other steps and paints them. Changes nothing and returns false when one is invalid. */
fun DittoSceneMaterialStack.setLayerSteps(meshId: Long, layerId: Int, ofMask: Boolean, steps: ByteArray): Boolean =
    Arena.ofConfined().use { arena ->
        val input = arena.allocate(steps.size.toLong()).copyFrom(MemorySegment.ofArray(steps))
        val done = scene.native.paintDepth.dmMatStackSetLayerSteps.invokeExact(
            stackPtr,
            scene.scenePtr,
            meshId,
            layerId,
            if (ofMask) 1 else 0,
            input,
            steps.size.toLong(),
        ) as Int
        done != 0
    }
