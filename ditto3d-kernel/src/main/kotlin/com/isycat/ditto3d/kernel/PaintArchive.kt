package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout
import java.nio.ByteBuffer
import java.nio.ByteOrder

fun DittoSceneMaterialStack.archivePaint(): ByteArray = Arena.ofConfined().use { arena ->
    val size = arena.allocate(ValueLayout.JAVA_LONG)
    val data = scene.native.creative.dmMatStackSerialize.invokeExact(stackPtr, size) as MemorySegment
    val length = size.get(ValueLayout.JAVA_LONG, 0)
    check(data.address() != 0L && length > 0)
    try {
        data.reinterpret(length).toArray(ValueLayout.JAVA_BYTE)
    } finally {
        scene.native.dmBytesFree.invokeExact(data, length)
    }
}

private const val MAGIC_BYTES = 8

fun DittoScene.restorePaint(meshId: Long, bytes: ByteArray): DittoSceneMaterialStack = Arena.ofConfined().use { arena ->
    val data = arena.allocate(bytes.size.toLong()).copyFrom(MemorySegment.ofArray(bytes))
    val stack = native.creative.dmMatStackDeserialize.invokeExact(scenePtr, meshId, data, bytes.size.toLong()) as MemorySegment
    require(stack.address() != 0L) { surface.lastError() }
    // The native decoder has already validated the header and atlas dimensions.
    val header = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).position(MAGIC_BYTES)
    val width = header.int
    val height = header.int
    val cols = header.int
    val rows = header.int
    DittoSceneMaterialStack(this, width / cols, height / rows, cols, rows, stack)
}
