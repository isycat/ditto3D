package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

private const val MAX_SHAPEKEY_NAME_BYTES = 256L

data class KernelShapeKeyInfo(val index: Int, val name: String, val weight: Float, val muted: Boolean)

fun DittoScene.captureShapeKeyBasis(meshId: Long): Boolean = (native.menus.dmShapekeyCaptureBasis.invokeExact(scenePtr, meshId) as Int) != 0

fun DittoScene.resetToShapeKeyBasis(meshId: Long): Boolean = (native.menus.dmShapekeyResetToBasis.invokeExact(scenePtr, meshId) as Int) != 0

fun DittoScene.shapeKeyCount(meshId: Long): Int = native.menus.dmShapekeyCount.invokeExact(scenePtr, meshId) as Int

fun DittoScene.addShapeKeyFromCurrent(meshId: Long, name: String): Int = Arena.ofConfined().use { arena ->
    val bytes = name.encodeToByteArray()
    val seg = arena.allocate(bytes.size.toLong().coerceAtLeast(1L))
    if (bytes.isNotEmpty()) MemorySegment.copy(bytes, 0, seg, ValueLayout.JAVA_BYTE, 0, bytes.size)
    native.menus.dmShapekeyAddFromCurrent.invokeExact(scenePtr, meshId, seg, bytes.size.toLong()) as Int
}

fun DittoScene.setShapeKeyWeight(meshId: Long, keyIndex: Int, weight: Float): Boolean {
    val ok = (native.menus.dmShapekeySetWeight.invokeExact(scenePtr, meshId, keyIndex, weight) as Int) != 0
    if (!ok) return false
    return (native.menus.dmShapekeyEvaluate.invokeExact(scenePtr, meshId) as Int) != 0
}

fun DittoScene.setShapeKeyMuted(meshId: Long, keyIndex: Int, muted: Boolean): Boolean =
    (native.menus.dmShapekeySetMuted.invokeExact(scenePtr, meshId, keyIndex, if (muted) 1 else 0) as Int) != 0

fun DittoScene.removeShapeKey(meshId: Long, keyIndex: Int): Boolean =
    (native.menus.dmShapekeyRemove.invokeExact(scenePtr, meshId, keyIndex) as Int) != 0

fun DittoScene.bakeShapeKeyMix(meshId: Long, name: String): Int = Arena.ofConfined().use { arena ->
    val bytes = name.encodeToByteArray()
    val seg = arena.allocate(bytes.size.toLong().coerceAtLeast(1L))
    if (bytes.isNotEmpty()) MemorySegment.copy(bytes, 0, seg, ValueLayout.JAVA_BYTE, 0, bytes.size)
    native.menus.dmShapekeyBakeMix.invokeExact(scenePtr, meshId, seg, bytes.size.toLong()) as Int
}

fun DittoScene.listShapeKeys(meshId: Long): List<KernelShapeKeyInfo> {
    val count = shapeKeyCount(meshId)
    if (count <= 0) return emptyList()
    return Arena.ofConfined().use { arena ->
        val wSeg = arena.allocate(ValueLayout.JAVA_FLOAT)
        val mSeg = arena.allocate(ValueLayout.JAVA_INT)
        val nameSeg = arena.allocate(MAX_SHAPEKEY_NAME_BYTES)
        buildList(count) {
            for (idx in 0 until count) {
                val len = native.menus.dmShapekeyGetInfo.invokeExact(
                    scenePtr,
                    meshId,
                    idx,
                    wSeg,
                    mSeg,
                    nameSeg,
                    MAX_SHAPEKEY_NAME_BYTES,
                ) as Int
                if (len < 0) continue
                val nameBytes = ByteArray(len)
                if (len > 0) MemorySegment.copy(nameSeg, ValueLayout.JAVA_BYTE, 0, nameBytes, 0, len)
                add(
                    KernelShapeKeyInfo(
                        index = idx,
                        name = nameBytes.decodeToString(),
                        weight = wSeg.get(ValueLayout.JAVA_FLOAT, 0),
                        muted = mSeg.get(ValueLayout.JAVA_INT, 0) != 0,
                    ),
                )
            }
        }
    }
}
