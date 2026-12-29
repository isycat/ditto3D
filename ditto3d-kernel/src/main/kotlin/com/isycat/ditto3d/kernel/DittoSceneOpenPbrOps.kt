package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment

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
