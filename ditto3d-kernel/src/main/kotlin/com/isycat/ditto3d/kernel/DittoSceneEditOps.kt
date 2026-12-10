package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator
import java.lang.foreign.ValueLayout

private const val MIN_LASSO_POINTS = 3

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

fun DittoSceneEdit.selectCircleNdc(meshId: Long, query: CircleSelectQuery): Int {
    scene.writeMat4(query.viewProjColMajor)
    return scene.native.dmSelectCircleNdc.invokeExact(
        scene.scenePtr,
        meshId,
        scene.mat4Buf,
        query.domain.code,
        query.centerX,
        query.centerY,
        query.radiusNdc,
        query.aspect,
        query.op.code,
        if (query.xray) 1 else 0,
    ) as Int
}

fun DittoSceneEdit.selectLassoNdc(meshId: Long, query: LassoSelectQuery): Int {
    val pointCount = query.polygonNdcXY.size / 2
    if (pointCount < MIN_LASSO_POINTS) return 0
    scene.writeMat4(query.viewProjColMajor)
    return Arena.ofConfined().use { arena ->
        val polySeg = arena.allocate(ValueLayout.JAVA_FLOAT, query.polygonNdcXY.size.toLong())
        MemorySegment.copy(query.polygonNdcXY, 0, polySeg, ValueLayout.JAVA_FLOAT, 0L, query.polygonNdcXY.size)
        scene.native.dmSelectLassoNdc.invokeExact(
            scene.scenePtr,
            meshId,
            scene.mat4Buf,
            query.domain.code,
            polySeg,
            pointCount,
            query.op.code,
            if (query.xray) 1 else 0,
        ) as Int
    }
}
