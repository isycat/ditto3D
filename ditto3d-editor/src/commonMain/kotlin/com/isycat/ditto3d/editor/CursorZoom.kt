package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.zoomToward
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Zooms toward the surface under the pointer, which the kernel finds. Zooms that come while it looks go together.
 * What it found stays under the pointer as the view comes nearer, so further zooms at the same place don't wait.
 * A busy kernel holds no zoom up for longer than [PATIENCE_MILLIS]: the bounds of the objects stand in for it.
 */
internal class CursorZoom(private val doc: CameraDocument) {
    private var aim: Aim? = null
    private var waiting: Waiting? = null
    private var looking: Job? = null

    fun zoom(factor: Float, normX: Float, normY: Float) {
        // A look that failed or was cancelled leaves its zooms behind.
        val before = waiting?.takeIf { looking?.isActive == true }
        val at = Place(normX, normY)
        waiting = Waiting((before?.factor ?: 1f) * factor, at)
        val known = aim?.takeIf { it.at == at && it.camera == doc.camera }
        aim = known
        if (known != null) zoomWaiting(at, known.under)
        if (looking?.isActive != true) look(at)
    }

    private fun look(at: Place) {
        val seenFrom = doc.camera
        looking = doc.cameraScope.launch {
            val standIn = launch {
                while (true) {
                    delay(PATIENCE_MILLIS)
                    waiting?.let { zoomWaiting(it.at, likelyUnder(it.at)) }
                }
            }
            val ray = seenFrom.screenRay(at.normX, at.normY, doc.viewportAspect())
            val hit = doc.raycaster.raycastScene(ray.toQuery())?.hit
            standIn.cancel()
            val under = if (hit != null) Vec3(hit.posX, hit.posY, hit.posZ) else doc.camera.groundNear(ray)
            val stillThere = doc.camera == seenFrom || aim?.let { it.at == at && it.camera == doc.camera } == true
            if (waiting != null) zoomWaiting(at, under)
            aim = if (stillThere) Aim(at, under, doc.camera) else null
        }
    }

    private fun zoomWaiting(at: Place, under: Vec3?) {
        val factor = waiting?.factor ?: return
        waiting = null
        doc.updateCamera { it.zoomToward(factor, at.normX, at.normY, doc.viewportAspect(), under) }
        aim = Aim(at, under, doc.camera)
    }

    private fun likelyUnder(at: Place): Vec3? {
        val cam = doc.camera
        val ray = cam.screenRay(at.normX, at.normY, doc.viewportAspect())
        val depth = doc.depthOfBounds(ray) ?: return cam.groundNear(ray)
        return if (depth > MIN_DEPTH) ray.origin + ray.direction * depth else null
    }

    private data class Place(val normX: Float, val normY: Float)

    private class Waiting(val factor: Float, val at: Place)

    /** [under] is drawn at [at] for as long as the view is [camera]. */
    private class Aim(val at: Place, val under: Vec3?, val camera: OrbitCamera)

    private companion object {
        const val PATIENCE_MILLIS = 80L
    }
}

/** How far along [ray] it first meets the bounds of a visible object: 0 from within them, null when it meets none. */
internal fun CameraDocument.depthOfBounds(ray: Ray3): Float? =
    state.order.mapNotNull { state.objectById(it) }.filter { it.visible }.mapNotNull { it.bounds.depthAlong(ray) }.minOrNull()

private fun BoundingBox.depthAlong(ray: Ray3): Float? {
    var near = 0f
    var far = Float.POSITIVE_INFINITY
    val sides = listOf(
        Triple(ray.origin.x, ray.direction.x, this.min.x to this.max.x),
        Triple(ray.origin.y, ray.direction.y, this.min.y to this.max.y),
        Triple(ray.origin.z, ray.direction.z, this.min.z to this.max.z),
    )
    for ((origin, direction, side) in sides) {
        val (low, high) = side
        if (abs(direction) < GRAZING_EPS) {
            if (origin !in low..high) return null
        } else {
            val a = (low - origin) / direction
            val b = (high - origin) / direction
            near = max(near, min(a, b))
            far = min(far, max(a, b))
        }
    }
    return near.takeIf { it <= far }
}

/** Where [ray] meets the ground, unless that is far behind what the view looks at. */
private fun OrbitCamera.groundNear(ray: Ray3): Vec3? = groundAlongY0(ray)?.takeIf { (it - eye).length() <= distance * MAX_GROUND_ZOOM_MULT }

internal fun groundAlongY0(ray: Ray3): Vec3? {
    if (abs(ray.direction.y) < GRAZING_EPS) return null
    val t = -ray.origin.y / ray.direction.y
    return if (t > MIN_DEPTH) ray.origin + ray.direction * t else null
}

internal const val MIN_DEPTH = 0.05f
private const val GRAZING_EPS = 1e-5f
private const val MAX_GROUND_ZOOM_MULT = 4.0f
