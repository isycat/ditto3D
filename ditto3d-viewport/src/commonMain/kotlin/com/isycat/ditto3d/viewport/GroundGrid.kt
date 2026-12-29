package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.OrbitCamera
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.tan

private const val HALF = 0.5f
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val TEN = 10.0
private const val MIN_GRID_STEP = 0.01

/** The least distance between two lines, seen from above. */
private const val LINES_APART_DP = 28.0
private const val REACH_LINES = 100f
private const val REACH_BEYOND_MIDDLE = 2.5f
private const val GRID_GRAZING_EPS = 1e-6f
private val GRID_STEPS = doubleArrayOf(1.0, 2.0, 5.0, 10.0)

internal class GroundGrid(camera: OrbitCamera, w: Int, h: Int, pixelsPerDp: Float = 1f) {
    private val aspect = w.toFloat() / h.toFloat()
    val halfH = tan(camera.fovDegrees * HALF * DEG_TO_RAD)
    val halfW = halfH * aspect
    val eye = camera.eye
    val fwd = camera.forward()
    val right = camera.right()
    val up = camera.up()
    val minorStep: Float

    /** Where the middle of the view meets the ground. */
    val centerX: Float
    val centerZ: Float

    /** How far the grid goes from the ground under the camera while it doesn't keep to the objects. */
    val reach: Float

    init {
        // Not the distance to the ground, which changes while the camera turns.
        val worldPerPixel = (2.0 * halfH * camera.gridDistance) / max(h, 1).toDouble()
        val rawStep = max(worldPerPixel * LINES_APART_DP * pixelsPerDp, MIN_GRID_STEP)
        val decade = TEN.pow(floor(log10(rawStep)))
        minorStep = (GRID_STEPS.first { it * decade >= rawStep } * decade).toFloat()
        reach = rawStep.toFloat() * REACH_LINES + camera.gridDistance * REACH_BEYOND_MIDDLE
        val hitT = if (abs(fwd.y) > GRID_GRAZING_EPS) -eye.y / fwd.y else -1f
        centerX = if (hitT >= 0f) eye.x + fwd.x * hitT else eye.x
        centerZ = if (hitT >= 0f) eye.z + fwd.z * hitT else eye.z
    }
}
