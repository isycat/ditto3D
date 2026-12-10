package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.SegmentAllocator

private const val DEFAULT_QUAD_ANGLE = 0.70f
private const val DEFAULT_BEAUTIFY_PASSES = 4
private const val DEFAULT_WIRE_THICKNESS = 0.03f
private const val DEFAULT_EXTRUDE_DIST = 0.2f
private const val DEFAULT_BEVEL_VERT_WIDTH = 0.08f

fun DittoSceneEdit.triangulateFaces(meshId: Long, method: Int = 0): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditTriangulateFaces.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId, method) as MemorySegment,
    )
}

fun DittoSceneEdit.trisToQuads(meshId: Long, maxAngleRad: Float = DEFAULT_QUAD_ANGLE): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditTrisToQuads.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId, maxAngleRad) as MemorySegment,
    )
}

fun DittoSceneEdit.beautifyFill(meshId: Long, maxAngleRad: Float = DEFAULT_QUAD_ANGLE, maxPasses: Int = DEFAULT_BEAUTIFY_PASSES): Int =
    scene.native.menus.dmFaceBeautifyFill.invokeExact(scene.scenePtr, meshId, maxAngleRad, maxPasses) as Int

fun DittoSceneEdit.pokeSelectedFaces(meshId: Long, offset: Float = 0f): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditPokeSelectedFaces.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId, offset) as MemorySegment,
    )
}

fun DittoSceneEdit.wireframeFaces(meshId: Long, thickness: Float = DEFAULT_WIRE_THICKNESS, depth: Float = 0f): EditResult =
    Arena.ofConfined().use { arena ->
        readEditResult(
            scene.native.menus.dmEditWireframeFaces.invokeExact(
                arena as SegmentAllocator,
                scene.scenePtr,
                meshId,
                thickness,
                depth,
            ) as MemorySegment,
        )
    }

fun DittoSceneEdit.makeFace(meshId: Long): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(scene.native.menus.dmEditMakeFace.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId) as MemorySegment)
}

fun DittoSceneEdit.gridFill(meshId: Long, span: Int = 2, offset: Int = 0): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditGridFill.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId, span, offset) as MemorySegment,
    )
}

fun DittoSceneEdit.extrudeIndividual(meshId: Long, distance: Float = DEFAULT_EXTRUDE_DIST): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditExtrudeIndividual.invokeExact(
            arena as SegmentAllocator,
            scene.scenePtr,
            meshId,
            distance,
        ) as MemorySegment,
    )
}

fun DittoSceneEdit.extrudeManifold(meshId: Long, distance: Float = DEFAULT_EXTRUDE_DIST): EditResult = Arena.ofConfined().use { arena ->
    readEditResult(
        scene.native.menus.dmEditExtrudeManifold.invokeExact(arena as SegmentAllocator, scene.scenePtr, meshId, distance) as MemorySegment,
    )
}

fun DittoSceneEdit.bevelSelectedVertices(meshId: Long, width: Float = DEFAULT_BEVEL_VERT_WIDTH): EditResult =
    Arena.ofConfined().use { arena ->
        readEditResult(
            scene.native.menus.dmEditBevelSelectedVertices.invokeExact(
                arena as SegmentAllocator,
                scene.scenePtr,
                meshId,
                width,
            ) as MemorySegment,
        )
    }
