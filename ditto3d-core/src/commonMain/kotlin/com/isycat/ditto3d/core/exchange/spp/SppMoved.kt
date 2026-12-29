package com.isycat.ditto3d.core.exchange.spp

/** Stamps that move paint together. */
internal interface SppMove {
    val stamps: List<SppStamp>

    /**
     * Tells [found] where that comes from what lands on [pixel], which a stamp reached on a [triangle]. Nothing is found where all stays as
     * it is. What the two numbers mean is up to the move. Several processor cores ask at once.
     */
    fun findSource(pixel: Int, triangle: Int, found: SppFound)
}

internal fun interface SppFound {
    fun at(x: Float, y: Float)
}

/** The pixels in one band of the texture that moves change, and where each gets its paint from. */
internal class SppMovedPixels {
    private var pixels = IntArray(START)
    private var amounts = FloatArray(START)
    private var x = FloatArray(START)
    private var y = FloatArray(START)
    private var size = 0
    private val ends = ArrayList<Int>()

    fun add(pixel: Int, amount: Float, fromX: Float, fromY: Float) {
        if (size == pixels.size) {
            pixels = pixels.copyOf(size * 2)
            amounts = amounts.copyOf(size * 2)
            x = x.copyOf(size * 2)
            y = y.copyOf(size * 2)
        }
        pixels[size] = pixel
        amounts[size] = amount
        x[size] = fromX
        y[size++] = fromY
    }

    /** What follows belongs to the next move. */
    fun next() {
        ends += size
    }

    fun clear() {
        size = 0
        ends.clear()
    }

    /** Visits what the move with this [number] since the last [clear] changes. */
    fun each(number: Int, visit: (pixel: Int, amount: Float, x: Float, y: Float) -> Unit) {
        for (i in (if (number == 0) 0 else ends[number - 1]) until ends[number]) visit(pixels[i], amounts[i], x[i], y[i])
    }

    private companion object {
        const val START = 1024
    }
}

/** Paint that was taken from a [canvas] and not put down yet, so that nothing takes what has just been moved. */
internal class SppTakenPaint(private val canvas: SppCanvas) {
    private val components = canvas.components
    private var pixels = IntArray(START)
    private var amounts = FloatArray(START)
    private var covered = FloatArray(START)
    private var values = FloatArray(START * components)
    private var size = 0

    /** Keeps [color] for a [pixel], which it goes to as far as [amount] says. It covers as much as [coverage]. */
    inline fun add(pixel: Int, amount: Float, coverage: Float, color: (Int) -> Float) {
        if (size == pixels.size) grow()
        pixels[size] = pixel
        amounts[size] = amount
        covered[size] = coverage
        for (c in 0 until components) values[size * components + c] = color(c)
        size++
    }

    private fun grow() {
        pixels = pixels.copyOf(size * 2)
        amounts = amounts.copyOf(size * 2)
        covered = covered.copyOf(size * 2)
        values = values.copyOf(size * 2 * components)
    }

    /** Puts everything where it goes. Each pixel is shown to [change] just before. */
    inline fun putDown(change: (pixel: Int) -> Unit = {}) {
        for (i in 0 until size) {
            change(pixels[i])
            canvas.approach(pixels[i], amounts[i], covered[i]) { values[i * components + it] }
        }
        size = 0
    }

    private companion object {
        const val START = 1024
    }
}

/** Remembers how the pixels of a [canvas] that a stroke changes were before it. */
internal class SppUndo(private val canvas: SppCanvas) {
    private val old = SppCanvas(canvas.width, canvas.height, canvas.components)
    private val isKept = BooleanArray(canvas.coverage.size)
    private var pixels = IntArray(START)
    private var size = 0

    fun keep(pixel: Int) {
        if (isKept[pixel]) return
        isKept[pixel] = true
        if (size == pixels.size) pixels = pixels.copyOf(size * 2)
        pixels[size++] = pixel
        old.coverage[pixel] = canvas.coverage[pixel]
        for (at in pixel * canvas.components until (pixel + 1) * canvas.components) old.values[at] = canvas.values[at]
    }

    /** Takes back that [part] of all changes, and forgets them. */
    fun takeBack(part: Float) {
        for (i in 0 until size) {
            val pixel = pixels[i]
            canvas.approach(pixel, part, old.coverage[pixel]) { old.values[pixel * canvas.components + it] }
            isKept[pixel] = false
        }
        size = 0
    }

    private companion object {
        const val START = 1024
    }
}
