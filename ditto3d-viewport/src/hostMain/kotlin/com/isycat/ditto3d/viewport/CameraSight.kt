package com.isycat.ditto3d.viewport

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.isycat.compose.ditto.Ray
import com.isycat.compose.ditto.Sight
import com.isycat.compose.ditto.Turn
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import com.isycat.compose.ditto.Vec3 as SharedVec3

/** How the shared handles see the scene through [camera], in a view of [size] pixels. */
internal class CameraSight(private val camera: OrbitCamera, private val size: Size) : Sight {
    private val viewProjection = camera.viewProjectionMatrix(size.width / size.height)

    override val turn: Turn = Turn(camera.forward().shared(), camera.right().shared())

    override fun at(point: SharedVec3): Offset? = at(Vec3(point.x.toFloat(), point.y.toFloat(), point.z.toFloat()))

    fun at(point: Vec3): Offset? {
        val m = viewProjection
        val w = m[3] * point.x + m[7] * point.y + m[11] * point.z + m[15]
        if (w <= MIN_CLIP_W) return null
        val x = (m[0] * point.x + m[4] * point.y + m[8] * point.z + m[12]) / w
        val y = (m[1] * point.x + m[5] * point.y + m[9] * point.z + m[13]) / w
        return Offset((x * HALF + HALF) * size.width, (HALF - y * HALF) * size.height)
    }

    /** How much of the scene one pixel across the view is at [point]. */
    fun unitsPerPixel(point: Vec3): Float? {
        val here = at(point) ?: return null
        val aside = at(point + camera.right()) ?: return null
        return (aside - here).getDistance().takeIf { it > 0f }?.let { 1f / it }
    }

    override fun ray(pixel: Offset): Ray {
        val ray = camera.screenRay(pixel.x / size.width, pixel.y / size.height, size.width / size.height)
        return Ray(ray.origin.shared(), ray.direction.shared())
    }

    private companion object {
        const val MIN_CLIP_W = 1e-4f
        const val HALF = 0.5f
    }
}

internal fun Vec3.shared(): SharedVec3 = SharedVec3(x.toDouble(), y.toDouble(), z.toDouble())
