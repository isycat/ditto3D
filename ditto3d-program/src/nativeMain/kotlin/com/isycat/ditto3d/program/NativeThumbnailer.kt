@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import androidx.compose.ui.unit.IntSize
import cnames.structs.DmScene
import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.NativeCopy
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ProjectPaint
import com.isycat.ditto3d.core.ProjectSource
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.editor.toPng
import com.isycat.ditto3d.kernel.cinterop.DmSurfaceRenderView
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_icosphere
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_get_visible
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_surface_render_view
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import com.isycat.ditto3d.viewport.NativeMeshDrawRequest
import com.isycat.ditto3d.viewport.NativeViewportBridge
import com.isycat.ditto3d.viewport.NativeViewportRenderRequest
import com.isycat.ditto3d.viewport.NativeViewportShading
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.SubstanceMaps
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import toolkit.files.systemFiles
import kotlin.math.max
import kotlin.math.min

private const val DEFAULT_THUMB_SIZE = 256
private const val MIN_THUMB_SIZE = 64
private const val MAX_THUMB_SIZE = 512
private const val SHADER_BALL_SUBDIVISIONS = 3u
private const val SHADER_BALL_DISTANCE = 3.0f
private const val SHADER_BALL_EVAL_SIZE = 256

/**
 * Headless `--thumbnail <input> <output.png> [size]` renderer for native `ditto3D` executables on Windows, Linux, and
 * macOS: renders `.ditto3d` scenes (and imported mesh formats) or `.dittomat` material shader balls off-screen with
 * zero window and writes a PNG preview for the OS file manager and the start page.
 */
internal object NativeThumbnailer {
    /** Parses `--thumbnail <in> <out> [size]` and executes it; returns exit code or null if not a thumbnail invocation. */
    fun handleIfRequested(args: Array<String>): Int? {
        val idx = args.indexOf("--thumbnail")
        if (idx < 0) return null
        val input = args.getOrNull(idx + 1)
        val output = args.getOrNull(idx + 2)
        val ok = if (input != null && output != null) {
            val size = thumbSize(args.getOrNull(idx + 3))
            runCatching { renderToPng(FilePath.of(input), FilePath.of(output), size) }.getOrDefault(false)
        } else {
            false
        }
        return if (ok) 0 else 1
    }

    /** "256" for a square, or "464x260". */
    private fun thumbSize(text: String?): IntSize {
        val sides = text.orEmpty().split('x').map { (it.toIntOrNull() ?: DEFAULT_THUMB_SIZE).coerceIn(MIN_THUMB_SIZE, MAX_THUMB_SIZE) }
        return IntSize(sides.first(), sides.last())
    }

    internal fun renderToPng(input: FilePath, output: FilePath, size: IntSize): Boolean {
        val ext = input.extension.lowercase()
        val png = when (ext) {
            "dittomat" -> renderMaterialPng(runBlocking { systemFiles.read(input) }, size)
            "ditto3d" -> runBlocking { projectScene(input) }.let { (copy, length) ->
                try {
                    renderScenePng(size) { projectMeshes(it, copy, length) }
                } finally {
                    copy.free()
                }
            }
            else -> runBlocking { systemFiles.read(input) }.let { bytes -> renderScenePng(size) { importMeshIds(it, ext, bytes) } }
        }
        if (png == null || png.isEmpty()) return false
        runBlocking { systemFiles.write(output, png) }
        return true
    }

    private fun renderMaterialPng(bytes: ByteArray, size: IntSize): ByteArray? {
        val data = runCatching { DittoMatData.fromJson(bytes.decodeToString()) }.getOrNull() ?: return null
        runBlocking { SubstanceMaps.prepare(data, SHADER_BALL_EVAL_SIZE) }
        val textures = DittoMatEvaluator.evaluate(data, size = SHADER_BALL_EVAL_SIZE)
        val scene = dm_scene_create() ?: return null
        val bridge = NativeViewportBridge()
        return try {
            val sphereId = dm_mesh_create_icosphere(scene, 1.0f, SHADER_BALL_SUBDIVISIONS).toLong()
            if (sphereId <= 0L) return null
            val req = NativeViewportRenderRequest(
                width = size.width,
                height = size.height,
                camera = OrbitCamera(distance = SHADER_BALL_DISTANCE),
                meshes = listOf(NativeMeshDrawRequest(id = sphereId, materialTextures = listOf(textures))),
                style = NativeViewportShading(
                    shading = ShadingMode.StudioPbr,
                    showGrid = false,
                    bloom = false,
                ),
            )
            bridge.render(scene, req, asyncReadback = false)?.toPng()
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }

    /** The part of a project that has the meshes, without the paint. */
    private suspend fun projectScene(file: FilePath): Pair<NativeCopy, Long> {
        val fileSize = checkNotNull(systemFiles.size(file)) { "Cannot read ${file.text}" }
        val source = object : ProjectSource {
            override val size = fileSize
            override suspend fun read(offset: Long, count: Int): ByteArray = systemFiles.read(file, offset, count)
        }
        val length = ProjectPaint.read(source)?.offset ?: source.size
        return NativeCopy.read(source, 0L, length) to length
    }

    private fun projectMeshes(scene: CPointer<DmScene>, copy: NativeCopy, length: Long): List<Long> =
        NativeSceneActor.importProject(scene, copy.ptr, length).filter { dm_mesh_get_visible(scene, it.toULong()) != 0 }

    private fun renderScenePng(size: IntSize, import: (CPointer<DmScene>) -> List<Long>): ByteArray? {
        val scene = dm_scene_create() ?: return null
        val bridge = NativeViewportBridge()
        return try {
            val ids = import(scene)
            if (ids.isEmpty()) return null
            val bounds = combinedBounds(scene, ids)
            val camera = OrbitCamera().frameBounds(bounds)
            val req = NativeViewportRenderRequest(
                width = size.width,
                height = size.height,
                camera = camera,
                meshes = ids.map { NativeMeshDrawRequest(id = it) },
                style = NativeViewportShading(
                    shading = ShadingMode.StudioPbr,
                    showGrid = false,
                    bloom = false,
                ),
            )
            bridge.render(scene, req, asyncReadback = false)?.toPng()
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }

    private fun importMeshIds(scene: CPointer<DmScene>, ext: String, bytes: ByteArray): List<Long> =
        listOf(NativeSceneActor.importMesh(scene, ext, bytes, skeleton = null)).filter { it > 0L }

    private fun combinedBounds(scene: CPointer<DmScene>, ids: List<Long>): BoundingBox = memScoped {
        val srv = alloc<DmSurfaceRenderView>()
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var minZ = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var maxZ = Float.NEGATIVE_INFINITY
        var any = false
        for (id in ids) {
            dm_mesh_sync_surface_render_view(scene, id.toULong(), srv.ptr)
            if (srv.vertex_count > 0u) {
                minX = min(minX, srv.bounds_min[0])
                minY = min(minY, srv.bounds_min[1])
                minZ = min(minZ, srv.bounds_min[2])
                maxX = max(maxX, srv.bounds_max[0])
                maxY = max(maxY, srv.bounds_max[1])
                maxZ = max(maxZ, srv.bounds_max[2])
                any = true
            }
        }
        if (any) BoundingBox(Vec3(minX, minY, minZ), Vec3(maxX, maxY, maxZ)) else BoundingBox.UNIT
    }
}
