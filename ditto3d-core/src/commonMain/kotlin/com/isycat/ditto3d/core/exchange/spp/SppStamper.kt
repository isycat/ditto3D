package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.processorCores
import kotlin.math.sqrt

/** Puts stamps into the texture of one material slot, through the UVs of the triangles that they lie on. */
internal class SppStamper(
    private val surface: SppSurface,
    private val material: Int,
    val width: Int,
    val height: Int,
    cores: Int = processorCores,
) {
    private val pixels = SppStampedPixels(width, height)

    /** Each band of the texture is painted by itself, so that they don't get in each other's way. */
    private val bands = cores.coerceIn(1, MOST_BANDS).let { count -> List(count) { SppBand(pixels, it, count) } }
    private var stamp = 0
    private val triangles = arrayOfNulls<SppUnwrapped>(surface.triangles.materials.size)

    val gaps: SppGaps by lazy { SppGaps(width, height, isOwned, isInside) }

    /** The pixels that a triangle of the slot touches. */
    private val isInside: BooleanArray by lazy {
        BooleanArray(width * height).also { inside ->
            for (triangle in surface.triangles.materials.indices) {
                if (surface.triangles.materials[triangle] != material) continue
                val flat = unwrapped(triangle)
                flat.eachPixel(flat.left, flat.top, flat.right, flat.bottom) { x, y -> inside[pixels.wrap(x, y)] = true }
            }
        }
    }

    /** The pixels with their middle on a triangle of the slot. Another triangle that only touches them has no say there. */
    private val isOwned: BooleanArray by lazy {
        BooleanArray(width * height).also { owned ->
            for (triangle in surface.triangles.materials.indices) {
                if (surface.triangles.materials[triangle] != material) continue
                val flat = unwrapped(triangle)
                flat.eachPixel(flat.left, flat.top, flat.right, flat.bottom) { x, y ->
                    if (flat.holds(x, y)) owned[pixels.wrap(x, y)] = true
                }
            }
        }
    }

    /**
     * Only the triangles of the slot that have a say in any pixel, which they know from then on. Where triangles are smaller than pixels,
     * that is a small part of them.
     */
    private val shownSurface: SppSurface by lazy {
        val own = SppRuns.Collector()
        val shown = surface.triangles.materials.indices.filter { triangle ->
            surface.triangles.materials[triangle] == material && unwrapped(triangle).let { flat ->
                flat.eachPixel(flat.left, flat.top, flat.right, flat.bottom) { x, y ->
                    val pixel = pixels.wrap(x, y)
                    if (flat.holds(x, y) || !isOwned[pixel]) own.add(pixel, x, y, SppBand.bandOf(y, height, bands.size))
                }
                flat.runs = own.take()
                !flat.runs.isEmpty
            }
        }
        SppSurface(surface.triangles, shown.toIntArray())
    }

    fun unwrapped(triangle: Int): SppUnwrapped =
        triangles[triangle] ?: SppUnwrapped(surface.triangles, triangle, width, height).also { triangles[triangle] = it }

    /**
     * Puts on [stamps] one after the other. With a [picture], they show it as far as it can be seen, and otherwise they have no color of
     * their own.
     */
    suspend fun add(stamps: List<SppStamp>, brush: SppBrush, picture: SppSampler? = null) =
        add(listOf(Stroke(stamps, SppStamping(brush, picture, null)))) { _, _, _ -> }

    /** How many parts of the texture are painted at the same time. */
    val parts: Int get() = bands.size

    /**
     * Paints [strokes] one after the other, and hands over what each adds up to. Several cores do that at the same time, but for each pixel
     * it is always the same one, and the strokes stay in their order.
     */
    suspend fun paint(strokes: List<SppLaidStroke>) = add(strokes.map { Stroke(it.stamps, it.with) }) { number, band, stroke ->
        band.finish { pixel, amount -> strokes[stroke].use(number, pixel, amount) }
    }

    /**
     * Finds what each of [moves] changes, on all cores. Only what the paint is put into depends on the moves before, so [use] gets them in
     * their order, some at a time: the first one's number, how many they are, and their pixels in each band.
     */
    suspend fun move(moves: List<SppMove>, brush: SppBrush, use: suspend (first: Int, count: Int, bands: List<SppMovedPixels>) -> Unit) {
        val touched = IntArray(width * height)
        val found = bands.map { SppMovedPixels() }
        var first = 0
        val ends = object : SppStrokeEnds {
            override val isRemembered get() = true

            override fun end(number: Int, band: SppBand, stroke: Int) {
                val into = found[number]
                band.finish { pixel, amount ->
                    moves[stroke].findSource(pixel, touched[pixel]) { x, y -> into.add(pixel, amount, x, y) }
                }
                into.next()
            }

            override suspend fun pause(ended: Int) {
                use(first, ended - first, found)
                first = ended
                found.forEach { it.clear() }
            }
        }
        val with = SppStamping(brush, null, touched)
        add(moves.map { Stroke(it.stamps, with) }, ends)
    }

    /** What happens when strokes are finished. */
    private fun interface SppStrokeEnds {
        /** Whether what the strokes changed is kept until the next [pause], so that there can't be too much of it. */
        val isRemembered: Boolean get() = false

        /** The [band] with this [number] has all stamps of a [stroke]. Several cores call this at once, each for bands of its own. */
        fun end(number: Int, band: SppBand, stroke: Int)

        /** All bands have the strokes before [ended]. */
        suspend fun pause(ended: Int) = Unit
    }

    private class Stroke(val stamps: List<SppStamp>, val with: SppStamping)

    private suspend fun add(strokes: List<Stroke>, end: SppStrokeEnds) {
        // Looking at these finishes all triangles of the slot, which the bands share.
        val shown = shownSurface
        val stamps = strokes.flatMap { it.stamps }
        val strokeOf = IntArray(stamps.size)
        var next = 0
        strokes.forEachIndexed { stroke, own -> repeat(own.stamps.size) { strokeOf[next++] = stroke } }

        fun isLast(at: Int) = at == stamps.lastIndex || strokeOf[at + 1] != strokeOf[at]
        var from = 0
        var together = FIRST_STAMPS
        while (from < stamps.size) {
            val begin = from
            val wanted = stamps.subList(begin, minOf(begin + together, stamps.size))
            val contacts = wanted.indices.chunked(maxOf(LEAST_STAMPS, wanted.size / (bands.size * SHARES))).onAllCores { part ->
                part.map { contactsOf(wanted[it], strokes[strokeOf[begin + it]].with.brush, shown) }
            }.flatten()
            val areas = LongArray(wanted.size) { i ->
                pixels.flatAreaOf(wanted[i], strokes[strokeOf[begin + i]].with.brush) + contacts[i].sumOf { it.area.size }
            }
            val some = if (end.isRemembered) wanted.subList(0, roomFor(areas)) else wanted
            val first = stamp + 1
            stamp += some.size
            bands.indices.toList().onAllCores(isLittle = areas.sum() < LITTLE) { number ->
                val band = bands[number]
                var stroke = -1
                var with = strokes[0].with
                for (i in some.indices) {
                    if (strokeOf[begin + i] != stroke) {
                        stroke = strokeOf[begin + i]
                        with = strokes[stroke].with.another()
                    }
                    if (some[i].laying == SppLaying.Texture && some[i].radius > 0f) band.addFlat(some[i], first + i, with)
                    for (contact in contacts[i]) band.add(some[i], first + i, with, contact.triangle, contact.area)
                    if (isLast(begin + i)) end.end(number, band, stroke)
                }
            }
            from += some.size
            (from - 1 downTo begin).firstOrNull(::isLast)?.let { end.pause(strokeOf[it] + 1) }
            // A large stamp can lie on every triangle of the model, and many of them would need too much memory.
            val each = contacts.sumOf { it.size } / wanted.size + 1
            together = minOf(some.size * GROWTH, MOST_CONTACTS / each, MOST_STAMPS).coerceAtLeast(1)
        }
    }

    /** A [triangle] that a stamp may paint, and the [area] of the texture where that can be. */
    private class Contact(val triangle: SppUnwrapped, val area: SppTextureArea)

    private fun contactsOf(at: SppStamp, brush: SppBrush, shown: SppSurface): List<Contact> {
        if (at.radius <= 0f || at.laying == SppLaying.Texture) return emptyList()
        val reach = at.reachOf(brush.tip)
        val contacts = ArrayList<Contact>()
        shown.eachNear(at.center, reach) { index ->
            val triangle = unwrapped(index)
            if (!triangle.isFlat && (brush.culling == null || !triangle.isTurnedAway(at, brush.culling))) {
                val area = triangle.areaAround(at.center, reach)
                if (area != null && !area.isEmpty) contacts += Contact(triangle, area)
            }
        }
        return contacts
    }

    /** How far around its middle a stamp may paint anything on the model. */
    private fun SppStamp.reachOf(tip: SppTip): Float {
        if (!laying.fadesWithDepth) return radius * tip.reach
        // It goes as deep as it is wide to one side, and at a slant if it lies along the view.
        val slant = sqrt((1f - 1f / pose.normal.dot(pose.normal)).coerceAtLeast(0f))
        return radius * sqrt(tip.reach * tip.reach + 1f + 2 * tip.reach * slant)
    }

    /** Where a [pixel] is on the model that lies on this [triangle]. */
    fun placeOf(pixel: Int, triangle: Int): Vec3 = placeOf(pixel, unwrapped(triangle))

    fun placeOf(pixel: Int, flat: SppUnwrapped): Vec3 {
        var dx = pixel % width - flat.left
        if (dx !in 0 until width) dx = dx.mod(width)
        var dy = pixel / width - flat.top
        if (dy !in 0 until height) dy = dy.mod(height)
        val px = flat.left + dx + HALF
        val py = flat.top + dy + HALF
        return Vec3(
            flat.start.x + flat.across.x * px + flat.down.x * py,
            flat.start.y + flat.across.y * px + flat.down.y * py,
            flat.start.z + flat.across.z * px + flat.down.z * py,
        )
    }

    /** Visits the pixels of the slot with their place on the model, their normal, and how wide a pixel is there. */
    fun eachPlace(visit: (pixel: Int, place: Vec3, normal: Vec3, detail: Float) -> Unit) {
        var lastTriangle: SppUnwrapped? = null
        var detail = 0f
        eachPixel { pixel, x, y, triangle ->
            if (triangle !== lastTriangle) {
                lastTriangle = triangle
                detail = maxOf(triangle.across.length(), triangle.down.length())
            }
            val px = x + HALF
            val py = y + HALF
            val place = Vec3(
                triangle.start.x + triangle.across.x * px + triangle.down.x * py,
                triangle.start.y + triangle.across.y * px + triangle.down.y * py,
                triangle.start.z + triangle.across.z * px + triangle.down.z * py,
            )
            visit(pixel, place, triangle.normalAt(x, y), detail)
        }
    }

    /** Visits the pixels of the slot on those triangles that [faces] says. */
    fun eachPixelOf(faces: BooleanArray, visit: (pixel: Int) -> Unit) = eachPixel({ faces[it] }) { pixel, _, _, _ -> visit(pixel) }

    private inline fun eachPixel(isWanted: (Int) -> Boolean = { true }, visit: (Int, Int, Int, SppUnwrapped) -> Unit) {
        val seen = BooleanArray(width * height)
        for (index in surface.triangles.materials.indices) {
            if (surface.triangles.materials[index] != material || !isWanted(index)) continue
            val triangle = unwrapped(index)
            triangle.eachPixel(triangle.left, triangle.top, triangle.right, triangle.bottom) { x, y ->
                val pixel = pixels.wrap(x, y)
                if (!seen[pixel] && (triangle.holds(x, y) || !isOwned[pixel])) {
                    seen[pixel] = true
                    visit(pixel, x, y, triangle)
                }
            }
        }
    }

    /** The color of the stroke under way at [pixel], after stamps with a picture. */
    fun color(pixel: Int, component: Int): Float = pixels.colors[pixel * SppStampedPixels.MAX_COMPONENTS + component]

    /** Hands over what the stamps since the last time add up to, and starts anew. */
    fun finish(use: (pixel: Int, amount: Float) -> Unit) = bands.forEach { it.finish(use) }

    companion object {
        private const val MOST_BANDS = 16
        private const val HALF = 0.5f

        /** For so many stamps the triangles are looked up before any of them is painted. */
        private const val FIRST_STAMPS = 32
        private const val GROWTH = 8
        private const val MOST_STAMPS = 1024
        private const val MOST_CONTACTS = 500_000

        /** Fewer stamps aren't worth another core. */
        private const val LEAST_STAMPS = 16
        private const val SHARES = 4

        /** One core is as fast with so many pixels as all of them. */
        private const val LITTLE = 4096L

        /** The slack in depth on the model, for the cosine between stamp and surface, and also where that is 0. Small stamps have less. */
        const val SLACK_ON_MODEL = 0.0016f
    }
}

/** In pixels, of 16 bytes each. */
private const val MOST_AREA = 8L * 1024 * 1024

/** How many of the stamps with these [areas] fit into memory, at least one. */
private fun roomFor(areas: LongArray): Int {
    var room = MOST_AREA
    return areas.takeWhile { area ->
        room -= area
        room >= 0
    }.size.coerceAtLeast(1)
}

/** The [stamps] of a stroke that belong together, put on [with] a brush. What they add up to in a part of the texture goes to [use]. */
internal class SppLaidStroke(val stamps: List<SppStamp>, val with: SppStamping, val use: SppStrokeUse)

internal fun interface SppStrokeUse {
    /** Several cores call this at once, each for a [part] of the texture that no other one has. */
    operator fun invoke(part: Int, pixel: Int, amount: Float)
}
