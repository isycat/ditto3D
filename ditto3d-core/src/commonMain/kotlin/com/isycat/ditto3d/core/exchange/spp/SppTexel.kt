package com.isycat.ditto3d.core.exchange.spp

import kotlin.math.log2
import kotlin.math.sqrt

/**
 * What one pixel of the texture covers of a tip, in half widths of the tip: the step to the next one on the right is [acrossX] and
 * [acrossY] on the axes of the tip, and the step to the one below is [downX] and [downY].
 */
internal class SppTexel(val acrossX: Float, val acrossY: Float, val downX: Float, val downY: Float) {
    /** How large it is on average. */
    val size: Float = sqrt((acrossX * acrossX + acrossY * acrossY + downX * downX + downY * downY) / 2)

    /** Whether a picture that is [pixels] wide gets so small on it that it is read in several places. */
    fun shrinks(pixels: Int): Boolean = size / 2 * pixels > SHRUNK

    /**
     * Which of the smaller versions of a picture that is [pixels] wide the places are read in, each half as wide as the one before.
     * [across] is how many of them there are side by side.
     */
    fun versionOf(pixels: Int, across: Int = APART): Float = log2(size / 2 * pixels / across).coerceAtLeast(0f)

    /** The places around the middle [x], [y] of the pixel that count for it, and how much each does. */
    inline fun eachReading(x: Float, y: Float, read: (x: Float, y: Float, share: Float) -> Unit) {
        for (reading in SHARES.indices) {
            val across = ACROSS[reading]
            val down = DOWN[reading]
            val share = SHARES[reading]
            if (share > 0f) read(x + across * acrossX + down * downX, y + across * acrossY + down * downY, share)
        }
    }

    companion object {
        /** The places are a third of a pixel apart. */
        const val APART = 3

        /** From the upper left to the lower right. The last one really doesn't count. */
        val SHARES = floatArrayOf(0.0625f, 0.125f, 0.0625f, 0.125f, 0.3125f, 0.125f, 0.0625f, 0.125f, 0f)

        /** Where the places are, in pixels from the middle. */
        val ACROSS = FloatArray(APART * APART) { (it % APART - 1f) / APART }
        val DOWN = FloatArray(APART * APART) { (it / APART - 1f) / APART }

        /** Pictures at their own size are read once, and at 2.4 pixels to one in several places. In between it isn't known. */
        private const val SHRUNK = 1.5f

        /** One that lies on the tip without being turned. */
        fun upright(size: Float) = SppTexel(size, 0f, 0f, -size)
    }
}
