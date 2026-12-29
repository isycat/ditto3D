package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

/** Bytes of texels that this stack holds, with its caches and undo history. */
fun DittoSceneMaterialStack.memoryBytes(): Long = scene.native.udimFaceGroup.dmMatStackMemory.invokeExact(stackPtr) as Long

/** Frees all that can be computed again. The next use blends the texture anew. */
fun DittoSceneMaterialStack.rest() {
    scene.native.udimFaceGroup.dmMatStackRest.invokeExact(stackPtr)
}

/** Sets how many bytes the undo history may hold on its own. The oldest edits beyond that are forgotten. */
fun DittoSceneMaterialStack.setHistoryBudget(bytes: Long) {
    scene.native.udimFaceGroup.dmMatStackSetHistoryBudget.invokeExact(stackPtr, bytes)
}

/**
 * A small copy of this stack for showing edits while they are being made, or null when this one is small enough by itself.
 * This stack owns it: use it before the next call, and don't close or edit it. A [maxEdge] of 0 frees it.
 */
fun DittoSceneMaterialStack.livePreview(maxEdge: Int): DittoSceneMaterialStack? = Arena.ofConfined().use { arena ->
    val size = arena.allocate(ValueLayout.JAVA_INT, 2L)
    val small = scene.native.udimFaceGroup.dmMatStackLivePreview.invokeExact(stackPtr, maxEdge, size) as MemorySegment
    if (small == MemorySegment.NULL) return null
    val (w, h) = size.toArray(ValueLayout.JAVA_INT)
    DittoSceneMaterialStack(scene, w / udimCols, h / udimRows, udimCols, udimRows, restored = small)
}
