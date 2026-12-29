package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

private const val FLOATS_PER_LINE = 6

/** The edges that a loop cut would add, as x, y and z of both ends of each. */
fun DittoScene.modelingLoopCutLines(meshId: Long, startEdge: Int, cuts: Int, offset: Float): FloatArray =
    readLines(FLOATS_PER_LINE) { out, max ->
        native.modeling.dmPreviewLoopCut.invokeExact(scenePtr, meshId, startEdge, cuts, offset, out, max) as Int
    }

/** The selected edges, each as it lies and then as a slide would put it. */
fun DittoScene.modelingEdgeSlideLines(meshId: Long, factor: Float, clamp: Boolean, even: Boolean): FloatArray =
    readLines(FLOATS_PER_LINE * 2) { out, max ->
        val clamped = if (clamp) 1 else 0
        native.modeling.dmPreviewEdgeSlide.invokeExact(scenePtr, meshId, factor, clamped, if (even) 1 else 0, out, max) as Int
    }

/** The edges at the selected vertices, each as it lies and then as a slide would put it. */
fun DittoScene.modelingVertexSlideLines(meshId: Long, args: ModelingVertexSlideArgs): FloatArray =
    readLines(FLOATS_PER_LINE * 2) { out, max ->
        native.modeling.dmPreviewVertexSlide.invokeExact(
            scenePtr,
            meshId,
            args.factor,
            args.gx,
            args.gy,
            args.gz,
            if (args.clamp) 1 else 0,
            out,
            max,
        ) as Int
    }

/** Asks [read] how many lines there are, and then for the lines. */
private fun readLines(floatsPerLine: Int, read: (MemorySegment, Int) -> Int): FloatArray {
    val count = read(MemorySegment.NULL, 0)
    if (count == 0) return FloatArray(0)
    return Arena.ofConfined().use { arena ->
        val out = arena.allocate(ValueLayout.JAVA_FLOAT, count.toLong() * floatsPerLine)
        read(out, count)
        out.toArray(ValueLayout.JAVA_FLOAT)
    }
}
