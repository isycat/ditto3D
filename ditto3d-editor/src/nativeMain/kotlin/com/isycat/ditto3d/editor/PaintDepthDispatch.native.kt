@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmScene
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_3d_clone
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_paint_3d_stencil
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.UByteVar
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned

private const val DEG_HALF_TURN = 180.0

internal fun Ditto3dPaintController.dispatchCloneRibbon(sc: CPointer<DmScene>, stack: NativeMaterialStackHandle, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    val d = spec.baseDab
    val srcOrigin = brush.cloneSource
    val first = spec.points.firstOrNull() ?: return
    for (i in spec.points.indices) {
        val pt = spec.points[i]
        val src = if (srcOrigin != null) {
            srcOrigin + (pt - first)
        } else {
            if (i > 0) spec.points[i - 1] else pt
        }
        dm_mat_stack_paint_3d_clone(
            stack.ptr,
            sc,
            spec.meshId.toULong(),
            d.layerId.toUInt(),
            src.x,
            src.y,
            src.z,
            pt.x,
            pt.y,
            pt.z,
            d.radius,
            d.strength,
            d.falloff.code.toUInt(),
            spec.sym.axisMask.toUInt(),
        )
    }
}

internal fun Ditto3dPaintController.dispatchStencilRibbon(sc: CPointer<DmScene>, stack: NativeMaterialStackHandle, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    val d = spec.baseDab
    val (right, up) = stencilCameraAxes(doc.camera.facing())
    val angleRad = (brush.angleDeg * kotlin.math.PI / DEG_HALF_TURN).toFloat()
    val alpha = customAlpha
    val rgba = alpha?.rgba
    val callPoint = { pt: com.isycat.ditto3d.core.Vec3, sw: UInt, sh: UInt, sPtr: CPointer<UByteVar>? ->
        dm_mat_stack_paint_3d_stencil(
            stack.ptr,
            sc,
            spec.meshId.toULong(),
            d.layerId.toUInt(),
            pt.x,
            pt.y,
            pt.z,
            right.x,
            right.y,
            right.z,
            up.x,
            up.y,
            up.z,
            brush.stencilScale,
            angleRad,
            0u,
            sw,
            sh,
            sPtr,
            d.channelMask.toUInt(),
            d.r,
            d.g,
            d.b,
            d.metallic,
            d.roughness,
            d.height,
            d.radius,
            d.strength,
            d.falloff.code.toUInt(),
            spec.sym.axisMask.toUInt(),
        )
    }
    if (alpha != null && rgba != null && rgba.size >= alpha.width * alpha.height * RGBA_STRIDE) {
        rgba.usePinned { pin ->
            val ptr = pin.addressOf(0).reinterpret<UByteVar>()
            for (pt in spec.points) callPoint(pt, alpha.width.toUInt(), alpha.height.toUInt(), ptr)
        }
    } else {
        for (pt in spec.points) callPoint(pt, 0u, 0u, null)
    }
}

private const val RGBA_STRIDE = 4
