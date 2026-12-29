package com.isycat.ditto3d.core.strokes

import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.kernel.KernelStrokeModel
import com.isycat.ditto3d.kernel.LayerPixelBuffer
import com.isycat.ditto3d.kernel.SmudgedCanvasBuffers
import java.lang.foreign.MemorySegment

actual fun strokeModelOf(triangles: StrokeTriangles): StrokeModel? =
    with(triangles) { KernelStrokeModel.of(positions, normals, uvs, slots) }?.let(::JvmStrokeModel)

private class JvmStrokeModel(private val model: KernelStrokeModel) : StrokeModel() {
    override fun add(picture: PaintingPixels, srgb: Boolean): Int = with(picture) {
        model.addPicture(LayerPixelBuffer(width, height, components, depth.ordinal, MemorySegment.ofArray(bytes), srgb))
    }

    override fun paint(runs: ByteArray, slot: Int, width: Int, height: Int): ByteArray = model.paint(runs, slot, width, height)

    override fun smudge(runs: ByteArray, slot: Int, canvases: SmudgedCanvases) = with(canvases) {
        val numbers = this.canvases.flatMap { listOf(MemorySegment.ofArray(it.values), MemorySegment.ofArray(it.coverage)) }
        val components = IntArray(this.canvases.size) { this.canvases[it].components }
        val buffers = SmudgedCanvasBuffers(width, height, MemorySegment.ofArray(sources), MemorySegment.ofArray(clear), components, numbers)
        model.smudge(runs, slot, buffers)
    }

    override fun close() = model.close()
}
