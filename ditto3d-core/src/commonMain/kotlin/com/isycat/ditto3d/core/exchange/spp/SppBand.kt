package com.isycat.ditto3d.core.exchange.spp

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.pow

/** What the bands of a texture that is [width] by [height] pixels large write to, each to its own rows. */
internal class SppStampedPixels(val width: Int, val height: Int) {
    /** How much of the stroke under way is on each pixel. */
    val amounts = FloatArray(width * height)
    val lastStamp = IntArray(width * height)

    /** The colors of the stroke under way, if it stamps a picture. */
    val colors by lazy { FloatArray(width * height * MAX_COMPONENTS) }

    /** Textures repeat outside of their square. */
    fun wrap(x: Int, y: Int): Int {
        val wx = if (x in 0 until width) x else x.mod(width)
        val wy = if (y in 0 until height) y else y.mod(height)
        return wy * width + wx
    }

    /** About how many pixels a stamp can reach that lies flat on the texture. Others have none here. */
    fun flatAreaOf(at: SppStamp, brush: SppBrush): Long {
        if (at.laying != SppLaying.Texture || at.radius <= 0f) return 0
        val reach = 2 * at.radius * brush.tip.reach
        return ((reach * width + 2).toDouble() * (reach * height + 2)).toLong()
    }

    companion object {
        const val MAX_COMPONENTS = 3
    }
}

/** What the stamps of a brush have in common. In [touched], if it is there, each pixel gets the triangle that a stamp reached it on. */
internal class SppStamping(val brush: SppBrush, val picture: SppSampler?, val touched: IntArray?) {
    /** The same for another processor core, as a picture remembers what it read last. */
    fun another() = if (picture == null) this else SppStamping(brush, picture.another(), touched)

    /** Whether more paint of the same kind changes nothing on a pixel that has it all. */
    val canBeFull: Boolean get() = picture == null && touched == null
}

/**
 * Every so many rows of the texture, the band with this [number] out of [bands] that lie next to each other. They are narrow, so that
 * all bands get about as much of a stroke.
 */
internal class SppBand(private val pixels: SppStampedPixels, private val number: Int, private val bands: Int) {
    private val width = pixels.width
    private val height = pixels.height
    private val amounts = pixels.amounts
    private val lastStamp = pixels.lastStamp
    private var touched = IntArray(TOUCHED_START)
    private var touchedCount = 0
    private val place = SppOnTip()

    private fun has(y: Int): Boolean = bandOf(y, height, bands) == number

    /** Puts on a stamp that lies flat on the texture. */
    fun addFlat(at: SppStamp, stamp: Int, with: SppStamping) {
        val tip = with.brush.tip
        val reach = at.radius * tip.reach
        val invR = 1f / at.radius
        val invW = 1f / width
        val invH = 1f / height
        val right = at.pose.right
        val up = at.pose.up
        val stepXX = right.x * invW * invR
        val stepXY = up.x * invW * invR
        val texel = SppTexel(stepXX, stepXY, -right.y * invH * invR, -up.y * invH * invR)
        val shown = tip.shownOn(texel)
        val xStart = floor((at.center.x - reach) * width).toInt()
        val xEnd = ceil((at.center.x + reach) * width).toInt()
        val yStart = floor((1f - at.center.y - reach) * height).toInt()
        val yEnd = ceil((1f - at.center.y + reach) * height).toInt()
        val baseDx = (xStart + HALF) * invW - at.center.x
        val baseDz = -at.center.z
        val picture = with.picture
        for (y in yStart..yEnd) {
            if (!has(y)) continue
            val dy = 1f - (y + HALF) * invH - at.center.y
            var tipX = (baseDx * right.x + dy * right.y + baseDz * right.z) * invR
            var tipY = (baseDx * up.x + dy * up.y + baseDz * up.z) * invR
            val wy = if (y in 0 until height) y else y.mod(height)
            val rowOff = wy * width
            for (x in xStart..xEnd) {
                val tx = tipX
                val ty = tipY
                tipX += stepXX
                tipY += stepXY
                val strength = shown.strength(tx, ty) * at.strength
                if (strength <= 0f) continue
                picture?.sampleStamp(tx, ty, texel)
                val wx = if (x in 0 until width) x else x.mod(width)
                add(rowOff + wx, stamp, strength, at.times, picture)
            }
        }
    }

    /** Puts on those pixels of a stamp that lie in the [part] of a triangle's plane on the texture. */
    fun add(at: SppStamp, stamp: Int, with: SppStamping, triangle: SppUnwrapped, part: SppTextureArea) {
        if (!triangle.runs.isIn(number)) return
        val brush = with.brush
        val canBeFull = with.canBeFull
        // Many triangles are smaller than a pixel or have all of theirs already, so this waits until it is needed.
        var shown: SppTip.Shown? = null
        var isPlaced = false
        var isWhole = false
        triangle.runs.each(part, ::has) { pixel, x, y ->
            if (lastStamp[pixel] == stamp || (canBeFull && amounts[pixel] == 1f)) return@each
            if (!isPlaced) place.moveTo(at, triangle)
            isPlaced = true
            val left = place.moveTo(x, y)
            if (left <= 0f) return@each
            val tip = shown ?: brush.tip.shownOn(place.texel).also {
                shown = it
                isWhole = brush.culling == null || triangle.isTurnedTowards(at, brush.culling)
            }
            val strength = tip.strength(place.x, place.y) * at.strength
            if (strength <= 0f) return@each
            val share = if (isWhole) 1f else brush.shareAt(at.pose.facing(triangle.normalAt(x, y)))
            if (share <= 0f) return@each
            with.picture?.sampleStamp(place.x, place.y, place.texel)
            with.touched?.set(pixel, triangle.triangle)
            add(pixel, stamp, strength * (left * share), at.times, with.picture)
        }
    }

    /** Neighbouring triangles share the pixels between them, so each counts once for a [stamp]. */
    private fun add(pixel: Int, stamp: Int, strength: Float, times: Int, picture: SppSampler?) {
        val once = strength * (picture?.alpha ?: 1f)
        val amount = if (times == 1) once else 1f - (1f - once).pow(times)
        if (lastStamp[pixel] == stamp || !(strength > 0f && amount > 0f)) return
        lastStamp[pixel] = stamp
        val before = amounts[pixel]
        if (before == 0f) {
            if (touchedCount == touched.size) touched = touched.copyOf(touchedCount * 2)
            touched[touchedCount++] = pixel
        }
        val after = before + (1f - before) * amount
        amounts[pixel] = after
        if (picture != null) {
            val colors = pixels.colors
            val invAfter = 1f / after
            val kept = after - amount
            val base = pixel * SppStampedPixels.MAX_COMPONENTS
            for (c in picture.color.indices) {
                val at = base + c
                colors[at] = (picture.color[c] * amount + colors[at] * kept) * invAfter
            }
        }
    }

    /** Hands over what the stamps since the last time add up to, and starts anew. */
    fun finish(use: (pixel: Int, amount: Float) -> Unit) {
        for (i in 0 until touchedCount) {
            val pixel = touched[i]
            use(pixel, amounts[pixel])
            amounts[pixel] = 0f
        }
        touchedCount = 0
    }

    companion object {
        private const val TOUCHED_START = 4_096
        private const val ROW_SHIFT = 4
        private const val HALF = 0.5f

        /** Which of the [bands] of a texture that is [height] pixels high the row [y] is in. */
        fun bandOf(y: Int, height: Int, bands: Int): Int {
            val wy = if (y in 0 until height) y else y.mod(height)
            return (wy ushr ROW_SHIFT) % bands
        }
    }
}

/** A part of the texture, in pixels. */
internal class SppTextureArea(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val isEmpty: Boolean get() = right < left || bottom < top
    val size: Long get() = (right - left + 1L) * (bottom - top + 1L)

    fun within(other: SppUnwrapped) = SppTextureArea(
        maxOf(left, other.left),
        maxOf(top, other.top),
        minOf(right, other.right),
        minOf(bottom, other.bottom),
    )

    companion object {
        val Everything = SppTextureArea(Int.MIN_VALUE, Int.MIN_VALUE, Int.MAX_VALUE, Int.MAX_VALUE)
    }
}

/** Where the pixels of a triangle are on the tip of a stamp, in half widths from its middle. */
private class SppOnTip {
    private var startX = 0f
    private var startY = 0f
    private var startZ = 0f
    private var acrossZ = 0f
    private var downZ = 0f
    private var fadesWithDepth = false

    /** Every place counts as if it were this much less deep. It is the less the more the surface turns away. */
    private var slack = 0f
    var texel = SppTexel.upright(1f)
        private set
    var x = 0f
        private set
    var y = 0f
        private set

    fun moveTo(at: SppStamp, triangle: SppUnwrapped) {
        val scale = 1f / at.radius
        val pose = at.pose
        val start = triangle.start - at.center
        startX = start.dot(pose.right) * scale
        startY = start.dot(pose.up) * scale
        startZ = start.dot(pose.normal) * scale
        acrossZ = triangle.across.dot(pose.normal) * scale
        downZ = triangle.down.dot(pose.normal) * scale
        texel = SppTexel(
            triangle.across.dot(pose.right) * scale,
            triangle.across.dot(pose.up) * scale,
            triangle.down.dot(pose.right) * scale,
            triangle.down.dot(pose.up) * scale,
        )
        val facing = pose.facing(triangle.normal).coerceAtLeast(0f)
        slack = minOf(MOST_SLACK, SppStamper.SLACK_ON_MODEL * (SLACK_ON_EDGE + facing) / at.radius)
        fadesWithDepth = at.laying.fadesWithDepth
    }

    /** Tells how much of the tip's strength is left there. */
    fun moveTo(pixelX: Int, pixelY: Int): Float {
        val cx = pixelX + HALF
        val cy = pixelY + HALF
        x = startX + cx * texel.acrossX + cy * texel.downX
        y = startY + cx * texel.acrossY + cy * texel.downY
        val deep = (abs(startZ + cx * acrossZ + cy * downZ) - slack).coerceAtLeast(0f)
        if (fadesWithDepth) return 1f - deep
        if (deep >= 1f) return 0f
        if (deep > 0f) {
            val invLeft = 1f / (1f - CLOSING_IN * deep * deep)
            x *= invLeft
            y *= invLeft
        }
        return 1f
    }

    private companion object {
        const val HALF = 0.5f
        const val SLACK_ON_EDGE = 0.375f
        const val MOST_SLACK = 0.0093f

        /** How much a wrapped stamp closes in around the surface where that drops away. */
        const val CLOSING_IN = 0.9f
    }
}
