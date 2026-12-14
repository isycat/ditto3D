package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushAlignmentMode
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatAlignment

private const val MIN_PAINT_STRENGTH = 0.04f
private const val PARTICLE_SEED_X = 997f
private const val PARTICLE_SEED_Y = 577f
private const val PARTICLE_SEED_Z = 313f

internal data class PaintRibbonSpec(
    val meshId: Long,
    val points: List<Vec3>,
    val triIndex: Int,
    val baseDab: PaintDab3dParams,
    val sym: SymmetrySettings,
    val useEraser: Boolean,
)

internal data class PaintPen(val pressure: Float, val isStylus: Boolean, val isEraser: Boolean)

internal fun ScenePaintLayers.ribbonSpec(
    meshId: Long,
    points: List<Vec3>,
    triIndex: Int,
    layerId: Int,
    recordUndo: Boolean,
    input: PaintPen = PaintPen(1f, false, false),
): PaintRibbonSpec {
    val (pressure, isStylus, isEraser) = input
    val brush = doc.state.paintBrush
    val firstPt = points.first()
    val pen = Ditto3dPreferencesPages.penPrefs
    val effectiveRadius = brush.radius * pen.radiusMultiplier(pressure, isStylus)
    val effectiveStrength = (brush.strength * brush.flow * pen.strengthMultiplier(pressure, isStylus)).coerceIn(MIN_PAINT_STRENGTH, 1f)
    val effectiveAlpha = pen.opacityMultiplier(pressure, isStylus).coerceIn(MIN_PAINT_STRENGTH, 1f)
    val useEraser = brush.tool == PaintToolKind.Eraser || (isEraser && pen.autoSwitchEraser)
    val sym = brush.effectiveSymmetry(doc.state.sceneSymmetry)
    val falloff = FalloffCurve.entries.getOrElse(brush.falloffOrdinal) { FalloffCurve.Smooth }
    val baseDab = PaintDab3dParams(
        layerId = layerId,
        cx = firstPt.x,
        cy = firstPt.y,
        cz = firstPt.z,
        channelMask = brush.channelMask,
        r = brush.baseR,
        g = brush.baseG,
        b = brush.baseB,
        a = if (brush.paintOpacity) brush.opacity else effectiveAlpha,
        metallic = brush.metallic,
        roughness = brush.roughness,
        height = (brush.height * 0.5f + 0.5f).coerceIn(0f, 1f),
        radius = effectiveRadius,
        strength = effectiveStrength,
        falloff = falloff,
        symmetryMask = sym.axisMask,
        eraser = useEraser,
        recordUndo = recordUndo,
    )
    return PaintRibbonSpec(meshId, points, triIndex, baseDab, sym, useEraser)
}

internal fun PaintBrushState.alignmentCode(): Int = when (alignmentMode) {
    BrushAlignmentMode.MaterialDefault ->
        materialPresetName?.let { DittoMatRegistry.findByName(it).alignment.code }
            ?: MatAlignment.ModelAligned.code
    BrushAlignmentMode.BrushAligned -> MatAlignment.BrushAligned.code
    BrushAlignmentMode.ModelAligned -> MatAlignment.ModelAligned.code
    BrushAlignmentMode.WorldAligned -> MatAlignment.WorldAligned.code
    BrushAlignmentMode.Uv -> MatAlignment.Uv.code
}

internal fun Vec3.particleSeed(): Int = (x * PARTICLE_SEED_X + y * PARTICLE_SEED_Y + z * PARTICLE_SEED_Z).toInt()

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

internal fun applyBrushScatter(points: List<Vec3>, radius: Float, scatter: Float): List<Vec3> {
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

internal fun applyBrushJitter(dab: PaintDab3dParams, sizeJitter: Float, flowJitter: Float): PaintDab3dParams {
    if (sizeJitter <= JITTER_EPS && flowJitter <= JITTER_EPS) return dab
    val h = (dab.cx * PARTICLE_SEED_X + dab.cy * PARTICLE_SEED_Y + dab.cz * PARTICLE_SEED_Z).toInt()
    val u1 = (((h * JITTER_LCG_A1 + JITTER_LCG_C1) ushr JITTER_SHIFT) and JITTER_MASK) / JITTER_NORM
    val u2 = (((h * JITTER_LCG_A2 + JITTER_LCG_C2) ushr JITTER_SHIFT) and JITTER_MASK) / JITTER_NORM
    val rScale = (1f - sizeJitter * u1).coerceIn(JITTER_MIN_RADIUS_SCALE, JITTER_MAX_RADIUS_SCALE)
    val sScale = (1f - flowJitter * u2).coerceIn(JITTER_MIN_RADIUS_SCALE, 1f)
    return dab.copy(radius = dab.radius * rScale, strength = (dab.strength * sScale).coerceIn(JITTER_MIN_STRENGTH, 1f))
}
