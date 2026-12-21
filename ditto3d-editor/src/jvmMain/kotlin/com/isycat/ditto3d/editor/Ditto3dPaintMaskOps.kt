package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushEmissionMode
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
import com.isycat.dittomat.DittoMatRegistry
import java.lang.foreign.ValueLayout

private const val MIN_PICK_ROUGHNESS = 0.02f
private const val DEG_HALF_TURN = 180.0
internal fun Ditto3dPaintController.pickSurfaceMaterialSync(stack: DittoSceneMaterialStack, meshId: Long, hitPos: Vec3) {
    val brush = doc.state.paintBrush
    stack.samplePbrAtWorld(meshId, hitPos.x, hitPos.y, hitPos.z)?.let { picked ->
        doc.state = doc.state.copy(
            paintBrush = brush.copy(
                materialPresetName = null,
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
    val meshId: Long,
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
                val prevPt = if (i > 0) spec.points[i - 1] else pt
                val dab = spec.baseDab.copy(cx = pt.x, cy = pt.y, cz = pt.z, recordUndo = spec.baseDab.recordUndo && i == 0)
                dispatchPaintToolSync(stack, PaintDispatchSpec(spec.meshId, spec.triIndex, prevPt, pt, dab, spec.sym, spec.useEraser))
            }
        }
    }
}

private fun Ditto3dPaintController.dispatchParticleRibbonSync(stack: DittoSceneMaterialStack, spec: PaintRibbonSpec) {
    for (i in spec.points.indices) {
        val pt = spec.points[i]
        val prevPt = if (i > 0) spec.points[i - 1] else pt
        val dab = spec.baseDab.copy(cx = pt.x, cy = pt.y, cz = pt.z, recordUndo = spec.baseDab.recordUndo && i == 0)
        paintParticleSync(stack, PaintDispatchSpec(spec.meshId, spec.triIndex, prevPt, pt, dab, spec.sym, spec.useEraser))
    }
}

private fun Ditto3dPaintController.syncCachedBrushStamp(meshId: Long, stack: DittoSceneMaterialStack, presetName: String?): Boolean {
    if (presetName == null) {
        if (pushedBrushStamps[meshId] != null) {
            stack.setBrushMaterialMaps(null)
            pushedBrushStamps[meshId] = null
        }
        return false
    }
    val data = DittoMatRegistry.findByName(presetName)
    if (pushedBrushStamps[meshId] != data) {
        stack.setBrushMaterialMaps(resolveNativeMaterialMaps(presetName))
        pushedBrushStamps[meshId] = data
    }
    return true
}

private fun Ditto3dPaintController.dispatchBrushRibbonSync(stack: DittoSceneMaterialStack, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    val scatteredPts = applyBrushScatter(spec.points, spec.baseDab.radius, brush.scatter)
    val count = copyPointsToRibbonSeg(scatteredPts)
    val useCachedStamp = syncCachedBrushStamp(spec.meshId, stack, brush.materialPresetName)
    stack.setBrushAlignment(brush.alignmentCode())
    val jitteredDab = applyBrushJitter(spec.baseDab, brush.sizeJitter, brush.flowJitter)
    val matParams = MaterialDab3dParams(
        dab = jitteredDab,
        symOriginX = spec.sym.origin.x,
        symOriginY = spec.sym.origin.y,
        symOriginZ = spec.sym.origin.z,
        radialCount = spec.sym.effectiveRadialCount,
        radialAxis = spec.sym.radialAxis,
        tiling = brush.materialTiling,
        maps = null,
        useCachedStamp = useCachedStamp,
    )
    stack.paint3dMaterialRibbon(spec.meshId, ribbonPointsSeg, count, matParams)
}

private fun Ditto3dPaintController.dispatchMaskRibbonSync(stack: DittoSceneMaterialStack, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    val count = copyPointsToRibbonSeg(spec.points)
    val targetLayerId = doc.activePaintLayerId ?: spec.baseDab.layerId
    val maskParams = MaskDab3dParams(
        layerId = targetLayerId,
        cx = spec.baseDab.cx,
        cy = spec.baseDab.cy,
        cz = spec.baseDab.cz,
        targetValue = if (brush.maskPaintWhite && !spec.useEraser) 1f else 0f,
        radius = spec.baseDab.radius,
        strength = spec.baseDab.strength,
        falloff = spec.baseDab.falloff,
        symmetryMask = spec.sym.axisMask,
    )
    stack.paintMask3dRibbon(spec.meshId, ribbonPointsSeg, count, maskParams)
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
            spec.meshId,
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
            spec.meshId,
            spec.triIndex,
            spec.dab,
            fillMode = brush.polygonFillMode.code,
        )
        else -> Unit
    }
}

private fun Ditto3dPaintController.paintCloneSync(stack: DittoSceneMaterialStack, spec: PaintDispatchSpec) {
    val src = doc.state.paintBrush.cloneSource ?: spec.prevPos
    stack.paint3dClone(
        spec.meshId,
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
        spec.meshId,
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
        spec.meshId,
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
