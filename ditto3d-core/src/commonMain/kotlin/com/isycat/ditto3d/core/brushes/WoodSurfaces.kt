package com.isycat.ditto3d.core.brushes

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

private const val MIDDLE = 0.5f

/** Upright boards of bark, broken across into pieces that are light or dark in groups. It repeats without a seam. */
internal object BarkPlates {
    private const val SEED = 2311
    private const val COLUMNS = 32
    private const val COLUMN_SHIFT = 5
    private const val ROWS = 8
    private const val COLUMN_MASK = COLUMNS - 1
    private const val ROW_MASK = ROWS - 1
    private const val ASPECT = COLUMNS.toFloat() / ROWS
    private const val INV_ASPECT = 1f / ASPECT
    private const val INV_COLUMNS = 1f / COLUMNS
    private const val INV_ROWS = 1f / ROWS
    private const val ROUGHNESS = 0.82f
    private const val ROUGH_SCALE = 0.15f / ASPECT
    private const val SHADOW_THRESHOLD = 0.35f
    private const val RIM_THRESHOLD = 0.3f
    private const val RAISED_THRESHOLD = 0.86f
    private const val BRIGHT_THRESHOLD = 0.75f
    private const val BRIGHT_GAIN = 2.4f
    private const val ALONE_WEIGHT = 0.9f
    private const val SHARED_WEIGHT = 1.3f
    private const val OPEN_ROWS = 5
    private const val SMOOTH_THREE = 3f
    private const val SMOOTH_TWO = 2f
    private const val GROOVE_REACH = 0.18f
    private const val CRACK_REACH = 0.11f
    private const val RIM_MIN_SIDE = 0.07f
    private const val RIM_MAX_SIDE = 0.25f

    private val breaks = Array(COLUMNS * ROWS) { Break(it and COLUMN_MASK, it ushr 5) }
    private val sideOffset = FloatArray(COLUMNS) { (cell(it, 0, use = 9) - MIDDLE) * 0.75f }
    private val rowShift = FloatArray(COLUMNS) { cell(it, 0, use = 5) }
    private val shadowLeft = BooleanArray(COLUMNS) { cell(it, 0, use = 62) > SHADOW_THRESHOLD }
    private val hasRim = BooleanArray(COLUMNS) { cell(it, 0, use = 61) > RIM_THRESHOLD }
    private val pieceTone = FloatArray(COLUMNS * ROWS) { idx ->
        val col = idx and COLUMN_MASK
        val row = idx ushr 5
        val own = cell(col, row, use = 8)
        val bright = max(0f, own - BRIGHT_THRESHOLD) * BRIGHT_GAIN
        val middleX = (col + MIDDLE) * INV_COLUMNS
        val middleY = (row + MIDDLE - rowShift[col]) * INV_ROWS
        val group = tiledLayers(middleX, middleY, 4, SEED + 60, layers = 2) - MIDDLE
        (own - MIDDLE + bright) * ALONE_WEIGHT + group * SHARED_WEIGHT
    }
    private val pieceRaised = BooleanArray(COLUMNS * ROWS) { idx ->
        cell(idx and COLUMN_MASK, idx ushr 5, use = 50) > RAISED_THRESHOLD
    }
    private val pieceWashLarge = FloatArray(COLUMNS * ROWS) { idx ->
        (cell(idx and COLUMN_MASK, idx ushr 5, use = 52) - MIDDLE) * 0.3f
    }
    private val pieceWashSmall = FloatArray(COLUMNS * ROWS) { idx ->
        (cell(idx and COLUMN_MASK, idx ushr 5, use = 53) - MIDDLE) * 0.3f
    }

    private class BarkNoises {
        val acrossLow = UprightNoise(7, 3, SEED)
        val acrossMid = UprightNoise(24, 14, SEED + 1)
        val acrossHigh = UprightNoise(90, 60, SEED + 3)
        val rough = UprightNoise(110, 40, SEED + 32)
        val broad = LayeredNoise(3, SEED + 23, layers = 3)
        val streak = UprightNoise(300, 20, SEED + 20)
        val uneven = UprightNoise(120, 40, SEED + 44)
        val largeWash = UprightNoise(48, 14, SEED + 40)
        val smallWash = UprightNoise(80, 26, SEED + 41)
        val openRow = FloatArray(COLUMNS)

        fun prepareRow(y: Float) {
            acrossLow.prepareRow(y)
            acrossMid.prepareRow(y)
            acrossHigh.prepareRow(y)
            rough.prepareRow(y)
            broad.prepareRow(y)
            streak.prepareRow(y)
            uneven.prepareRow(y)
            largeWash.prepareRow(y)
            smallWash.prepareRow(y)
            fillOpenRow(y)
        }

        private fun fillOpenRow(y: Float) {
            val fy = y * OPEN_ROWS
            val row = floorOf(fy)
            val ty = fy - row
            val along = ty * ty * (SMOOTH_THREE - SMOOTH_TWO * ty)
            val r0 = if (row in 0 until OPEN_ROWS) row else row.mod(OPEN_ROWS)
            val r1 = if (r0 + 1 < OPEN_ROWS) r0 + 1 else 0
            val openSeed = SEED + 12
            for (c in 0 until COLUMNS) {
                val closed = mix(random(c, r0, openSeed), random(c, r1, openSeed), along)
                openRow[c] = smooth(from = 0.8f, to = 0.62f, closed)
            }
        }
    }

    fun draw(size: Int): StockSurface {
        val total = size * size
        val color = FloatArray(total)
        val height = FloatArray(total)
        val warmth = FloatArray(total)
        val invSize = 1f / size
        val piece = PieceState()
        val noises = BarkNoises()
        var idx = 0
        for (py in 0 until size) {
            val y = (py + MIDDLE) * invSize
            noises.prepareRow(y)
            for (px in 0 until size) {
                val x = (px + MIDDLE) * invSize
                fillPieceAt(x, y, piece, noises)
                val rimVal = rim(piece)
                warmth[idx] = rimVal
                color[idx] = shade(x, piece, rimVal, noises)
                val groove = if (piece.isOpen > 0f && piece.toSide < GROOVE_REACH) {
                    0.15f * smooth(from = GROOVE_REACH, to = 0f, piece.toSide) * piece.isOpen
                } else {
                    0f
                }
                val raised = if (pieceRaised[piece.index]) {
                    val flat = min(smooth(from = 0.02f, to = GROOVE_REACH, piece.toSide), smooth(from = 0f, to = 0.12f, piece.toEnd))
                    0.25f * flat
                } else {
                    0f
                }
                height[idx] = MIDDLE - groove + raised
                idx++
            }
        }
        return StockSurface(size, color, height, ROUGHNESS, warmth = warmth)
    }

    private fun shade(x: Float, piece: PieceState, rim: Float, noises: BarkNoises): Float {
        val broad = noises.broad.atRow(x) - MIDDLE
        val streak = noises.streak.atRow(x) - MIDDLE
        val bare = 1f + pieceTone[piece.index] + broad * 0.7f + washes(x, piece.index, noises) * 0.6f + streak * 0.06f
        val deepest = 0.25f + bare * MIDDLE
        val crack = if (piece.isOpen > 0f && piece.toSide < CRACK_REACH) {
            1f - 0.55f * smooth(from = CRACK_REACH, to = 0.02f, piece.toSide) * piece.isOpen
        } else {
            1f
        }
        val average = 0.45f
        val darkest = 0.1f
        val shade = max(bare, deepest) * curve(piece) * crack + rim * 0.3f
        return (shade * average).coerceIn(darkest, 1f)
    }

    /** A board is in a wide, soft shadow on one side, climbs to a bright edge and falls a little behind it. */
    private fun curve(piece: PieceState): Float {
        val place = if (shadowLeft[piece.colMod]) piece.place else 1f - piece.place
        val climb = 0.62f + MIDDLE * smooth(from = 0f, to = 0.72f, place)
        val fall = 1f - 0.12f * smooth(from = 0.8f, to = 1f, place)
        return climb * fall
    }

    /** Flat, half see-through patches with clear edges, as watercolor dries. */
    private fun washes(x: Float, pieceIndex: Int, noises: BarkNoises): Float {
        val uneven = (noises.uneven.atRow(x) - MIDDLE) * 0.1f
        val large = noises.largeWash.atRow(x) + uneven + pieceWashLarge[pieceIndex]
        val small = noises.smallWash.atRow(x) + uneven + pieceWashSmall[pieceIndex]
        val largeWash = (wash(large, MIDDLE) - MIDDLE) * 0.34f + wash(large, 0.68f) * 0.2f
        val smallWash = (wash(small, 0.62f) + wash(small, 0.36f) - 1f) * 0.22f
        return largeWash + smallWash
    }

    private fun wash(value: Float, edge: Float): Float {
        val softness = 0.02f
        return smooth(edge, edge + softness, value)
    }

    /** How much of the thin, warm line there is that runs along many cracks, mostly on their left. */
    private fun rim(piece: PieceState): Float {
        if (!hasRim[piece.crackMod] || piece.isOpen == 0f) return 0f
        if (piece.toSide <= RIM_MIN_SIDE || piece.toSide >= RIM_MAX_SIDE) return 0f
        val line = smooth(from = RIM_MIN_SIDE, to = 0.12f, piece.toSide) * smooth(from = RIM_MAX_SIDE, to = 0.19f, piece.toSide)
        val side = if (piece.isRightOfCrack) 0.35f else 1f
        return line * side * piece.isOpen
    }

    /** Reusable per-pixel piece state to avoid allocating per pixel. */
    private class PieceState {
        var colMod: Int = 0
        var crackMod: Int = 0
        var index: Int = 0
        var isRightOfCrack: Boolean = false
        var toSide: Float = 0f
        var toEnd: Float = 0f
        var place: Float = 0f
        var isOpen: Float = 0f
    }

    private fun fillPieceAt(x: Float, y: Float, out: PieceState, noises: BarkNoises) {
        val across = x * COLUMNS + (noises.acrossLow.atRow(x) - MIDDLE) * 1.4f +
            (noises.acrossMid.atRow(x) - MIDDLE) * 0.32f +
            (noises.acrossHigh.atRow(x) - MIDDLE) * 0.14f
        var column = floorOf(across)
        var leftSide = side(column)
        var rightSide: Float
        if (leftSide > across) {
            column--
            rightSide = leftSide
            leftSide = side(column)
        } else {
            rightSide = side(column + 1)
            while (rightSide <= across) {
                column++
                leftSide = rightSide
                rightSide = side(column + 1)
            }
        }
        val fromLeft = across - leftSide
        val toRight = rightSide - across
        val colMod = column and COLUMN_MASK
        val rough = (noises.rough.atRow(x) - MIDDLE) * ROUGH_SCALE
        val down = y * ROWS + rowShift[colMod] - rough
        val place = fromLeft / (fromLeft + toRight)
        val halfDiff = (fromLeft - toRight) * MIDDLE
        var row = floorOf(down)
        var prevEnd = end(colMod, row, place, halfDiff)
        var nextEnd: Float
        if (prevEnd > down) {
            row--
            nextEnd = prevEnd
            prevEnd = end(colMod, row, place, halfDiff)
            while (prevEnd > down) {
                row--
                nextEnd = prevEnd
                prevEnd = end(colMod, row, place, halfDiff)
            }
        } else {
            nextEnd = end(colMod, row + 1, place, halfDiff)
            while (nextEnd <= down) {
                row++
                prevEnd = nextEnd
                nextEnd = end(colMod, row + 1, place, halfDiff)
            }
        }
        val toEnd = min(down - prevEnd, nextEnd - down)
        val isRight = fromLeft < toRight
        val crackMod = if (isRight) colMod else (colMod + 1) and COLUMN_MASK
        out.colMod = colMod
        out.crackMod = crackMod
        out.index = ((row and ROW_MASK) shl COLUMN_SHIFT) or colMod
        out.isRightOfCrack = isRight
        out.toSide = min(fromLeft, toRight)
        out.toEnd = toEnd * ASPECT
        out.place = place
        out.isOpen = noises.openRow[crackMod]
    }

    private fun side(column: Int): Float = column + sideOffset[column and COLUMN_MASK]

    private fun end(colMod: Int, row: Int, place: Float, halfDiff: Float): Float =
        row + breaks[((row and ROW_MASK) shl COLUMN_SHIFT) or colMod].at(place, halfDiff)

    /** How a board is broken across: straight or slanted, often with a step and one large notch or splinter. */
    private class Break(column: Int, row: Int) {
        private val offset = (cell(column, row, use = 7) - MIDDLE) * 0.7f
        private val slantScaled = (cell(column, row, use = 31) - MIDDLE) * 1.7f * INV_ASPECT
        private val stepAt = 0.15f + 0.7f * cell(column, row, use = 39)
        private val stepScaled = (cell(column, row, use = 40) - MIDDLE) * 0.9f * INV_ASPECT
        private val notchAt = 0.2f + 0.6f * cell(column, row, use = 34)
        private val invNotchWidth = 1f / (0.12f + 0.2f * cell(column, row, use = 35))
        private val depth = 0.35f + 0.8f * cell(column, row, use = 36)
        private val direction = if (cell(column, row, use = 37) > MIDDLE) 1f else -1f
        private val notchScaled = if (cell(column, row, use = 38) > 0.3f) depth * direction * INV_ASPECT else 0f

        fun at(place: Float, halfDiff: Float): Float {
            val leaning = slantScaled * halfDiff
            val notched = if (notchScaled != 0f) notchScaled * max(0f, 1f - abs(place - notchAt) * invNotchWidth) else 0f
            val stepped = if (place > stepAt) stepScaled else 0f
            return offset + leaning + notched + stepped
        }
    }

    private fun cell(column: Int, row: Int, use: Int) = random(column and COLUMN_MASK, row and ROW_MASK, SEED + use)
}

/** Smooth planks with long, slightly wavy grain in strips of uneven width and flecks in groups. It repeats without a seam. */
internal object PaintedPlanks {
    private const val SEED = 2511
    private const val STRIPS = 130
    private const val SHADES = 0.11f
    private const val HALF_SHADES = SHADES * MIDDLE
    private const val ROUGHNESS = 0.52f

    private class PlankNoises {
        val waveLow = UprightNoise(4, 3, SEED)
        val waveHigh = UprightNoise(12, 5, SEED + 1)
        val stripLow = UprightNoise(STRIPS, 4, SEED + 2)
        val stripHigh = UprightNoise(STRIPS * 2, 7, SEED + 3)
        val group = UprightNoise(6, 4, SEED + 4)
        val fleck = UprightNoise(200, 40, SEED + 5)

        fun prepareRow(y: Float) {
            waveLow.prepareRow(y)
            waveHigh.prepareRow(y)
            stripLow.prepareRow(y)
            stripHigh.prepareRow(y)
            group.prepareRow(y)
            fleck.prepareRow(y)
        }
    }

    fun draw(size: Int): StockSurface {
        val total = size * size
        val color = FloatArray(total)
        val roughness = FloatArray(total)
        val invSize = 1f / size
        val noises = PlankNoises()
        var idx = 0
        for (py in 0 until size) {
            val y = (py + MIDDLE) * invSize
            val upper = MIDDLE + MIDDLE * smooth(from = 0.7f, to = 0.3f, y) * smooth(from = 0f, to = 0.1f, y)
            noises.prepareRow(y)
            for (px in 0 until size) {
                val x = (px + MIDDLE) * invSize
                val grain = grain(x, upper, noises)
                color[idx] = MIDDLE + grain * SHADES
                roughness[idx] = ROUGHNESS - grain * HALF_SHADES
                idx++
            }
        }
        return StockSurface(size, color, FloatArray(total).apply { fill(MIDDLE) }, ROUGHNESS, roughness)
    }

    /** From -1 in dark strips and flecks to 1 in light strips. */
    private fun grain(x: Float, upper: Float, noises: PlankNoises): Float {
        val wave = (noises.waveLow.atRow(x) - MIDDLE) * 0.07f + (noises.waveHigh.atRow(x) - MIDDLE) * 0.03f
        val xw = x + wave
        val strips = noises.stripLow.atRow(xw) * 0.6f + noises.stripHigh.atRow(xw) * 0.4f
        val group = smooth(from = 0.5f, to = 0.75f, noises.group.atRow(x)) * upper
        val fleck = if (group > 0f) smooth(from = 0.7f, to = 0.8f, noises.fleck.atRow(xw)) * group else 0f
        val clear = (strips - MIDDLE) * 4.5f
        return (clear - fleck).coerceIn(-1f, 1f)
    }
}
