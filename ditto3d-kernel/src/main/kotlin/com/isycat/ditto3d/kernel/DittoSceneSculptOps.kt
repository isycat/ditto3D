package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import java.lang.foreign.ValueLayout

private const val TRI_FIELD_INDEX = 3L

fun DittoSceneSculpt.dyntopoFloodFill(meshId: Long, targetEdgeLength: Float, maxPasses: Int = 6): EditResult =
    Arena.ofConfined().use { arena ->
        val seg = scene.native.ops.dmSculptDyntopoFloodFill.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
            targetEdgeLength,
            maxPasses,
        ) as MemorySegment
        EditResult(
            vertCount = seg.get(ValueLayout.JAVA_INT, 0L),
            edgeCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES),
            faceCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * 2L),
            triCount = seg.get(ValueLayout.JAVA_INT, DittoScene.INT_BYTES * TRI_FIELD_INDEX),
        )
    }

fun DittoSceneSculpt.meshFairing(meshId: Long, tangencyC1: Boolean = true, iterations: Int = 4): Int =
    scene.native.ops.dmSculptMeshFairing.invokeExact(scene.scenePtr, meshId, if (tangencyC1) 1 else 0, iterations) as Int

fun DittoSceneSculpt.maskClear(meshId: Long): Boolean = (scene.native.ops.dmSculptMaskClear.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneSculpt.maskInvert(meshId: Long): Boolean =
    (scene.native.ops.dmSculptMaskInvert.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneSculpt.maskSmooth(meshId: Long, iterations: Int = 3): Boolean =
    (scene.native.ops.dmSculptMaskSmooth.invokeExact(scene.scenePtr, meshId, iterations) as Int) != 0

fun DittoSceneSculpt.maskGrowShrink(meshId: Long, grow: Boolean, iterations: Int = 1): Boolean =
    (scene.native.ops.dmSculptMaskGrowShrink.invokeExact(scene.scenePtr, meshId, if (grow) 1 else 0, iterations) as Int) != 0

fun DittoSceneSculpt.setMaskEnabled(meshId: Long, enabled: Boolean): Boolean =
    (scene.native.ops.dmSculptSetMaskEnabled.invokeExact(scene.scenePtr, meshId, if (enabled) 1 else 0) as Int) != 0

fun DittoSceneSculpt.isMaskEnabled(meshId: Long): Boolean =
    (scene.native.ops.dmSculptGetMaskEnabled.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneSculpt.maskByCavity(meshId: Long, factor: Float = 1.5f, invert: Boolean = false): Int =
    scene.native.ops.dmSculptMaskByCavity.invokeExact(scene.scenePtr, meshId, factor, if (invert) 1 else 0) as Int
