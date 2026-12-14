package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushAlignmentMode
import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.MaskDab3dParams
import com.isycat.ditto3d.kernel.MaterialDab3dParams
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.ParticleDab3dParams
import com.isycat.ditto3d.kernel.SmudgeDabParams
import com.isycat.ditto3d.kernel.addMaskFill
import com.isycat.ditto3d.kernel.clearMask
import com.isycat.ditto3d.kernel.duplicateLayer
import com.isycat.ditto3d.kernel.exportChannelPng
import com.isycat.ditto3d.kernel.invertMask
import com.isycat.ditto3d.kernel.paint3dMaterialRibbon
import com.isycat.ditto3d.kernel.paint3dSmudge
import com.isycat.ditto3d.kernel.paintMask3dRibbon
import com.isycat.ditto3d.kernel.paintParticleBrush
import com.isycat.ditto3d.kernel.polygonFill3d
import com.isycat.ditto3d.kernel.samplePbrAtWorld
import com.isycat.ditto3d.kernel.setBrushAlignment
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatAlignment
import kotlinx.coroutines.launch
import java.lang.foreign.ValueLayout
import java.nio.file.Files
import java.nio.file.Path

private const val MIN_PICK_ROUGHNESS = 0.02f
private const val PARTICLE_SEED_X = 997f
private const val PARTICLE_SEED_Y = 577f
private const val PARTICLE_SEED_Z = 313f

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

internal data class PaintRibbonSpec(
    val meshId: Long,
    val points: List<Vec3>,
    val triIndex: Int,
    val baseDab: PaintDab3dParams,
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

private fun Ditto3dPaintController.dispatchBrushRibbonSync(stack: DittoSceneMaterialStack, spec: PaintRibbonSpec) {
    val brush = doc.state.paintBrush
    val scatteredPts = applyBrushScatter(spec.points, spec.baseDab.radius, brush.scatter)
    val count = copyPointsToRibbonSeg(scatteredPts)
    val matMaps = brush.materialPresetName?.let(::resolveNativeMaterialMaps)
    val alignCode = when (brush.alignmentMode) {
        BrushAlignmentMode.MaterialDefault ->
            brush.materialPresetName?.let { DittoMatRegistry.findByName(it).alignment.code }
                ?: MatAlignment.ModelAligned.code
        BrushAlignmentMode.BrushAligned -> MatAlignment.BrushAligned.code
        BrushAlignmentMode.ModelAligned -> MatAlignment.ModelAligned.code
        BrushAlignmentMode.WorldAligned -> MatAlignment.WorldAligned.code
        BrushAlignmentMode.Uv -> MatAlignment.Uv.code
    }
    stack.setBrushAlignment(alignCode)
    val jitteredDab = applyBrushJitter(spec.baseDab, brush.sizeJitter, brush.flowJitter)
    val matParams = MaterialDab3dParams(
        dab = jitteredDab,
        symOriginX = spec.sym.origin.x,
        symOriginY = spec.sym.origin.y,
        symOriginZ = spec.sym.origin.z,
        radialCount = spec.sym.effectiveRadialCount,
        radialAxis = spec.sym.radialAxis,
        tiling = brush.materialTiling,
        maps = matMaps,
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
        PaintToolKind.PolygonFill -> stack.polygonFill3d(
            spec.meshId,
            spec.triIndex,
            spec.dab,
            fillMode = brush.polygonFillMode.code,
        )
        else -> Unit
    }
}

private const val JITTER_EPS = 1e-4f
private const val JITTER_LCG_A1 = 1103515245
private const val JITTER_LCG_C1 = 12345
private const val JITTER_LCG_A2 = 1664525
private const val JITTER_LCG_C2 = 1013904223
private const val JITTER_SHIFT = 16
private const val JITTER_MASK = 0x7fff
private const val JITTER_NORM = 32767f
private const val JITTER_MIN_RADIUS_SCALE = 0.15f
private const val JITTER_MAX_RADIUS_SCALE = 1.5f
private const val JITTER_MIN_STRENGTH = 0.01f

private fun applyBrushScatter(points: List<Vec3>, radius: Float, scatter: Float): List<Vec3> {
    if (scatter <= JITTER_EPS || points.isEmpty()) return points
    val amp = radius * scatter
    return points.mapIndexed { idx, pt ->
        val h = ((pt.x * PARTICLE_SEED_X + pt.y * PARTICLE_SEED_Y + pt.z * PARTICLE_SEED_Z).toInt() xor (idx * JITTER_LCG_A1))
        val ux = (((h * JITTER_LCG_A1 + JITTER_LCG_C1) ushr JITTER_SHIFT) and JITTER_MASK) / JITTER_NORM * 2f - 1f
        val uy = (((h * JITTER_LCG_A2 + JITTER_LCG_C2) ushr JITTER_SHIFT) and JITTER_MASK) / JITTER_NORM * 2f - 1f
        val uz = ((((h xor JITTER_LCG_C2) * JITTER_LCG_A1 + JITTER_LCG_C1) ushr JITTER_SHIFT) and JITTER_MASK) / JITTER_NORM * 2f - 1f
        Vec3(pt.x + ux * amp, pt.y + uy * amp, pt.z + uz * amp)
    }
}

private fun applyBrushJitter(dab: PaintDab3dParams, sizeJitter: Float, flowJitter: Float): PaintDab3dParams {
    if (sizeJitter <= JITTER_EPS && flowJitter <= JITTER_EPS) return dab
    val h = (dab.cx * PARTICLE_SEED_X + dab.cy * PARTICLE_SEED_Y + dab.cz * PARTICLE_SEED_Z).toInt()
    val u1 = (((h * JITTER_LCG_A1 + JITTER_LCG_C1) ushr JITTER_SHIFT) and JITTER_MASK) / JITTER_NORM
    val u2 = (((h * JITTER_LCG_A2 + JITTER_LCG_C2) ushr JITTER_SHIFT) and JITTER_MASK) / JITTER_NORM
    val rScale = (1f - sizeJitter * u1).coerceIn(JITTER_MIN_RADIUS_SCALE, JITTER_MAX_RADIUS_SCALE)
    val sScale = (1f - flowJitter * u2).coerceIn(JITTER_MIN_RADIUS_SCALE, 1f)
    return dab.copy(radius = dab.radius * rScale, strength = (dab.strength * sScale).coerceIn(JITTER_MIN_STRENGTH, 1f))
}

private fun Ditto3dPaintController.paintParticleSync(stack: DittoSceneMaterialStack, spec: PaintDispatchSpec) {
    val brush = doc.state.paintBrush
    val seed = (spec.hitPos.x * PARTICLE_SEED_X + spec.hitPos.y * PARTICLE_SEED_Y + spec.hitPos.z * PARTICLE_SEED_Z).toInt()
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

internal fun Ditto3dPaintController.duplicateActiveLayer(layerId: Int) {
    val meshId = doc.state.activeObjectId ?: return
    val srcFill = fillConfigs[meshId to layerId]
    mutateActiveStack(Ditto3dStrings.paintLayerDuplicate()) { stack ->
        val newId = stack.duplicateLayer(layerId)
        if (newId > 0) {
            if (srcFill != null) fillConfigs[meshId to newId] = srcFill
            doc.activePaintLayerId = newId
        }
    }
}

internal fun Ditto3dPaintController.addMaskFill(layerId: Int, white: Boolean) {
    val label = if (white) Ditto3dStrings.paintMaskWhite() else Ditto3dStrings.paintMaskBlack()
    mutateActiveStack(label) { stack -> stack.addMaskFill(layerId, white = white) }
}

internal fun Ditto3dPaintController.invertLayerMask(layerId: Int) {
    mutateActiveStack(Ditto3dStrings.paintMaskInvert()) { stack -> stack.invertMask(layerId) }
}

internal fun Ditto3dPaintController.clearLayerMask(layerId: Int) {
    mutateActiveStack(Ditto3dStrings.paintMaskClear()) { stack -> stack.clearMask(layerId) }
}

internal fun Ditto3dPaintController.exportPbrMaps() {
    val meshId = doc.state.activeObjectId ?: return
    val baseName = (doc.state.activeObject()?.name ?: "mesh").replace(Regex("[^A-Za-z0-9_-]"), "_")
    val exportDir = Path.of(System.getProperty("user.home"), "ditto3D-exports", baseName)
    doc.context.scope.launch {
        val written = doc.actor.runOnKernel { scene ->
            val stack = ensureStackSync(scene, meshId)
            stack.evaluateDirty()
            Files.createDirectories(exportDir)
            val maps = listOf(
                0 to "BaseColor",
                1 to "Metallic",
                2 to "Roughness",
                3 to "Height",
                4 to "Normal",
                5 to "Emissive",
                6 to "AO",
            )
            var count = 0
            for ((idx, suffix) in maps) {
                val png = stack.exportChannelPng(idx, srgb = idx == 0)
                if (png.isNotEmpty()) {
                    Files.write(exportDir.resolve("${baseName}_$suffix.png"), png)
                    count++
                }
            }
            count
        }
        if (written > 0) {
            doc.announce("${Ditto3dStrings.paintExportedMaps()} ($written)")
        }
    }
}
