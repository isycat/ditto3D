package com.isycat.ditto3d.viewport

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import kotlin.math.roundToInt

private const val SHADING_MODE_MASK = 0xFF
private const val DISP_SCALE_SHIFT = 8
private const val DISP_SCALE_UNIT = 10_000f
private const val DISP_SCALE_MAX_FIXED = 65_535

/**
 * Packs shading mode (`0..5` in low 8 bits) and unsigned fixed-point height displacement scale
 * (`round(scale * 10_000)` in bits `8..23`, `0` = disabled) matching `dittomesh-gpu`.
 */
fun packShadingAndDisplacement(shadingOrdinal: Int, displacementScale: Float): Int {
    val mode = shadingOrdinal and SHADING_MODE_MASK
    val fixed = (displacementScale.coerceAtLeast(0f) * DISP_SCALE_UNIT)
        .roundToInt()
        .coerceIn(0, DISP_SCALE_MAX_FIXED)
    return mode or (fixed shl DISP_SCALE_SHIFT)
}

interface ViewportPresentation {
    val hudText: String

    /**
     * The camera that the picture now in the view was drawn with, or null before the first. A picture is a frame or more
     * behind the newest camera, so all that is drawn over the model goes by this one, or it would slide off the model.
     */
    val shownCamera: OrbitCamera? get() = null

    /** Where the handles belong on the model as that picture shows it, or null if it was drawn without a place for them. */
    val shownHandles: Vec3? get() = null

    /** Shows the newest picture. [cameraProvider] gives the newest camera, also while that picture was drawn with an earlier one. */
    @Composable
    fun Present(fallbackBitmap: ImageBitmap?, cameraProvider: () -> OrbitCamera, modifier: Modifier)
}
