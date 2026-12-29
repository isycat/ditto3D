package com.isycat.ditto3d.core.strokes

import com.isycat.ditto3d.core.STRUCT_WORD
import com.isycat.ditto3d.core.intAt
import com.isycat.ditto3d.core.painting.PaintingPixels
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * A model for strokes: three corners for each triangle, with three numbers for each of [positions] and [normals] and two for each of
 * [uvs], and the material slot of each triangle.
 */
class StrokeTriangles(val positions: FloatArray, val normals: FloatArray, val uvs: FloatArray, val slots: IntArray) {
    init {
        val corners = slots.size * CORNERS
        require(positions.size == corners * VECTOR && normals.size == corners * VECTOR && uvs.size == corners * 2) {
            "The triangles don't have three corners each"
        }
    }

    private companion object {
        const val CORNERS = 3
        const val VECTOR = 3
    }
}

/**
 * What a run of strokes comes out as for one of its paints. Only texels that it paints at all are there, as row * width + column with the
 * row at v = 1 first. A paint with a picture has [components] numbers of color for each texel, and any other has none.
 */
class StrokeAmounts(val texels: IntArray, val amounts: FloatArray, val components: Int, val colors: FloatArray)

/** A channel or a mask that strokes drag along: [components] numbers in [values] for each texel, and how much of it is covered. */
class StrokeCanvas(val components: Int, val values: FloatArray, val coverage: FloatArray)

/**
 * All [canvases] that the same strokes drag along, with the row at v = 1 first.
 *
 * For each texel, [sources] tells the one that it shows: itself on a UV island, and one of an island for those in between. These are not
 * changed. And [clear] tells how far one can go from it across and up or down, both at once, without getting to one that shows another
 * or over the edge of the texture. That may be less than what is possible.
 */
class SmudgedCanvases(val width: Int, val height: Int, val sources: IntArray, val clear: ByteArray, val canvases: List<StrokeCanvas>) {
    init {
        val texels = width * height
        val fits = canvases.all { it.values.size == texels * it.components && it.coverage.size == texels }
        require(sources.size == texels && clear.size == texels && fits) { "The canvases don't have the same size" }
    }
}

/** The kernel's painter for strokes without any layers, for those who mix them on their own. */
abstract class StrokeModel : AutoCloseable {
    private val lock = Mutex()
    private val pictures = HashMap<StepPicture.New, Int>()

    /**
     * Paints each run on its own on a texture of this size, on the faces with the material [slot], or on all of them without one. All
     * strokes of a run are mixed with each other, each with the opacity of the run and the paint. The result has a list for each run, with
     * one entry for each of its paints. All cores work on them together, so many runs at a time are faster than one after the other.
     */
    suspend fun paint(runs: List<StrokeRun>, slot: Int?, width: Int, height: Int): List<List<StrokeAmounts>> = lock.withLock {
        val used = StrokeBytes.picturesOf(runs)
        val painted = paint(StrokeBytes.encode(runs, used.associateWith { numberOf(it) }), slot ?: EVERY_SLOT, width, height)
        StrokeBytes.decode(painted, runs.map { it.paints.size })
    }

    /**
     * Drags what is on the canvases along with the strokes of [runs], one after the other, and changes them in place. Each stamp but the
     * first takes what lies as far back as the brush has moved since the one before. The opacity of a run counts for each stroke against
     * what was before it, and the paints don't count.
     */
    suspend fun smudge(runs: List<StrokeRun>, slot: Int?, canvases: SmudgedCanvases) = lock.withLock {
        val used = StrokeBytes.picturesOf(runs)
        smudge(StrokeBytes.encode(runs, used.associateWith { numberOf(it) }), slot ?: EVERY_SLOT, canvases)
    }

    private suspend fun numberOf(picture: StepPicture.New): Int =
        pictures[picture] ?: add(picture.picture.load(), picture.srgb).also { pictures[picture] = it }

    /** Hands over a picture that stays until the end, and returns its number. */
    protected abstract fun add(picture: PaintingPixels, srgb: Boolean): Int

    /** Takes and gives the bytes that the kernel's `docs/layer-steps.md` describes. */
    protected abstract fun paint(runs: ByteArray, slot: Int, width: Int, height: Int): ByteArray

    protected abstract fun smudge(runs: ByteArray, slot: Int, canvases: SmudgedCanvases)

    private companion object {
        const val EVERY_SLOT = -1
    }
}

/** Prepares a model for strokes, or returns null where the kernel can't be called directly, as in the browser. */
expect fun strokeModelOf(triangles: StrokeTriangles): StrokeModel?

internal object StrokeBytes {
    fun picturesOf(runs: List<StrokeRun>): List<StepPicture.New> =
        runs.flatMap { it.pictures() }.distinct().map { requireNotNull(it as? StepPicture.New) { "The picture belongs to a layer" } }

    /** The numbers of the [pictures] are those that they were given when they were handed over. */
    fun encode(runs: List<StrokeRun>, pictures: Map<StepPicture.New, Int>): ByteArray =
        StepWriter(pictures.keys.toList()).also { it.runs(runs, pictures) }.bytes()

    fun decode(bytes: ByteArray, paints: List<Int>): List<List<StrokeAmounts>> {
        var next = 0
        fun int() = bytes.intAt(next).also { next += STRUCT_WORD }
        fun floats(count: Int) = FloatArray(count) { Float.fromBits(int()) }
        return paints.map { count ->
            val run = ArrayList<StrokeAmounts>(count)
            repeat(count) {
                run += if (int() == LIKE_EARLIER) {
                    run[int()]
                } else {
                    val components = int()
                    val texels = IntArray(int()) { int() }
                    StrokeAmounts(texels, floats(texels.size), components, floats(texels.size * components))
                }
            }
            run
        }.also { check(next == bytes.size) { "The kernel is newer than this program" } }
    }

    private const val LIKE_EARLIER = 1
}
