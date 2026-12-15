package com.isycat.ditto3d.viewport

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.DittoSceneGpuViewport
import com.isycat.ditto3d.kernel.GpuCameraBasis
import com.isycat.ditto3d.kernel.GpuCameraFrame
import com.isycat.ditto3d.kernel.GpuFrameSpec
import com.isycat.ditto3d.kernel.GpuGridFrame
import com.isycat.ditto3d.kernel.GpuMaterialSlotSpec
import com.isycat.ditto3d.kernel.GpuMeshDrawSpec
import com.isycat.ditto3d.kernel.GpuOverlayVerts
import com.isycat.ditto3d.kernel.GpuPaletteFrame
import com.isycat.ditto3d.kernel.GpuRenderFlags
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.util.IdentityHashMap

/**
 * Hardware Vulkan (Windows/Linux) + Metal (macOS) offscreen 3D viewport renderer for JVM desktop,
 * powered directly by `dittomesh-gpu` (`wgpu`) with zero LWJGL, OpenGL, or GLFW dependencies.
 *
 * Reads geometry zero-copy straight from [DittoScene] inside Rust and hands back zero-swizzle
 * `BGRA_8888` pixels directly to Skia.
 */
class VulkanViewportRenderer(private val scene: DittoScene) : AutoCloseable {
    private var gpu: DittoSceneGpuViewport? = null
    private var initialized: Boolean = false
    private var pixelBuffer: ByteArray = ByteArray(0)
    private val textureKeys = IdentityHashMap<Texture2D, Long>()
    private var nextTextureKey: Long = 1L

    val backendName: String get() = ensureGpu()?.backendName ?: "Unavailable"

    val isAvailable: Boolean get() = ensureGpu() != null

    private fun ensureGpu(): DittoSceneGpuViewport? {
        if (!initialized) {
            initialized = true
            gpu = scene.gpu.createViewport()
        }
        return gpu
    }

    fun renderToImageBitmap(req: ViewportRenderRequest, overlays: GpuOverlayVerts = GpuOverlayVerts()): ImageBitmap? {
        val ctx = ensureGpu() ?: return null
        val w = req.width.coerceAtLeast(1)
        val h = req.height.coerceAtLeast(1)
        val needed = w * h * BYTES_PER_PIXEL
        if (pixelBuffer.size < needed) {
            pixelBuffer = ByteArray(needed)
        }

        val draws = req.meshes.map { mesh ->
            val slots = mesh.materialTextures.map { pbr ->
                GpuMaterialSlotSpec(
                    baseTexKey = syncTexture(ctx, pbr.baseColor),
                    aormTexKey = syncTexture(ctx, pbr.aorm),
                    emissiveTexKey = syncTexture(ctx, pbr.emissive),
                    normalTexKey = if (req.showMaterialBumps) syncTexture(ctx, pbr.normal) else 0L,
                    udimCols = pbr.udimCols.coerceAtLeast(1),
                    udimRows = pbr.udimRows.coerceAtLeast(1),
                )
            }
            GpuMeshDrawSpec(meshId = mesh.id, selected = mesh.selected, opacity = 1f, slots = slots)
        }

        val spec = buildFrameSpec(req, w, h)
        val written = ctx.renderFrame(spec, draws, overlays, pixelBuffer)
        if (written < needed) return null

        val info = ImageInfo(w, h, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
        val bytes = if (pixelBuffer.size == needed) pixelBuffer.copyOf() else pixelBuffer.copyOf(needed)
        return Image.makeRaster(info, bytes, w * BYTES_PER_PIXEL).toComposeImageBitmap()
    }

    private fun syncTexture(ctx: DittoSceneGpuViewport, tex: Texture2D?): Long {
        if (tex == null || tex.width <= 0 || tex.height <= 0) return 0L
        val key = textureKeys.getOrPut(tex) { nextTextureKey++ }
        ctx.uploadTextureBgra(key, tex.width, tex.height, tex.pixels, tex.revision)
        return key
    }

    private fun buildFrameSpec(req: ViewportRenderRequest, w: Int, h: Int): GpuFrameSpec {
        val cam = req.camera
        val aspect = w.toFloat() / h.toFloat().coerceAtLeast(1f)
        val vp = cam.viewProjectionMatrix(aspect)
        val eye = cam.eye
        val facing = cam.facing()
        val right = cam.right()
        val up = cam.up()
        val grid = GroundGrid(cam, w, h)
        val colors = Ditto3dTheme.colors
        val win = colors.window
        val accent = colors.accent
        val line = colors.textSecondary
        val axisX = colors.axisX
        val axisZ = colors.axisZ
        return GpuFrameSpec(
            width = w,
            height = h,
            camera = GpuCameraFrame(
                viewProj = vp,
                pos = floatArrayOf(eye.x, eye.y, eye.z),
                basis = GpuCameraBasis(
                    viewDir = floatArrayOf(facing.x, facing.y, facing.z),
                    right = floatArrayOf(right.x, right.y, right.z),
                    up = floatArrayOf(up.x, up.y, up.z),
                ),
                distance = cam.distance,
                ortho = cam.isOrthographic,
            ),
            grid = GpuGridFrame(
                minorStep = grid.minorStep,
                fadeRadius = grid.fadeRadius,
                halfSize = floatArrayOf(grid.halfW, grid.halfH),
                centerXz = floatArrayOf(grid.centerX, grid.centerZ),
            ),
            palette = GpuPaletteFrame(
                topColor = floatArrayOf(win.red, win.green, win.blue, 1f),
                bottomColor = floatArrayOf(win.red, win.green, win.blue, 1f),
                outlineColor = floatArrayOf(accent.red, accent.green, accent.blue, 1f),
                gridLineColor = floatArrayOf(line.red, line.green, line.blue, 1f),
                gridAxisXColor = floatArrayOf(axisX.red, axisX.green, axisX.blue, 1f),
                gridAxisZColor = floatArrayOf(axisZ.red, axisZ.green, axisZ.blue, 1f),
            ),
            flags = GpuRenderFlags(
                shadingMode = req.shading.ordinal,
                channelSolo = req.channelSolo.ordinal,
                showGrid = req.showGrid,
                bloom = req.bloom,
            ),
        )
    }

    override fun close() {
        gpu?.close()
        gpu = null
        textureKeys.clear()
    }

    private companion object {
        const val BYTES_PER_PIXEL = 4
    }
}
