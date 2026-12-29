package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.ByteOrder

private const val BONE_INFO_BYTES = 80L
private const val BONE_NAME_BYTES = 256
private const val VEC3 = 3
private const val POSE_FLOATS = 10

/** A bone as the kernel has it. [pose] is its place, its rotation as a quaternion and its scale, all relative to its rest. */
data class RigBone(val name: String, val parent: Int, val head: List<Float>, val tail: List<Float>, val roll: Float, val pose: List<Float>)

fun DittoSceneRig.bones(): List<RigBone> = Arena.ofConfined().use { arena ->
    val info = arena.allocate(BONE_INFO_BYTES, Int.SIZE_BYTES.toLong())
    val text = arena.allocate(BONE_NAME_BYTES.toLong())
    List(boneCount()) { index ->
        check((scene.native.surface.dmSkeletonGetBoneInfo.invokeExact(skelPtr, index, info) as Int) != 0)
        val length = scene.native.surface.dmSkeletonGetBoneName.invokeExact(skelPtr, index, text, BONE_NAME_BYTES) as Int
        val fields = info.asByteBuffer().order(ByteOrder.nativeOrder())
        fun floats(count: Int) = List(count) { fields.getFloat() }
        val name = text.asSlice(0, length.toLong()).toArray(ValueLayout.JAVA_BYTE).decodeToString().trimEnd('\u0000')
        RigBone(name, fields.getInt(), floats(VEC3), floats(VEC3), fields.getFloat(), floats(POSE_FLOATS))
    }
}

/** Changes the rest of a bone so that it goes from [head] to [tail] in the pose it has now. [roll] is in radians. */
fun DittoSceneRig.placeBone(boneId: Int, head: FloatArray, tail: FloatArray, roll: Float): Boolean = (
    scene.native.surface.dmSkeletonPlaceBone.invokeExact(
        skelPtr,
        boneId.toShort(),
        head[0],
        head[1],
        head[2],
        tail[0],
        tail[1],
        tail[2],
        roll,
    ) as Int
    ) != 0

fun DittoSceneRig.renameBone(boneId: Int, name: String): Boolean = Arena.ofConfined().use { arena ->
    val utf8 = name.encodeToByteArray()
    val text = arena.allocate(utf8.size + 1L)
    MemorySegment.copy(utf8, 0, text, ValueLayout.JAVA_BYTE, 0, utf8.size)
    (scene.native.surface.dmSkeletonSetBoneName.invokeExact(skelPtr, boneId, text, utf8.size.toLong()) as Int) != 0
}

/** The position of the skeleton as it is now in its history: a new one if it changed since the last call. */
fun DittoSceneRig.historyPosition(): Long = scene.native.surface.dmSkeletonHistoryPosition.invokeExact(skelPtr) as Long

fun DittoSceneRig.seekHistory(position: Long): Boolean =
    (scene.native.surface.dmSkeletonSeekHistory.invokeExact(skelPtr, position) as Int) != 0

/** Makes the pose of the skeleton its rest. The meshes it moves keep their shape with [keepShape]. */
fun DittoSceneRig.applyPose(): Boolean = (scene.native.surface.dmSkeletonApplyPose.invokeExact(skelPtr) as Int) != 0

/** Takes the shape that a mesh has now as its shape at rest. */
fun DittoSceneRig.keepShape(meshId: Long): Boolean =
    (scene.native.surface.dmSkinCaptureRestPose.invokeExact(scene.scenePtr, meshId) as Int) != 0

/** Takes a bone out of use without changing the numbers of the others. */
fun DittoSceneRig.retireBone(boneId: Int): Boolean =
    (scene.native.surface.dmSkeletonRetireBone.invokeExact(skelPtr, boneId.toShort()) as Int) != 0

/** Moves, turns and scales the whole skeleton with a column-major matrix. It keeps its pose. */
fun DittoSceneRig.transform(matrix: FloatArray): Boolean {
    scene.writeMat4(matrix)
    return (scene.native.surface.dmSkeletonTransform.invokeExact(skelPtr, scene.mat4Buf) as Int) != 0
}

/** Tells a mesh that it and its skeleton were moved together. */
fun DittoScene.transformSkin(meshId: Long, matrix: FloatArray): Boolean {
    writeMat4(matrix)
    return (native.surface.dmSkinTransform.invokeExact(scenePtr, meshId, mat4Buf) as Int) != 0
}
