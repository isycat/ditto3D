package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SculptAlphaPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val ALPHA_TEX_SIZE = 64
private const val STAR_POINTS = 5f
private const val BRICK_ROWS = 4
private const val BRICK_COLS = 3
private const val SCALE_FREQ = 5f
private const val RIVET_RADIUS = 0.72f
private const val CRACK_FREQ_X = 3f
private const val CRACK_FREQ_Y = 6f
private const val CRACK_AMP = 0.6f
private const val CRACK_SHARPNESS = 8f
private const val SCALE_FALLOFF = 1.6f
private const val BRICK_MORTAR_U = 0.08f
private const val BRICK_MORTAR_V = 0.12f
private const val BRICK_GROOVE = 0.1f
private const val BRICK_FACE = 0.9f
private const val HALF_F = 0.5f
private const val PORES_FREQ = 9.0f
private const val WEAVE_FREQ = 5.0f
private const val SLASH_SHARPNESS = 7.0f
private const val HARD_STAMP_INNER = 0.85f
private const val HARD_STAMP_FEATHER = 0.15f

internal fun Ditto3dDocument.applyAlphaPreset(preset: SculptAlphaPreset) {
    updateBrushPrefs { it.copy(alphaPreset = preset, customAlphaName = null) }
    val id = state.activeObjectId ?: return
    val data = generateAlphaStamp(preset)
    context.scope.launch { primitives.meshTools.setAlphaStencil(id, ALPHA_TEX_SIZE, ALPHA_TEX_SIZE, data) }
}

internal fun Ditto3dDocument.addSculptLayer() {
    val id = state.activeObjectId ?: return
    val nextNum = (1..sculptLayers.size + 1).first { n -> sculptLayers.none { it.name == "Sculpt Layer $n" } }
    val name = "Sculpt Layer $nextNum"
    context.scope.launch {
        val index = primitives.meshTools.addSculptLayer(id, name)
        if (index >= 0) {
            sculptLayers = sculptLayers + SculptLayerItem(index, name, 1f)
            activeSculptLayerIndex = index
        }
    }
}

internal fun Ditto3dDocument.setSculptLayerStrength(index: Int, strength: Float) {
    val id = state.activeObjectId ?: return
    sculptLayers = sculptLayers.map { if (it.index == index) it.copy(strength = strength) else it }
    context.scope.launch {
        primitives.meshTools.setSculptLayerStrength(id, index, strength)
        refreshGeometryAfterEdit(id)
    }
}

internal fun generateAlphaStamp(preset: SculptAlphaPreset): FloatArray? {
    if (preset == SculptAlphaPreset.None) return null
    val out = FloatArray(ALPHA_TEX_SIZE * ALPHA_TEX_SIZE)
    val inv = 1f / (ALPHA_TEX_SIZE - 1).toFloat()
    for (y in 0 until ALPHA_TEX_SIZE) {
        val ny = y * inv * 2f - 1f
        for (x in 0 until ALPHA_TEX_SIZE) {
            val nx = x * inv * 2f - 1f
            val r = hypot(nx, ny)
            val edgeMask = ((1f - r) / 0.15f).coerceIn(0f, 1f)
            val raw = evalStampPattern(preset, nx, ny, r)
            out[y * ALPHA_TEX_SIZE + x] = (raw * edgeMask).coerceIn(0f, 1f)
        }
    }
    return out
}

private fun evalStampPattern(preset: SculptAlphaPreset, nx: Float, ny: Float, r: Float): Float = when (preset) {
    SculptAlphaPreset.None -> 0f
    SculptAlphaPreset.Soft -> (1f - r * r).coerceIn(0f, 1f)
    SculptAlphaPreset.Hard -> if (r < HARD_STAMP_INNER) 1f else ((1f - r) / HARD_STAMP_FEATHER).coerceIn(0f, 1f)
    SculptAlphaPreset.Slash -> (1f - (abs(ny) * SLASH_SHARPNESS).coerceIn(0f, 1f)) * (1f - nx * nx).coerceIn(0f, 1f)
    SculptAlphaPreset.Star,
    SculptAlphaPreset.Rivet,
    SculptAlphaPreset.Bricks,
    -> evalGeometricStamp(preset, nx, ny, r)
    SculptAlphaPreset.Scales,
    SculptAlphaPreset.Cracks,
    SculptAlphaPreset.SkinPores,
    SculptAlphaPreset.Weave,
    -> evalOrganicStamp(preset, nx, ny, r)
}

private fun evalGeometricStamp(preset: SculptAlphaPreset, nx: Float, ny: Float, r: Float): Float = when (preset) {
    SculptAlphaPreset.Star -> {
        val ang = atan2(ny, nx)
        val starR = 0.55f + 0.30f * cos(ang * STAR_POINTS)
        if (r < starR) (1f - r / starR).coerceIn(0f, 1f) else 0f
    }
    SculptAlphaPreset.Rivet -> {
        val dome = (1f - (r / RIVET_RADIUS) * (r / RIVET_RADIUS)).coerceIn(0f, 1f)
        val slot = if (abs(ny) < 0.08f && abs(nx) < 0.52f) 0.25f else 1f
        dome * slot
    }
    else -> {
        val u = ((nx + 1f) * HALF_F * BRICK_COLS)
        val v = ((ny + 1f) * HALF_F * BRICK_ROWS)
        val row = v.toInt()
        val fu = (u + if (row % 2 == 0) 0f else HALF_F) % 1f
        val fv = v % 1f
        if (fu < BRICK_MORTAR_U || fv < BRICK_MORTAR_V) BRICK_GROOVE else BRICK_FACE
    }
}

private fun evalOrganicStamp(preset: SculptAlphaPreset, nx: Float, ny: Float, r: Float): Float = when (preset) {
    SculptAlphaPreset.Scales -> {
        val u = (nx + 1f) * SCALE_FREQ
        val v = (ny + 1f) * SCALE_FREQ
        val row = v.toInt()
        val fu = ((u + if (row % 2 == 0) 0f else HALF_F) % 1f) - HALF_F
        val fv = (v % 1f) - HALF_F
        (1f - hypot(fu, fv) * SCALE_FALLOFF).coerceIn(0f, 1f)
    }
    SculptAlphaPreset.Cracks -> {
        val wave = sin(nx * PI.toFloat() * CRACK_FREQ_X + sin(ny * CRACK_FREQ_Y)) * HALF_F + HALF_F
        1f - (abs(ny - (wave - HALF_F) * CRACK_AMP) * CRACK_SHARPNESS).coerceIn(0f, 1f)
    }
    SculptAlphaPreset.SkinPores -> {
        val p = sin(nx * PI.toFloat() * PORES_FREQ) * sin(ny * PI.toFloat() * PORES_FREQ)
        ((1f - abs(p)) * (1f - r).coerceIn(0f, 1f)).coerceIn(0f, 1f)
    }
    else -> {
        val u = sin(nx * PI.toFloat() * WEAVE_FREQ)
        val v = sin(ny * PI.toFloat() * WEAVE_FREQ)
        (HALF_F + HALF_F * u * v).coerceIn(0f, 1f)
    }
}

internal fun Ditto3dDocument.pickAndLoadSculptAlpha() = context.scope.launch {
    val chosen = Ditto3dHostHooks.onPickImageFile?.invoke() ?: return@launch
    val decoded = readBrushAlpha(this@pickAndLoadSculptAlpha, chosen) ?: run {
        announce(Ditto3dStrings.alphaDecodeFailed() + " " + chosen.name)
        return@launch
    }
    val id = state.activeObjectId ?: return@launch
    primitives.meshTools.setAlphaStencil(id, decoded.width, decoded.height, decoded.pixels)
    updateBrushPrefs { it.copy(alphaPreset = SculptAlphaPreset.None, customAlphaName = decoded.fileName) }
    announce("${decoded.fileName} (${decoded.width}×${decoded.height})")
}
