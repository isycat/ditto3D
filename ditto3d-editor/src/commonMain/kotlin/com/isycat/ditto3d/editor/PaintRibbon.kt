package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushAlignmentMode
import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.dittomat.MatAlignment

private const val MIN_PAINT_STRENGTH = 0.04f
private const val PARTICLE_SEED_X = 997f
private const val PARTICLE_SEED_Y = 577f
private const val PARTICLE_SEED_Z = 313f

internal data class PaintRibbonSpec(
    val set: PaintSet,
    val points: List<Vec3>,
    val triIndex: Int,
    val baseDab: PaintDab3dParams,
    val sym: SymmetrySettings,
    val useEraser: Boolean,
    /** The dab the stroke laid before these, or null where it begins with them. */
    val from: Vec3? = null,
    /** Where the stroke goes at the dabs that land on the mesh, as in [PaintRun]. */
    val landings: Map<Int, Vec3> = emptyMap(),
)

internal data class PaintPen(val pressure: Float, val isStylus: Boolean, val isEraser: Boolean)

internal fun ScenePaintLayers.ribbonSpec(
    set: PaintSet,
    points: List<Vec3>,
    triIndex: Int,
    layerId: Int,
    recordUndo: Boolean,
    input: PaintPen = PaintPen(1f, false, false),
    from: Vec3? = null,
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
    return PaintRibbonSpec(set, points, triIndex, baseDab, sym, useEraser, from)
}

internal fun PaintBrushState.alignmentCode(materials: SceneMaterials): Int = when (alignmentMode) {
    BrushAlignmentMode.MaterialDefault ->
        materialLink?.let(materials::find)?.alignment?.code
            ?: MatAlignment.ModelAligned.code
    BrushAlignmentMode.BrushAligned -> MatAlignment.BrushAligned.code
    BrushAlignmentMode.ModelAligned -> MatAlignment.ModelAligned.code
    BrushAlignmentMode.WorldAligned -> MatAlignment.WorldAligned.code
    BrushAlignmentMode.Uv -> MatAlignment.Uv.code
}

internal fun Vec3.particleSeed(): Int = (x * PARTICLE_SEED_X + y * PARTICLE_SEED_Y + z * PARTICLE_SEED_Z).toInt()

private const val DEG_TO_RAD = (kotlin.math.PI / 180.0).toFloat()
private const val TURN_X = 1274126177
private const val TURN_Y = 1911520717
private const val TURN_Z = 668265263
private const val WAY_TO_FIRST_DAB = 0.25f
private const val JITTER_EPS = 1e-4f
private const val USE_STEP = 1103515245
private const val JITTER_SHIFT = 16
private const val FOR_TURN = 0
private const val FOR_SIZE = 1
private const val FOR_FLOW = 2
private const val FOR_X = 3
private const val FOR_Y = 4
private const val FOR_Z = 5
private const val JITTER_MASK = 0x7fff
private const val JITTER_NORM = 32767f
private const val JITTER_MIN_RADIUS_SCALE = 0.15f
private const val JITTER_MAX_RADIUS_SCALE = 1.5f
private const val JITTER_MIN_STRENGTH = 0.01f

/**
 * Dabs that the kernel lays in one go. [turn] is the angle of the tip where these have one of their own. It counts from the direction
 * [ahead] where the tip follows the stroke.
 */
internal class BrushDabs(val points: List<Vec3>, val dab: PaintDab3dParams, val turn: Float?, val ahead: Vec3? = null)

/** The dabs of [spec] as the brush varies them. Where each turns the tip its own way, they come one by one. */
internal fun PaintBrushState.dabs(spec: PaintRibbonSpec, hasTip: Boolean): List<BrushDabs> {
    val points = applyBrushScatter(spec.points, spec.baseDab.radius, scatter)
    if (!hasTip || !turnsTip) return listOf(BrushDabs(points, applyBrushJitter(spec.baseDab, sizeJitter, flowJitter), null))
    return points.mapIndexed { index, point ->
        val dab = applyBrushJitter(spec.baseDab.copy(cx = point.x, cy = point.y, cz = point.z), sizeJitter, flowJitter)
        val turn = angleRad + point.randomTurn() * angleJitter * DEG_TO_RAD
        BrushDabs(listOf(point), dab, turn, if (followsPath) spec.directionAt(index) else null)
    }
}

/** Whether the dabs of a stroke turn the tip in different ways. */
internal val PaintBrushState.turnsTip: Boolean get() = followsPath || angleJitter > JITTER_EPS

/** Whether the first dab of a stroke waits until the pen has moved, because only then the tip knows where to point. */
internal val PaintBrushState.waitsForWay: Boolean
    get() = followsPath && (alphaPreset != PaintAlphaPreset.None || customAlphaName != null) && paintsEveryDab(tool)

/** Where a stroke is that has not laid its first dab yet. It lays that after a short way. */
internal fun waitingPath(start: PaintSample, dab: WaitingDab) = PaintPathEnd(
    start.ray,
    dab.at,
    sinceDab = (start.spacing - start.radius * WAY_TO_FIRST_DAB).coerceAtLeast(0f),
    waiting = dab,
)

/** Where the stroke goes at one of its dabs, or null for a dab on its own. */
private fun PaintRibbonSpec.directionAt(index: Int): Vec3? {
    landings[index]?.let { return it }
    val here = points[index]
    val came = (points.getOrNull(index - 1) ?: from)?.let { here - it }
    return came?.takeIf { it.length() > 0f } ?: points.getOrNull(index + 1)?.let { it - here }?.takeIf { it.length() > 0f }
}

/**
 * A number from 0 to 1 for this place, another one for each [use]. Dabs of a small brush sit close together, so this tells apart the
 * smallest steps a coordinate can make. The browser's worker has the same in scene-paint.mjs.
 */
private fun Vec3.random(use: Int): Float {
    var bits = (x.toRawBits() * TURN_X) xor (y.toRawBits() * TURN_Y) xor (z.toRawBits() * TURN_Z) xor (use * USE_STEP)
    bits = (bits xor (bits ushr JITTER_SHIFT)) * TURN_X
    return (((bits xor (bits ushr JITTER_SHIFT)) ushr 1) and JITTER_MASK) / JITTER_NORM
}

private fun Vec3.randomEitherWay(use: Int) = random(use) * 2f - 1f

private fun Vec3.randomTurn() = randomEitherWay(FOR_TURN)

internal fun applyBrushScatter(points: List<Vec3>, radius: Float, scatter: Float): List<Vec3> {
    if (scatter <= JITTER_EPS || points.isEmpty()) return points
    val amp = radius * scatter
    return points.map { it + Vec3(it.randomEitherWay(FOR_X), it.randomEitherWay(FOR_Y), it.randomEitherWay(FOR_Z)) * amp }
}

internal fun applyBrushJitter(dab: PaintDab3dParams, sizeJitter: Float, flowJitter: Float): PaintDab3dParams {
    if (sizeJitter <= JITTER_EPS && flowJitter <= JITTER_EPS) return dab
    val at = Vec3(dab.cx, dab.cy, dab.cz)
    val rScale = (1f - sizeJitter * at.random(FOR_SIZE)).coerceIn(JITTER_MIN_RADIUS_SCALE, JITTER_MAX_RADIUS_SCALE)
    val sScale = (1f - flowJitter * at.random(FOR_FLOW)).coerceIn(JITTER_MIN_RADIUS_SCALE, 1f)
    return dab.copy(radius = dab.radius * rScale, strength = (dab.strength * sScale).coerceIn(JITTER_MIN_STRENGTH, 1f))
}
