package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.samplePbrAtWorld
import com.isycat.ditto3d.viewport.PenPoint
import com.isycat.ditto3d.viewport.PerFrameCoalescer
import com.isycat.ditto3d.viewport.PointerSteps
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportPressEvent
import com.isycat.editormodule.extension.DocumentContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.lang.reflect.Proxy
import kotlin.math.abs

private const val VIEW_PX = 1000
private const val FRAME_NANOS = 16_666_667L
private const val BASE_GREY = 0.462f

/** Which pointer draws a stroke, and how it reports. */
internal data class Pen(val isStylus: Boolean = true, val isEraser: Boolean = false, val reportsPerFrame: Int = 4)

/**
 * A mesh painted through the brush code that the viewport calls, with strokes given in viewport pixels as an artist
 * draws them, and read back off the mesh. Used by the comparison scenes in docs/artist-comparison.md.
 */
internal class ArtistScene private constructor(val doc: Ditto3dDocument, val meshId: Long, private val scope: CoroutineScope) {
    private var clock = 0L

    init {
        doc.interaction.nowNanos = { clock }
    }

    suspend fun settle() {
        val job = checkNotNull(scope.coroutineContext[Job])
        while (true) {
            val running = job.children.toList()
            if (running.isEmpty()) return
            running.forEach { it.join() }
        }
    }

    /**
     * Draws through [points], one of them per pointer report. The kernel finishes each frame before the next unless
     * [kernelKeepsUp] is false, when the whole stroke comes in while it is still at the first dab.
     */
    suspend fun stroke(points: List<PenPoint>, pen: Pen = Pen(), kernelKeepsUp: Boolean = true, cancel: Boolean = false) {
        val start = points.first()
        doc.interaction.onPrimaryPress(
            ViewportPressEvent(
                normX = start.x / VIEW_PX,
                normY = start.y / VIEW_PX,
                pressure = start.pressure,
                isStylus = pen.isStylus,
                isEraser = pen.isEraser,
            ),
        )
        settle()
        val frames = PerFrameCoalescer()
        var last = start
        for (reports in points.drop(1).chunked(pen.reportsPerFrame)) {
            for (at in reports) {
                frames.recordMove(
                    x = at.x,
                    y = at.y,
                    dx = at.x - last.x,
                    dy = at.y - last.y,
                    buttons = PointerSteps.PRIMARY,
                    pressure = at.pressure,
                    isStylus = pen.isStylus,
                    isEraser = pen.isEraser,
                )
                last = at
            }
            clock += FRAME_NANOS
            val step = checkNotNull(frames.flushFrame())
            doc.interaction.onPrimaryDrag(
                ViewportDragEvent(
                    normX = step.x / VIEW_PX,
                    normY = step.y / VIEW_PX,
                    dxPx = step.deltaX,
                    dyPx = step.deltaY,
                    shift = false,
                    ctrl = false,
                    pressure = step.pressure,
                    isStylus = step.isStylus,
                    isEraser = step.isEraser,
                    path = step.path.map { PenPoint(it.x / VIEW_PX, it.y / VIEW_PX, it.pressure) },
                ),
            )
            if (kernelKeepsUp) settle()
        }
        if (cancel) doc.interaction.cancelActiveDrag() else doc.interaction.onPrimaryRelease(wasDrag = points.size > 1)
        settle()
    }

    fun brush(change: (PaintBrushState) -> PaintBrushState) {
        doc.state = doc.state.copy(paintBrush = change(doc.state.paintBrush))
    }

    suspend fun surfaceAt(x: Float, y: Float): Vec3? {
        val ray = doc.camera.screenRay(x / VIEW_PX, y / VIEW_PX, 1f)
        val query = RayQuery(ray.origin.x, ray.origin.y, ray.origin.z, ray.direction.x, ray.direction.y, ray.direction.z)
        return doc.actor.runOnKernel { scene -> scene.views.raycastMesh(meshId, query) }?.let { Vec3(it.posX, it.posY, it.posZ) }
    }

    /** The colour on the mesh at a place on it. */
    suspend fun colorAt(pos: Vec3, mesh: Long = meshId): Vec3 = colorAt(pos, doc.paintSet(mesh))

    /** The colour that the layers of [set] give the mesh at a place on it. */
    suspend fun colorAt(pos: Vec3, set: PaintSet): Vec3 = doc.actor.runOnKernel { scene ->
        val stack = doc.paint.ensureStackSync(scene, set)
        stack.evaluateDirty()
        checkNotNull(stack.samplePbrAtWorld(set.mesh, pos.x, pos.y, pos.z)).let { Vec3(it.r, it.g, it.b) }
    }

    /** How much of the red brush covers the mesh under a viewport pixel, from 0 to 1. */
    suspend fun redAt(x: Float, y: Float): Float = redOn(checkNotNull(surfaceAt(x, y)) { "Nothing under $x, $y" })

    suspend fun redOn(pos: Vec3): Float = ((colorAt(pos).x - BASE_GREY) / (1f - BASE_GREY)).coerceIn(0f, 1f)

    suspend fun pixels(): IntArray {
        settle()
        val textures = doc.paint.readStack(doc.paintSet(meshId)).second
        return checkNotNull(textures.baseColor).pixels + checkNotNull(textures.aorm).pixels
    }

    companion object {
        fun paint(mesh: suspend (Ditto3dDocument) -> Long, camera: OrbitCamera = FRONT, scenario: suspend ArtistScene.() -> Unit) =
            onWindowThread {
                val scope = windowScope()
                val doc = Ditto3dDocument.createEmpty(documentContext(scope))
                try {
                    val id = mesh(doc)
                    val materials = doc.sceneFiles.materialNames(id).takeIf { it.size > 1 }.orEmpty()
                    val info = doc.primitives.objectInfo(id, "Mesh").copy(paintSlots = materials)
                    doc.state = doc.state.withAddedObject(info, select = true)
                        .copy(macroMode = MacroMode.Model, toolMode = ModelToolMode.Paint)
                    doc.updateCamera { camera }
                    doc.onViewportResize(VIEW_PX, VIEW_PX)
                    val scene = ArtistScene(doc, id, scope)
                    scene.brush {
                        it.copy(
                            baseR = 1f,
                            baseG = 0f,
                            baseB = 0f,
                            radius = 0.06f,
                            strength = 1f,
                            textureResolution = 1024,
                            symmetryLink = com.isycat.ditto3d.core.SymmetryLinkMode.Custom,
                        )
                    }
                    doc.paint.readStack(doc.paintSet(id))
                    doc.paint.syncActiveMeshLayers()
                    scene.settle()
                    scene.scenario()
                    scene.settle()
                } finally {
                    doc.close()
                    scope.cancel()
                }
            }

        val FRONT = OrbitCamera(yawRad = 0f, pitchRad = 0f, distance = 4f)

        private fun documentContext(scope: CoroutineScope): DocumentContext = Proxy.newProxyInstance(
            DocumentContext::class.java.classLoader,
            arrayOf(DocumentContext::class.java),
        ) { _, method, _ ->
            when (method.name) {
                "getScope" -> scope
                "toString" -> "ArtistScene"
                "hashCode" -> 0
                "equals" -> false
                else -> null
            }
        } as DocumentContext
    }
}

/** A straight pull of [reports] reports, with the pressure going evenly from one end's to the other's. */
internal fun line(from: PenPoint, to: PenPoint, reports: Int): List<PenPoint> = List(reports + 1) { i ->
    val t = i.toFloat() / reports
    PenPoint(from.x + (to.x - from.x) * t, from.y + (to.y - from.y) * t, from.pressure + (to.pressure - from.pressure) * t)
}

internal fun differs(a: IntArray, b: IntArray): Int = a.indices.count { a[it] != b[it] } + abs(a.size - b.size)
