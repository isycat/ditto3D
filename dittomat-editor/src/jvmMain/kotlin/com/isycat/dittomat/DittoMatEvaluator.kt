package com.isycat.dittomat

import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

/**
 * Evaluates a [DittoMatData] Substance-style layer stack (including nested Smart Groups and
 * procedural generators) into a live [PbrTextureSet] (`baseColor`, `aorm`, `emissive`).
 */
object DittoMatEvaluator {
    private const val MAX_BYTE = 255f
    private const val ALPHA_OPAQUE = 0xFF shl 24
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val TWO_PI = (PI * 2.0).toFloat()
    private const val DEFAULT_BASE = 0.72f
    private const val DEFAULT_ROUGH = 0.5f
    private const val HASH_A = 127.1f
    private const val HASH_B = 311.7f
    private const val HASH_MULT = 43758.547f
    private const val MASK_BIAS = 0.5f
    private const val WEAR_LOW = 0.45f
    private const val WEAR_HIGH = 0.78f

    fun evaluate(material: DittoMatData, size: Int = DEFAULT_PREVIEW_SIZE): PbrTextureSet {
        val count = size * size
        val r = FloatArray(count) { DEFAULT_BASE }
        val g = FloatArray(count) { DEFAULT_BASE }
        val b = FloatArray(count) { DEFAULT_BASE }
        val ao = FloatArray(count) { 1f }
        val rough = FloatArray(count) { DEFAULT_ROUGH }
        val metal = FloatArray(count) { 0f }
        val em = FloatArray(count) { 0f }

        val flatLayers = flattenVisible(material.layers)
        val channels = MaterialChannels(
            color = ColorChannels(r, g, b),
            surface = SurfaceChannels(ao, rough, metal, em),
        )
        for (layer in flatLayers) {
            applyLayer(channels, layer, size)
        }
        return packTextures(channels, size)
    }

    private class ColorChannels(val r: FloatArray, val g: FloatArray, val b: FloatArray)

    private class SurfaceChannels(val ao: FloatArray, val rough: FloatArray, val metal: FloatArray, val em: FloatArray)

    private class MaterialChannels(val color: ColorChannels, val surface: SurfaceChannels)

    private fun flattenVisible(layers: List<MatLayer>): List<MatLayer> {
        val out = ArrayList<MatLayer>()
        for (layer in layers) {
            if (!layer.visible) continue
            if (layer.kind == MatLayerKind.SmartGroup) {
                out += flattenVisible(layer.children).map { child ->
                    child.copy(opacity = (child.opacity * layer.opacity).coerceIn(0f, 1f))
                }
            } else {
                out += layer
            }
        }
        return out
    }

    private fun applyLayer(ch: MaterialChannels, layer: MatLayer, size: Int) {
        val inv = 1f / size.toFloat()
        var idx = 0
        for (y in 0 until size) {
            val v = (y + MASK_BIAS) * inv
            for (x in 0 until size) {
                val u = (x + MASK_BIAS) * inv
                val mask = samplePattern(layer, u, v) * layer.opacity.coerceIn(0f, 1f)
                if (mask > 0f) {
                    val invM = 1f - mask
                    ch.color.r[idx] = ch.color.r[idx] * invM + layer.baseR * mask
                    ch.color.g[idx] = ch.color.g[idx] * invM + layer.baseG * mask
                    ch.color.b[idx] = ch.color.b[idx] * invM + layer.baseB * mask
                    ch.surface.rough[idx] = ch.surface.rough[idx] * invM + layer.roughness * mask
                    ch.surface.metal[idx] = ch.surface.metal[idx] * invM + layer.metallic * mask
                    ch.surface.em[idx] = ch.surface.em[idx] * invM + layer.emissive * mask
                    ch.surface.ao[idx] = (ch.surface.ao[idx] - abs(layer.height) * mask * AO_HEIGHT_STRENGTH).coerceIn(MIN_AO, 1f)
                }
                idx++
            }
        }
    }

    private fun samplePattern(layer: MatLayer, u: Float, v: Float): Float {
        if (layer.kind == MatLayerKind.Fill || layer.kind == MatLayerKind.Paint) return 1f
        val sc = layer.scale.coerceAtLeast(1f)
        return when (layer.generator) {
            MatGeneratorKind.None -> 1f
            MatGeneratorKind.Noise -> valueNoise(u * sc, v * sc)
            MatGeneratorKind.EdgeWear -> {
                val n = valueNoise(u * sc, v * sc) * WEAR_COARSE_W +
                    valueNoise(u * sc * WEAR_FINE_FREQ, v * sc * WEAR_FINE_FREQ) * WEAR_FINE_W
                ((n - WEAR_LOW) / (WEAR_HIGH - WEAR_LOW)).coerceIn(0f, 1f)
            }
            MatGeneratorKind.Stripes -> {
                val warp = valueNoise(u * sc * STRIPE_WARP_FREQ, v * sc * STRIPE_WARP_FREQ) * STRIPE_WARP_AMP
                MASK_BIAS + MASK_BIAS * sin((u * sc + warp) * TWO_PI)
            }
            MatGeneratorKind.Checker -> {
                val cx = floor(u * sc).toInt()
                val cy = floor(v * sc).toInt()
                if ((cx + cy) and 1 == 0) 1f else 0f
            }
        }
    }

    private fun valueNoise(x: Float, y: Float): Float {
        val ix = floor(x)
        val iy = floor(y)
        val fx = x - ix
        val fy = y - iy
        val sx = fx * fx * (SMOOTH_A - SMOOTH_B * fx)
        val sy = fy * fy * (SMOOTH_A - SMOOTH_B * fy)
        val a = hash2(ix, iy)
        val b = hash2(ix + 1f, iy)
        val c = hash2(ix, iy + 1f)
        val d = hash2(ix + 1f, iy + 1f)
        return (a * (1f - sx) + b * sx) * (1f - sy) + (c * (1f - sx) + d * sx) * sy
    }

    private fun hash2(x: Float, y: Float): Float {
        val raw = sin(x * HASH_A + y * HASH_B) * HASH_MULT
        return raw - floor(raw)
    }

    private fun packTextures(ch: MaterialChannels, size: Int): PbrTextureSet {
        val count = size * size
        val basePixels = IntArray(count)
        val aormPixels = IntArray(count)
        val emPixels = IntArray(count)
        var hasEmissive = false
        for (i in 0 until count) {
            basePixels[i] = packRgb(ch.color.r[i], ch.color.g[i], ch.color.b[i])
            aormPixels[i] = packRgb(ch.surface.ao[i], ch.surface.rough[i], ch.surface.metal[i])
            val e = ch.surface.em[i]
            if (e > EMISSIVE_EPSILON) {
                hasEmissive = true
                emPixels[i] = packRgb(ch.color.r[i] * e, ch.color.g[i] * e, ch.color.b[i] * e)
            } else {
                emPixels[i] = ALPHA_OPAQUE
            }
        }
        return PbrTextureSet(
            baseColor = Texture2D(size, size, basePixels),
            aorm = Texture2D(size, size, aormPixels),
            emissive = if (hasEmissive) Texture2D(size, size, emPixels) else null,
        )
    }

    private fun packRgb(r: Float, g: Float, b: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * MAX_BYTE).toInt()
        val gi = (g.coerceIn(0f, 1f) * MAX_BYTE).toInt()
        val bi = (b.coerceIn(0f, 1f) * MAX_BYTE).toInt()
        return ALPHA_OPAQUE or (ri shl RED_SHIFT) or (gi shl GREEN_SHIFT) or bi
    }

    const val DEFAULT_PREVIEW_SIZE: Int = 256
    private const val AO_HEIGHT_STRENGTH = 0.35f
    private const val MIN_AO = 0.25f
    private const val EMISSIVE_EPSILON = 0.01f
    private const val WEAR_COARSE_W = 0.7f
    private const val WEAR_FINE_W = 0.3f
    private const val WEAR_FINE_FREQ = 2.3f
    private const val STRIPE_WARP_FREQ = 0.35f
    private const val STRIPE_WARP_AMP = 0.6f
    private const val SMOOTH_A = 3f
    private const val SMOOTH_B = 2f
}
