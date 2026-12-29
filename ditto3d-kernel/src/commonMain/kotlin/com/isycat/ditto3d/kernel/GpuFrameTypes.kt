package com.isycat.ditto3d.kernel

data class GpuMaterialSlotSpec(
    val baseTexKey: Long = 0L,
    val aormTexKey: Long = 0L,
    val emissiveTexKey: Long = 0L,
    val normalTexKey: Long = 0L,
    val openPbrTexKey: Long = 0L,
    val udimCols: Int = 1,
    val udimRows: Int = 1,
    /** Whether the alpha of the emissive texture tells how bright it is. The kernel's own renderer does not know it. */
    val hasGlowStrength: Boolean = false,
)

data class GpuMeshDrawSpec(
    val meshId: Long,
    val selected: Boolean = false,
    val opacity: Float = 1f,
    val slots: List<GpuMaterialSlotSpec> = emptyList(),
)

private const val RECT_STRIDE = 4

data class GpuTextureRect(val fullWidth: Int, val fullHeight: Int, val x: Int, val y: Int, val rw: Int, val rh: Int)

class GpuTextureRectBatch(
    val fullWidth: Int,
    val fullHeight: Int,
    val rectsXywh: IntArray,
    val rectCount: Int = rectsXywh.size / RECT_STRIDE,
)

class GpuCameraBasis(val viewDir: FloatArray, val right: FloatArray, val up: FloatArray)

class GpuCameraFrame(val viewProj: FloatArray, val pos: FloatArray, val basis: GpuCameraBasis, val distance: Float, val ortho: Boolean)

class GpuGridFrame(
    val minorStep: Float,
    val fadeRadius: Float,
    val halfSize: FloatArray,
    val centerXz: FloatArray,
    /** Circles as x, z and radius. The grid shows only there. The kernel's own renderer does not know them. */
    val spots: FloatArray? = null,
)

/** A round light. [center] is in shares of the picture, [reach] a share of the way from there to the farthest corner. */
class GpuGlowFrame(val color: FloatArray, val center: FloatArray, val reach: Float)

class GpuPaletteFrame(
    val topColor: FloatArray,
    val bottomColor: FloatArray,
    val outlineColor: FloatArray,
    val gridLineColor: FloatArray,
    val gridAxisXColor: FloatArray,
    val gridAxisZColor: FloatArray,
    /** A soft light behind the scene, or null for none. The kernel's own renderer does not know it. */
    val glow: GpuGlowFrame? = null,
)

data class GpuRenderFlags(val shadingMode: Int, val channelSolo: Int = 0, val showGrid: Boolean = true, val bloom: Boolean = true)

class GpuFrameSpec(
    val width: Int,
    val height: Int,
    val camera: GpuCameraFrame,
    val grid: GpuGridFrame,
    val palette: GpuPaletteFrame,
    val flags: GpuRenderFlags,
)

data class GpuOverlayGenerations(
    val depthLines: Long = 0L,
    val overlayLines: Long = 0L,
    val depthPoints: Long = 0L,
    val overlayPoints: Long = 0L,
    val symPlanes: Long = 0L,
    val depthTris: Long = 0L,
)

data class GpuViewportStats(
    val framesSubmitted: Long = 0L,
    val framesReadBack: Long = 0L,
    val blockingWaitCount: Long = 0L,
    val vboBytesUploaded: Long = 0L,
    val vboPartialUploads: Long = 0L,
    val vboFullUploads: Long = 0L,
    val iboUploads: Long = 0L,
    val overlayHashBytes: Long = 0L,
    val overlayUploadBytes: Long = 0L,
    val overlayUploadCount: Long = 0L,
    val meshBgCreates: Long = 0L,
)

class GpuOverlayVerts(
    val depthLineVerts: FloatArray = FloatArray(0),
    val overlayLineVerts: FloatArray = FloatArray(0),
    val depthPointVerts: FloatArray = FloatArray(0),
    val overlayPointVerts: FloatArray = FloatArray(0),
    val symPlaneVerts: FloatArray = FloatArray(0),
    val depthTriVerts: FloatArray = FloatArray(0),
    val generations: GpuOverlayGenerations = GpuOverlayGenerations(),
)
