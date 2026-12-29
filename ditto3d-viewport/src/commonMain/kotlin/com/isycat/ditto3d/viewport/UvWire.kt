package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.kernel.EditOverlayFlags
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** How the lines of one kind are drawn. Those that [fades] let what is behind them through where they come to lie close. */
data class UvLineStyle(val argb: Int, val widthPx: Float, val fades: Boolean = false)

/** What part of the flat view an image shows: the tile (0, 0) starts at the origin and is [scale] pixels wide. */
data class UvWireView(val originX: Float, val originY: Float, val scale: Float, val width: Int, val height: Int)

/**
 * All lines of a dense UV layout, sorted by kind and by where they lie. An image of them looks only at the lines in view, and
 * draws each one, so it takes a few milliseconds where a path of them would take seconds.
 */
class UvWire private constructor(
    private val coords: FloatArray,
    private val starts: IntArray,
    private val bounds: FloatArray,
    private val kinds: Int,
    private val meanLength: Float,
) {
    private val cells = (starts.size - 1) / kinds

    /** The pixels of the lines in [view], as premultiplied BGRA. Kinds with a higher number lie on top. */
    suspend fun draw(view: UvWireView, styles: List<UvLineStyle>): ByteArray {
        val pixels = ByteArray(view.width * view.height * PIXEL_BYTES)
        coroutineScope {
            (0 until view.height step BAND_ROWS).map { top ->
                async(Dispatchers.Default) { Band(view, top, min(top + BAND_ROWS, view.height)).draw(styles, pixels) }
            }.awaitAll()
        }
        return pixels
    }

    /** How strongly lines that fade are drawn at [scale]. */
    fun strengthAt(scale: Float): Float = lineStrength(meanLength * scale)

    private inner class Band(private val view: UvWireView, private val top: Int, private val bottom: Int) {
        private val width = view.width
        private val cover = FloatArray(width * (bottom - top))
        private val span = Span()
        private val walk = Walk()
        private var dirtyMin = Int.MAX_VALUE
        private var dirtyMax = -1

        fun draw(styles: List<UvLineStyle>, pixels: ByteArray) {
            var wroteAny = false
            for (kind in 0 until kinds) {
                val style = styles[kind]
                dirtyMin = Int.MAX_VALUE
                dirtyMax = -1
                if (coverWith(kind, style.widthPx * HALF) && dirtyMin <= dirtyMax) {
                    blend(style, pixels, !wroteAny)
                    wroteAny = true
                }
            }
        }

        private fun coverWith(kind: Int, half: Float): Boolean {
            var any = false
            val reach = half + 1f
            val scale = view.scale
            val invScale = if (scale > 0f) 1f / scale else 0f
            val minU = (-reach - view.originX) * invScale
            val maxU = (width + reach - view.originX) * invScale
            val minV = (top - reach - view.originY) * invScale
            val maxV = (bottom + reach - view.originY) * invScale
            for (cell in kind * cells until (kind + 1) * cells) {
                val startEdge = starts[cell]
                val endEdge = starts[cell + 1]
                if (startEdge == endEdge) continue
                val at = cell * EDGE_FLOATS
                val inView = scale <= 0f || (
                    bounds[at] < maxU && bounds[at + X1] > minU &&
                        bounds[at + Y0] < maxV && bounds[at + Y1] > minV
                    )
                if (!inView) continue
                for (edge in startEdge until endEdge) {
                    if (cover(edge * EDGE_FLOATS, half, reach)) any = true
                }
            }
            return any
        }

        private fun cover(at: Int, half: Float, reach: Float): Boolean {
            val scale = view.scale
            val x0 = view.originX + coords[at] * scale
            val x1 = view.originX + coords[at + X1] * scale
            if (max(x0, x1) < -reach || min(x0, x1) > width + reach) return false
            val yOff = view.originY - top
            val y0 = yOff + coords[at + Y0] * scale
            val y1 = yOff + coords[at + Y1] * scale
            val rows = bottom - top
            if (max(y0, y1) < -reach || min(y0, y1) > rows + reach) return false
            val dx = abs(x1 - x0)
            val dy = abs(y1 - y0)
            return when {
                max(dx, dy) < SHORTEST_PX -> coverDot(x0, y0, half)
                dx >= dy -> {
                    if (x0 <= x1) span.set(x0, y0, x1, y1) else span.set(x1, y1, x0, y0)
                    walk.set(width, rows, 1, width)
                    coverLine(span, walk, half)
                }
                else -> {
                    if (y0 <= y1) span.set(y0, x0, y1, x1) else span.set(y1, x1, y0, x0)
                    walk.set(rows, width, width, 1)
                    coverLine(span, walk, half)
                }
            }
        }

        private fun markDirty(firstIdx: Int, lastIdx: Int) {
            if (firstIdx < dirtyMin) dirtyMin = firstIdx
            if (lastIdx > dirtyMax) dirtyMax = lastIdx
        }

        private fun coverDot(x: Float, y: Float, half: Float): Boolean {
            val r0 = max(floorOf(y - half), 0)
            val r1 = min(floorOf(y + half), bottom - top - 1)
            val c0 = max(floorOf(x - half), 0)
            val c1 = min(floorOf(x + half), width - 1)
            if (r0 > r1 || c0 > c1) return false
            markDirty(r0 * width + c0, r1 * width + c1)
            for (row in r0..r1) {
                val tall = overlap(row, y - half, y + half)
                val rowOff = row * width
                for (column in c0..c1) {
                    cover[rowOff + column] += tall * overlap(column, x - half, x + half)
                }
            }
            return true
        }

        /** Goes along the longer way of a line pixel by pixel and covers the pixels across it by how far the line reaches into them. */
        private fun coverLine(line: Span, walk: Walk, half: Float): Boolean {
            val slope = (line.across1 - line.across0) / (line.along1 - line.along0)
            val wide = half * sqrt(1f + slope * slope)
            var from = max(line.along0, 0f)
            var to = min(line.along1, walk.alongSize.toFloat())
            if (abs(slope) > FLAT_SLOPE) {
                val enters = line.along0 + (-wide - line.across0) / slope
                val leaves = line.along0 + (walk.acrossSize + wide - line.across0) / slope
                from = max(from, min(enters, leaves))
                to = min(to, max(enters, leaves))
            }
            if (from >= to) return false
            val firstStep = floorOf(from)
            val lastStep = min(floorOf(to), walk.alongSize - 1)
            if (firstStep > lastStep) return false
            val acrossLimit = walk.acrossSize - 1
            val alongStride = walk.alongStride
            val acrossStride = walk.acrossStride
            var start = firstStep * alongStride
            val along0 = line.along0
            val along1 = line.along1
            val across0 = line.across0
            for (step in firstStep..lastStep) {
                val interior = step > firstStep && step < lastStep
                val share = if (interior) 1f else overlap(step, along0, along1)
                val alongMid = if (interior) step + HALF else (step + HALF).coerceIn(along0, along1)
                val middle = across0 + slope * (alongMid - along0)
                val low = middle - wide
                val high = middle + wide
                val p0 = max(floorOf(low), 0)
                val p1 = min(floorOf(high), acrossLimit)
                if (p0 <= p1) {
                    markDirty(start + p0 * acrossStride, start + p1 * acrossStride)
                    for (place in p0..p1) {
                        cover[start + place * acrossStride] += share * overlap(place, low, high)
                    }
                }
                start += alongStride
            }
            return true
        }

        private fun blend(style: UvLineStyle, pixels: ByteArray, fresh: Boolean) {
            val strength = if (style.fades) strengthAt(view.scale) else 1f
            val argb = style.argb
            val opaque = (argb ushr ALPHA_SHIFT and BYTE_MASK) / BYTE_MAX * strength
            val srcB = (argb and BYTE_MASK).toFloat()
            val srcG = (argb ushr GREEN_SHIFT and BYTE_MASK).toFloat()
            val srcR = (argb ushr RED_SHIFT and BYTE_MASK).toFloat()
            var out = (top * width + dirtyMin) * PIXEL_BYTES
            if (fresh) {
                for (at in dirtyMin..dirtyMax) {
                    val covered = cover[at]
                    if (covered > 0f) {
                        cover[at] = 0f
                        val alpha = min(covered, 1f) * opaque
                        pixels[out] = (srcB * alpha + HALF).toInt().toByte()
                        pixels[out + 1] = (srcG * alpha + HALF).toInt().toByte()
                        pixels[out + 2] = (srcR * alpha + HALF).toInt().toByte()
                        pixels[out + CHANNEL_ALPHA] = (BYTE_MAX * alpha + HALF).toInt().toByte()
                    }
                    out += PIXEL_BYTES
                }
                return
            }
            for (at in dirtyMin..dirtyMax) {
                val covered = cover[at]
                if (covered > 0f) {
                    cover[at] = 0f
                    val alpha = min(covered, 1f) * opaque
                    val inv = 1f - alpha
                    val b = pixels[out].toInt() and BYTE_MASK
                    val g = pixels[out + 1].toInt() and BYTE_MASK
                    val r = pixels[out + 2].toInt() and BYTE_MASK
                    val a = pixels[out + CHANNEL_ALPHA].toInt() and BYTE_MASK
                    pixels[out] = (srcB * alpha + b * inv + HALF).toInt().toByte()
                    pixels[out + 1] = (srcG * alpha + g * inv + HALF).toInt().toByte()
                    pixels[out + 2] = (srcR * alpha + r * inv + HALF).toInt().toByte()
                    pixels[out + CHANNEL_ALPHA] = (BYTE_MAX * alpha + a * inv + HALF).toInt().toByte()
                }
                out += PIXEL_BYTES
            }
        }
    }

    private class Span {
        var along0: Float = 0f
        var across0: Float = 0f
        var along1: Float = 0f
        var across1: Float = 0f

        fun set(a0: Float, c0: Float, a1: Float, c1: Float) {
            along0 = a0
            across0 = c0
            along1 = a1
            across1 = c1
        }
    }

    private class Walk {
        var alongSize: Int = 0
        var acrossSize: Int = 0
        var alongStride: Int = 0
        var acrossStride: Int = 0

        fun set(aSize: Int, cSize: Int, aStride: Int, cStride: Int) {
            alongSize = aSize
            acrossSize = cSize
            alongStride = aStride
            acrossStride = cStride
        }
    }

    companion object {
        /** Up to this many lines, a path is drawn as fast and stays sharp while the view is zoomed. */
        const val DENSE_EDGES = 20_000

        /** Sorts the lines of [snapshot] into [kinds] kinds by [kindOf]. [dotKind] holds a dot at each selected vertex whose edges are not. */
        fun of(snapshot: UvOverlaySnapshot, kinds: Int, dotKind: Int? = null, kindOf: (edge: Int) -> Int): UvWire {
            val edges = snapshot.edges
            val dots = if (dotKind == null) FloatArray(0) else snapshot.loneVertices()
            val count = edges + dots.size / POINT_FLOATS
            val unsorted = FloatArray(count * EDGE_FLOATS)
            for (at in 0 until edges * EDGE_FLOATS step POINT_FLOATS) {
                unsorted[at] = snapshot.edgePairs[at]
                unsorted[at + 1] = 1f - snapshot.edgePairs[at + 1]
            }
            for (at in dots.indices step POINT_FLOATS) {
                val to = edges * EDGE_FLOATS + at * 2
                dots.copyInto(unsorted, to, at, at + POINT_FLOATS)
                dots.copyInto(unsorted, to + POINT_FLOATS, at, at + POINT_FLOATS)
            }
            val grid = Grid.around(unsorted, count)
            val keys = IntArray(count) { edge ->
                val kind = if (edge < edges) kindOf(edge) else checkNotNull(dotKind)
                kind * grid.cells + grid.cellOf(unsorted, edge * EDGE_FLOATS)
            }
            return sorted(unsorted, keys, kinds, grid.cells, meanUvEdgeLength(snapshot))
        }

        private fun sorted(unsorted: FloatArray, keys: IntArray, kinds: Int, cells: Int, meanLength: Float): UvWire {
            val starts = IntArray(kinds * cells + 1)
            for (key in keys) starts[key + 1]++
            for (key in 0 until starts.size - 1) starts[key + 1] += starts[key]
            val next = starts.copyOf()
            val coords = FloatArray(unsorted.size)
            val bounds = FloatArray(kinds * cells * EDGE_FLOATS) { side ->
                if (side % EDGE_FLOATS < POINT_FLOATS) Float.MAX_VALUE else -Float.MAX_VALUE
            }
            for (edge in keys.indices) {
                val from = edge * EDGE_FLOATS
                val key = keys[edge]
                val dst = next[key]++ * EDGE_FLOATS
                val x0 = unsorted[from]
                val y0 = unsorted[from + Y0]
                val x1 = unsorted[from + X1]
                val y1 = unsorted[from + Y1]
                coords[dst] = x0
                coords[dst + Y0] = y0
                coords[dst + X1] = x1
                coords[dst + Y1] = y1
                val box = key * EDGE_FLOATS
                bounds[box] = min(bounds[box], min(x0, x1))
                bounds[box + Y0] = min(bounds[box + Y0], min(y0, y1))
                bounds[box + X1] = max(bounds[box + X1], max(x0, x1))
                bounds[box + Y1] = max(bounds[box + Y1], max(y0, y1))
            }
            return UvWire(coords, starts, bounds, kinds, meanLength)
        }
    }

    /** Square cells over the whole layout, by which the lines are sorted by their middle. */
    private class Grid(val minX: Float, val minY: Float, val perUnit: Float, val side: Int) {
        val cells get() = side * side

        fun cellOf(coords: FloatArray, at: Int): Int {
            val x = ((coords[at] + coords[at + X1]) * HALF - minX) * perUnit
            val y = ((coords[at + Y0] + coords[at + Y1]) * HALF - minY) * perUnit
            return y.toInt().coerceIn(0, side - 1) * side + x.toInt().coerceIn(0, side - 1)
        }

        companion object {
            fun around(coords: FloatArray, count: Int): Grid {
                var minX = Float.MAX_VALUE
                var minY = Float.MAX_VALUE
                var maxX = -Float.MAX_VALUE
                var maxY = -Float.MAX_VALUE
                for (at in coords.indices step POINT_FLOATS) {
                    minX = min(minX, coords[at])
                    maxX = max(maxX, coords[at])
                    minY = min(minY, coords[at + 1])
                    maxY = max(maxY, coords[at + 1])
                }
                val side = sqrt(count / EDGES_PER_CELL).toInt().coerceIn(1, MAX_GRID_SIDE)
                val span = max(maxX - minX, maxY - minY)
                return Grid(minX, minY, if (span > 0f) side / span else 0f, side)
            }
        }
    }
}

internal val UvOverlaySnapshot.edges: Int get() = minOf(edgeCount, edgePairs.size / EDGE_FLOATS, edgeFlags.size)

/** The places `[x, y, ...]`, with y downwards, of the selected vertices whose edges are not selected, each at least once. */
internal fun UvOverlaySnapshot.loneVertices(): FloatArray {
    val ends = EditOverlayFlags.EDGE_START_SELECTED_BIT or EditOverlayFlags.EDGE_END_SELECTED_BIT
    val count = edges
    var hits = 0
    for (edge in 0 until count) {
        if (edgeFlags[edge].toInt() and ends != 0) hits++
    }
    if (hits == 0) return FloatArray(0)
    val out = FloatArray(hits * POINT_FLOATS)
    var dst = 0
    for (edge in 0 until count) {
        val flag = edgeFlags[edge].toInt()
        if (flag and ends != 0) {
            val atEnd = flag and EditOverlayFlags.EDGE_END_SELECTED_BIT != 0
            val from = edge * EDGE_FLOATS + if (atEnd) POINT_FLOATS else 0
            out[dst] = edgePairs[from]
            out[dst + 1] = 1f - edgePairs[from + 1]
            dst += POINT_FLOATS
        }
    }
    return out
}

internal fun meanUvEdgeLength(snapshot: UvOverlaySnapshot): Float {
    val pairs = snapshot.edgePairs
    var sum = 0.0
    for (at in 0 until snapshot.edges * EDGE_FLOATS step EDGE_FLOATS) {
        val du = pairs[at + X1] - pairs[at]
        val dv = pairs[at + Y1] - pairs[at + Y0]
        sum += sqrt(du * du + dv * dv)
    }
    return (sum / snapshot.edges.coerceAtLeast(1)).toFloat()
}

/** How strongly lines of a length of [lengthPx] on average are drawn: fainter as they close up, alike in the whole view. */
internal fun lineStrength(lengthPx: Float): Float = (lengthPx / FULL_STRENGTH_PX).coerceIn(LEAST_STRENGTH, 1f)

private fun overlap(pixel: Int, low: Float, high: Float): Float = (min(high, pixel + 1f) - max(low, pixel.toFloat())).coerceIn(0f, 1f)

private fun floorOf(value: Float): Int {
    val whole = value.toInt()
    return if (whole > value) whole - 1 else whole
}

private const val EDGE_FLOATS = 4
private const val POINT_FLOATS = 2
private const val Y0 = 1
private const val X1 = 2
private const val Y1 = 3
private const val HALF = 0.5f
private const val SHORTEST_PX = 1e-3f
private const val FLAT_SLOPE = 1e-6f
private const val BAND_ROWS = 96
private const val PIXEL_BYTES = 4
private const val CHANNEL_ALPHA = 3
private const val BYTE_MASK = 0xFF
private const val BYTE_MAX = 255f
private const val GREEN_SHIFT = 8
private const val RED_SHIFT = 16
private const val ALPHA_SHIFT = 24
private const val EDGES_PER_CELL = 64f
private const val MAX_GRID_SIDE = 128
private const val FULL_STRENGTH_PX = 8f
private const val LEAST_STRENGTH = 0.45f
