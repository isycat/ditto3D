package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.MemorySegment
import java.lang.foreign.ValueLayout

/** A model that strokes are painted on without any layers. The kernel's `docs/layer-steps.md` describes the bytes. */
class KernelStrokeModel private constructor(private val native: DittoMeshNative, private val model: MemorySegment) : AutoCloseable {
    /** Hands over a picture, with the top row first, that stays until the end. Returns its number. */
    fun addPicture(picture: LayerPixelBuffer): Int = Arena.ofConfined().use { arena ->
        val copy = arena.allocate(picture.texels.byteSize(), WIDEST).copyFrom(picture.texels)
        val place = native.paintDepth.dmStrokeModelAddPicture.invokeExact(
            model,
            picture.width,
            picture.height,
            picture.components,
            picture.depth,
            if (picture.srgb) 1 else 0,
            copy,
        ) as Int
        check(place >= 0) { "The picture could not be handed over" }
        place
    }

    /** Paints runs of strokes on the faces with the material [slot], or on all if it is -1. */
    fun paint(runs: ByteArray, slot: Int, width: Int, height: Int): ByteArray = Arena.ofConfined().use { arena ->
        val input = arena.allocate(runs.size.toLong()).copyFrom(MemorySegment.ofArray(runs))
        val size = arena.allocate(ValueLayout.JAVA_LONG)
        val length = runs.size.toLong()
        val painted = native.paintDepth.dmStrokeModelPaint.invokeExact(model, slot, width, height, input, length, size) as MemorySegment
        val count = size.get(ValueLayout.JAVA_LONG, 0)
        check(painted.address() != 0L || count != 0L) { "The strokes could not be painted" }
        try {
            painted.reinterpret(count).toArray(ValueLayout.JAVA_BYTE)
        } finally {
            native.dmBytesFree.invokeExact(painted, count)
        }
    }

    /** Drags the paint on [canvases] along with runs of strokes, and changes them in place. */
    fun smudge(runs: ByteArray, slot: Int, canvases: SmudgedCanvasBuffers) = Arena.ofConfined().use { arena ->
        fun copy(numbers: MemorySegment) = arena.allocate(numbers.byteSize(), WIDEST).copyFrom(numbers)
        val changed = arena.allocate(canvases.numbers.sumOf { it.byteSize() }, WIDEST)
        val places = canvases.numbers.runningFold(0L) { place, numbers -> place + numbers.byteSize() }
        canvases.numbers.forEachIndexed { i, numbers -> changed.asSlice(places[i], numbers.byteSize()).copyFrom(numbers) }
        val input = copy(MemorySegment.ofArray(runs))
        val length = runs.size.toLong()
        val sources = copy(canvases.sources)
        val clear = copy(canvases.clear)
        val components = copy(MemorySegment.ofArray(canvases.components))
        val isDone = native.paintDepth.dmStrokeModelSmudge.invokeExact(
            model,
            slot,
            canvases.width,
            canvases.height,
            input,
            length,
            sources,
            clear,
            components,
            canvases.components.size,
            changed,
        ) as Int
        check(isDone == 1) { "The strokes could not be painted" }
        canvases.numbers.forEachIndexed { i, numbers -> numbers.copyFrom(changed.asSlice(places[i], numbers.byteSize())) }
    }

    override fun close() {
        native.paintDepth.dmStrokeModelDestroy.invokeExact(model)
    }

    companion object {
        /** The bytes of the largest number that is handed over. */
        private const val WIDEST = 4L

        /** Three corners for each triangle, whose material slots are in [slots]. Null without any triangles. */
        fun of(positions: FloatArray, normals: FloatArray, uvs: FloatArray, slots: IntArray): KernelStrokeModel? {
            val native = DittoMeshNative.shared(DittoMeshLibrary.locate())
            return Arena.ofConfined().use { arena ->
                fun copy(numbers: MemorySegment) = arena.allocate(numbers.byteSize(), WIDEST).copyFrom(numbers)
                val model = native.paintDepth.dmStrokeModelCreate.invokeExact(
                    copy(MemorySegment.ofArray(positions)),
                    copy(MemorySegment.ofArray(normals)),
                    copy(MemorySegment.ofArray(uvs)),
                    copy(MemorySegment.ofArray(slots)),
                    slots.size,
                ) as MemorySegment
                if (model.address() == 0L) null else KernelStrokeModel(native, model)
            }
        }
    }
}

/**
 * Canvases of one size. Each has some [components], and two parts of [numbers]: the colors of all its texels, and how much of each is
 * covered. The kernel's `docs/layer-steps.md` tells what [sources] and [clear] have for each texel.
 */
class SmudgedCanvasBuffers(
    val width: Int,
    val height: Int,
    val sources: MemorySegment,
    val clear: MemorySegment,
    val components: IntArray,
    val numbers: List<MemorySegment>,
)
