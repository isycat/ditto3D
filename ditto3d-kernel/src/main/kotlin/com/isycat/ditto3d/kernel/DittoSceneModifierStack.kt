package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import java.lang.foreign.ValueLayout

fun DittoSceneSurface.modifierCount(meshId: Long): Int = scene.native.surface.dmModifierCount.invokeExact(scene.scenePtr, meshId) as Int

fun DittoSceneSurface.setModifierSlot(meshId: Long, index: Int, kind: Int, enabled: Boolean, params: FloatArray): Int {
    fun p(i: Int): Float = if (i < params.size) params[i] else 0f
    return scene.native.surface.dmModifierSetSlot.invokeExact(
        scene.scenePtr,
        meshId,
        index,
        kind,
        if (enabled) 1 else 0,
        p(0),
        p(1),
        p(2),
        p(MOD_P3),
        p(MOD_P4),
        p(MOD_P5),
        p(MOD_P6),
        p(MOD_P7),
    ) as Int
}

fun DittoSceneSurface.setModifierEnabled(meshId: Long, index: Int, enabled: Boolean): Boolean =
    (scene.native.surface.dmModifierSetEnabled.invokeExact(scene.scenePtr, meshId, index, if (enabled) 1 else 0) as Int) != 0

fun DittoSceneSurface.moveModifier(meshId: Long, fromIndex: Int, toIndex: Int): Boolean =
    (scene.native.surface.dmModifierMove.invokeExact(scene.scenePtr, meshId, fromIndex, toIndex) as Int) != 0

fun DittoSceneSurface.removeModifier(meshId: Long, index: Int): Boolean =
    (scene.native.surface.dmModifierRemove.invokeExact(scene.scenePtr, meshId, index) as Int) != 0

fun DittoSceneSurface.clearModifiers(meshId: Long): Boolean =
    (scene.native.surface.dmModifierClear.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneSurface.applyModifierAt(meshId: Long, index: Int): EditResult = Arena.ofConfined().use { arena ->
    readModifierEditResult(
        scene.native.surface.dmModifierApplyAt.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
            index,
        ) as MemorySegment,
    )
}

fun DittoSceneSurface.applyAllModifiers(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readModifierEditResult(
        scene.native.surface.dmModifierApplyAll.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
        ) as MemorySegment,
    )
}

private fun readModifierEditResult(seg: MemorySegment): EditResult = EditResult(
    vertCount = seg.get(ValueLayout.JAVA_INT, 0L),
    edgeCount = seg.get(ValueLayout.JAVA_INT, EDIT_EDGE_OFF),
    faceCount = seg.get(ValueLayout.JAVA_INT, EDIT_FACE_OFF),
    triCount = seg.get(ValueLayout.JAVA_INT, EDIT_TRI_OFF),
)

private const val MOD_P3 = 3
private const val MOD_P4 = 4
private const val MOD_P5 = 5
private const val MOD_P6 = 6
private const val MOD_P7 = 7
private const val EDIT_EDGE_OFF = 4L
private const val EDIT_FACE_OFF = 8L
private const val EDIT_TRI_OFF = 12L
