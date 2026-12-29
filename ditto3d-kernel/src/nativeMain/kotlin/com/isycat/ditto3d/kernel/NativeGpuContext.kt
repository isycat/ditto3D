@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.kernel

import cnames.structs.DmScene
import kotlinx.cinterop.COpaquePointer
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlin.time.Duration

/** Direct off-heap BGRA8 destination buffer (e.g. a Skia `Bitmap` ring slot) for zero-copy GPU readback. */
class NativePixelTarget(val pointer: COpaquePointer, val capacityBytes: Int)

/** Draws the scene's meshes with Vulkan (Windows and Linux) or Metal (macOS and iOS), without a JVM or OpenGL. */
interface NativeGpuContext : AutoCloseable {
    val backendName: String

    /**
     * What the graphics card refused, or null while all went well. Afterwards it draws nothing any more: close it, create
     * another and give that one everything again.
     */
    val refused: String? get() = null

    /** How long the CPU took to copy the last frame into its target. Zero where that isn't measured. */
    val copyTime: Duration get() = Duration.ZERO

    /** The number of the frame that drawing last started for. Later frames have higher numbers. */
    val startedFrame: Long get() = 0L

    /** The number of the frame that was last copied into a target. Always 0, like [startedFrame], where frames have no numbers. */
    val deliveredFrame: Long get() = 0L

    fun removeMesh(meshId: Long)

    /** Says that a texture holds sRGB colour and not plain numbers. Call it before the first upload. */
    fun markColourTexture(texKey: Long)

    fun uploadTextureBgra(texKey: Long, width: Int, height: Int, pixelsArgb: IntArray, revision: Long): Boolean

    fun uploadTextureRectsBgra(texKey: Long, batch: GpuTextureRectBatch, fullPixelsArgb: IntArray, revision: Long): Boolean

    fun removeTexture(texKey: Long)

    /**
     * Zero-copy GPU frame readback straight into [target]'s native pixel memory (no intermediate ByteArray). Returns bytes
     * written, `0` if a [pipelined] frame was started and none was ready yet, or `-1` on error.
     */
    fun renderFrameToTarget(
        scene: CPointer<DmScene>,
        spec: GpuFrameSpec,
        draws: List<GpuMeshDrawSpec>,
        overlays: GpuOverlayVerts,
        target: NativePixelTarget,
        pipelined: Boolean = false,
    ): Int

    /** Drains any in-flight pipelined staging slot straight into [target], returning bytes written, or `-1` on error. */
    fun flushReadbackToTarget(target: NativePixelTarget): Int

    /**
     * Copies a pipelined frame that finished drawing into [target] without waiting on the GPU and
     * without drawing. Returns bytes written, `0` while no newer frame is ready, or `-1` on error.
     */
    fun takeReadyFrameToTarget(target: NativePixelTarget): Int

    fun stats(): GpuViewportStats

    fun resetStats()

    companion object {
        /** Null where there is no Vulkan or Metal. */
        fun create(): NativeGpuContext? = createNativeGpuContext()
    }
}

expect fun createNativeGpuContext(): NativeGpuContext?

fun NativeGpuContext.renderFrame(
    scene: CPointer<DmScene>,
    spec: GpuFrameSpec,
    draws: List<GpuMeshDrawSpec>,
    overlays: GpuOverlayVerts,
    outBgra: ByteArray,
): Int {
    if (outBgra.isEmpty()) return -1
    return outBgra.usePinned { outPinned ->
        renderFrameToTarget(scene, spec, draws, overlays, NativePixelTarget(outPinned.addressOf(0), outBgra.size))
    }
}

internal fun isValidUpload(texKey: Long, width: Int, height: Int, pixelCount: Int): Boolean =
    texKey != 0L && width > 0 && height > 0 && pixelCount >= width * height

private const val RECT_STRIDE = 4

/** Whether there is anything to upload, and enough of it. */
internal fun GpuTextureRectBatch.fits(texKey: Long, pixelCount: Int): Boolean =
    rectCount > 0 && rectsXywh.size >= rectCount * RECT_STRIDE && isValidUpload(texKey, fullWidth, fullHeight, pixelCount)
