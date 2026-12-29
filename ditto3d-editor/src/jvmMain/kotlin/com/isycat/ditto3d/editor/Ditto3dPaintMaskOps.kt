package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.facing
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.CloneDab3dParams
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.MaskDab3dParams
import com.isycat.ditto3d.kernel.MaterialDab3dParams
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.ParticleDab3dParams
import com.isycat.ditto3d.kernel.SmudgeDabParams
import com.isycat.ditto3d.kernel.StencilDab3dParams
import com.isycat.ditto3d.kernel.brushPathAngle
import com.isycat.ditto3d.kernel.paint3dClone
import com.isycat.ditto3d.kernel.paint3dMaterialRibbon
import com.isycat.ditto3d.kernel.paint3dSmudge
import com.isycat.ditto3d.kernel.paint3dStencil
import com.isycat.ditto3d.kernel.paintMask3dRibbon
import com.isycat.ditto3d.kernel.paintParticleBrush
import com.isycat.ditto3d.kernel.polygonFill3d
import com.isycat.ditto3d.kernel.samplePbrAtWorld
import com.isycat.ditto3d.kernel.setBrushAlignment
import com.isycat.ditto3d.kernel.setBrushMaterialMaps
import com.isycat.dittomat.SubstanceMaps
import java.lang.foreign.ValueLayout

private const val MIN_PICK_ROUGHNESS = 0.02f
private const val DEG_HALF_TURN = 180.0
internal fun Ditto3dPaintController.pickSurfaceMaterialSync(stack: DittoSceneMaterialStack, set: PaintSet, hitPos: Vec3) {
    val brush = doc.state.paintBrush
    stack.samplePbrAtWorld(set.mesh, hitPos.x, hitPos.y, hitPos.z)?.let { picked ->
        doc.state = doc.state.copy(
            paintBrush = brush.copy(
                materialPresetName = null,
                materialId = null,
                baseR = picked.r.coerceIn(0f, 1f),
                baseG = picked.g.coerceIn(0f, 1f),
                baseB = picked.b.coerceIn(0f, 1f),
                metallic = picked.metallic.coerceIn(0f, 1f),
                roughness = picked.roughness.coerceIn(MIN_PICK_ROUGHNESS, 1f),
                height = picked.height.coerceIn(0f, 1f),
            ),
        )
        doc.announce(Ditto3dStrings.paintPickedMaterial())
    }
}

internal data class PaintDispatchSpec(
    val set: PaintSet,
    val triIndex: Int,
    val prevPos: Vec3,
    val hitPos: Vec3,
    val dab: PaintDab3dParams,
    val sym: SymmetrySettings,
    val useEraser: Boolean,
)

internal fun Ditto3dPaintController.dispatchPaintRibbonSync(stack: DittoSceneMaterialStack, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    when {
        brush.tool == PaintToolKind.Brush && brush.emissionMode == BrushEmissionMode.Particle ->
            dispatchParticleRibbonSync(stack, spec)
        brush.tool == PaintToolKind.Brush || brush.tool == PaintToolKind.Eraser ->
            dispatchBrushRibbonSync(stack, spec)
        brush.tool == PaintToolKind.MaskPaint ->
            dispatchMaskRibbonSync(stack, spec)
        else -> {
            for (i in spec.points.indices) {
                val pt = spec.points[i]
                val prevPt = if (i > 0) spec.points[i - 1] else spec.from ?: pt
                val dab = spec.baseDab.copy(cx = pt.x, cy = pt.y, cz = pt.z, recordUndo = spec.baseDab.recordUndo && i == 0)
                dispatchPaintToolSync(stack, PaintDispatchSpec(spec.set, spec.triIndex, prevPt, pt, dab, spec.sym, spec.useEraser))
            }
        }
    }
}

private fun Ditto3dPaintController.dispatchParticleRibbonSync(stack: DittoSceneMaterialStack, spec: PaintRibbonSpec) {
    for (i in spec.points.indices) {
        val pt = spec.points[i]
        val prevPt = if (i > 0) spec.points[i - 1] else pt
        val dab = spec.baseDab.copy(cx = pt.x, cy = pt.y, cz = pt.z, recordUndo = spec.baseDab.recordUndo && i == 0)
        paintParticleSync(stack, PaintDispatchSpec(spec.set, spec.triIndex, prevPt, pt, dab, spec.sym, spec.useEraser))
    }
}

private fun Ditto3dPaintController.syncCachedBrushStamp(set: PaintSet, stack: DittoSceneMaterialStack, link: MaterialLink?): Boolean {
    val data = link?.let(materials::find)
    if (data == null) {
        if (pushedBrushStamps[set] != null) {
            stack.setBrushMaterialMaps(null)
            pushedBrushStamps[set] = null
        }
        return false
    }
    if (pushedBrushStamps[set] != data) {
        stack.setBrushMaterialMaps(resolveNativeMaterialMaps(data.link()))
        if (SubstanceMaps.isReady(data)) pushedBrushStamps[set] = data
    }
    return true
}

private fun Ditto3dPaintController.dispatchBrushRibbonSync(stack: DittoSceneMaterialStack, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    val useCachedStamp = syncCachedBrushStamp(spec.set, stack, brush.materialLink)
    stack.setBrushAlignment(brush.alignmentCode(materials))
    layDabs(stack, spec) { laid ->
        val matParams = MaterialDab3dParams(
            dab = laid.dab,
            symOriginX = spec.sym.origin.x,
            symOriginY = spec.sym.origin.y,
            symOriginZ = spec.sym.origin.z,
            radialCount = spec.sym.effectiveRadialCount,
            radialAxis = spec.sym.radialAxis,
            tiling = brush.materialTiling,
            maps = null,
            useCachedStamp = useCachedStamp,
        )
        stack.paint3dMaterialRibbon(spec.set.mesh, ribbonPointsSeg, copyPointsToRibbonSeg(laid.points), matParams)
    }
}

/** Has [lay] lay the dabs of [spec] with the tip turned as each wants it. */
private fun Ditto3dPaintController.layDabs(stack: DittoSceneMaterialStack, spec: PaintRibbonSpec, lay: (BrushDabs) -> Unit) {
    val brush = doc.state.paintBrush
    val tip = if (brush.turnsTip) brushTip() else null
    for (laid in brush.dabs(spec, hasTip = tip != null)) {
        if (tip != null && laid.turn != null) {
            val path = laid.ahead?.let { angleAlong(stack, spec, laid.points.first(), it) } ?: 0f
            syncBrushAlpha(spec.set, stack, tip, path + laid.turn)
        }
        lay(laid)
    }
    if (tip != null) syncBrushAlpha(spec.set, stack, tip, brush.angleRad)
}

private fun Ditto3dPaintController.angleAlong(stack: DittoSceneMaterialStack, spec: PaintRibbonSpec, at: Vec3, ahead: Vec3): Float {
    pathAtBuf[0] = at.x
    pathAtBuf[1] = at.y
    pathAtBuf[2] = at.z
    pathAheadBuf[0] = ahead.x
    pathAheadBuf[1] = ahead.y
    pathAheadBuf[2] = ahead.z
    return stack.brushPathAngle(spec.set.mesh, pathAtBuf, pathAheadBuf, spec.baseDab.radius)
}

private fun Ditto3dPaintController.dispatchMaskRibbonSync(stack: DittoSceneMaterialStack, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    layDabs(stack, spec) { laid ->
        val maskParams = MaskDab3dParams(
            layerId = laid.dab.layerId,
            cx = laid.dab.cx,
            cy = laid.dab.cy,
            cz = laid.dab.cz,
            targetValue = if (brush.maskPaintWhite && !spec.useEraser) 1f else 0f,
            radius = laid.dab.radius,
            strength = laid.dab.strength,
            falloff = laid.dab.falloff,
            symmetryMask = spec.sym.axisMask,
        )
        stack.paintMask3dRibbon(spec.set.mesh, ribbonPointsSeg, copyPointsToRibbonSeg(laid.points), maskParams)
    }
}

private fun Ditto3dPaintController.copyPointsToRibbonSeg(points: List<Vec3>): Int {
    val count = points.size.coerceAtMost(Ditto3dPaintController.MAX_RIBBON_POINTS)
    for (i in 0 until count) {
        val pt = points[i]
        val base = i.toLong() * 3L
        ribbonPointsSeg.setAtIndex(ValueLayout.JAVA_FLOAT, base, pt.x)
        ribbonPointsSeg.setAtIndex(ValueLayout.JAVA_FLOAT, base + 1L, pt.y)
        ribbonPointsSeg.setAtIndex(ValueLayout.JAVA_FLOAT, base + 2L, pt.z)
    }
    return count
}

internal fun Ditto3dPaintController.dispatchPaintToolSync(stack: DittoSceneMaterialStack, spec: PaintDispatchSpec) {
    val brush = doc.state.paintBrush
    when (brush.tool) {
        PaintToolKind.Smudge -> stack.paint3dSmudge(
            spec.set.mesh,
            SmudgeDabParams(
                layerId = spec.dab.layerId,
                px = spec.prevPos.x,
                py = spec.prevPos.y,
                pz = spec.prevPos.z,
                cx = spec.hitPos.x,
                cy = spec.hitPos.y,
                cz = spec.hitPos.z,
                radius = spec.dab.radius,
                strength = spec.dab.strength,
                falloff = spec.dab.falloff,
            ),
        )
        PaintToolKind.Clone -> paintCloneSync(stack, spec)
        PaintToolKind.Stencil -> paintStencilSync(stack, spec)
        PaintToolKind.PolygonFill -> stack.polygonFill3d(
            spec.set.mesh,
            spec.triIndex,
            spec.dab,
            fillMode = brush.polygonFillMode.code,
        )
        else -> Unit
    }
}

private fun Ditto3dPaintController.paintCloneSync(stack: DittoSceneMaterialStack, spec: PaintDispatchSpec) {
    val src = spec.hitPos + cloneOffset
    stack.paint3dClone(
        spec.set.mesh,
        CloneDab3dParams(
            layerId = spec.dab.layerId,
            srcX = src.x,
            srcY = src.y,
            srcZ = src.z,
            dstX = spec.hitPos.x,
            dstY = spec.hitPos.y,
            dstZ = spec.hitPos.z,
            radius = spec.dab.radius,
            strength = spec.dab.strength,
            falloff = spec.dab.falloff,
            symmetryMask = spec.sym.axisMask,
        ),
    )
}

private fun Ditto3dPaintController.paintStencilSync(stack: DittoSceneMaterialStack, spec: PaintDispatchSpec) {
    val brush = doc.state.paintBrush
    val (right, up) = stencilCameraAxes(doc.camera.facing())
    val angleRad = (brush.angleDeg * kotlin.math.PI / DEG_HALF_TURN).toFloat()
    val alpha = customAlpha
    stack.paint3dStencil(
        spec.set.mesh,
        StencilDab3dParams(
            dab = spec.dab,
            rightX = right.x,
            rightY = right.y,
            rightZ = right.z,
            upX = up.x,
            upY = up.y,
            upZ = up.z,
            stencilScale = brush.stencilScale,
            stencilAngleRad = angleRad,
            patternCode = 0,
            stencilWidth = if (alpha?.rgba != null) alpha.width else 0,
            stencilHeight = if (alpha?.rgba != null) alpha.height else 0,
            stencilRgba = alpha?.rgba,
        ),
    )
}

private fun Ditto3dPaintController.paintParticleSync(stack: DittoSceneMaterialStack, spec: PaintDispatchSpec) {
    val brush = doc.state.paintBrush
    val seed = spec.hitPos.particleSeed()
    stack.paintParticleBrush(
        spec.set.mesh,
        ParticleDab3dParams(
            layerId = spec.dab.layerId,
            ex = spec.hitPos.x,
            ey = spec.hitPos.y,
            ez = spec.hitPos.z,
            kindCode = brush.particleKind.code,
            r = brush.baseR,
            g = brush.baseG,
            b = brush.baseB,
            metallic = brush.metallic,
            roughness = brush.roughness,
            height = brush.height,
            radius = spec.dab.radius,
            strength = spec.dab.strength,
            seed = seed,
        ),
    )
}
