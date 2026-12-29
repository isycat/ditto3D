package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.sqrt

/** A triangle on the texture, with the way back to the model: one pixel to the right or down is one step along [acrossX] or [downX]. */
internal class SppUnwrapped(private val triangles: SppTriangles, val triangle: Int, width: Int, height: Int) {
    private val a = triangles.corners[triangle * 3]
    private val b = triangles.corners[triangle * 3 + 1]
    private val c = triangles.corners[triangle * 3 + 2]
    internal val ax = triangles.u(a) * width
    internal val ay = (1f - triangles.v(a)) * height
    private val bx = triangles.u(b) * width - ax
    private val by = (1f - triangles.v(b)) * height - ay
    private val cx = triangles.u(c) * width - ax
    private val cy = (1f - triangles.v(c)) * height - ay
    private val area = bx * cy - by * cx
    val normal: Vec3 = triangles.flatNormal(triangle)
    val isFlat: Boolean = area == 0f || !area.isFinite() || normal == Vec3.ZERO || isSpread(MAX_REPEATS * maxOf(width, height))
    private val origin = triangles.position(a)
    private val alongB = triangles.position(b) - origin
    private val alongC = triangles.position(c) - origin
    private val invArea = if (isFlat) 0f else 1f / area
    val across: Vec3 = if (isFlat) Vec3.ZERO else (alongB * cy - alongC * by) * invArea
    val down: Vec3 = if (isFlat) Vec3.ZERO else (alongC * bx - alongB * cx) * invArea

    /** Something that goes along the triangle on the model goes as many pixels to the right as its product with this, or down with [perDown]. */
    val perAcross: Vec3
    val perDown: Vec3
    private val hasArea: Boolean
    private val reachScaleX: Float
    private val reachScaleY: Float

    init {
        val aa = across.dot(across)
        val ad = across.dot(down)
        val dd = down.dot(down)
        val determinant = aa * dd - ad * ad
        hasArea = determinant > 0f
        if (hasArea) {
            val invDet = 1f / determinant
            perAcross = (across * dd - down * ad) * invDet
            perDown = (down * aa - across * ad) * invDet
            reachScaleX = sqrt(dd * invDet)
            reachScaleY = sqrt(aa * invDet)
        } else {
            perAcross = Vec3.ZERO
            perDown = Vec3.ZERO
            reachScaleX = 0f
            reachScaleY = 0f
        }
    }

    /** Where the pixel 0, 0 would be on the plane of the triangle. */
    val start: Vec3 = origin - across * ax - down * ay

    // How much the corner B or C counts changes by these amounts with every pixel, and by half of them up to its corner.
    internal val bAcross = cy * invArea
    internal val bDown = -cx * invArea
    internal val cAcross = -by * invArea
    internal val cDown = bx * invArea
    private val normalA = smooth(a)
    private val normalB = smooth(b)
    private val normalC = smooth(c)
    private val normalAcross = (normalB - normalA) * bAcross + (normalC - normalA) * cAcross
    private val normalDown = (normalB - normalA) * bDown + (normalC - normalA) * cDown

    /** The vertices of a damaged file may have no normal. */
    private fun smooth(vertex: Int): Vec3 = triangles.normal(vertex).let { if (it.dot(normal) > 0f) it else normal }

    fun normalAt(x: Int, y: Int): Vec3 = (normalA + normalAcross * (x + HALF - ax) + normalDown * (y + HALF - ay)).normalized()

    /** Whether a brush that stops at the cosine [culling] paints nothing on any of its corners. */
    fun isTurnedAway(at: SppStamp, culling: Float): Boolean {
        val least = culling - SppBrush.CULLING_EDGE - CLEARLY
        return at.pose.facing(normalA) < least && at.pose.facing(normalB) < least && at.pose.facing(normalC) < least
    }

    /** Whether a brush that stops at the cosine [culling] still paints at its full strength on all of its corners. */
    fun isTurnedTowards(at: SppStamp, culling: Float): Boolean {
        val least = culling + SppBrush.CULLING_EDGE + CLEARLY
        return least > 0f && at.pose.facing(normalA) > least && at.pose.facing(normalB) > least && at.pose.facing(normalC) > least
    }

    /** The pixels that the triangle has a say in, once the stamper knows them. */
    var runs: SppRuns = SppRuns.None

    internal val looseB = (abs(bAcross) + abs(bDown)) * HALF
    internal val looseC = (abs(cAcross) + abs(cDown)) * HALF
    internal val looseA = (abs(bAcross + cAcross) + abs(bDown + cDown)) * HALF

    val left = floor(ax + minOf(0f, bx, cx)).toInt() - 1
    val right = ceil(ax + maxOf(0f, bx, cx)).toInt() + 1
    val top = floor(ay + minOf(0f, by, cy)).toInt() - 1
    val bottom = ceil(ay + maxOf(0f, by, cy)).toInt() + 1

    /** Texture coordinates far from the square, as damaged ones are, would cover too much. */
    private fun isSpread(limit: Int): Boolean {
        val max = limit.toFloat()
        return abs(ax) > max || !ax.isFinite() ||
            abs(ay) > max || !ay.isFinite() ||
            abs(bx) > max || !bx.isFinite() ||
            abs(by) > max || !by.isFinite() ||
            abs(cx) > max || !cx.isFinite() ||
            abs(cy) > max || !cy.isFinite()
    }

    /** The part of the texture that a ball around [center] cuts out of the plane of the triangle, as far as the triangle goes. */
    fun areaAround(center: Vec3, reach: Float): SppTextureArea? {
        if (!hasArea) return null
        val offset = center - start
        val x = offset.dot(perAcross)
        val y = offset.dot(perDown)
        val halfWidth = reach * reachScaleX + 1f
        val halfHeight = reach * reachScaleY + 1f
        return SppTextureArea(
            floor(x - halfWidth).toInt(),
            floor(y - halfHeight).toInt(),
            ceil(x + halfWidth).toInt(),
            ceil(y + halfHeight).toInt(),
        ).within(this)
    }

    /** Visits the pixels of the triangle in a part of the texture, with those that it only touches. */
    inline fun eachPixel(fromX: Int, fromY: Int, toX: Int, toY: Int, isRowWanted: (Int) -> Boolean = { true }, visit: (Int, Int) -> Unit) {
        if (isFlat) return
        val xStart = maxOf(left, fromX)
        val xEnd = minOf(right, toX)
        if (xStart > xEnd) return
        val dx0 = xStart + HALF - ax
        val bX0 = dx0 * bAcross
        val cX0 = dx0 * cAcross
        val minB = -looseB
        val minC = -looseC
        val maxSum = 1f + looseA
        for (y in maxOf(top, fromY)..minOf(bottom, toY)) {
            if (!isRowWanted(y)) continue
            val dy = y + HALF - ay
            var b = bX0 + dy * bDown
            var c = cX0 + dy * cDown
            for (x in xStart..xEnd) {
                if (b >= minB && c >= minC && b + c <= maxSum) visit(x, y)
                b += bAcross
                c += cAcross
            }
        }
    }

    /** Whether the middle of a pixel lies on the triangle. */
    fun holds(x: Int, y: Int): Boolean {
        val b = (x + HALF - ax) * bAcross + (y + HALF - ay) * bDown
        val c = (x + HALF - ax) * cAcross + (y + HALF - ay) * cDown
        return b >= -EDGE && c >= -EDGE && b + c <= 1f + EDGE
    }

    fun contains(dx: Float, dy: Float): Boolean {
        val b = dx * bAcross + dy * bDown
        val c = dx * cAcross + dy * cDown
        return b >= -looseB && c >= -looseC && b + c <= 1f + looseA
    }

    companion object {
        const val HALF = 0.5f

        /** Pixels right on the edge between two triangles belong to both. */
        private const val EDGE = 1e-3f
        private const val CLEARLY = 0.1f

        /** How often a triangle may go across the whole texture. */
        private const val MAX_REPEATS = 16
    }
}

/** Pixels that lie next to each other in rows, each with its [bands] as bits. */
internal class SppRuns(private val numbers: IntArray, private val bands: Int) {
    val isEmpty: Boolean get() = numbers.isEmpty()

    fun isIn(band: Int): Boolean = bands and (1 shl band) != 0

    /** Visits those in an [area], in the rows that [isRowWanted] says. */
    inline fun each(area: SppTextureArea, isRowWanted: (Int) -> Boolean, visit: (pixel: Int, x: Int, y: Int) -> Unit) {
        var at = 0
        val len = numbers.size
        while (at < len) {
            val y = numbers[at + ROW]
            if (y in area.top..area.bottom && isRowWanted(y)) {
                val left = numbers[at + LEFT]
                val pixel = numbers[at + PIXEL] - left
                for (x in maxOf(left, area.left)..minOf(left + numbers[at + COUNT] - 1, area.right)) visit(pixel + x, x, y)
            }
            at += SIZE
        }
    }

    /** Visits all of them. */
    inline fun each(visit: (pixel: Int, x: Int, y: Int) -> Unit) = each(SppTextureArea.Everything, { true }, visit)

    /** Collects pixels, which have to come row by row and from the left to the right. */
    class Collector {
        private var numbers = IntArray(START)
        private var size = 0
        private var bands = 0

        fun add(pixel: Int, x: Int, y: Int, band: Int) {
            if (size > 0 && follows(size - SIZE, pixel, x, y)) {
                numbers[size - SIZE + COUNT]++
                return
            }
            if (size + SIZE > numbers.size) numbers = numbers.copyOf(numbers.size * 2)
            numbers[size + ROW] = y
            numbers[size + LEFT] = x
            numbers[size + PIXEL] = pixel
            numbers[size + COUNT] = 1
            size += SIZE
            bands = bands or (1 shl band)
        }

        /** The texture repeats, so the next pixel in a row can be at the other end of it. */
        private fun follows(run: Int, pixel: Int, x: Int, y: Int): Boolean {
            val count = numbers[run + COUNT]
            return numbers[run + ROW] == y && numbers[run + LEFT] + count == x && numbers[run + PIXEL] + count == pixel
        }

        /** What came since the last time. */
        fun take(): SppRuns = (if (size == 0) None else SppRuns(numbers.copyOf(size), bands)).also {
            size = 0
            bands = 0
        }
    }

    companion object {
        // Where the numbers of a run are: its row, its first column, the pixel there, and how many there are.
        private const val ROW = 0
        private const val LEFT = 1
        private const val PIXEL = 2
        private const val COUNT = 3
        private const val SIZE = 4
        private const val START = 64
        val None = SppRuns(IntArray(0), 0)
    }
}
