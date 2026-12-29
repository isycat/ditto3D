package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Drags the paint along with the brush. Each stamp but the first takes what lies where the brush came from, as far from every pixel as
 * the stamp before is from this one. What earlier stamps moved is moved again.
 */
internal class SppSmudger(private val place: SppWorkplace, private val tools: SppTools) {
    private val width = place.width
    private val height = place.height

    suspend fun paint(action: SppObject, canvases: Collection<SppCanvas>) {
        val surface = place.surface ?: return
        val stamper = tools.stamper ?: return
        val painted = canvases.filter { canvas -> canvas.coverage.any { it > 0f } }
        if (painted.isEmpty()) return
        val brush = SppBrush(action.child("brush"), tools.sources.tip(action.tipSource))
        val opacity = opacityOf(action)
        val dragged = painted.map { Dragged(it, opacity) }
        for (strokes in action.children("strokes").withIndex().chunked(STROKES_TOGETHER)) {
            currentCoroutineContext().ensureActive()
            val moves = strokes.onAllCores { (number, stroke) ->
                tools.groundsOf(stroke, surface, brush).flatMap { ground ->
                    val stamps = tools.together(buildList { SppStrokePath(ground, brush, stroke).walk { add(it) } }, pixels = 1f)
                    stamps.zipWithNext { last, next -> Move(stamper, ground, last, next, number) }
                }
            }.flatten()
            stamper.move(moves, brush) { first, count, bands ->
                currentCoroutineContext().ensureActive()
                dragged.onAllCores(isLittle = count == 1) { canvas ->
                    for (i in 0 until count) canvas.drag(moves[first + i].stroke, i, bands)
                }
            }
        }
        dragged.forEach { it.endStroke() }
    }

    /** A canvas while paint is dragged over it, by strokes with some [opacity]. */
    private class Dragged(private val canvas: SppCanvas, private val opacity: Float) {
        private val taken = SppTakenPaint(canvas)
        private val before = if (opacity < 1f) SppUndo(canvas) else null
        private var stroke = -1

        /** Takes everything from its source before anything changes. */
        fun drag(stroke: Int, move: Int, bands: List<SppMovedPixels>) {
            if (stroke != this.stroke) endStroke()
            this.stroke = stroke
            val canvasWidth = canvas.width
            val comps = canvas.components
            val coverage = canvas.coverage
            val values = canvas.values
            for (band in bands) {
                band.each(move) { pixel, amount, x, y ->
                    val from = y.toInt() * canvasWidth + x.toInt()
                    val base = from * comps
                    taken.add(pixel, amount, coverage[from]) { values[base + it] }
                }
            }
            taken.putDown { before?.keep(it) }
        }

        fun endStroke() {
            before?.takeBack(1f - opacity)
        }
    }

    /** The way of the brush from the stamp [last] to the stamp [next] of a [stroke]. */
    private inner class Move(
        private val stamper: SppStamper,
        private val ground: SppStrokeGround,
        last: SppStamp,
        next: SppStamp,
        val stroke: Int,
    ) : SppMove {
        override val stamps = listOf(next)
        private val sources = stamper.gaps.sources
        private val clear = stamper.gaps.clear
        private val isOnTexture = next.laying == SppLaying.Texture
        private val way: Pair<Float, Float> = if (isOnTexture) {
            next.center.x - last.center.x to next.center.y - last.center.y
        } else {
            val from = ground.seenAt(last.center)
            val to = ground.seenAt(next.center)
            if (from == null || to == null) 0f to 0f else to.first - from.first to to.second - from.second
        }

        private val backInView = ground.right * -way.first + ground.up * -way.second

        /** Tells the column and the row that are dragged to [pixel]. */
        override fun findSource(pixel: Int, triangle: Int, found: SppFound) {
            val from = sourceOf(pixel, triangle)
            if (from != pixel) found.at((from % width).toFloat(), (from / width).toFloat())
        }

        /** Which pixel moves to [pixel]. It is the same one where there is nothing that could. */
        private fun sourceOf(pixel: Int, triangle: Int): Int {
            // Those between the islands follow at the end.
            if (sources[pixel] != pixel) return pixel
            if (isOnTexture) return near(pixel, -way.first * width, way.second * height)
            val flat = stamper.unwrapped(triangle)
            val at = stamper.placeOf(pixel, flat)
            val back = backOnSurface(at, flat.normal)
            val right = back.dot(flat.perAcross)
            val down = back.dot(flat.perDown)
            val isShort = abs(right) <= SHORT && abs(down) <= SHORT
            val near = if (isShort) near(pixel, right, down) else NOWHERE
            return if (near == NOWHERE) seenFrom(at) ?: pixel else near
        }

        /** The way back from [at], along the plane with this [normal]. */
        private fun backOnSurface(at: Vec3, normal: Vec3): Vec3 {
            val scale = ground.viewWidthAt(at)
            val back = backInView * scale
            val eye = ground.towardsEye(at)
            val facing = eye.dot(normal)
            return back - eye * (back.dot(normal) / if (abs(facing) < LEAST_FACING) LEAST_FACING else facing)
        }

        /** The pixel that is so far from [pixel], or [NOWHERE] if the way there leaves the UV island. */
        private fun near(pixel: Int, right: Float, down: Float): Int {
            val across = right.roundToInt()
            val below = down.roundToInt()
            val steps = maxOf(abs(across), abs(below))
            if (steps < clear[pixel]) return pixel + below * width + across
            val column = pixel % width
            val row = pixel / width
            if (!isOnTexture && steps > 1) {
                val invSteps = 1f / steps
                val stepX = across * invSteps
                val stepY = below * invSteps
                for (step in 1 until steps) {
                    val between = at(
                        column + (stepX * step).roundToInt(),
                        row + (stepY * step).roundToInt(),
                    )
                    if (sources[between] != between) return NOWHERE
                }
            }
            val found = at(column + across, row + below)
            return if (isOnTexture || sources[found] == found) sources[found] else NOWHERE
        }

        /** The texture repeats outside of its square. */
        private fun at(x: Int, y: Int): Int = wrapCoord(y, height) * width + wrapCoord(x, width)

        private fun wrapCoord(v: Int, size: Int): Int = when (v) {
            in 0 until size -> v
            in size until size + size -> v - size
            in -size until 0 -> v + size
            else -> v.mod(size)
        }

        /** The pixel that is seen as far from [at] as the brush has moved. */
        private fun seenFrom(at: Vec3): Int? {
            val (x, y) = ground.seenAt(at) ?: return null
            val hit = ground.hit(x - way.first, y - way.second) ?: return null
            if (place.surface?.triangles?.materials?.get(hit.triangle) != place.material) return null
            val column = wrapCoord((hit.u * width).toInt(), width)
            val row = wrapCoord(((1f - hit.v) * height).toInt(), height)
            return sources[row * width + column]
        }
    }

    private companion object {
        /** Up to this many pixels away, the surface counts as flat, which is much faster. */
        const val SHORT = 8f
        const val NOWHERE = -1

        /** The ways of so many strokes are found before any of them is painted. */
        const val STROKES_TOGETHER = 64

        /** A surface that is seen from the side would otherwise be endlessly long. */
        const val LEAST_FACING = 0.05f
    }
}
