package com.isycat.ditto3d.core.brushes

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * ditto3D's own tip for one that paintings of other programs name, or null without one. [settings] has the settings that the painting
 * changed. The picture has [size] rows from the top down and is the same every time.
 */
fun stockTip(name: String, settings: Map<String, Float>, size: Int): FloatArray? = when (name) {
    "alpha_dirt_03" -> {
        val usual = DirtTip()
        DirtTip(
            hardness = settings["hardness"] ?: usual.hardness,
            shape = settings["shape"] ?: usual.shape,
            isInverted = settings["invert"]?.let { it != 0f } ?: usual.isInverted,
        ).draw(size)
    }
    "alpha_scratches_01" -> {
        val usual = ScratchesTip()
        ScratchesTip(
            hardness = settings["hardness"] ?: usual.hardness,
            number = settings["number"]?.toInt() ?: usual.number,
            width = settings["width"] ?: usual.width,
            length = settings["length"] ?: usual.length,
            turn = settings["turn"] ?: usual.turn,
            turnVariation = settings["turnVariation"] ?: usual.turnVariation,
        ).draw(size)
    }
    else -> null
}

/** ditto3D's own picture for one that tips of other programs show, or null without one. Its rows go from the top down. */
fun stockPicture(name: String, size: Int): FloatArray? = when (name) {
    "Kyle Brush Presets alpha 41" -> SpongeTip.draw(size)
    "Kyle Brush Presets alpha 50" -> DropsTip.draw(size)
    else -> null
}

/**
 * A blot with a solid middle and ragged edges that fray into upright splinters and a few loose specks. A larger [shape] makes it
 * smaller, and a lower [hardness] leaves only streaks of it.
 */
internal class DirtTip(val hardness: Float = 1f, val shape: Float = USUAL_SHAPE, val isInverted: Boolean = true) {
    fun draw(size: Int): FloatArray {
        val edge = reach()
        val hardnessOffset = 2f * hardness - 1f
        return tipPicture(size) { x, y ->
            val inside = ramp(from = -SOFT, to = SOFT, edge + frayed(x, y) - squareAway(x, y))
            if (inside == 0f) {
                0f
            } else {
                val n = layered(x * 25f, y * 2f, 307, layers = 1)
                val streak = n * n * STREAKS
                // Soft ones only leave a few streaks.
                inside * (streak + hardnessOffset).coerceIn(0f, 1f)
            }
        }
    }

    /** How far the blot reaches from the middle, before it frays. */
    private fun reach(): Float {
        val largest = 1.2f
        val smallest = 0.27f
        val uninverted = 0.2f
        val edge = if (shape < USUAL_SHAPE) {
            mix(largest, USUAL_REACH, shape / USUAL_SHAPE)
        } else {
            mix(USUAL_REACH, smallest, (shape - USUAL_SHAPE) / (1f - USUAL_SHAPE))
        }
        return if (isInverted) edge else edge + uninverted
    }

    /** Distance from the middle in a square with slightly round corners (L8 norm). */
    private fun squareAway(x: Float, y: Float): Float {
        val x2 = x * x
        val x4 = x2 * x2
        val y2 = y * y
        val y4 = y2 * y2
        return sqrt(sqrt(sqrt(x4 * x4 + y4 * y4)))
    }

    /** How much further the blot reaches at a place than it does on average. */
    private fun frayed(x: Float, y: Float): Float {
        val middle = 0.5f
        val bent = x + (noise(x * 20f, y * 20f, 311) - middle) * 0.03f
        val bulges = (layered(x * 2.5f, y * 2.5f, 313, layers = 3) - middle) * 0.22f
        val splinters = (noise(bent * 26f, y * 4f, 317) - middle) * 0.18f + (noise(bent * 55f, y * 10f, 331) - middle) * 0.15f
        val crumbs = (noise(x * 70f, y * 45f, 337) - middle) * 0.16f
        val specks = max(0f, noise(bent * 48f, y * 24f, 347) - 0.72f) * 1.5f * smooth(from = 0.98f, to = 0.8f, max(abs(x), abs(y)))
        return bulges + splinters + crumbs + specks
    }

    private companion object {
        const val USUAL_SHAPE = 0.47f
        const val USUAL_REACH = 0.67f
        const val STREAKS = 0.83f
        const val SOFT = 0.01f
    }
}

/**
 * A tuft of thin lines that opens upwards and leans a little to the right. They fade to their ends and sides. [turn] and [turnVariation]
 * count in full turns, and without variation all lines stand upright.
 */
internal class ScratchesTip(
    val hardness: Float = 0.5f,
    val number: Int = 10,
    val width: Float = 0.1f,
    val length: Float = 2f,
    val turn: Float = 0f,
    val turnVariation: Float = 0.1f,
) {
    fun draw(size: Int): FloatArray {
        val most = 100
        val invHalfLength = 2f / (length * LENGTH_OF_ONE)
        val invHalfWidth = 2f / (width * WIDTH_OF_ONE)
        val lines = Array(number.coerceIn(0, most)) { line ->
            val aside = eitherWay(line, seed = 7122)
            val lean = LEAN + FAN * aside + STRAY * eitherWay(line, seed = 7116)
            val angle = (turn - turnVariation * lean) * 2f * PI.toFloat()
            val c = cos(angle)
            val s = sin(angle)
            Line(
                x = aside * SPREAD,
                y = RISE + eitherWay(line, seed = 7130) * CLIMB,
                cosLen = c * invHalfLength,
                sinLen = s * invHalfLength,
                cosWid = c * invHalfWidth,
                sinWid = s * invHalfWidth,
            )
        }
        val hardnessScale = 2f * hardness
        return tipPicture(size) { x, y ->
            var strongest = 0f
            for (i in lines.indices) {
                val v = lines[i].at(x, y)
                if (v > strongest) strongest = v
            }
            (strongest * hardnessScale).coerceIn(0f, 1f)
        }
    }

    private fun eitherWay(line: Int, seed: Int) = random(line, 0, seed) * 2f - 1f

    /** A line that goes on at the lower edge where it leaves the upper one. */
    private class Line(
        private val x: Float,
        private val y: Float,
        private val cosLen: Float,
        private val sinLen: Float,
        private val cosWid: Float,
        private val sinWid: Float,
    ) {
        fun at(atX: Float, atY: Float): Float {
            val dx = atX - x
            val dy = atY - y
            return maxOf(part(dx, dy), part(dx, dy - 2f), part(dx, dy + 2f))
        }

        private fun part(dx: Float, dy: Float): Float {
            val along = dy * cosLen - dx * sinLen
            if (abs(along) >= 1f) return 0f
            val beside = dx * cosWid + dy * sinWid
            if (abs(beside) >= 1f) return 0f
            return (1f - along * along) * (1f - beside * beside)
        }
    }

    private companion object {
        const val LENGTH_OF_ONE = 0.635f
        const val WIDTH_OF_ONE = 0.47f
        const val SPREAD = 0.5f

        /** How high the middle of the tuft is, and how far lines are moved up and down from there. */
        const val RISE = 0.12f
        const val CLIMB = 0.4f

        /** How much all lines lean to the right, how much more those at the right do, and how much each strays from that. */
        const val LEAN = 0.336f
        const val FAN = 0.76f
        const val STRAY = 0.2f
    }
}

/** A picture with rows from the top down, whose [value] is asked for with x and y from -1 to 1, y upwards. */
internal inline fun tipPicture(size: Int, value: (x: Float, y: Float) -> Float): FloatArray {
    val out = FloatArray(size * size)
    val invSize = 1f / size
    val step = 2f * invSize
    val xStart = invSize - 1f
    var idx = 0
    for (row in 0 until size) {
        val y = 1f - (row * 2 + 1f) * invSize
        var x = xStart
        repeat(size) {
            out[idx++] = value(x, y)
            x += step
        }
    }
    return out
}
