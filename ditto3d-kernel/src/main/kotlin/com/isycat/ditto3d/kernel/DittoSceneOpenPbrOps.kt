package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

fun DittoSceneMaterialStack.exportMaterialX(materialName: String = "OpenPBR_Material"): ByteArray = Arena.ofConfined().use { arena ->
    val nameSeg = arena.allocateFrom(materialName)
    val outLen = arena.allocate(ValueLayout.JAVA_LONG)
    val ptr = scene.native.round2.dmMatStackExportMtlx.invokeExact(stackPtr, nameSeg, outLen) as MemorySegment
    if (ptr == MemorySegment.NULL) return@use ByteArray(0)
    val len = outLen.get(ValueLayout.JAVA_LONG, 0L)
    try {
        if (len <= 0L) ByteArray(0) else ptr.reinterpret(len).toArray(ValueLayout.JAVA_BYTE)
    } finally {
        scene.native.dmBytesFree.invokeExact(ptr, len)
    }
}

fun DittoSceneMaterialStack.packOpenPbrLobes(
    outOpenPbrSeg: MemorySegment,
    outBaseSeg: MemorySegment,
    pixelCap: Int,
    rectsSeg: MemorySegment,
    rectCount: Int,
): Boolean = (
    scene.native.round2.dmMatStackPackOpenPbrLobes.invokeExact(
        stackPtr,
        outOpenPbrSeg,
        outBaseSeg,
        pixelCap,
        rectsSeg,
        rectCount,
    ) as Int
    ) != 0

fun DittoSceneMaterialStack.packCustomChannel(name: String, outArgbSeg: MemorySegment, pixelCap: Int): Boolean =
    Arena.ofConfined().use { arena ->
        val nameSeg = arena.allocateFrom(name)
        (scene.native.round2.dmMatStackPackCustomChannel.invokeExact(stackPtr, nameSeg, outArgbSeg, pixelCap) as Int) != 0
    }

fun DittoSceneMaterialStack.setFillCustomChannel(layerId: Int, name: String, value: Float): Boolean = Arena.ofConfined().use { arena ->
    val nameSeg = arena.allocateFrom(name)
    val v = value.coerceIn(0f, 1f)
    (scene.native.round2.dmMatStackSetFillCustomChannel.invokeExact(stackPtr, layerId, nameSeg, v, v, v, 1f) as Int) != 0
}
