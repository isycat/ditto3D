package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.brushes.StockSurface

/** Keeps the tools for the place that was painted last. They take long to prepare, and too much memory to keep them for all places. */
internal class SppWorkshop(val pictures: SppPictures = SppPictures()) {
    private var latest: Pair<SppWorkplace, SppTools>? = null

    /** Paint that was left on the tools halfway would get into the next layer. */
    fun throwAway() {
        latest = null
    }

    fun toolsFor(place: SppWorkplace): SppTools {
        latest?.let { (owner, tools) -> if (owner === place) return tools }
        return SppTools(place).also { latest = place to it }
    }
}

/** The pictures of a project that were read last. */
internal class SppPictures {
    private val known = HashMap<String, RawPicture?>()
    private var room = MOST_BYTES

    /** Our own surfaces, which several pictures are made of. */
    val surfaces = HashMap<String, StockSurface?>()

    /** What our own patterns have in common that bend by the same angle. */
    val grounds = HashMap<Float, FloatArray>()

    suspend fun get(path: String, read: suspend () -> RawPicture?): RawPicture? {
        if (path in known) return known[path]
        val picture = read()
        room -= picture?.bytes?.size ?: 0
        if (room < 0) {
            known.clear()
            room = MOST_BYTES
        }
        known[path] = picture
        return picture
    }

    private companion object {
        /** 256 MB. */
        const val MOST_BYTES = 256L * 1024 * 1024
    }
}

/** What painters of the same place can share, as long as they work one after the other. */
internal class SppTools(
    private val place: SppWorkplace,
    /** Takes stamps together that lie closer than a pixel can show, for a quick look. */
    private val isRough: Boolean = false,
) {
    val sources = SppSources(place, isPlain = isRough)

    /** How long a side of the texture is on the model, on average over the slot. */
    val textureScale: Float by lazy {
        place.surface?.triangles?.run { textureScale(materials.indices.filter { materials[it] == place.material }) } ?: 0f
    }
    val stamper: SppStamper? by lazy {
        if (isRough) place.tools.stamper else place.surface?.let { SppStamper(it, place.material, place.width, place.height) }
    }

    fun together(stamps: List<SppStamp>, pixels: Float = NEAR): List<SppStamp> {
        if (!isRough) return stamps
        val near = textureScale / maxOf(place.width, place.height) * pixels
        val found = ArrayList<SppStamp>()
        for (stamp in stamps) {
            val last = found.lastOrNull()
            if (last != null && last.isLike(stamp, near)) found[found.lastIndex] = last.again(stamp.times) else found += stamp
        }
        return found
    }

    /** The view that the stroke was painted in, and with symmetry also the mirrored one. None if [brush] paints nothing there. */
    fun groundsOf(stroke: SppObject, surface: SppSurface, brush: SppBrush): List<SppStrokeGround> {
        val grounds = groundsOf(stroke, surface)
        return if (grounds.firstOrNull()?.isTooShort(pathOf(stroke), brush) == true) emptyList() else grounds
    }

    private fun groundsOf(stroke: SppObject, surface: SppSurface): List<SppStrokeGround> {
        if (!stroke.isInView) return listOf(SppTextureGround(textureScale))
        val view = stroke.floats("viewMatrix")
        val projection = stroke.floats("projectionMatrix")
        if (view == null || projection == null) return emptyList()
        val copy = stroke.floats("duplicateMatrix")?.takeIf { (stroke.int("duplicateCount") ?: 0) > 0 }
        return listOfNotNull(StrokeCamera.of(view, projection), copy?.let { StrokeCamera.of(view, projection, it) })
            .map { SppModelGround(surface, it) }
    }

    /** Where the strokes of painting steps lie, for those that are painted more than once. Null if nothing is remembered. */
    var strokes: HashMap<SppObject, List<SppStrokePixels>>? = null
    private var room = MOST_PIXELS

    /** The same for what the kernel painted. Null for a single look at a rough picture. */
    val paintedRuns: SppPaintedRuns? get() = keptRuns.takeIf { !isRough || strokes != null }
    private val keptRuns = SppPaintedRuns(isRenewed = !isRough)

    /** What paints strokes here. Null without a model. */
    fun strokeQueue(): SppStrokeQueue? = kernelStrokes() ?: place.surface?.let { surface ->
        stamper?.let { SppStampedStrokes(surface, it, this) }
    }

    /** The kernel for strokes that smudge. In a rough picture most of their steps are under a pixel, and only [together] do they move it. */
    fun kernelSmudges(): SppKernelStrokes? = if (isRough) null else kernelStrokes()

    private fun kernelStrokes(): SppKernelStrokes? {
        val surface = place.surface ?: return null
        val kernel = place.kernel?.takeIf { it.isOpen && place.material >= 0 }
        return kernel?.let { SppKernelStrokes(it, surface, place, this) }
    }

    fun remember(step: SppObject, painted: List<SppStrokePixels>) {
        room -= painted.sumOf { it.size.toLong() }
        if (room >= 0) strokes?.put(step, painted)
    }

    private companion object {
        /** In pixels. */
        const val NEAR = 0.3f

        /** 128 MB. */
        const val MOST_PIXELS = 16L * 1024 * 1024
    }
}

/** The [pixels] that a stroke painted, and how much of each. */
internal class SppStrokePixels(val pixels: IntArray, val amounts: FloatArray) {
    val size: Int get() = pixels.size

    fun use(paint: (pixel: Int, amount: Float) -> Unit) = pixels.forEachIndexed { i, pixel -> paint(pixel, amounts[i]) }
}

/** Collects the pixels that strokes painted. */
internal class SppStrokeRecord {
    private var pixels = IntArray(START)
    private var amounts = FloatArray(START)
    private var size = 0

    fun add(pixel: Int, amount: Float) {
        if (size == pixels.size) {
            pixels = pixels.copyOf(size * 2)
            amounts = amounts.copyOf(size * 2)
        }
        pixels[size] = pixel
        amounts[size++] = amount
    }

    fun pixels() = SppStrokePixels(pixels.copyOf(size), amounts.copyOf(size))

    private companion object {
        const val START = 1024
    }
}
