package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout

private const val CLIP_NAME_BYTES = 256

/** The names of the clips of a skeleton, and how many seconds each lasts. */
fun DittoSceneRig.clips(): List<Pair<String, Float>> = Arena.ofConfined().use { arena ->
    val surface = scene.native.surface
    val text = arena.allocate(CLIP_NAME_BYTES.toLong())
    List(surface.dmSkeletonClipCount.invokeExact(skelPtr) as Int) { clip ->
        val length = surface.dmSkeletonGetClipName.invokeExact(skelPtr, clip, text, CLIP_NAME_BYTES) as Int
        val name = text.asSlice(0, length.toLong()).toArray(ValueLayout.JAVA_BYTE).decodeToString().trimEnd('\u0000')
        name to (surface.dmSkeletonGetClipLength.invokeExact(skelPtr, clip) as Float)
    }
}
