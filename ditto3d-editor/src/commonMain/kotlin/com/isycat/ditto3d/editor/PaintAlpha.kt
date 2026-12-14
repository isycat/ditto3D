package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

private const val PAINT_ALPHA_SIZE = 64
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val HALF_F = 0.5f
private const val HASH_A = 12.9898f
private const val HASH_B = 78.233f
private const val HASH_C = 43758.547f
private const val HARD_INNER = 0.85f
private const val HARD_FEATHER = 0.15f
private const val SQUARE_HALF = 0.78f
private const val SQUARE_FEATHER = 0.08f
private const val WEAVE_FREQ = 5.0f
private const val BOLT_RADIUS = 0.76f
private const val BOLT_HEX_FREQ = 6.0f
private const val SCRATCH_FREQ = 11.0f
private const val GRUNGE_LOW_FREQ = 5.0f
private const val GRUNGE_HIGH_FREQ = 13.0f
private const val GRUNGE_BIAS = 0.22f
private const val GRUNGE_GAIN = 1.6f
private const val SPLATTER_FREQ = 9.0f
private const val SPLATTER_CORE_RADIUS = 0.55f
private const val SPLATTER_CORE_GAIN = 3.5f
private const val SPLATTER_DOT_LIMIT = 0.96f
private const val SPLATTER_DOT_THRESHOLD = 0.72f
private const val SCRATCH_WAVE_FREQ = 4.0f
private const val SCRATCH_GAIN = 2.2f
private const val SCRATCH_THRESHOLD = 0.86f
private const val BOLT_HOLE_RADIUS = 0.34f
private const val BOLT_HOLE_DEPTH = 0.25f

internal fun ScenePaintLayers.applyPaintAlpha(preset: PaintAlphaPreset, angleDeg: Float = doc.state.paintBrush.angleDeg) {
    doc.paint.updateBrush { it.copy(alphaPreset = preset, customAlphaName = null, angleDeg = angleDeg) }
    customAlpha = null
    val meshId = doc.state.activeObjectId ?: return
    val data = generatePaintAlpha(preset)
    val size = if (data == null) 0 else PAINT_ALPHA_SIZE
    doc.context.scope.launch { setAlpha(meshId, size, size, data, angleDeg * DEG_TO_RAD) }
}

internal fun generatePaintAlpha(preset: PaintAlphaPreset): FloatArray? {
    if (preset == PaintAlphaPreset.None) return null
    val out = FloatArray(PAINT_ALPHA_SIZE * PAINT_ALPHA_SIZE)
    val inv = 1f / (PAINT_ALPHA_SIZE - 1).toFloat()
    for (y in 0 until PAINT_ALPHA_SIZE) {
        val ny = y * inv * 2f - 1f
        for (x in 0 until PAINT_ALPHA_SIZE) {
            val nx = x * inv * 2f - 1f
            out[y * PAINT_ALPHA_SIZE + x] = evalPaintAlpha(preset, nx, ny).coerceIn(0f, 1f)
        }
    }
    return out
}

private fun evalPaintAlpha(preset: PaintAlphaPreset, nx: Float, ny: Float): Float {
    val r = hypot(nx, ny)
    return when (preset) {
        PaintAlphaPreset.None -> 1f
        PaintAlphaPreset.HardRound -> ((1f - r) / HARD_FEATHER).coerceIn(0f, 1f).let { if (r < HARD_INNER) 1f else it }
        PaintAlphaPreset.Square -> {
            val d = max(abs(nx), abs(ny))
            ((SQUARE_HALF + SQUARE_FEATHER - d) / SQUARE_FEATHER).coerceIn(0f, 1f)
        }
        PaintAlphaPreset.Grunge -> {
            val mask = ((1f - r) / 0.25f).coerceIn(0f, 1f)
            val n = pseudoNoise2d(nx * GRUNGE_LOW_FREQ, ny * GRUNGE_LOW_FREQ) * 0.6f +
                pseudoNoise2d(nx * GRUNGE_HIGH_FREQ, ny * GRUNGE_HIGH_FREQ) * 0.4f
            mask * ((n - GRUNGE_BIAS) * GRUNGE_GAIN).coerceIn(0f, 1f)
        }
        PaintAlphaPreset.Splatter -> {
            val core = ((SPLATTER_CORE_RADIUS - r) * SPLATTER_CORE_GAIN).coerceIn(0f, 1f)
            val dots = if (r < SPLATTER_DOT_LIMIT && pseudoNoise2d(nx * SPLATTER_FREQ, ny * SPLATTER_FREQ) > SPLATTER_DOT_THRESHOLD) {
                1f
            } else {
                0f
            }
            max(core, dots)
        }
        PaintAlphaPreset.Scratches -> {
            val mask = ((1f - r) * SCRATCH_GAIN).coerceIn(0f, 1f)
            val stripe = abs(sin((nx * SCRATCH_FREQ + sin(ny * SCRATCH_WAVE_FREQ)) * HALF_F))
            mask * if (stripe > SCRATCH_THRESHOLD) 1f else 0f
        }
        PaintAlphaPreset.Bolts -> {
            val ang = kotlin.math.atan2(ny, nx)
            val hexR = BOLT_RADIUS * (0.92f + 0.08f * cos(ang * BOLT_HEX_FREQ))
            val body = if (r < hexR) 1f else 0f
            val innerHole = if (r < BOLT_HOLE_RADIUS) BOLT_HOLE_DEPTH else 1f
            body * innerHole
        }
        PaintAlphaPreset.Weave -> {
            val mask = ((1f - r) / 0.2f).coerceIn(0f, 1f)
            val u = sin(nx * PI.toFloat() * WEAVE_FREQ)
            val v = sin(ny * PI.toFloat() * WEAVE_FREQ)
            mask * (HALF_F + HALF_F * u * v)
        }
    }
}

private fun pseudoNoise2d(x: Float, y: Float): Float {
    val s = sin(x * HASH_A + y * HASH_B) * HASH_C
    return s - kotlin.math.floor(s)
}

internal data class DecodedBrushAlpha(val width: Int, val height: Int, val pixels: FloatArray, val fileName: String)

internal expect suspend fun readBrushAlpha(doc: Ditto3dDocument, file: FilePath): DecodedBrushAlpha?

internal fun downsampleIfNeeded(w: Int, h: Int, src: FloatArray): Triple<Int, Int, FloatArray> {
    if (w <= MAX_BRUSH_ALPHA_DIM && h <= MAX_BRUSH_ALPHA_DIM) return Triple(w, h, src)
    val scale = min(MAX_BRUSH_ALPHA_DIM.toFloat() / w, MAX_BRUSH_ALPHA_DIM.toFloat() / h)
    val outW = (w * scale).toInt().coerceAtLeast(1)
    val outH = (h * scale).toInt().coerceAtLeast(1)
    val out = FloatArray(outW * outH)
    for (y in 0 until outH) {
        val sy = ((y + 0.5f) * h / outH - 0.5f).toInt().coerceIn(0, h - 1)
        for (x in 0 until outW) {
            val sx = ((x + 0.5f) * w / outW - 0.5f).toInt().coerceIn(0, w - 1)
            out[y * outW + x] = src[sy * w + sx]
        }
    }
    return Triple(outW, outH, out)
}

private const val MAX_BRUSH_ALPHA_DIM = 256

internal fun ScenePaintLayers.pickAndLoadPaintAlpha() = doc.context.scope.launch {
    val chosen = Ditto3dHostHooks.onPickImageFile?.invoke() ?: return@launch
    val decoded = readBrushAlpha(doc, chosen) ?: run {
        doc.announce(Ditto3dStrings.paintDecodeFailed(chosen.name))
        return@launch
    }
    customAlpha = decoded
    doc.paint.updateBrush { it.copy(alphaPreset = PaintAlphaPreset.None, customAlphaName = decoded.fileName) }
    val meshId = doc.state.activeObjectId ?: return@launch
    setAlpha(meshId, decoded.width, decoded.height, decoded.pixels, doc.state.paintBrush.angleDeg * DEG_TO_RAD)
    doc.announce(Ditto3dStrings.paintAlphaLoaded(name = decoded.fileName, width = decoded.width, height = decoded.height))
}

internal fun ScenePaintLayers.reapplyCustomPaintAlphaAngle(angleDeg: Float) {
    doc.paint.updateBrush { it.copy(angleDeg = angleDeg) }
    val alpha = customAlpha ?: return
    val meshId = doc.state.activeObjectId ?: return
    doc.context.scope.launch { setAlpha(meshId, alpha.width, alpha.height, alpha.pixels, angleDeg * DEG_TO_RAD) }
}

internal fun brushAlphaPixels(argbPixels: IntArray): FloatArray = FloatArray(argbPixels.size) { i ->
    val argb = argbPixels[i]
    val red = ((argb ushr SHIFT_R) and BYTE_MASK) * INV_255
    val green = ((argb ushr SHIFT_G) and BYTE_MASK) * INV_255
    val blue = (argb and BYTE_MASK) * INV_255
    val alpha = (argb ushr SHIFT_A) * INV_255
    ((LUM_R * red + LUM_G * green + LUM_B * blue) * alpha).coerceIn(0f, 1f)
}

private const val BYTE_MASK = 0xFF
private const val INV_255 = 1f / 255f
private const val LUM_R = 0.299f
private const val LUM_G = 0.587f
private const val LUM_B = 0.114f
private const val SHIFT_R = 16
private const val SHIFT_G = 8
private const val SHIFT_A = 24
