package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.OrbitAbout
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Ray3
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.depthOf
import com.isycat.ditto3d.core.lockedAbout
import com.isycat.ditto3d.core.lookingAt
import com.isycat.ditto3d.core.orbitAbout
import com.isycat.ditto3d.core.panAtDepth
import com.isycat.ditto3d.core.projector
import com.isycat.ditto3d.core.zoomToward
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SceneRaycaster
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlin.concurrent.Volatile
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

internal interface CameraDocument {
    val state: SceneDocumentState
    val camera: OrbitCamera
    val cameraScope: CoroutineScope
    val raycaster: SceneRaycaster
    fun viewportWidthPx(): Int
    fun viewportHeightPx(): Int
    fun viewportAspect(): Float
    fun updateCamera(transform: (OrbitCamera) -> OrbitCamera)
}

/**
 * dittoCAD-identical camera navigation: locked orbit pivot (`OrbitAbout.kt` + UX-58 nearest-model
 * vs origin fallback), surface-depth pan (`viewPointAt`), cursor-centered wheel zoom, SpaceMouse
 * pivot, and `lookingAtMiddle` on release so orbiting never leaves a ghost target point in empty air.
 */
internal class Ditto3dCameraController(private val doc: CameraDocument) {
    @Volatile var lastHoverHit: Vec3? = null

    @Volatile private var activeOrbitPivot: Vec3? = null

    @Volatile private var activePanDepth: Float? = null

    private var gestureRevision = 0L

    fun beginOrbit(normX: Float, normY: Float) {
        val revision = ++gestureRevision
        val about = doc.state.viewportPrefs.orbitAbout
        val needSurfaceHit = about != OrbitAbout.View && !(about == OrbitAbout.Selection && doc.state.activeObject() != null)
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        activeOrbitPivot = resolveOrbitPivotFast(about, normX, normY)
        if (needSurfaceHit) {
            val q = ray.toQuery()
            doc.cameraScope.launch {
                val hit = doc.raycaster.raycastScene(q)
                if (hit != null && revision == gestureRevision) {
                    activeOrbitPivot = Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ)
                }
            }
        }
    }

    fun continueOrbit(deltaYawRad: Float, deltaPitchRad: Float) {
        val pivot = activeOrbitPivot ?: resolveOrbitPivotFast(doc.state.viewportPrefs.orbitAbout, SCREEN_CENTER, SCREEN_CENTER).also {
            activeOrbitPivot = it
        }
        doc.updateCamera { cam -> cam.orbitAbout(pivot, deltaYawRad, deltaPitchRad).lockedAbout(pivot) }
    }

    fun beginPan(normX: Float, normY: Float) {
        val revision = ++gestureRevision
        val cam = doc.camera
        val fallback = lastHoverHit ?: sceneCenterOrOrigin()
        activePanDepth = cam.depthOf(fallback).takeIf { it > MIN_DEPTH } ?: cam.distance
        val ray = cam.screenRay(normX, normY, doc.viewportAspect())
        doc.cameraScope.launch {
            val hit = doc.raycaster.raycastScene(ray.toQuery())
            if (hit != null && revision == gestureRevision) {
                val d = doc.camera.depthOf(Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ))
                if (d > MIN_DEPTH) activePanDepth = d
            }
        }
    }

    fun continuePanPixels(dxPx: Float, dyPx: Float, heightPx: Int) {
        val depth = activePanDepth ?: doc.camera.distance
        doc.updateCamera { cam -> cam.panAtDepth(dxPx, dyPx, heightPx, depth) }
    }

    fun endViewDrag() {
        val revision = ++gestureRevision
        activeOrbitPivot = null
        activePanDepth = null
        val ray = doc.camera.screenRay(SCREEN_CENTER, SCREEN_CENTER, doc.viewportAspect())
        val fallback = nearestAlongRayToScene(ray) ?: groundAlongY0(ray)
        doc.cameraScope.launch {
            val hit = doc.raycaster.raycastScene(ray.toQuery())
            val centre = hit?.let { Vec3(it.hit.posX, it.hit.posY, it.hit.posZ) } ?: fallback
            if (centre != null && revision == gestureRevision) {
                doc.updateCamera { current -> current.lookingAt(centre) }
            }
        }
    }

    fun zoomAtCursor(factor: Float, normX: Float, normY: Float) {
        gestureRevision++
        val aspect = doc.viewportAspect()
        val cam = doc.camera
        val ground = groundAlongY0(cam.screenRay(normX, normY, aspect))?.takeIf {
            (it - cam.eye).length() <= cam.distance * MAX_GROUND_ZOOM_MULT
        }
        val under = lastHoverHit ?: ground
        doc.updateCamera { it.zoomToward(factor, normX, normY, aspect, under) }
    }

    fun spaceMousePivot(): Vec3 = resolveOrbitPivotFast(doc.state.viewportPrefs.orbitAbout, SCREEN_CENTER, SCREEN_CENTER)

    private fun resolveOrbitPivotFast(about: OrbitAbout, normX: Float, normY: Float): Vec3 {
        val cam = doc.camera
        val picked = if (about == OrbitAbout.Selection) doc.state.activeObject()?.bounds?.center else null
        return when {
            about == OrbitAbout.View -> cam.target
            picked != null -> picked
            else -> resolveNearestOrOriginPivot(
                camera = cam,
                objects = visibleObjects(),
                pointer = ViewportPointerPos(normX, normY, doc.viewportWidthPx(), doc.viewportHeightPx()),
            ) ?: cam.target
        }
    }

    private fun visibleObjects(): List<SceneObjectInfo> = doc.state.order.mapNotNull { doc.state.objectById(it) }.filter { it.visible }

    private fun sceneCenterOrOrigin(): Vec3 {
        val objects = visibleObjects()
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

internal class ViewportPointerPos(val normX: Float, val normY: Float, val widthPx: Int, val heightPx: Int)

/**
 * Matches dittoCAD `OrbitAbout.kt` (`UX-58`): when orbiting over empty space with Cursor mode,
 * returns whichever is drawn nearer the pointer of the model's nearest drawn point and the origin
 * (when the origin is in view). A turn started beside a model always turns about the model even
 * when the world origin is visible elsewhere on screen.
 */
internal fun resolveNearestOrOriginPivot(camera: OrbitCamera, objects: List<SceneObjectInfo>, pointer: ViewportPointerPos): Vec3? {
    val w = pointer.widthPx.coerceAtLeast(1)
    val h = pointer.heightPx.coerceAtLeast(1)
    val projector = camera.projector(w, h) ?: return null
    val ptrX = pointer.normX * w
    val ptrY = pointer.normY * h
    val originPx = projector.project(0f, 0f, 0f)
    val originVisible = originPx.isValid && originPx.x in 0f..w.toFloat() && originPx.y in 0f..h.toFloat()
    val originDist = if (originVisible) hypot(originPx.x - ptrX, originPx.y - ptrY) else Float.POSITIVE_INFINITY
    val ray = camera.screenRay(pointer.normX, pointer.normY, w.toFloat() / h.toFloat())

    var bestPoint: Vec3? = null
    var bestDist = originDist
    for (obj in objects) {
        val candidate = closestPointOnBoundsToRay(obj.bounds, ray)
        val px = projector.project(candidate)
        if (!px.isValid) continue
        val d = hypot(px.x - ptrX, px.y - ptrY)
        if (d < bestDist) {
            bestDist = d
            bestPoint = candidate
        }
    }
    return bestPoint ?: if (originVisible) Vec3.ZERO else null
}

private fun closestPointOnBoundsToRay(bounds: BoundingBox, ray: Ray3): Vec3 {
    val along = ((bounds.center - ray.origin).dot(ray.direction)).coerceAtLeast(0f)
    val onRay = ray.origin + ray.direction * along
    return Vec3(
        onRay.x.coerceIn(bounds.min.x, bounds.max.x),
        onRay.y.coerceIn(bounds.min.y, bounds.max.y),
        onRay.z.coerceIn(bounds.min.z, bounds.max.z),
    )
}

internal fun Ray3.toQuery(): RayQuery = RayQuery(origin.x, origin.y, origin.z, direction.x, direction.y, direction.z)
