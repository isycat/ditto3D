@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.WeightPaintDabArgs

private const val FLOATS_PER_BONE = 7

private suspend fun WasmSceneActor.rigCommand(op: String, skeletonId: Long, meshId: Long, vararg parameters: Number): JsAny {
    val args = JsArray<JsNumber>()
    parameters.forEachIndexed { index, value -> args[index] = value.toDouble().toJsNumber() }
    return worker.rigCommand(op, skeletonId.toString(), meshId.toString(), args).await()
}

suspend fun WasmSceneActor.addBone(skeletonId: Long, parent: Int, head: Vec3, tail: Vec3): Int =
    rigCommand("add", skeletonId, 0, parent, head.x, head.y, head.z, tail.x, tail.y, tail.z, 0).unsafeCast<JsNumber>().toInt()

/** Gives the skeleton object a skeleton that was read from a project. */
suspend fun WasmSceneActor.adoptSkeleton(skeletonId: Long, handle: Long) {
    rigCommand("adopt", skeletonId, 0, handle)
}

/** Gives the skeleton object [copy] a skeleton with the bones and the pose of that of [skeletonId]. */
suspend fun WasmSceneActor.duplicateSkeleton(skeletonId: Long, copy: Long) {
    rigCommand("duplicate", skeletonId, 0, copy)
}

suspend fun WasmSceneActor.bindSkin(skeletonId: Long, meshId: Long): Boolean =
    rigCommand("bind", skeletonId, meshId).unsafeCast<JsBoolean>().toBoolean()

suspend fun WasmSceneActor.worldBones(skeletonId: Long): List<WorldBone> {
    val values = rigCommand("world", skeletonId, 0).unsafeCast<JsArray<JsNumber>>()
    fun value(at: Int) = values[at]!!.toDouble().toFloat()
    fun vector(at: Int) = Vec3(value(at), value(at + 1), value(at + 2))
    // All heads come first, then all tails, then all rolls.
    val count = values.length / FLOATS_PER_BONE
    return List(count) { bone ->
        WorldBone.fromKernel(vector(bone * 3), vector((count + bone) * 3), value(count * 6 + bone))
    }
}

suspend fun WasmSceneActor.placeBone(skeletonId: Long, bone: Int, place: WorldBone) {
    val (head, tail) = place
    rigCommand("place", skeletonId, 0, bone, head.x, head.y, head.z, tail.x, tail.y, tail.z, place.roll)
}

/** Moves, turns and scales a whole skeleton. */
suspend fun WasmSceneActor.transformSkeleton(skeletonId: Long, matrix: FloatArray) {
    rigCommand("transform", skeletonId, 0, *matrix.toTypedArray())
}

/** Takes the shape at rest of a mesh along that was moved with its skeleton. */
suspend fun WasmSceneActor.transformSkin(meshId: Long, matrix: FloatArray) {
    rigCommand("transform-skin", 0, meshId, *matrix.toTypedArray())
}

suspend fun WasmSceneActor.weightDab(meshId: Long, dab: WeightPaintDabArgs) {
    with(dab) {
        rigCommand(
            "dab", 0, meshId, cx, cy, cz, nx, ny, nz, group, mirrorGroup, brushKind, blendMode, 0,
            targetWeight, radius, strength, if (autoNormalize) 1 else 0, if (xMirror) 1 else 0,
        )
    }
}

suspend fun WasmSceneActor.editSkeleton(skeletonId: Long, op: String, meshId: Long, bone: Int) {
    rigCommand(op, skeletonId, meshId, bone)
}

suspend fun WasmSceneActor.pose(skeletonId: Long, meshId: Long, bone: Int, angles: Vec3) {
    val (x, y, z, w) = com.isycat.ditto3d.kernel.boneRotation(angles.x, angles.y, angles.z)
    rigCommand("pose", skeletonId, meshId, bone, x, y, z, w)
}

suspend fun WasmSceneActor.renameBone(skeletonId: Long, bone: Int, name: String) {
    rigCommand("name", skeletonId, 0, bone, *name.encodeToByteArray().toTypedArray())
}

/** The position of a skeleton in its history in the kernel: a new one if it changed since it was last asked for. */
suspend fun WasmSceneActor.skeletonPosition(skeletonId: Long): Long =
    rigCommand("position", skeletonId, 0).unsafeCast<JsNumber>().toDouble().toLong()

suspend fun WasmSceneActor.seekSkeleton(skeletonId: Long, position: Long) {
    rigCommand("seek", skeletonId, 0, position)
}

/** The clips of a skeleton. The worker sends names and seconds in turn. */
suspend fun WasmSceneActor.skeletonClips(skeletonId: Long): List<SkeletonClip> {
    val values = rigCommand("clips", skeletonId, 0).unsafeCast<JsArray<JsAny>>()
    return List(values.length / 2) { clip ->
        val name = values[clip * 2]!!.unsafeCast<JsString>().toString()
        SkeletonClip(name, values[clip * 2 + 1]!!.unsafeCast<JsNumber>().toDouble().toFloat())
    }
}
