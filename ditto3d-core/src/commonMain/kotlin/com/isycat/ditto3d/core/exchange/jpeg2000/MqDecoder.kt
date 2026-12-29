package com.isycat.ditto3d.core.exchange.jpeg2000

/** The arithmetic decoder of JPEG 2000 (ISO/IEC 15444-1, annex C). It reads the bytes of [data] from [start] to [end]. */
internal class MqDecoder(data: ByteArray = ByteArray(0), start: Int = 0, end: Int = 0) {
    /** Packed `(state shl 1) or mps` per context so the fast path touches one array. */
    private val states = IntArray(CONTEXTS)
    private var data: ByteArray = data
    private var end: Int = end
    private var position = start
    private var currentByte = BYTE_MASK
    private var code = 0
    private var interval = FULL
    private var bitsLeft = 0

    init {
        if (end > start) reset(data, start, end)
    }

    /** Reinitializes the decoder to read [data] from [start] to [end] without reallocating state tables. */
    fun reset(data: ByteArray, start: Int, end: Int) {
        this.data = data
        this.end = end
        this.position = start
        states.fill(0)
        states[0] = STATE_FIRST_ZERO shl 1
        states[CONTEXT_RUN] = STATE_RUN shl 1
        states[CONTEXT_UNIFORM] = STATE_UNIFORM shl 1
        currentByte = byteAt(start)
        code = currentByte shl CODE_BITS
        interval = FULL
        bitsLeft = 0
        readByte()
        code = code shl INITIAL_SHIFT
        bitsLeft -= INITIAL_SHIFT
    }

    /** Behind the end there is nothing but ones, as the standard has it. */
    private fun byteAt(at: Int): Int = if (at < end) data[at].toInt() and BYTE_MASK else BYTE_MASK

    private fun readByte() {
        val next = byteAt(position + 1)
        if (currentByte != BYTE_MASK) {
            position++
            currentByte = next
            code += next shl Byte.SIZE_BITS
            bitsLeft = Byte.SIZE_BITS
        } else if (next > LAST_STUFFED) {
            code += BYTE_MASK shl Byte.SIZE_BITS
            bitsLeft = Byte.SIZE_BITS
        } else {
            position++
            currentByte = next
            code += next shl (Byte.SIZE_BITS + 1)
            bitsLeft = Byte.SIZE_BITS - 1
        }
    }

    fun bit(context: Int): Int {
        val ctx = states[context]
        val estimate = QE_BY_CTX[ctx]
        interval -= estimate
        val lower = code ushr CODE_BITS < estimate
        if (!lower) {
            code -= estimate shl CODE_BITS
            if (interval and FULL != 0) return ctx and 1
        }
        // The smaller part of the interval belongs to the less likely bit, whichever of the two that is.
        val expected = lower == (interval < estimate)
        if (lower) interval = estimate
        val mps = ctx and 1
        val bit = if (expected) mps else mps xor 1
        states[context] = if (expected) NEXT_MPS_CTX[ctx] else NEXT_LPS_CTX[ctx]
        val needed = interval.countLeadingZeroBits() - CODE_BITS
        if (bitsLeft >= needed) {
            interval = interval shl needed
            code = code shl needed
            bitsLeft -= needed
        } else {
            renormalizeSlow(needed)
        }
        return bit
    }

    private fun renormalizeSlow(initialNeeded: Int) {
        var needed = initialNeeded
        while (needed > 0) {
            if (bitsLeft == 0) readByte()
            val step = minOf(bitsLeft, needed)
            interval = interval shl step
            code = code shl step
            bitsLeft -= step
            needed -= step
        }
    }

    companion object {
        const val CONTEXT_RUN = 17
        const val CONTEXT_UNIFORM = 18
        private const val CONTEXTS = 19
        private const val STATE_FIRST_ZERO = 4
        private const val STATE_RUN = 3
        private const val STATE_UNIFORM = 46
        private const val CODE_BITS = 16
        private const val INITIAL_SHIFT = 7
        private const val FULL = 0x8000
        private const val BYTE_MASK = 0xFF
        private const val LAST_STUFFED = 0x8F
        private const val SWITCH_STATE_A = 6
        private const val SWITCH_STATE_B = 14

        /** Table C.2: the estimate for the less likely bit in each state, and the states that follow. */
        private val ESTIMATES = intArrayOf(
            0x5601, 0x3401, 0x1801, 0x0AC1, 0x0521, 0x0221, 0x5601, 0x5401, 0x4801, 0x3801, 0x3001, 0x2401, 0x1C01, 0x1601, 0x5601, 0x5401,
            0x5101, 0x4801, 0x3801, 0x3401, 0x3001, 0x2801, 0x2401, 0x2201, 0x1C01, 0x1801, 0x1601, 0x1401, 0x1201, 0x1101, 0x0AC1, 0x09C1,
            0x08A1, 0x0521, 0x0441, 0x02A1, 0x0221, 0x0141, 0x0111, 0x0085, 0x0049, 0x0025, 0x0015, 0x0009, 0x0005, 0x0001, 0x5601,
        )
        private val AFTER_LIKELY = intArrayOf(
            1, 2, 3, 4, 5, 38, 7, 8, 9, 10, 11, 12, 13, 29, 15, 16, 17, 18, 19, 20, 21, 22, 23, 24,
            25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 44, 45, 45, 46,
        )
        private val AFTER_UNLIKELY = intArrayOf(
            1, 6, 9, 12, 29, 33, 6, 14, 14, 14, 17, 18, 20, 21, 14, 14, 15, 16, 17, 18, 19, 19, 20, 21,
            22, 23, 24, 25, 26, 27, 28, 29, 30, 31, 32, 33, 34, 35, 36, 37, 38, 39, 40, 41, 42, 43, 46,
        )
        private val QE_BY_CTX = IntArray(ESTIMATES.size * 2) { ESTIMATES[it ushr 1] }
        private val NEXT_MPS_CTX = IntArray(ESTIMATES.size * 2) { (AFTER_LIKELY[it ushr 1] shl 1) or (it and 1) }
        private val NEXT_LPS_CTX = IntArray(ESTIMATES.size * 2) { packed ->
            val state = packed ushr 1
            val mps = packed and 1
            val flip = if (state == 0 || state == SWITCH_STATE_A || state == SWITCH_STATE_B) 1 else 0
            (AFTER_UNLIKELY[state] shl 1) or (mps xor flip)
        }
    }
}
