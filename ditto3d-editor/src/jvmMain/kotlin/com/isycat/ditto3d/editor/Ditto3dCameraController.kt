package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.OrbitAbout
import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.depthOf
import com.isycat.ditto3d.core.lockedAbout
import com.isycat.ditto3d.core.lookingAt
import com.isycat.ditto3d.core.orbitAbout
import com.isycat.ditto3d.core.panAtDepth
import com.isycat.ditto3d.core.projectToPixel
import com.isycat.ditto3d.core.zoomToward
import com.isycat.ditto3d.kernel.RayQuery
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * dittoCAD-identical camera navigation: locked orbit pivot (`OrbitAbout.kt`), surface-depth pan
 * (`viewPointAt`), cursor-centered wheel zoom, SpaceMouse pivot, and `lookingAtMiddle` on release
 * so orbiting never leaves a ghost target point in empty air.
 */
internal class Ditto3dCameraController(private val doc: Ditto3dDocument) {
    @Volatile var lastHoverHit: Vec3? = null

    @Volatile private var activeOrbitPivot: Vec3? = null

    @Volatile private var activePanDepth: Float? = null

    fun beginOrbit(normX: Float, normY: Float) {
        val about = doc.state.viewportPrefs.orbitAbout
        activeOrbitPivot = resolveOrbitPivotFast(about)
        if (about != OrbitAbout.View && !(about == OrbitAbout.Selection && doc.state.activeObject() != null)) {
            val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
            doc.context.scope.launch {
                val hit = doc.actor.runOnKernel { scene ->
                    scene.views.raycastScene(
                        RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                    )
                }
                if (hit != null && activeOrbitPivot != null) {
                    activeOrbitPivot = Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ)
                }
            }
        }
    }

    fun continueOrbit(deltaYawRad: Float, deltaPitchRad: Float) {
        val pivot = activeOrbitPivot ?: resolveOrbitPivotFast(doc.state.viewportPrefs.orbitAbout).also {
            activeOrbitPivot = it
        }
        doc.view.updateCamera { cam -> cam.orbitAbout(pivot, deltaYawRad, deltaPitchRad).lockedAbout(pivot) }
    }

    fun beginPan(normX: Float, normY: Float) {
        val cam = doc.camera
        val fallback = lastHoverHit ?: sceneCenterOrOrigin()
        activePanDepth = cam.depthOf(fallback).takeIf { it > MIN_DEPTH } ?: cam.distance
        val ray = cam.screenRay(normX, normY, doc.viewportAspect())
        doc.context.scope.launch {
            val hit = doc.actor.runOnKernel { scene ->
                scene.views.raycastScene(
                    RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                )
            }
            if (hit != null && activePanDepth != null) {
                val d = doc.camera.depthOf(Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ))
                if (d > MIN_DEPTH) activePanDepth = d
            }
        }
    }

    fun continuePanPixels(dxPx: Float, dyPx: Float, heightPx: Int) {
        val depth = activePanDepth ?: doc.camera.distance
        doc.view.updateCamera { cam -> cam.panAtDepth(dxPx, dyPx, heightPx, depth) }
    }

    fun endViewDrag() {
        activeOrbitPivot = null
        activePanDepth = null
        val ray = doc.camera.screenRay(SCREEN_CENTER, SCREEN_CENTER, doc.viewportAspect())
        val fallback = nearestAlongRayToScene(ray) ?: groundAlongY0(ray)
        doc.context.scope.launch {
            val hit = doc.actor.runOnKernel { scene ->
                scene.views.raycastScene(
                    RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z),
                )
            }
            val centre = hit?.let { Vec3(it.hit.posX, it.hit.posY, it.hit.posZ) } ?: fallback
            if (centre != null) {
                doc.view.updateCamera { current -> current.lookingAt(centre) }
            }
        }
    }

    fun zoomAtCursor(factor: Float, normX: Float, normY: Float) {
        val aspect = doc.viewportAspect()
        val cam = doc.camera
        val ground = groundAlongY0(cam.screenRay(normX, normY, aspect))?.takeIf {
            (it - cam.eye).length() <= cam.distance * MAX_GROUND_ZOOM_MULT
        }
        val under = lastHoverHit ?: ground
        doc.view.updateCamera { it.zoomToward(factor, normX, normY, aspect, under) }
    }

    fun spaceMousePivot(): Vec3 = resolveOrbitPivotFast(doc.state.viewportPrefs.orbitAbout)

    private fun resolveOrbitPivotFast(about: OrbitAbout): Vec3 {
        val cam = doc.camera
        val picked = if (about == OrbitAbout.Selection) doc.state.activeObject()?.bounds?.center else null
        return when {
            about == OrbitAbout.View -> cam.target
            picked != null -> picked
            lastHoverHit != null -> requireNotNull(lastHoverHit)
            originInViewport() -> Vec3.ZERO
            else -> sceneCenterOrOrigin()
        }
    }

    private fun originInViewport(): Boolean {
        val w = doc.viewportWidthPx()
        val h = doc.viewportHeightPx()
        val px = doc.camera.projectToPixel(Vec3.ZERO, w, h) ?: return false
        return px.first in 0f..w.toFloat() && px.second in 0f..h.toFloat()
    }

    private fun sceneCenterOrOrigin(): Vec3 {
        val objects = doc.state.order.mapNotNull { doc.state.objectById(it) }.filter { it.visible }
        if (objects.isEmpty()) return Vec3.ZERO
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        for (o in objects) {
            minX = min(minX, o.bounds.min.x)
            minY = min(minY, o.bounds.min.y)
            minZ = min(minZ, o.bounds.min.z)
            maxX = max(maxX, o.bounds.max.x)
            maxY = max(maxY, o.bounds.max.y)
            maxZ = max(maxZ, o.bounds.max.z)
        }
        return Vec3((minX + maxX) * HALF, (minY + maxY) * HALF, (minZ + maxZ) * HALF)
    }

    private fun nearestAlongRayToScene(ray: Ray3): Vec3? {
        if (doc.state.order.isEmpty()) return null
        val center = doc.state.activeObject()?.bounds?.center ?: sceneCenterOrOrigin()
        val along = ((center - ray.origin).dot(ray.direction)).coerceAtLeast(MIN_DEPTH)
        return ray.origin + ray.direction * along
    }

    private fun groundAlongY0(ray: Ray3): Vec3? {
        if (abs(ray.direction.y) < GRAZING_EPS) return null
        val t = -ray.origin.y / ray.direction.y
        return if (t > MIN_DEPTH) ray.origin + ray.direction * t else null
    }

    private companion object {
        const val SCREEN_CENTER = 0.5f
        const val HALF = 0.5f
        const val MIN_DEPTH = 0.05f
        const val GRAZING_EPS = 1e-5f
        const val MAX_GROUND_ZOOM_MULT = 4.0f
    }
}
