package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import org.lwjgl.opengl.GL11.GL_BLEND
import org.lwjgl.opengl.GL11.GL_CULL_FACE
import org.lwjgl.opengl.GL11.GL_DEPTH_TEST
import org.lwjgl.opengl.GL11.GL_FLOAT
import org.lwjgl.opengl.GL11.GL_LINES
import org.lwjgl.opengl.GL11.GL_ONE_MINUS_SRC_ALPHA
import org.lwjgl.opengl.GL11.GL_POINTS
import org.lwjgl.opengl.GL11.GL_POLYGON_OFFSET_FILL
import org.lwjgl.opengl.GL11.GL_SRC_ALPHA
import org.lwjgl.opengl.GL11.GL_TRIANGLES
import org.lwjgl.opengl.GL11.glBlendFunc
import org.lwjgl.opengl.GL11.glDepthMask
import org.lwjgl.opengl.GL11.glDepthRange
import org.lwjgl.opengl.GL11.glDisable
import org.lwjgl.opengl.GL11.glDrawArrays
import org.lwjgl.opengl.GL11.glEnable
import org.lwjgl.opengl.GL11.glLineWidth
import org.lwjgl.opengl.GL11.glPolygonOffset
import org.lwjgl.opengl.GL15.GL_ARRAY_BUFFER
import org.lwjgl.opengl.GL15.GL_DYNAMIC_DRAW
import org.lwjgl.opengl.GL15.GL_STATIC_DRAW
import org.lwjgl.opengl.GL15.glBindBuffer
import org.lwjgl.opengl.GL15.glBufferData
import org.lwjgl.opengl.GL15.glDeleteBuffers
import org.lwjgl.opengl.GL15.glGenBuffers
import org.lwjgl.opengl.GL20.glDeleteProgram
import org.lwjgl.opengl.GL20.glEnableVertexAttribArray
import org.lwjgl.opengl.GL20.glGetUniformLocation
import org.lwjgl.opengl.GL20.glUniform1i
import org.lwjgl.opengl.GL20.glUniform2f
import org.lwjgl.opengl.GL20.glUniform3f
import org.lwjgl.opengl.GL20.glUniformMatrix4fv
import org.lwjgl.opengl.GL20.glUseProgram
import org.lwjgl.opengl.GL20.glVertexAttribPointer
import org.lwjgl.opengl.GL30.glBindVertexArray
import org.lwjgl.opengl.GL30.glDeleteVertexArrays
import org.lwjgl.opengl.GL30.glGenVertexArrays
import org.lwjgl.opengl.GL32.GL_PROGRAM_POINT_SIZE
import java.util.concurrent.locks.ReentrantLock

private class OverlayPassCtx(
    val viewProj: FloatArray,
    val cameraFacing: Vec3,
    val cullBackfaces: Boolean,
    val syncLock: ReentrantLock?,
    val widthPx: Float,
    val heightPx: Float,
    val nonBlocking: Boolean = false,
)

/**
 * Hardware OpenGL overlay pass: cached backface-culled wireframe, circular 2D screen-space vertex
 * dots (`GL_POINTS`), selected face/edge/vertex highlights, 3D brush rings, and symmetry planes.
 */
internal class GpuOverlayRenderer {
    private var lineProg: Int = 0
    private var wireProg: Int = 0
    private var pointProg: Int = 0
    private var symPlaneProg: Int = 0
    private var lineViewProjLoc: Int = -1
    private var wireViewProjLoc: Int = -1
    private var wireCamDirLoc: Int = -1
    private var wireCullLoc: Int = -1
    private var pointViewProjLoc: Int = -1
    private var pointViewportSizeLoc: Int = -1
    private var symPlaneViewProjLoc: Int = -1
    private var symPlaneCamDirLoc: Int = -1
    private var lineVao: Int = 0
    private var lineVbo: Int = 0
    private var symPlaneVao: Int = 0
    private var symPlaneVbo: Int = 0
    private var wireVao: Int = 0
    private var wireVbo: Int = 0
    private var wireCacheKey: Long = Long.MIN_VALUE
    private var wireVertCount: Int = 0
    private var pointVao: Int = 0
    private var pointVbo: Int = 0
    private var idlePointVao: Int = 0
    private var idlePointVbo: Int = 0
    private var idlePointCacheKey: Long = Long.MIN_VALUE
    private var idlePointCount: Int = 0
    private var selFacesVao: Int = 0
    private var selFacesVbo: Int = 0
    private var selFacesCacheKey: Long = Long.MIN_VALUE
    private var selFacesCount: Int = 0
    private var selEdgesVao: Int = 0
    private var selEdgesVbo: Int = 0
    private var selEdgesCacheKey: Long = Long.MIN_VALUE
    private var selEdgesCount: Int = 0
    private var selPointsVao: Int = 0
    private var selPointsVbo: Int = 0
    private var selPointsCacheKey: Long = Long.MIN_VALUE
    private var selPointsCount: Int = 0

    fun init() {
        lineProg = GpuViewportShaders.compileProgram(GpuViewportShaders.LINE_VERT, GpuViewportShaders.LINE_FRAG)
        wireProg = GpuViewportShaders.compileProgram(GpuViewportShaders.WIRE_VERT, GpuViewportShaders.WIRE_FRAG)
        pointProg = GpuViewportShaders.compileProgram(GpuViewportShaders.POINT_VERT, GpuViewportShaders.POINT_FRAG)
        symPlaneProg = GpuViewportShaders.compileProgram(GpuViewportShaders.SYM_PLANE_VERT, GpuViewportShaders.SYM_PLANE_FRAG)
        lineViewProjLoc = glGetUniformLocation(lineProg, "uViewProj")
        wireViewProjLoc = glGetUniformLocation(wireProg, "uViewProj")
        wireCamDirLoc = glGetUniformLocation(wireProg, "uCameraViewDir")
        wireCullLoc = glGetUniformLocation(wireProg, "uCullBackfaces")
        pointViewProjLoc = glGetUniformLocation(pointProg, "uViewProj")
        pointViewportSizeLoc = glGetUniformLocation(pointProg, "uViewportSize")
        symPlaneViewProjLoc = glGetUniformLocation(symPlaneProg, "uViewProj")
        symPlaneCamDirLoc = glGetUniformLocation(symPlaneProg, "uCameraViewDir")
        lineVao = glGenVertexArrays()
        lineVbo = glGenBuffers()
        configureLineVao()
        pointVao = glGenVertexArrays()
        pointVbo = glGenBuffers()
        configurePointVao(pointVao, pointVbo)
        symPlaneVao = glGenVertexArrays()
        symPlaneVbo = glGenBuffers()
        configureSymPlaneVao()
    }

    var deferredUpload: Boolean = false
        private set

    fun draw(req: ViewportRenderRequest, viewProj: FloatArray, syncLock: ReentrantLock?, nonBlocking: Boolean = false) {
        deferredUpload = false
        val inSubEdit = req.inSubEdit
        val drawWire = req.shading == ShadingMode.Wireframe || req.showWireframeOverlay || inSubEdit
        val cullBackfaces = req.shading != ShadingMode.Wireframe && req.shading != ShadingMode.XRay
        val ctx = OverlayPassCtx(
            viewProj = viewProj,
            cameraFacing = req.camera.facing(),
            cullBackfaces = cullBackfaces,
            syncLock = syncLock,
            widthPx = req.width.coerceAtLeast(1).toFloat(),
            heightPx = req.height.coerceAtLeast(1).toFloat(),
            nonBlocking = nonBlocking,
        )
        if (inSubEdit) {
            drawCachedSelectedFaces(req.meshes, viewProj, syncLock)
        }
        if (drawWire) {
            drawCachedWireframe(req.meshes, ctx, onSolidMesh = req.shading != ShadingMode.Wireframe, showSelectedEdges = inSubEdit)
        }
        if (inSubEdit) {
            if (req.editContext == EditContext.Vertex) {
                drawCachedIdleVertexPoints(req.meshes, req.editContext, ctx)
            }
            val seamEdges = GpuOverlayBatch.buildUvSeamEdges(req.meshes)
            if (seamEdges.isNotEmpty()) {
                glDepthRange(0.0, SEL_EDGE_DEPTH_FAR)
                flushPrimitiveBatch(seamEdges, viewProj, depthTest = cullBackfaces, mode = GL_LINES, lineWidth = SEL_EDGE_LINE_WIDTH)
                glDepthRange(0.0, 1.0)
            }
            drawCachedSelectedEdges(req.meshes, viewProj, syncLock, depthTest = cullBackfaces)
            drawCachedSelectedPoints(req.meshes, ctx)
        }
        drawSymmetryPlanes(req.symmetryOverlay, ctx)
        val fg = brushCursorVertices(req.sculptCursor)
        if (fg.isNotEmpty()) flushPrimitiveBatch(fg, viewProj, depthTest = false, mode = GL_LINES)
        val extras = GpuSceneExtrasOverlayBatch.build(req.constructionOverlays, req.boneSegments, req.measureOverlay)
        if (extras.isNotEmpty()) flushPrimitiveBatch(extras, viewProj, depthTest = false, mode = GL_LINES)
    }

    private fun configureLineVao(vao: Int = lineVao, vbo: Int = lineVbo) {
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, VEC3_LEN, GL_FLOAT, false, GpuOverlayBatch.LINE_VERTEX_BYTES, 0L)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(1, VEC4_LEN, GL_FLOAT, false, GpuOverlayBatch.LINE_VERTEX_BYTES, GpuOverlayBatch.LINE_COLOR_OFFSET)
        glBindVertexArray(0)
    }

    private fun configurePointVao(vao: Int, vbo: Int) {
        glBindVertexArray(vao)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, VEC3_LEN, GL_FLOAT, false, GpuOverlayBatch.POINT_VERTEX_BYTES, 0L)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(1, 2, GL_FLOAT, false, GpuOverlayBatch.POINT_VERTEX_BYTES, GpuOverlayBatch.POINT_CORNER_OFFSET)
        glEnableVertexAttribArray(ATTR_COLOR)
        glVertexAttribPointer(ATTR_COLOR, VEC4_LEN, GL_FLOAT, false, GpuOverlayBatch.POINT_VERTEX_BYTES, GpuOverlayBatch.POINT_COLOR_OFFSET)
        glEnableVertexAttribArray(ATTR_SIZE)
        glVertexAttribPointer(ATTR_SIZE, 1, GL_FLOAT, false, GpuOverlayBatch.POINT_VERTEX_BYTES, GpuOverlayBatch.POINT_SIZE_OFFSET)
        glBindVertexArray(0)
    }

    private fun configureSymPlaneVao() {
        glBindVertexArray(symPlaneVao)
        glBindBuffer(GL_ARRAY_BUFFER, symPlaneVbo)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, VEC3_LEN, GL_FLOAT, false, GpuSymmetryPlaneBatch.VERTEX_BYTES, 0L)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(1, VEC3_LEN, GL_FLOAT, false, GpuSymmetryPlaneBatch.VERTEX_BYTES, GpuSymmetryPlaneBatch.NORMAL_OFFSET)
        glEnableVertexAttribArray(ATTR_COLOR)
        glVertexAttribPointer(ATTR_COLOR, 2, GL_FLOAT, false, GpuSymmetryPlaneBatch.VERTEX_BYTES, GpuSymmetryPlaneBatch.UV_OFFSET)
        glEnableVertexAttribArray(ATTR_SIZE)
        glVertexAttribPointer(ATTR_SIZE, VEC4_LEN, GL_FLOAT, false, GpuSymmetryPlaneBatch.VERTEX_BYTES, GpuSymmetryPlaneBatch.COLOR_OFFSET)
        glBindVertexArray(0)
    }

    private fun drawSymmetryPlanes(sym: SymmetryPlaneOverlay?, ctx: OverlayPassCtx) {
        val verts = GpuSymmetryPlaneBatch.buildTriangles(sym)
        val count = verts.size / GpuSymmetryPlaneBatch.VERTEX_FLOATS
        if (count <= 0) return
        glBindBuffer(GL_ARRAY_BUFFER, symPlaneVbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_DYNAMIC_DRAW)
        glEnable(GL_DEPTH_TEST)
        glDepthMask(false)
        glDisable(GL_CULL_FACE)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glUseProgram(symPlaneProg)
        glUniformMatrix4fv(symPlaneViewProjLoc, false, ctx.viewProj)
        glUniform3f(symPlaneCamDirLoc, ctx.cameraFacing.x, ctx.cameraFacing.y, ctx.cameraFacing.z)
        glBindVertexArray(symPlaneVao)
        glDrawArrays(GL_TRIANGLES, 0, count)
        glBindVertexArray(0)
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    private fun ensureWireframeVao() {
        if (wireVao != 0) return
        wireVao = glGenVertexArrays()
        wireVbo = glGenBuffers()
        glBindVertexArray(wireVao)
        glBindBuffer(GL_ARRAY_BUFFER, wireVbo)
        glEnableVertexAttribArray(0)
        glVertexAttribPointer(0, VEC3_LEN, GL_FLOAT, false, GpuOverlayBatch.WIRE_VERTEX_BYTES, 0L)
        glEnableVertexAttribArray(1)
        glVertexAttribPointer(1, VEC3_LEN, GL_FLOAT, false, GpuOverlayBatch.WIRE_VERTEX_BYTES, GpuOverlayBatch.WIRE_NORMAL_OFFSET)
        glEnableVertexAttribArray(ATTR_COLOR)
        glVertexAttribPointer(
            ATTR_COLOR,
            VEC4_LEN,
            GL_FLOAT,
            false,
            GpuOverlayBatch.WIRE_VERTEX_BYTES,
            GpuOverlayBatch.WIRE_COLOR_OFFSET,
        )
        glBindVertexArray(0)
    }

    private fun uploadWireframeIfStale(
        meshes: List<RenderMeshInput>,
        ctx: OverlayPassCtx,
        onSolidMesh: Boolean,
        showSelectedEdges: Boolean,
        key: Long,
    ) {
        if (key == wireCacheKey) return
        val lock = ctx.syncLock
        val acquired = when {
            lock == null -> true
            ctx.nonBlocking && wireVertCount > 0 -> lock.tryLock()
            else -> true.also { lock.lock() }
        }
        if (!acquired) {
            deferredUpload = true
            return
        }
        val verts = try {
            GpuOverlayBatch.buildWireframe(meshes, onSolidMesh = onSolidMesh, showSelectedEdges = showSelectedEdges)
        } finally {
            lock?.unlock()
        }
        wireVertCount = verts.size / GpuOverlayBatch.WIRE_VERTEX_FLOATS
        glBindBuffer(GL_ARRAY_BUFFER, wireVbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
        wireCacheKey = key
    }

    private fun drawCachedWireframe(meshes: List<RenderMeshInput>, ctx: OverlayPassCtx, onSolidMesh: Boolean, showSelectedEdges: Boolean) {
        var key = CACHE_KEY_SEED * CACHE_KEY_PRIME + (if (onSolidMesh) 2L else 0L) + if (showSelectedEdges) 1L else 0L
        for (m in meshes) {
            val g = m.surfaceView.generations
            key = key * CACHE_KEY_PRIME + m.id
            key = key * CACHE_KEY_PRIME + g.geometry
            key = key * CACHE_KEY_PRIME + g.topology
            key = key * CACHE_KEY_PRIME + g.attribute
            key = key * CACHE_KEY_PRIME + (m.overlayView?.edges?.edgeCount ?: 0)
            key = key * CACHE_KEY_PRIME + if (m.selected) 1L else 0L
        }
        ensureWireframeVao()
        uploadWireframeIfStale(meshes, ctx, onSolidMesh, showSelectedEdges, key)
        if (wireVertCount <= 0) return
        glEnable(GL_DEPTH_TEST)
        glDepthMask(false)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glLineWidth(OVERLAY_LINE_WIDTH)
        glUseProgram(wireProg)
        glUniformMatrix4fv(wireViewProjLoc, false, ctx.viewProj)
        glUniform3f(wireCamDirLoc, ctx.cameraFacing.x, ctx.cameraFacing.y, ctx.cameraFacing.z)
        glUniform1i(wireCullLoc, if (ctx.cullBackfaces) 1 else 0)
        glBindVertexArray(wireVao)
        glDrawArrays(GL_LINES, 0, wireVertCount)
        glBindVertexArray(0)
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    private fun drawCachedIdleVertexPoints(meshes: List<RenderMeshInput>, editContext: EditContext, ctx: OverlayPassCtx) {
        var key = CACHE_KEY_SEED * CACHE_KEY_PRIME + editContext.ordinal
        for (m in meshes) {
            if (!m.selected) continue
            val g = m.surfaceView.generations
            val rv = m.overlayRenderView
            key = key * CACHE_KEY_PRIME + m.id
            key = key * CACHE_KEY_PRIME + g.geometry
            key = key * CACHE_KEY_PRIME + g.topology
            key = key * CACHE_KEY_PRIME + (rv?.vertexCount ?: -1)
        }
        if (idlePointVao == 0) {
            idlePointVao = glGenVertexArrays()
            idlePointVbo = glGenBuffers()
            configurePointVao(idlePointVao, idlePointVbo)
        }
        if (key != idlePointCacheKey) {
            ctx.syncLock?.lock()
            val pts = try {
                GpuOverlayBatch.buildIdleVertexPoints(meshes, editContext)
            } finally {
                ctx.syncLock?.unlock()
            }
            idlePointCount = pts.size / GpuOverlayBatch.POINT_VERTEX_FLOATS
            glBindBuffer(GL_ARRAY_BUFFER, idlePointVbo)
            glBufferData(GL_ARRAY_BUFFER, pts, GL_STATIC_DRAW)
            idlePointCacheKey = key
        }
        if (idlePointCount <= 0) return
        drawPointVao(idlePointVao, idlePointCount, ctx, depthTest = true)
    }

    private fun selectionCacheKey(meshes: List<RenderMeshInput>): Long {
        var key = CACHE_KEY_SEED
        for (m in meshes) {
            val g = m.surfaceView.generations
            val ov = m.overlayView
            val rv = m.overlayRenderView
            key = key * CACHE_KEY_PRIME + m.id
            key = key * CACHE_KEY_PRIME + if (m.selected) 1L else 0L
            key = key * CACHE_KEY_PRIME + g.geometry
            key = key * CACHE_KEY_PRIME + g.topology
            key = key * CACHE_KEY_PRIME + g.attribute
            key = key * CACHE_KEY_PRIME + m.triToFaceCount
            key = key * CACHE_KEY_PRIME + (rv?.vertexCount ?: -1)
            key = key * CACHE_KEY_PRIME + (ov?.edges?.edgeCount ?: -1)
            key = key * CACHE_KEY_PRIME + (ov?.selection?.vertSelectWordCount ?: -1)
            key = key * CACHE_KEY_PRIME + (ov?.selection?.faceSelectWordCount ?: -1)
        }
        return key
    }

    private fun drawCachedSelectedFaces(meshes: List<RenderMeshInput>, viewProj: FloatArray, syncLock: ReentrantLock?) {
        val key = selectionCacheKey(meshes)
        if (selFacesVao == 0) {
            selFacesVao = glGenVertexArrays()
            selFacesVbo = glGenBuffers()
            configureLineVao(selFacesVao, selFacesVbo)
        }
        if (key != selFacesCacheKey) {
            syncLock?.lock()
            val verts = try {
                GpuOverlayBatch.buildSelectedFaces(meshes)
            } finally {
                syncLock?.unlock()
            }
            selFacesCount = verts.size / GpuOverlayBatch.LINE_VERTEX_FLOATS
            glBindBuffer(GL_ARRAY_BUFFER, selFacesVbo)
            glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
            selFacesCacheKey = key
        }
        if (selFacesCount > 0) {
            glEnable(GL_POLYGON_OFFSET_FILL)
            glPolygonOffset(SEL_FACE_POLY_OFFSET, SEL_FACE_POLY_OFFSET)
            drawLineVao(selFacesVao, selFacesCount, viewProj, depthTest = true, mode = GL_TRIANGLES)
            glDisable(GL_POLYGON_OFFSET_FILL)
        }
    }

    private fun drawCachedSelectedEdges(
        meshes: List<RenderMeshInput>,
        viewProj: FloatArray,
        syncLock: ReentrantLock?,
        depthTest: Boolean,
    ) {
        val key = selectionCacheKey(meshes)
        if (selEdgesVao == 0) {
            selEdgesVao = glGenVertexArrays()
            selEdgesVbo = glGenBuffers()
            configureLineVao(selEdgesVao, selEdgesVbo)
        }
        if (key != selEdgesCacheKey) {
            syncLock?.lock()
            val verts = try {
                GpuOverlayBatch.buildSelectedEdges(meshes)
            } finally {
                syncLock?.unlock()
            }
            selEdgesCount = verts.size / GpuOverlayBatch.LINE_VERTEX_FLOATS
            glBindBuffer(GL_ARRAY_BUFFER, selEdgesVbo)
            glBufferData(GL_ARRAY_BUFFER, verts, GL_STATIC_DRAW)
            selEdgesCacheKey = key
        }
        if (selEdgesCount > 0) {
            if (depthTest) glDepthRange(0.0, SEL_EDGE_DEPTH_FAR)
            drawLineVao(selEdgesVao, selEdgesCount, viewProj, depthTest = depthTest, mode = GL_LINES, lineWidth = SEL_EDGE_LINE_WIDTH)
            if (depthTest) glDepthRange(0.0, 1.0)
        }
    }

    private fun drawCachedSelectedPoints(meshes: List<RenderMeshInput>, ctx: OverlayPassCtx) {
        val key = selectionCacheKey(meshes)
        if (selPointsVao == 0) {
            selPointsVao = glGenVertexArrays()
            selPointsVbo = glGenBuffers()
            configurePointVao(selPointsVao, selPointsVbo)
        }
        if (key != selPointsCacheKey) {
            ctx.syncLock?.lock()
            val pts = try {
                GpuOverlayBatch.buildSelectedVertexPoints(meshes)
            } finally {
                ctx.syncLock?.unlock()
            }
            selPointsCount = pts.size / GpuOverlayBatch.POINT_VERTEX_FLOATS
            glBindBuffer(GL_ARRAY_BUFFER, selPointsVbo)
            glBufferData(GL_ARRAY_BUFFER, pts, GL_STATIC_DRAW)
            selPointsCacheKey = key
        }
        if (selPointsCount > 0) drawPointVao(selPointsVao, selPointsCount, ctx, depthTest = false)
    }

    private fun drawPointVao(vao: Int, count: Int, ctx: OverlayPassCtx, depthTest: Boolean) {
        if (depthTest) glEnable(GL_DEPTH_TEST) else glDisable(GL_DEPTH_TEST)
        glDepthMask(false)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        glUseProgram(pointProg)
        glUniformMatrix4fv(pointViewProjLoc, false, ctx.viewProj)
        glUniform2f(pointViewportSizeLoc, ctx.widthPx, ctx.heightPx)
        glBindVertexArray(vao)
        glDrawArrays(GL_TRIANGLES, 0, count)
        glBindVertexArray(0)
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    private fun flushPrimitiveBatch(
        verts: FloatArray,
        viewProj: FloatArray,
        depthTest: Boolean,
        mode: Int,
        lineWidth: Float = OVERLAY_LINE_WIDTH,
    ) {
        val count = verts.size / GpuOverlayBatch.LINE_VERTEX_FLOATS
        if (count <= 0) return
        glBindBuffer(GL_ARRAY_BUFFER, lineVbo)
        glBufferData(GL_ARRAY_BUFFER, verts, GL_DYNAMIC_DRAW)
        drawLineVao(lineVao, count, viewProj, depthTest, mode, lineWidth = lineWidth)
    }

    private fun drawLineVao(
        vao: Int,
        count: Int,
        viewProj: FloatArray,
        depthTest: Boolean,
        mode: Int,
        lineWidth: Float = OVERLAY_LINE_WIDTH,
    ) {
        if (depthTest) glEnable(GL_DEPTH_TEST) else glDisable(GL_DEPTH_TEST)
        glDepthMask(false)
        glEnable(GL_BLEND)
        glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA)
        if (mode == GL_LINES) glLineWidth(lineWidth)
        glUseProgram(lineProg)
        glUniformMatrix4fv(lineViewProjLoc, false, viewProj)
        glBindVertexArray(vao)
        glDrawArrays(mode, 0, count)
        glBindVertexArray(0)
        glDepthMask(true)
        glDisable(GL_BLEND)
    }

    fun release() {
        if (lineVao != 0) {
            glDeleteVertexArrays(lineVao)
            glDeleteBuffers(lineVbo)
            lineVao = 0
            lineVbo = 0
        }
        if (wireVao != 0) {
            glDeleteVertexArrays(wireVao)
            glDeleteBuffers(wireVbo)
            wireVao = 0
            wireVbo = 0
        }
        if (pointVao != 0) {
            glDeleteVertexArrays(pointVao)
            glDeleteBuffers(pointVbo)
            pointVao = 0
            pointVbo = 0
        }
        if (idlePointVao != 0) {
            glDeleteVertexArrays(idlePointVao)
            glDeleteBuffers(idlePointVbo)
            idlePointVao = 0
            idlePointVbo = 0
        }
        if (selFacesVao != 0) {
            glDeleteVertexArrays(selFacesVao)
            glDeleteBuffers(selFacesVbo)
            selFacesVao = 0
            selFacesVbo = 0
        }
        if (selEdgesVao != 0) {
            glDeleteVertexArrays(selEdgesVao)
            glDeleteBuffers(selEdgesVbo)
            selEdgesVao = 0
            selEdgesVbo = 0
        }
        if (selPointsVao != 0) {
            glDeleteVertexArrays(selPointsVao)
            glDeleteBuffers(selPointsVbo)
            selPointsVao = 0
            selPointsVbo = 0
        }
        if (symPlaneVao != 0) {
            glDeleteVertexArrays(symPlaneVao)
            glDeleteBuffers(symPlaneVbo)
            symPlaneVao = 0
            symPlaneVbo = 0
        }
        if (lineProg != 0) glDeleteProgram(lineProg)
        if (wireProg != 0) glDeleteProgram(wireProg)
        if (pointProg != 0) glDeleteProgram(pointProg)
        if (symPlaneProg != 0) glDeleteProgram(symPlaneProg)
        lineProg = 0
        wireProg = 0
        pointProg = 0
        symPlaneProg = 0
    }

    private companion object {
        const val VEC3_LEN = 3
        const val VEC4_LEN = 4
        const val ATTR_COLOR = 2
        const val ATTR_SIZE = 3
        const val CACHE_KEY_SEED = 17L
        const val CACHE_KEY_PRIME = 31L
        const val OVERLAY_LINE_WIDTH = 1.25f
        const val SEL_EDGE_LINE_WIDTH = 2.25f
        const val SEL_FACE_POLY_OFFSET = -2f
        const val SEL_EDGE_DEPTH_FAR = 0.9996
    }
}
