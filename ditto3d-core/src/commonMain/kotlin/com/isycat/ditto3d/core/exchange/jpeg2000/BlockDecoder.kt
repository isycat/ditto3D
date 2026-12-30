package com.isycat.ditto3d.core.exchange.jpeg2000

/** Which neighbours count most for a coefficient depends on the direction that its part of the picture is made of. */
internal enum class Band(val xOdd: Int, val yOdd: Int) {
    Low(xOdd = 0, yOdd = 0),
    Horizontal(xOdd = 1, yOdd = 0),
    Vertical(xOdd = 0, yOdd = 1),
    Diagonal(xOdd = 1, yOdd = 1),
}

/** Decodes the bit planes of one block of coefficients (ISO/IEC 15444-1, annex D), without any of the special block styles. */
internal class BlockDecoder(width: Int = 0, height: Int = 0, band: Band = Band.Low) {
    private var width: Int = 0
    private var height: Int = 0

    /** One more on every side, so that every coefficient has all of its neighbours. */
    private var stride: Int = 2
    private var flags: IntArray = IntArray(0)
    private var magnitudes: IntArray = IntArray(0)
    private var zeroContexts: IntArray = ZERO_CONTEXTS[band.ordinal]
    private val mq: MqDecoder = MqDecoder()

    init {
        if (width > 0 && height > 0) prepare(width, height, band)
    }

    /** Resizes or clears scratch buffers for decoding a block of [width] by [height] in [band]. */
    fun prepare(width: Int, height: Int, band: Band) {
        this.width = width
        this.height = height
        stride = width + 2
        val needed = stride * (height + 2)
        if (flags.size < needed) {
            flags = IntArray(needed)
            magnitudes = IntArray(needed)
        } else {
            flags.fill(0, 0, needed)
            magnitudes.fill(0, 0, needed)
        }
        zeroContexts = ZERO_CONTEXTS[band.ordinal]
    }

    /** Decodes [passes] passes, of which the first belongs to the bit plane [topPlane]. */
    fun decodePlanes(data: ByteArray, size: Int, passes: Int, topPlane: Int, offset: Int = 0) {
        mq.reset(data, offset, offset + size)
        var plane = topPlane
        var kind = PASS_CLEANUP
        repeat(passes) {
            if (plane < 0) return@repeat
            val bitMask = 1 shl plane
            when (kind) {
                PASS_SIGNIFICANCE -> significancePass(mq, bitMask)
                PASS_REFINEMENT -> refinementPass(mq, bitMask)
                else -> {
                    cleanupPass(mq, bitMask)
                    plane--
                }
            }
            kind = if (kind + 1 < PASS_KINDS) kind + 1 else 0
        }
    }

    /** Writes the decoded block directly into [out] with row stride [outStride] at ([dstX], [dstY]). */
    fun writeTo(out: IntArray, outStride: Int, dstX: Int, dstY: Int) {
        var srcRow = stride + 1
        var dstRow = dstY * outStride + dstX
        val fl = flags
        val mags = magnitudes
        repeat(height) {
            for (x in 0 until width) {
                val at = srcRow + x
                val mag = mags[at]
                out[dstRow + x] = if (fl[at] and NEGATIVE != 0) -mag else mag
            }
            srcRow += stride
            dstRow += outStride
        }
    }

    /** Decodes [passes] passes, of which the first belongs to the bit plane [topPlane], and gives [result] each coefficient. */
    fun decode(data: ByteArray, size: Int, passes: Int, topPlane: Int, result: (x: Int, y: Int, value: Int) -> Unit) {
        decodePlanes(data, size, passes, topPlane)
        var srcRow = stride + 1
        val fl = flags
        val mags = magnitudes
        for (y in 0 until height) {
            for (x in 0 until width) {
                val at = srcRow + x
                val mag = mags[at]
                result(x, y, if (fl[at] and NEGATIVE != 0) -mag else mag)
            }
            srcRow += stride
        }
    }

    private fun significancePass(bits: MqDecoder, bitMask: Int) {
        val st = stride
        for (top in 0 until height step STRIPE) {
            val rows = minOf(STRIPE, height - top)
            significanceStripe(bits, (top + 1) * st + 1, rows, bitMask)
        }
    }

    private fun significanceStripe(bits: MqDecoder, baseRow: Int, rows: Int, bitMask: Int) {
        val st = stride
        val fl = flags
        val zc = zeroContexts
        if (rows == STRIPE) {
            val st2 = st shl 1
            val st3 = st2 + st
            for (x in 0 until width) {
                val r0 = baseRow + x
                val r1 = r0 + st
                val r2 = r0 + st2
                val r3 = r0 + st3
                if (((fl[r0] or fl[r1] or fl[r2] or fl[r3]) and NEIGHBOR_BITS) == 0) continue
                significanceCell(bits, fl, zc, r0, bitMask)
                significanceCell(bits, fl, zc, r1, bitMask)
                significanceCell(bits, fl, zc, r2, bitMask)
                significanceCell(bits, fl, zc, r3, bitMask)
            }
            return
        }
        for (x in 0 until width) {
            var at = baseRow + x
            repeat(rows) {
                significanceCell(bits, fl, zc, at, bitMask)
                at += st
            }
        }
    }

    private fun significanceCell(bits: MqDecoder, fl: IntArray, zc: IntArray, at: Int, bitMask: Int) {
        val flag = fl[at]
        if (flag and SIGNIFICANT != 0 || flag and NEIGHBOR_BITS == 0) return
        val context = zc[(flag ushr ZERO_CONTEXT_SHIFT) and ZERO_CONTEXT_MASK]
        if (bits.bit(context) != 0) becomeSignificant(bits, at, bitMask)
        fl[at] = fl[at] or VISITED
    }

    private fun refinementPass(bits: MqDecoder, bitMask: Int) {
        val st = stride
        for (top in 0 until height step STRIPE) {
            val rows = minOf(STRIPE, height - top)
            refinementStripe(bits, (top + 1) * st + 1, rows, bitMask)
        }
    }

    private fun refinementStripe(bits: MqDecoder, baseRow: Int, rows: Int, bitMask: Int) {
        val st = stride
        val fl = flags
        val mags = magnitudes
        if (rows == STRIPE) {
            val st2 = st shl 1
            val st3 = st2 + st
            for (x in 0 until width) {
                val r0 = baseRow + x
                val r1 = r0 + st
                val r2 = r0 + st2
                val r3 = r0 + st3
                if (((fl[r0] or fl[r1] or fl[r2] or fl[r3]) and SIGNIFICANT) == 0) continue
                refinementCell(bits, fl, mags, r0, bitMask)
                refinementCell(bits, fl, mags, r1, bitMask)
                refinementCell(bits, fl, mags, r2, bitMask)
                refinementCell(bits, fl, mags, r3, bitMask)
            }
            return
        }
        for (x in 0 until width) {
            var at = baseRow + x
            repeat(rows) {
                refinementCell(bits, fl, mags, at, bitMask)
                at += st
            }
        }
    }

    private fun refinementCell(bits: MqDecoder, fl: IntArray, mags: IntArray, at: Int, bitMask: Int) {
        val flag = fl[at]
        if (flag and (SIGNIFICANT or VISITED) != SIGNIFICANT) return
        val context = if (flag and REFINED != 0) {
            REFINE_LATER
        } else if (flag and NEIGHBOR_BITS != 0) {
            REFINE_NEAR
        } else {
            REFINE_ALONE
        }
        if (bits.bit(context) != 0) mags[at] = mags[at] or bitMask
        fl[at] = flag or REFINED
    }

    private fun cleanupPass(bits: MqDecoder, bitMask: Int) {
        val st = stride
        for (top in 0 until height step STRIPE) {
            val rows = minOf(STRIPE, height - top)
            val baseRow = (top + 1) * st + 1
            for (x in 0 until width) cleanUpColumn(bits, bitMask, baseRow + x, rows)
        }
    }

    private fun cleanUpColumn(bits: MqDecoder, bitMask: Int, first: Int, rows: Int) {
        val st = stride
        val fl = flags
        val zc = zeroContexts
        var row = 0
        if (rows == STRIPE) {
            val f0 = fl[first]
            val f1 = fl[first + st]
            val f2 = fl[first + (st shl 1)]
            val f3 = fl[first + (st shl 1) + st]
            val orAll = f0 or f1 or f2 or f3
            val runMask = SIGNIFICANT or VISITED or NEIGHBOR_BITS
            // A column without anything near it is told in one go.
            if ((orAll and runMask) == 0) {
                if (bits.bit(MqDecoder.CONTEXT_RUN) == 0) return
                row = (bits.bit(MqDecoder.CONTEXT_UNIFORM) shl 1) or bits.bit(MqDecoder.CONTEXT_UNIFORM)
                becomeSignificant(bits, first + row * st, bitMask)
                row++
            } else if ((orAll and VISITED) == 0 && ((f0 and f1 and f2 and f3) and SIGNIFICANT) != 0) {
                return
            }
        }
        var at = first + row * st
        while (row < rows) {
            val flag = fl[at]
            if (flag and (SIGNIFICANT or VISITED) == 0) {
                val ctx = zc[(flag ushr ZERO_CONTEXT_SHIFT) and ZERO_CONTEXT_MASK]
                if (bits.bit(ctx) != 0) becomeSignificant(bits, at, bitMask)
            } else if (flag and VISITED != 0) {
                fl[at] = flag and VISITED.inv()
            }
            at += st
            row++
        }
    }

    private fun becomeSignificant(bits: MqDecoder, at: Int, bitMask: Int) {
        val fl = flags
        val st = stride
        val above = at - st
        val below = at + st
        val across = (sign(fl[at - 1]) + sign(fl[at + 1])).coerceIn(-1, 1)
        val along = (sign(fl[above]) + sign(fl[below])).coerceIn(-1, 1)
        val place = across * SIGN_ROW + along
        val context = SIGN_FIRST + if (place < 0) SIGN_CONTEXTS[-place] else SIGN_CONTEXTS[place]
        val negative = bits.bit(context) != (if (place < 0) 1 else 0)
        magnitudes[at] = bitMask
        fl[at] = fl[at] or if (negative) SIGNIFICANT or NEGATIVE else SIGNIFICANT
        fl[above - 1] += CORNER_INC
        fl[above] += ALONG_INC
        fl[above + 1] += CORNER_INC
        fl[at - 1] += ACROSS_INC
        fl[at + 1] += ACROSS_INC
        fl[below - 1] += CORNER_INC
        fl[below] += ALONG_INC
        fl[below + 1] += CORNER_INC
    }

    private fun sign(flag: Int): Int = (flag and SIGNIFICANT) * (1 - (flag and NEGATIVE))

    private companion object {
        const val STRIPE = 4
        const val PASS_SIGNIFICANCE = 0
        const val PASS_REFINEMENT = 1
        const val PASS_CLEANUP = 2
        const val PASS_KINDS = 3

        const val SIGNIFICANT = 1
        const val NEGATIVE = 2
        const val VISITED = 4
        const val REFINED = 8
        const val ZERO_CONTEXT_SHIFT = 5
        const val ZERO_CONTEXT_MASK = 0x7F
        const val ZERO_CONTEXT_SIZE = 128
        const val ACROSS_INC = 1 shl 5
        const val ALONG_INC = 1 shl 7
        const val CORNER_INC = 1 shl 9
        const val NEIGHBOR_BITS = ZERO_CONTEXT_MASK shl ZERO_CONTEXT_SHIFT

        const val REFINE_ALONE = 14
        const val REFINE_NEAR = 15
        const val REFINE_LATER = 16

        const val SIGN_FIRST = 9
        const val SIGN_ROW = 3

        /** Table D.3 by three times the horizontal sign plus the vertical one. The negative half is the same, with the sign turned. */
        val SIGN_CONTEXTS = intArrayOf(0, 1, 2, 3, 4)

        val ZERO_CONTEXTS: Array<IntArray> = Array(Band.entries.size) { ordinal ->
            val band = Band.entries[ordinal]
            IntArray(ZERO_CONTEXT_SIZE) { packed ->
                val across = (packed and 3).coerceAtMost(2)
                val along = ((packed ushr 2) and 3).coerceAtMost(2)
                val corners = (packed ushr 4).coerceAtMost(4)
                when (band) {
                    Band.Low, Band.Vertical -> straightContext(across, along, corners)
                    Band.Horizontal -> straightContext(along, across, corners)
                    Band.Diagonal -> diagonalContext(across + along, corners)
                }
            }
        }

        /** Table D.1 for parts with horizontal or vertical detail. */
        private fun straightContext(main: Int, other: Int, corners: Int): Int {
            val besideBoth = 8
            val besideOne = 5
            return when {
                main == 2 -> besideBoth
                main == 1 && other > 0 -> besideOne + 2
                main == 1 -> besideOne + minOf(corners, 1)
                other > 0 -> 2 + other
                else -> minOf(corners, 2)
            }
        }

        /** Table D.1 for the part with diagonal detail. */
        private fun diagonalContext(sides: Int, corners: Int): Int {
            val oneCorner = 3
            val twoCorners = 6
            val manyCorners = 8
            return when (corners) {
                0 -> minOf(sides, 2)
                1 -> oneCorner + minOf(sides, 2)
                2 -> twoCorners + minOf(sides, 1)
                else -> manyCorners
            }
        }
    }
}
