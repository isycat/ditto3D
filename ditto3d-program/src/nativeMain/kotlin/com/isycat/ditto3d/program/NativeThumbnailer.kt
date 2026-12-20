@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.program

import androidx.compose.ui.graphics.asSkiaBitmap
import cnames.structs.DmScene
import com.isycat.ditto3d.core.BoundingBox
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.cinterop.DmSurfaceRenderView
import com.isycat.ditto3d.kernel.cinterop.dm_io_import_fbx_auto
import com.isycat.ditto3d.kernel.cinterop.dm_io_import_glb_scene
import com.isycat.ditto3d.kernel.cinterop.dm_io_import_usda
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_create_icosphere
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_import_obj
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_import_stl
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_surface_render_view
import com.isycat.ditto3d.kernel.cinterop.dm_scene_create
import com.isycat.ditto3d.kernel.cinterop.dm_scene_destroy
import com.isycat.ditto3d.kernel.cinterop.dm_scene_import_d3d
import com.isycat.ditto3d.viewport.NativeMeshDrawRequest
import com.isycat.ditto3d.viewport.NativeViewportBridge
import com.isycat.ditto3d.viewport.NativeViewportRenderRequest
import com.isycat.ditto3d.viewport.NativeViewportShading
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ULongVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.convert
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import toolkit.files.FilePath
import toolkit.files.systemFiles
import kotlin.math.max
import kotlin.math.min

private const val DEFAULT_THUMB_SIZE = 256
private const val MIN_THUMB_SIZE = 64
private const val MAX_THUMB_SIZE = 512
private const val MAX_SCENE_MESHES = 512
private const val SHADER_BALL_SUBDIVISIONS = 3u
private const val SHADER_BALL_DISTANCE = 3.0f
private const val SHADER_BALL_EVAL_SIZE = 256

/**
 * Headless `--thumbnail <input> <output.png> [size]` renderer for native `ditto3D` executables on Windows, Linux, and
 * macOS: renders `.ditto3d` scenes (and imported mesh formats) or `.dittomat` material shader balls off-screen with
 * zero window and writes a square PNG preview for the OS file manager.
 */
internal object NativeThumbnailer {
    /** Parses `--thumbnail <in> <out> [size]` and executes it; returns exit code or null if not a thumbnail invocation. */
    fun handleIfRequested(args: Array<String>): Int? {
        val idx = args.indexOf("--thumbnail")
        if (idx < 0) return null
        val input = args.getOrNull(idx + 1)
        val output = args.getOrNull(idx + 2)
        val ok = if (input != null && output != null) {
            val size = (args.getOrNull(idx + 3)?.toIntOrNull() ?: DEFAULT_THUMB_SIZE).coerceIn(MIN_THUMB_SIZE, MAX_THUMB_SIZE)
            runCatching { renderToPng(FilePath.of(input), FilePath.of(output), size) }.getOrDefault(false)
        } else {
            false
        }
        return if (ok) 0 else 1
    }

    internal fun renderToPng(input: FilePath, output: FilePath, size: Int): Boolean {
        val bytes = runBlocking { systemFiles.read(input) }
        if (bytes.isEmpty()) return false
        val ext = input.extension.lowercase()
        val png = if (ext == "dittomat") renderMaterialPng(bytes, size) else renderScenePng(ext, bytes, size)
        if (png == null || png.isEmpty()) return false
        runBlocking { systemFiles.write(output, png) }
        return true
    }

    private fun renderMaterialPng(bytes: ByteArray, size: Int): ByteArray? {
        val data = runCatching { DittoMatData.fromJson(bytes.decodeToString()) }.getOrNull() ?: return null
        val textures = DittoMatEvaluator.evaluate(data, size = SHADER_BALL_EVAL_SIZE)
        val scene = dm_scene_create() ?: return null
        val bridge = NativeViewportBridge()
        return try {
            val sphereId = dm_mesh_create_icosphere(scene, 1.0f, SHADER_BALL_SUBDIVISIONS).toLong()
            if (sphereId <= 0L) return null
            val req = NativeViewportRenderRequest(
                width = size,
                height = size,
                camera = OrbitCamera(distance = SHADER_BALL_DISTANCE),
                meshes = listOf(NativeMeshDrawRequest(id = sphereId, materialTextures = listOf(textures))),
                style = NativeViewportShading(
                    shading = ShadingMode.StudioPbr,
                    showGrid = false,
                    showWireframeOverlay = false,
                    bloom = false,
                ),
            )
            encodeFrame(bridge.render(scene, req, asyncReadback = false))
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }

    private fun renderScenePng(ext: String, bytes: ByteArray, size: Int): ByteArray? {
        val scene = dm_scene_create() ?: return null
        val bridge = NativeViewportBridge()
        return try {
            val ids = importMeshIds(scene, ext, bytes)
            if (ids.isEmpty()) return null
            val bounds = combinedBounds(scene, ids)
            val camera = OrbitCamera().frameBounds(bounds)
            val req = NativeViewportRenderRequest(
                width = size,
                height = size,
                camera = camera,
                meshes = ids.map { NativeMeshDrawRequest(id = it) },
                style = NativeViewportShading(
                    shading = ShadingMode.StudioPbr,
                    showGrid = false,
                    showWireframeOverlay = false,
                    bloom = false,
                ),
            )
            encodeFrame(bridge.render(scene, req, asyncReadback = false))
        } finally {
            bridge.close()
            dm_scene_destroy(scene)
        }
    }

    private fun importMeshIds(scene: CPointer<DmScene>, ext: String, bytes: ByteArray): List<Long> = bytes.usePinned { pin ->
        val ptr = pin.addressOf(0)
        val len = bytes.size.convert<platform.posix.size_t>()
        if (ext == "ditto3d") {
            memScoped {
                val outIds = allocArray<ULongVar>(MAX_SCENE_MESHES)
                val count = dm_scene_import_d3d(scene, ptr.reinterpret(), len, outIds, MAX_SCENE_MESHES.toUInt(), null).toInt()
                List(count.coerceIn(0, MAX_SCENE_MESHES)) { i -> outIds[i].toLong() }.filter { it > 0L }
            }
        } else {
            val id = when (ext) {
                "obj" -> dm_mesh_import_obj(scene, bytes.decodeToString(), len)
                "stl" -> dm_mesh_import_stl(scene, ptr.reinterpret(), len)
                "glb", "gltf" -> dm_io_import_glb_scene(scene, ptr.reinterpret(), len, null)
                "fbx" -> dm_io_import_fbx_auto(scene, ptr.reinterpret(), len, null)
                "usd", "usda" -> dm_io_import_usda(scene, ptr.reinterpret(), len, null)
                else -> 0uL
            }.toLong()
            if (id > 0L) listOf(id) else emptyList()
        }
    }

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

    private fun encodeFrame(frame: androidx.compose.ui.graphics.ImageBitmap?): ByteArray? {
        if (frame == null) return null
        val img = Image.makeFromBitmap(frame.asSkiaBitmap())
        return try {
            img.encodeToData(EncodedImageFormat.PNG)?.bytes
        } finally {
            img.close()
        }
    }
}
