package com.isycat.ditto3d.core.exchange.spp

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlin.math.abs

/**
 * Paints with copies from another place of the same painting. That place is as far away as the artist chose: on the texture for strokes
 * that were painted there, and otherwise in the view.
 */
internal class SppCloner(private val place: SppWorkplace, private val tools: SppTools) {
    suspend fun paint(action: SppObject, into: Collection<SppCanvas>) {
        val surface = place.surface ?: return
        val stamper = tools.stamper ?: return
        val painted = into.filter { canvas -> canvas.coverage.any { it > 0f } }
        if (painted.isEmpty()) return
        val brush = SppBrush(action.child("brush"), tools.sources.tip(action.tipSource))
        val opacity = opacityOf(action)
        val copied = painted.map { Copied(it, stamper.gaps) }
        for (strokes in action.children("strokes").withIndex().chunked(STROKES_TOGETHER)) {
            currentCoroutineContext().ensureActive()
            val copies = strokes.onAllCores { (number, stroke) ->
                val away = stroke.floats("cloneTranslation")?.takeIf { it.size >= 2 && it.all { part -> abs(part) <= FURTHEST } }
                if (away == null) {
                    emptyList()
                } else {
                    tools.groundsOf(stroke, surface, brush)
                        .map { ground -> Copy(ground, away, number, buildList { SppStrokePath(ground, brush, stroke).walk { add(it) } }) }
                        .filter { it.stamps.isNotEmpty() }
                }
            }.flatten()
            stamper.move(copies, brush) { first, count, bands ->
                currentCoroutineContext().ensureActive()
                copied.onAllCores { canvas -> for (i in 0 until count) canvas.copy(copies[first + i].stroke, i, bands, opacity) }
            }
        }
        copied.forEach { it.endStroke() }
    }

    /** The stamps of a [stroke] on the [ground] that it was painted on, with copies from [away]. */
    private inner class Copy(
        private val ground: SppStrokeGround,
        private val away: FloatArray,
        val stroke: Int,
        override val stamps: List<SppStamp>,
    ) : SppMove {
        private val invWidth = 1f / place.width
        private val invHeight = 1f / place.height

        /** Tells the texture coordinates of the place that is copied, if anything of this texture is seen there. */
        override fun findSource(pixel: Int, triangle: Int, found: SppFound) {
            if (ground.isTexture) {
                val row = pixel / place.width
                val col = pixel - row * place.width
                val u = (col + HALF) * invWidth
                val v = 1f - (row + HALF) * invHeight
                return found.at(u + away[0], v + away[1])
            }
            val (x, y) = tools.stamper?.placeOf(pixel, triangle)?.let(ground::seenAt) ?: return
            val hit = ground.hit(x + away[0], y + away[1]) ?: return
            if (place.surface?.triangles?.materials?.get(hit.triangle) == place.material) found.at(hit.u, hit.v)
        }
    }

    /** A [canvas] while parts of it are copied. */
    private class Copied(private val canvas: SppCanvas, private val gaps: SppGaps) {
        private val taken = SppTakenPaint(canvas)
        private val color = FloatArray(canvas.components)
        private var stroke = -1

        /** Where the source is bare, the pixel becomes bare too. */
        fun copy(stroke: Int, number: Int, bands: List<SppMovedPixels>, opacity: Float) {
            if (stroke != this.stroke) endStroke()
            this.stroke = stroke
            for (band in bands) {
                band.each(number) { pixel, amount, u, v ->
                    val covered = canvas.sample(u, v, color, gaps)
                    taken.add(pixel, amount * opacity, covered) { color[it] }
                }
            }
        }

        /** What the stroke itself paints isn't copied again, so it is put down at its end. */
        fun endStroke() = taken.putDown()
    }

    private companion object {
        const val HALF = 0.5f

        /** The ways of so many strokes are found before any of them is painted. */
        const val STROKES_TOGETHER = 64

        /** Damaged files can have any number. */
        const val FURTHEST = 16f
    }
}
