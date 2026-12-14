package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout

private const val MAX_EVAL_BONES = 512
private const val FLOATS_PER_VEC3 = 3

/** Evaluates posed world-space `(head, tail)` 3D coordinates for every bone in this skeleton. */
fun DittoSceneRig.evalWorldBones(): List<Pair<FloatArray, FloatArray>> = Arena.ofConfined().use { arena ->
    val headsSeg = arena.allocate(ValueLayout.JAVA_FLOAT, (MAX_EVAL_BONES * FLOATS_PER_VEC3).toLong())
    val tailsSeg = arena.allocate(ValueLayout.JAVA_FLOAT, (MAX_EVAL_BONES * FLOATS_PER_VEC3).toLong())
    val count = scene.native.surface.dmSkeletonEvalWorldBones.invokeExact(
        skelPtr,
        headsSeg,
        tailsSeg,
        MAX_EVAL_BONES,
    ) as Int
    List(count.coerceIn(0, MAX_EVAL_BONES)) { i ->
        val b = i.toLong() * FLOATS_PER_VEC3
        val h = floatArrayOf(
            headsSeg.getAtIndex(ValueLayout.JAVA_FLOAT, b),
            headsSeg.getAtIndex(ValueLayout.JAVA_FLOAT, b + 1),
            headsSeg.getAtIndex(ValueLayout.JAVA_FLOAT, b + 2),
        )
        val t = floatArrayOf(
            tailsSeg.getAtIndex(ValueLayout.JAVA_FLOAT, b),
            tailsSeg.getAtIndex(ValueLayout.JAVA_FLOAT, b + 1),
            tailsSeg.getAtIndex(ValueLayout.JAVA_FLOAT, b + 2),
        )
        h to t
    }
}

data class WeightPaintDabArgs(
    val cx: Float,
    val cy: Float,
    val cz: Float,
    val nx: Float,
    val ny: Float,
    val nz: Float,
    val group: Short,
    val brushKind: Int,
    val blendMode: Int,
    val targetWeight: Float,
    val radius: Float,
    val strength: Float,
    val autoNormalize: Boolean = true,
    val xMirror: Boolean = false,
)

fun DittoScene.weightPaintDab(meshId: Long, args: WeightPaintDabArgs): Int = native.udimFaceGroup.dmWeightPaintDab.invokeExact(
    scenePtr,
    meshId,
    args.cx,
    args.cy,
    args.cz,
    args.nx,
    args.ny,
    args.nz,
    args.group,
    -1,
    args.brushKind,
    args.blendMode,
    0,
    args.targetWeight,
    args.radius,
    args.strength,
    if (args.autoNormalize) 1 else 0,
    if (args.xMirror) 1 else 0,
) as Int

/** Writes Blender-style weight heatmap for [groupId] into `COLOR0`, or clears to white when [groupId] < 0. */
fun DittoScene.setWeightPreview(meshId: Long, groupId: Int): Boolean =
    (native.udimFaceGroup.dmWeightPreviewToColor0.invokeExact(scenePtr, meshId, groupId) as Int) != 0
