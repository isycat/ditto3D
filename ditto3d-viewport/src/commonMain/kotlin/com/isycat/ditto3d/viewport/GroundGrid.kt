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
private const val GRID_TARGET_PX = 28.0
private const val GRID_LINES_HALF = 40f
private const val GRID_LEVEL_MIN = 0.02
private const val GRID_GRAZING_EPS = 1e-6f
private val GRID_STEPS = doubleArrayOf(1.0, 2.0, 5.0, 10.0)

internal class GroundGrid(camera: OrbitCamera, w: Int, h: Int) {
    private val aspect = w.toFloat() / h.toFloat()
    val halfH = tan(camera.fovDegrees * HALF * DEG_TO_RAD)
    val halfW = halfH * aspect
    val eye = camera.eye
    val fwd = camera.forward()
    val right = camera.right()
    val up = camera.up()
    val minorStep: Float
    val centerX: Float
    val centerZ: Float
    val fadeRadius: Float

    init {
        val isOrtho = camera.isOrthographic
        // Match dittoCAD Grid.kt: groundDepth = abs(eye.y) / max(abs(fwd.y), 0.02), centered on ground hit.
        val groundDepth = if (isOrtho) {
            camera.distance.toDouble()
        } else {
            abs(eye.y.toDouble()) / max(abs(fwd.y.toDouble()), GRID_LEVEL_MIN)
        }
        val worldPerPixel = (2.0 * halfH * groundDepth) / max(h, 1).toDouble()
        val rawStep = max(worldPerPixel * GRID_TARGET_PX, MIN_GRID_STEP)
        val decade = TEN.pow(floor(log10(rawStep)))
        minorStep = (GRID_STEPS.first { it * decade >= rawStep } * decade).toFloat()
        fadeRadius = minorStep * GRID_LINES_HALF
        val hitT = if (abs(fwd.y) > GRID_GRAZING_EPS) -eye.y / fwd.y else -1f
        centerX = if (hitT >= 0f) eye.x + fwd.x * hitT else eye.x
        centerZ = if (hitT >= 0f) eye.z + fwd.z * hitT else eye.z
    }
}
