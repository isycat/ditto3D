package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

fun DittoSceneSculpt.maskExtract(meshId: Long, threshold: Float = 0.5f, thickness: Float = 0.06f): Long =
    scene.native.round2.dmSculptMaskExtract.invokeExact(scene.scenePtr, meshId, threshold, thickness) as Long

fun DittoSceneSculpt.setAlphaStencil(meshId: Long, width: Int, height: Int, alpha: FloatArray?): Boolean = Arena.ofConfined().use { arena ->
    val valid = alpha != null && width >= 2 && height >= 2
    if (!valid || alpha.size < width * height) {
        return@use (
            scene.native.round2.dmSculptSetAlphaStencil.invokeExact(
                scene.scenePtr,
                meshId,
                MemorySegment.NULL,
                0,
                0,
            ) as Int
            ) != 0
    }
    val seg = arena.allocate(ValueLayout.JAVA_FLOAT, alpha.size.toLong())
    MemorySegment.copy(alpha, 0, seg, ValueLayout.JAVA_FLOAT, 0L, alpha.size)
    (scene.native.round2.dmSculptSetAlphaStencil.invokeExact(scene.scenePtr, meshId, seg, width, height) as Int) != 0
}

fun DittoSceneSculpt.addSculptLayer(meshId: Long, name: String): Int = Arena.ofConfined().use { arena ->
    val bytes = name.encodeToByteArray()
    val seg = if (bytes.isEmpty()) {
        MemorySegment.NULL
    } else {
        arena.allocate(ValueLayout.JAVA_BYTE, bytes.size.toLong()).also {
            MemorySegment.copy(bytes, 0, it, ValueLayout.JAVA_BYTE, 0L, bytes.size)
        }
    }
    scene.native.round2.dmSculptLayerAdd.invokeExact(scene.scenePtr, meshId, seg, bytes.size.toLong()) as Int
}

fun DittoSceneSculpt.recordActiveSculptLayer(meshId: Long): Boolean =
    (scene.native.round2.dmSculptLayerRecordActive.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneSculpt.setSculptLayerStrength(meshId: Long, layerIdx: Int, strength: Float): Boolean =
    (scene.native.round2.dmSculptLayerSetStrength.invokeExact(scene.scenePtr, meshId, layerIdx, strength) as Int) != 0

fun DittoSceneSculpt.evaluateSculptLayers(meshId: Long): Boolean =
    (scene.native.round2.dmSculptLayerEvaluate.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneUv.followActiveQuads(meshId: Long, activeFace: Int = 0): Int =
    scene.native.round2.dmUvFollowActiveQuads.invokeExact(scene.scenePtr, meshId, activeFace) as Int

fun DittoSceneUv.sculptDab(meshId: Long, spec: UvSculptDabSpec): Int = scene.native.round2.dmUvSculptDab.invokeExact(
    scene.scenePtr,
    meshId,
    spec.brushKind,
    spec.cu,
    spec.cv,
    spec.du,
    spec.dv,
    spec.radius,
    spec.strength,
    spec.falloff.code,
    if (spec.lockBorders) 1 else 0,
) as Int

fun DittoSceneMaterialStack.setChannelOverride(
    layerId: Int,
    channelId: Int,
    enabled: Boolean,
    blendMode: Int = 0,
    opacity: Float = 1f,
): Boolean = (
    scene.native.round2.dmMatStackSetChannelOverride.invokeExact(
        stackPtr,
        layerId,
        channelId,
        if (enabled) 1 else 0,
        blendMode,
        opacity,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.exportExr(halfFloat: Boolean = true): ByteArray = Arena.ofConfined().use { arena ->
    val outLen = arena.allocate(ValueLayout.JAVA_LONG)
    val ptr = scene.native.round2.dmMatStackExportExr.invokeExact(
        stackPtr,
        if (halfFloat) 1 else 0,
        outLen,
    ) as MemorySegment
    if (ptr == MemorySegment.NULL) return@use ByteArray(0)
    val len = outLen.get(ValueLayout.JAVA_LONG, 0L)
    try {
        if (len <= 0L) ByteArray(0) else ptr.reinterpret(len).toArray(ValueLayout.JAVA_BYTE)
    } finally {
        scene.native.dmBytesFree.invokeExact(ptr, len)
    }
}
