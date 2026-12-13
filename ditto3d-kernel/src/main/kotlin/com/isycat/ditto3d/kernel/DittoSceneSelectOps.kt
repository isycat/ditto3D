package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

private const val MAX_SELECTED_READ = 65_536
private const val DEFAULT_FLAT_ANGLE_RAD = 0.08726646f
private const val DEFAULT_SIMILAR_TOL = 0.05f
private const val DEFAULT_RANDOM_RATIO = 0.5f

/** Returns up to [maxCount] selected element indices in [domain] on [meshId]. */
fun DittoSceneEdit.getSelectedIndices(meshId: Long, domain: SelectionDomain, maxCount: Int = MAX_SELECTED_READ): IntArray =
    Arena.ofConfined().use { arena ->
        val cap = maxCount.coerceIn(1, MAX_SELECTED_READ)
        val buf = arena.allocate(ValueLayout.JAVA_INT, cap.toLong())
        val total = scene.native.selectBool.dmMeshGetSelectedIndices.invokeExact(
            scene.scenePtr,
            meshId,
            domain.code,
            buf,
            cap,
        ) as Int
        val n = total.coerceIn(0, cap)
        IntArray(n) { i -> buf.get(ValueLayout.JAVA_INT, i.toLong() * Int.SIZE_BYTES) }
    }

fun DittoSceneEdit.selectRegionBoundaryLoop(meshId: Long): Int =
    scene.native.selectBool.dmSelectRegionBoundaryLoop.invokeExact(scene.scenePtr, meshId) as Int

fun DittoSceneEdit.selectLoopInnerRegion(meshId: Long, pickSmaller: Boolean = true): Int =
    scene.native.selectBool.dmSelectLoopInnerRegion.invokeExact(scene.scenePtr, meshId, if (pickSmaller) 1 else 0) as Int

fun DittoSceneEdit.selectEdgeLoop(meshId: Long, startEdge: Int, stopAtSeams: Boolean = false, stopAtSharp: Boolean = false): Int =
    scene.native.selectBool.dmSelectEdgeLoop.invokeExact(
        scene.scenePtr,
        meshId,
        startEdge,
        if (stopAtSeams) 1 else 0,
        if (stopAtSharp) 1 else 0,
    ) as Int

fun DittoSceneEdit.selectEdgeRingNth(meshId: Long, startEdge: Int, stepNth: Int = 1, offset: Int = 0): Int =
    scene.native.selectBool.dmSelectEdgeRingNth.invokeExact(scene.scenePtr, meshId, startEdge, stepNth, offset) as Int

fun DittoSceneEdit.selectFaceLoop(meshId: Long, startFace: Int, guideEdge: Int = 0): Int =
    scene.native.selectBool.dmSelectFaceLoop.invokeExact(scene.scenePtr, meshId, startFace, guideEdge) as Int

fun DittoSceneEdit.selectLinkedFlatFaces(
    meshId: Long,
    seedFace: Int,
    maxAngleRad: Float = DEFAULT_FLAT_ANGLE_RAD,
    coplanarOnly: Boolean = false,
): Int = scene.native.selectBool.dmSelectLinkedFlatFaces.invokeExact(
    scene.scenePtr,
    meshId,
    seedFace,
    maxAngleRad,
    if (coplanarOnly) 1 else 0,
) as Int

fun DittoSceneEdit.selectLinkedDelimited(
    meshId: Long,
    domain: SelectionDomain,
    seed: Int,
    delimitFlags: Int = 0,
    normalAngleRad: Float = DEFAULT_FLAT_ANGLE_RAD,
): Int = scene.native.selectBool.dmSelectLinkedDelimited.invokeExact(
    scene.scenePtr,
    meshId,
    domain.code,
    seed,
    delimitFlags,
    normalAngleRad,
) as Int

fun DittoSceneEdit.selectRandom(meshId: Long, domain: SelectionDomain, ratio: Float = DEFAULT_RANDOM_RATIO, seed: Int = 42): Int =
    scene.native.selectBool.dmSelectRandom.invokeExact(scene.scenePtr, meshId, domain.code, ratio, seed) as Int

fun DittoSceneEdit.selectSimilar(
    meshId: Long,
    domain: SelectionDomain,
    kind: Int,
    compare: Int = 0,
    threshold: Float = DEFAULT_SIMILAR_TOL,
): Int = scene.native.selectBool.dmSelectSimilar.invokeExact(
    scene.scenePtr,
    meshId,
    domain.code,
    kind,
    compare,
    threshold,
) as Int
