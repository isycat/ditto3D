package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator

fun DittoSceneEdit.dissolveSelectedVertices(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.ops.dmEditDissolveSelectedVertices.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.dissolveSelectedEdges(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.ops.dmEditDissolveSelectedEdges.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.dissolveSelectedFaces(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.ops.dmEditDissolveSelectedFaces.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.collapseSelectedEdges(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.ops.dmEditCollapseSelectedEdges.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.transformSelectedMat4(meshId: Long, mat4ColMajor: FloatArray): Int {
    scene.writeMat4(mat4ColMajor)
    return scene.native.ops.dmEditTransformMat4.invokeExact(scene.scenePtr, meshId, scene.mat4Buf) as Int
}

fun DittoSceneEdit.selectInvert(meshId: Long, domain: SelectionDomain): Int =
    scene.native.ops.dmSelectInvert.invokeExact(scene.scenePtr, meshId, domain.code) as Int

fun DittoSceneEdit.selectMore(meshId: Long, domain: SelectionDomain): Int =
    scene.native.ops.dmSelectMore.invokeExact(scene.scenePtr, meshId, domain.code, 1) as Int

fun DittoSceneEdit.selectLess(meshId: Long, domain: SelectionDomain): Int =
    scene.native.ops.dmSelectLess.invokeExact(scene.scenePtr, meshId, domain.code, 1) as Int
