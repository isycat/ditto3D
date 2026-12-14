@file:OptIn(ExperimentalWasmJsInterop::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.WeightPaintDabArgs
import kotlinx.coroutines.await

private suspend fun WasmSceneActor.rigCommand(op: String, skeletonId: Long, meshId: Long, vararg parameters: Number): JsAny {
    val args = JsArray<JsNumber>()
    parameters.forEachIndexed { index, value -> args[index] = value.toDouble().toJsNumber() }
    return worker.rigCommand(op, skeletonId.toString(), meshId.toString(), args).await()
}

suspend fun WasmSceneActor.addBone(skeletonId: Long, parent: Int, head: Vec3, tail: Vec3): Int =
    rigCommand("add", skeletonId, 0, parent, head.x, head.y, head.z, tail.x, tail.y, tail.z, 0).unsafeCast<JsNumber>().toInt()

suspend fun WasmSceneActor.bindSkin(skeletonId: Long, meshId: Long): Boolean =
    rigCommand("bind", skeletonId, meshId).unsafeCast<JsBoolean>().toBoolean()

suspend fun WasmSceneActor.worldBones(skeletonId: Long): List<Pair<Vec3, Vec3>> {
    val values = rigCommand("world", skeletonId, 0).unsafeCast<JsArray<JsNumber>>()
    fun vector(at: Int) =
        Vec3(values[at]!!.toDouble().toFloat(), values[at + 1]!!.toDouble().toFloat(), values[at + 2]!!.toDouble().toFloat())
    val tails = values.length / 2
    return List(tails / 3) { index -> vector(index * 3) to vector(tails + index * 3) }
}

suspend fun WasmSceneActor.weightDab(meshId: Long, dab: WeightPaintDabArgs) {
    with(dab) {
        rigCommand(
            "dab", 0, meshId, cx, cy, cz, nx, ny, nz, group, -1, brushKind, blendMode, 0,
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
