package com.isycat.ditto3d.core.brushes

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Mottled round blots with a grainy fringe, as a sponge leaves them: a few large ones and many small ones. */
internal object SpongeTip {
    private const val SEED = 5231
    private const val SMALL_BLOTS = 14
    private const val REACH = 0.86f
    private const val FRINGE_RADIUS_SCALE = 6f
    private const val MIN_STRENGTH = 0.1f
    private const val MAX_STRENGTH = 0.95f
    private const val EDGE_OUTER = -0.012f
    private const val EDGE_INNER = 0.03f
    private const val MAX_FRINGE = 0.301f

    private class Blot(val x: Float, val y: Float, val radius: Float, val squash: Float, val strength: Float) {
        val fringeScale = min(1f, radius * FRINGE_RADIUS_SCALE)
        val maxReachSq = (radius + MAX_FRINGE * fringeScale - EDGE_OUTER).let { it * it }
    }

    private val large = listOf(
        Blot(x = 0.3f, y = -0.02f, radius = 0.33f, squash = 1.1f, strength = 0.85f),
        Blot(x = -0.42f, y = -0.5f, radius = 0.24f, squash = 0.9f, strength = 0.8f),
        Blot(x = 0.52f, y = 0.62f, radius = 0.17f, squash = 1f, strength = 0.95f),
    )
    private val small = List(SMALL_BLOTS) { blot ->
        Blot(
            x = (random(blot, 0, SEED + 2) * 2f - 1f) * REACH,
            y = (random(blot, 0, SEED + 3) * 2f - 1f) * REACH,
            radius = 0.04f + 0.1f * random(blot, 0, SEED + 1).let { it * it },
            squash = 0.85f + 0.3f * random(blot, 0, SEED + 4),
            strength = 1f + 0.3f * random(blot, 0, SEED + 5),
        )
    }
    private val blots = (large + small).toTypedArray()

    fun draw(size: Int): FloatArray = tipPicture(size) { x, y ->
        var fringeReady = false
        var fringe = 0f
        var mottleReady = false
        var mottle = 0f
        var strongest = 0f
        for (i in blots.indices) {
            val blot = blots[i]
            val dx = x - blot.x
            val dy = (y - blot.y) * blot.squash
            val distSq = dx * dx + dy * dy
            if (distSq >= blot.maxReachSq) continue
            if (!fringeReady) {
                fringe = fringeAt(x, y)
                fringeReady = true
            }
            val hit = ramp(from = EDGE_OUTER, to = EDGE_INNER, blot.radius - sqrt(distSq) + fringe * blot.fringeScale)
            if (hit > 0f) {
                if (!mottleReady) {
                    mottle = mottleAt(x, y)
                    mottleReady = true
                }
                val v = hit * (mottle * blot.strength).coerceIn(MIN_STRENGTH, MAX_STRENGTH)
                if (v > strongest) strongest = v
            }
        }
        if (strongest == 0f) 0f else strongest * smooth(from = 1f, to = 0.95f, max(abs(x), abs(y)))
    }

    private fun fringeAt(x: Float, y: Float): Float {
        val wave = bend(x * 6f, y * 6f, SEED + 50) * 0.3f
        return wave + grain(x, y)
    }

    private fun mottleAt(x: Float, y: Float): Float {
        val base = 0.42f
        val variation = bend(x * 30f, y * 30f, SEED + 70) * 1.05f
        return base + variation
    }

    private fun grain(x: Float, y: Float): Float {
        val middle = 0.5f
        val coarse = (noise(x * 30f, y * 30f, SEED + 60) - middle) * 0.1f
        val fine = (noise(x * 62f, y * 62f, SEED + 61) - middle) * 0.13f
        val finest = (noise(x * 120f, y * 120f, SEED + 62) - middle) * 0.07f
        return coarse + fine + finest
    }
}

/** Separate, slightly dented drops with sharp edges, one of them large. */
internal object DropsTip {
    private const val SEED = 2203
    private const val DROPS = 12
    private const val SLANT = PI.toFloat() / 5
    private const val DENT_SCALE = 1.3f
    private const val DENT_BASE = 0.75f
    private const val DENT_HALF = 0.5f
    private const val MAX_DENT_RADIUS = 1.25f

    private class Drop(val x: Float, val y: Float, val radius: Float, val dents: Float)

    private val drops = Array(DROPS) { drop ->
        val along = (random(drop, 0, SEED + 1) * 2f - 1f) * 0.86f
        val beside = (random(drop, 0, SEED + 2) * 2f - 1f) * 0.42f
        Drop(
            x = along * cos(SLANT) - beside * sin(SLANT),
            y = along * sin(SLANT) + beside * cos(SLANT),
            radius = if (drop == 0) 0.095f else 0.014f + 0.045f * random(drop, 0, SEED + 3),
            dents = drop * 7f,
        )
    }

    fun draw(size: Int): FloatArray {
        val soft = 1f / size
        val halfSoft = soft * DENT_HALF
        return tipPicture(size) { x, y ->
            var strongest = 0f
            for (i in drops.indices) {
                val drop = drops[i]
                val dx = x - drop.x
                val dy = y - drop.y
                val maxReach = drop.radius * MAX_DENT_RADIUS + soft
                if (abs(dx) > maxReach || abs(dy) > maxReach) continue
                val away = sqrt(dx * dx + dy * dy)
                if (away >= maxReach) continue
                val invNearest = DENT_SCALE / max(away, halfSoft)
                val dent = noise(dx * invNearest + drop.dents, dy * invNearest, SEED + 9)
                val hit = ramp(from = -soft, to = soft, drop.radius * (DENT_BASE + dent * DENT_HALF) - away)
                if (hit > strongest) strongest = hit
            }
            if (strongest == 0f) {
                0f
            } else {
                val grain = 0.8f + 0.2f * noise(x * 60f, y * 60f, SEED + 20)
                strongest * grain
            }
        }
    }
}
