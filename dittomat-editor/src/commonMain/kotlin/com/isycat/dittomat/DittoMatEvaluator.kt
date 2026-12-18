package com.isycat.dittomat

import com.isycat.ditto3d.kernel.DittoMatEvalStats
import com.isycat.ditto3d.kernel.DittoMatKernelCustomSlot
import com.isycat.ditto3d.kernel.DittoMatKernelEvalRequest
import com.isycat.ditto3d.kernel.DittoMatKernelEvalResult
import com.isycat.ditto3d.kernel.DittoMatKernelFlags
import com.isycat.ditto3d.kernel.DittoMatKernelLayer
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Evaluates a Substance-grade [DittoMatData] layer stack (PBR channels, blend modes, procedural
 * generators, per-layer masks, nested Smart Groups, and user-defined custom channels) into live
 * [PbrTextureSet] textures.
 *
 * Delegates to `dittomesh`'s 16-core native Rust kernel with bounded DAG caching on JVM and Native,
 * and uses [DittoMatCommonCache]'s bounded DAG cache on Wasm/fallback.
 */
object DittoMatEvaluator {
    fun evaluate(material: DittoMatData, size: Int = DEFAULT_PREVIEW_SIZE, soloCustomChannel: String? = null): PbrTextureSet {
        val graph = material.graph
        if (material.useGraph && graph != null && soloCustomChannel == null) {
            return DittoMatGraphEvaluator.evaluate(graph, size)
        }
        val req = buildKernelRequest(material, size, soloCustomChannel)
        val native = evaluateNativeDittoMat(req)
        return if (native != null) {
            toPbrTextures(native)
        } else {
            DittoMatCommonCache.evaluate(material, size, soloCustomChannel)
        }
    }

    /** Uncached pure-Kotlin reference evaluation used for bit-parity and speedup verification. */
    fun evaluateReference(material: DittoMatData, size: Int = DEFAULT_PREVIEW_SIZE, soloCustomChannel: String? = null): PbrTextureSet {
        val channels = DittoMatChannelState.create(size * size, material.customChannels)
        for (layer in flattenVisible(material.layers)) {
            val opacity = layer.opacity.coerceIn(0f, 1f)
            if (opacity <= 0f) continue
            if (needsPattern(layer)) {
                applyPatternLayer(channels, layer, computePatternBuffer(layer, size), opacity)
            } else {
                applyUniformLayer(channels, layer, opacity)
            }
        }
        return packOutput(channels, size, soloCustomChannel)
    }

    fun clearCache() {
        clearNativeDittoMatCache()
        DittoMatCommonCache.clear()
    }

    fun stats(reset: Boolean = false): DittoMatEvalStats = nativeDittoMatStats(reset) ?: DittoMatCommonCache.stats(reset)

    internal fun flattenVisible(layers: List<MatLayer>): List<MatLayer> {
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

    internal fun computePatternBuffer(layer: MatLayer, size: Int): FloatArray {
        val inv = 1f / size.toFloat()
        val out = FloatArray(size * size)
        var idx = 0
        for (y in 0 until size) {
            val v = (y + MASK_BIAS) * inv
            for (x in 0 until size) {
                val u = (x + MASK_BIAS) * inv
                out[idx++] = DittoMatNoise.samplePattern(layer, u, v) * DittoMatNoise.sampleLayerMask(layer, u, v)
            }
        }
        return out
    }

    internal fun applyPatternLayer(ch: DittoMatChannelState, layer: MatLayer, pattern: FloatArray, opacity: Float) {
        for (i in pattern.indices) {
            val mask = (pattern[i] * opacity).coerceIn(0f, 1f)
            if (mask > 0f) {
                blendIntoChannels(ch, layer, i, mask)
            }
        }
    }

    internal fun applyUniformLayer(ch: DittoMatChannelState, layer: MatLayer, mask: Float) {
        for (i in ch.r.indices) {
            blendIntoChannels(ch, layer, i, mask)
        }
    }

    internal fun packOutput(ch: DittoMatChannelState, size: Int, soloCustomChannel: String?): PbrTextureSet {
        val soloData = soloCustomChannel?.let { ch.custom[it] }
        return if (soloData != null) {
            val grey = IntArray(size * size) { i ->
                val v = soloData[i]
                packRgb(v, v, v)
            }
            PbrTextureSet(baseColor = Texture2D(size, size, grey))
        } else {
            packTextures(ch, size)
        }
    }

    private fun blendIntoChannels(ch: DittoMatChannelState, layer: MatLayer, idx: Int, mask: Float) {
        val mode = layer.blendMode
        if (layer.enableBaseColor) {
            ch.r[idx] = blendScalar(ch.r[idx], layer.baseR, mode, mask)
            ch.g[idx] = blendScalar(ch.g[idx], layer.baseG, mode, mask)
            ch.b[idx] = blendScalar(ch.b[idx], layer.baseB, mode, mask)
        }
        if (layer.enableRoughness) ch.rough[idx] = blendScalar(ch.rough[idx], layer.roughness, mode, mask)
        if (layer.enableMetallic) ch.metal[idx] = blendScalar(ch.metal[idx], layer.metallic, mode, mask)
        if (layer.enableEmissive) ch.em[idx] = blendScalar(ch.em[idx], layer.emissive, mode, mask)
        if (layer.enableHeight) {
            ch.height[idx] = blendScalar(ch.height[idx], layer.height, mode, mask)
            ch.ao[idx] = (ch.ao[idx] - abs(layer.height) * mask * AO_HEIGHT_STRENGTH).coerceIn(MIN_AO, 1f)
        }
        for ((name, targetVal) in layer.customValues) {
            val buf = ch.custom[name] ?: continue
            buf[idx] = blendScalar(buf[idx], targetVal, mode, mask)
        }
    }

    private fun blendScalar(dst: Float, src: Float, mode: MatBlendMode, alpha: Float): Float {
        val blended = when (mode) {
            MatBlendMode.Normal -> src
            MatBlendMode.Multiply -> dst * src
            MatBlendMode.Screen -> 1f - (1f - dst) * (1f - src)
            MatBlendMode.Overlay -> if (dst < MASK_BIAS) 2f * dst * src else 1f - 2f * (1f - dst) * (1f - src)
            MatBlendMode.SoftLight -> (1f - 2f * src) * dst * dst + 2f * src * dst
            MatBlendMode.Add -> (dst + src).coerceAtMost(2f)
            MatBlendMode.Max -> max(dst, src)
            MatBlendMode.Min -> min(dst, src)
        }
        return (dst * (1f - alpha) + blended * alpha).coerceIn(0f, 2f)
    }

    private fun packTextures(ch: DittoMatChannelState, size: Int): PbrTextureSet {
        val count = size * size
        val basePixels = IntArray(count)
        val aormPixels = IntArray(count)
        val emPixels = IntArray(count)
        val opacityBuf = findCustom(ch, "opacity")
        var hasEmissive = false
        for (i in 0 until count) {
            val alpha = opacityBuf?.get(i) ?: 1f
            basePixels[i] = packRgba(ch.r[i], ch.g[i], ch.b[i], alpha)
            aormPixels[i] = packRgba(ch.ao[i], ch.rough[i], ch.metal[i], ch.height[i])
            val e = ch.em[i]
            if (e > EMISSIVE_EPSILON) {
                hasEmissive = true
                emPixels[i] = packRgb(ch.r[i] * e, ch.g[i] * e, ch.b[i] * e)
            } else {
                emPixels[i] = ALPHA_OPAQUE
            }
        }
        val normalPixels = buildSobelNormals(ch.height, size)
        return PbrTextureSet(
            baseColor = Texture2D(size, size, basePixels),
            aorm = Texture2D(size, size, aormPixels),
            emissive = if (hasEmissive) Texture2D(size, size, emPixels) else null,
            normal = normalPixels?.let { Texture2D(size, size, it) },
            openPbr = packOpenPbrTexture(ch, size),
        )
    }

    private fun packOpenPbrTexture(ch: DittoMatChannelState, size: Int): Texture2D? {
        val coatBuf = findCustom(ch, "coat", "clearcoat")
        val coatRBuf = findCustom(ch, "coat_roughness", "coat roughness")
        val fuzzBuf = findCustom(ch, "sheen", "fuzz")
        val sssBuf = findCustom(ch, "subsurface")
        val count = size * size
        val active = (0 until count).any { hasActiveOpenPbr(coatBuf, fuzzBuf, sssBuf, it) }
        if (!active) return null
        val lobePixels = IntArray(count) { i ->
            packRgba(
                r = coatBuf?.get(i) ?: 0f,
                g = coatRBuf?.get(i) ?: DEFAULT_COAT_ROUGH,
                b = fuzzBuf?.get(i) ?: 0f,
                a = sssBuf?.get(i) ?: 0f,
            )
        }
        return Texture2D(size, size, lobePixels)
    }

    private fun findCustom(ch: DittoMatChannelState, vararg names: String): FloatArray? =
        ch.custom.entries.firstOrNull { entry -> names.any { entry.key.equals(it, ignoreCase = true) } }?.value

    private fun hasActiveOpenPbr(coat: FloatArray?, fuzz: FloatArray?, sss: FloatArray?, idx: Int): Boolean =
        (coat != null && coat[idx] > LOBE_EPSILON) ||
            (fuzz != null && fuzz[idx] > LOBE_EPSILON) ||
            (sss != null && sss[idx] > LOBE_EPSILON)

    private fun buildSobelNormals(height: FloatArray, size: Int): IntArray? {
        var minH = height[0]
        var maxH = height[0]
        for (h in height) {
            if (h < minH) minH = h
            if (h > maxH) maxH = h
        }
        if (maxH - minH < NORMAL_EPS) return null
        val out = IntArray(size * size)
        val mask = size - 1
        val powerOfTwo = (size and mask) == 0
        for (y in 0 until size) {
            val yUp = if (powerOfTwo) (y - 1) and mask else (y - 1 + size) % size
            val yDn = if (powerOfTwo) (y + 1) and mask else (y + 1) % size
            for (x in 0 until size) {
                val xL = if (powerOfTwo) (x - 1) and mask else (x - 1 + size) % size
                val xR = if (powerOfTwo) (x + 1) and mask else (x + 1) % size
                val dx = (height[y * size + xR] - height[y * size + xL]) * NORMAL_STRENGTH
                val dy = (height[yDn * size + x] - height[yUp * size + x]) * NORMAL_STRENGTH
                val invLen = 1f / sqrt(dx * dx + dy * dy + 1f)
                val nx = -dx * invLen * MASK_BIAS + MASK_BIAS
                val ny = -dy * invLen * MASK_BIAS + MASK_BIAS
                val nz = invLen * MASK_BIAS + MASK_BIAS
                out[y * size + x] = packRgb(nx, ny, nz)
            }
        }
        return out
    }

    private fun packRgb(r: Float, g: Float, b: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * MAX_BYTE).toInt()
        val gi = (g.coerceIn(0f, 1f) * MAX_BYTE).toInt()
        val bi = (b.coerceIn(0f, 1f) * MAX_BYTE).toInt()
        return ALPHA_OPAQUE or (ri shl RED_SHIFT) or (gi shl GREEN_SHIFT) or bi
    }

    private fun packRgba(r: Float, g: Float, b: Float, a: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * MAX_BYTE).toInt()
        val gi = (g.coerceIn(0f, 1f) * MAX_BYTE).toInt()
        val bi = (b.coerceIn(0f, 1f) * MAX_BYTE).toInt()
        val ai = (a.coerceIn(0f, 1f) * MAX_BYTE).toInt()
        return (ai shl ALPHA_SHIFT) or (ri shl RED_SHIFT) or (gi shl GREEN_SHIFT) or bi
    }

    const val DEFAULT_PREVIEW_SIZE: Int = 512
    private const val MAX_BYTE = 255f
    private const val ALPHA_OPAQUE = 0xFF shl 24
    private const val ALPHA_SHIFT = 24
    private const val RED_SHIFT = 16
    private const val GREEN_SHIFT = 8
    private const val MASK_BIAS = 0.5f
    private const val AO_HEIGHT_STRENGTH = 0.35f
    private const val MIN_AO = 0.25f
    private const val EMISSIVE_EPSILON = 0.01f
    private const val NORMAL_EPS = 1e-4f
    private const val NORMAL_STRENGTH = 3.2f
    private const val LOBE_EPSILON = 1e-3f
    private const val DEFAULT_COAT_ROUGH = 0.1f
}

internal fun needsPattern(layer: MatLayer): Boolean {
    val fillLike = layer.kind == MatLayerKind.Fill || layer.kind == MatLayerKind.Paint || layer.kind == MatLayerKind.Adjustment
    return (!fillLike && layer.generator != MatGeneratorKind.None) || layer.maskKind != MatMaskKind.None
}

internal fun enableFlagsOf(layer: MatLayer): Int = (if (layer.enableBaseColor) DittoMatKernelFlags.ENABLE_BASE_COLOR else 0) or
    (if (layer.enableRoughness) DittoMatKernelFlags.ENABLE_ROUGHNESS else 0) or
    (if (layer.enableMetallic) DittoMatKernelFlags.ENABLE_METALLIC else 0) or
    (if (layer.enableHeight) DittoMatKernelFlags.ENABLE_HEIGHT else 0) or
    (if (layer.enableEmissive) DittoMatKernelFlags.ENABLE_EMISSIVE else 0)

private fun buildKernelRequest(material: DittoMatData, size: Int, soloCustomChannel: String?): DittoMatKernelEvalRequest {
    val flat = DittoMatEvaluator.flattenVisible(material.layers)
    val chDefs = material.customChannels
    val defaults = FloatArray(chDefs.size) { i -> chDefs[i].defaultValue.coerceIn(0f, 1f) }
    val nameToIdx = chDefs.withIndex().associate { (i, c) -> c.name to i }
    val customSlots = ArrayList<DittoMatKernelCustomSlot>()
    val kernelLayers = flat.map { layer ->
        val start = customSlots.size
        for ((name, value) in layer.customValues) {
            val idx = nameToIdx[name] ?: continue
            customSlots.add(DittoMatKernelCustomSlot(idx, value))
        }
        DittoMatKernelLayer(
            kind = layer.kind.ordinal,
            blendMode = layer.blendMode.ordinal,
            generator = layer.generator.ordinal,
            maskKind = layer.maskKind.ordinal,
            enableFlags = enableFlagsOf(layer),
            maskInvert = layer.maskInvert,
            opacity = layer.opacity,
            baseR = layer.baseR,
            baseG = layer.baseG,
            baseB = layer.baseB,
            roughness = layer.roughness,
            metallic = layer.metallic,
            height = layer.height,
            emissive = layer.emissive,
            scale = layer.scale,
            maskBalance = layer.maskBalance,
            maskContrast = layer.maskContrast,
            customOffset = start,
            customCount = customSlots.size - start,
        )
    }
    fun roleOf(vararg names: String): Int = chDefs.indexOfFirst { def -> names.any { def.name.equals(it, ignoreCase = true) } }
    val roles = intArrayOf(
        roleOf("opacity"),
        roleOf("coat", "clearcoat"),
        roleOf("coat_roughness", "coat roughness"),
        roleOf("sheen", "fuzz"),
        roleOf("subsurface"),
    )
    val soloIdx = soloCustomChannel?.let { nameToIdx[it] ?: -1 } ?: -1
    return DittoMatKernelEvalRequest(size, kernelLayers, defaults, customSlots, roles, soloIdx)
}

private fun toPbrTextures(res: DittoMatKernelEvalResult): PbrTextureSet = PbrTextureSet(
    baseColor = Texture2D(res.size, res.size, res.basePixels),
    aorm = res.aormPixels?.let { Texture2D(res.size, res.size, it) },
    emissive = res.emissivePixels?.let { Texture2D(res.size, res.size, it) },
    normal = res.normalPixels?.let { Texture2D(res.size, res.size, it) },
    openPbr = res.openPbrPixels?.let { Texture2D(res.size, res.size, it) },
)

internal object DittoMatNoise {
    private const val TWO_PI = (PI * 2.0).toFloat()
    private const val HASH_A = 127.1f
    private const val HASH_B = 311.7f
    private const val HASH_MULT = 43758.547f
    private const val MASK_BIAS = 0.5f
    private const val WEAR_LOW = 0.45f
    private const val WEAR_HIGH = 0.78f
    private const val WEAR_COARSE_W = 0.7f
    private const val WEAR_FINE_W = 0.3f
    private const val STRIPE_WARP_AMP = 0.6f
    private const val SMOOTH_A = 3f
    private const val SMOOTH_B = 2f
    private const val MASK_CONTRAST_GAIN = 4f
    private const val DIRT_GAIN = 1.15f
    private const val FBM_OCTAVES = 4
    private const val VORONOI_OFF_X = 17.3f
    private const val VORONOI_OFF_Y = 31.7f
    private const val BRICK_MIN_X = 0.06f
    private const val BRICK_MAX_X = 0.94f
    private const val BRICK_MIN_Y = 0.08f
    private const val BRICK_MAX_Y = 0.92f

    fun sampleLayerMask(layer: MatLayer, u: Float, v: Float): Float {
        if (layer.maskKind == MatMaskKind.None) return 1f
        val sc = round(layer.scale.coerceAtLeast(1f))
        val p = sc.toInt().coerceAtLeast(1)
        val raw = when (layer.maskKind) {
            MatMaskKind.None -> 1f
            MatMaskKind.Curvature -> fbm(u * sc, v * sc, p) * WEAR_COARSE_W +
                valueNoise(u * sc * 2f, v * sc * 2f, p * 2) * WEAR_FINE_W
            MatMaskKind.AmbientOcclusion -> 1f - fbm(u * sc, v * sc, p)
            MatMaskKind.Noise -> valueNoise(u * sc, v * sc, p)
            MatMaskKind.Gradient -> v
        }
        val centered = (raw - (1f - layer.maskBalance)) * (1f + layer.maskContrast * MASK_CONTRAST_GAIN) + MASK_BIAS
        val clamped = centered.coerceIn(0f, 1f)
        return if (layer.maskInvert) 1f - clamped else clamped
    }

    fun samplePattern(layer: MatLayer, u: Float, v: Float): Float {
        if (layer.kind == MatLayerKind.Fill || layer.kind == MatLayerKind.Paint || layer.kind == MatLayerKind.Adjustment) return 1f
        val sc = round(layer.scale.coerceAtLeast(1f))
        val p = sc.toInt().coerceAtLeast(1)
        return when (layer.generator) {
            MatGeneratorKind.None -> 1f
            MatGeneratorKind.Noise -> valueNoise(u * sc, v * sc, p)
            MatGeneratorKind.Fbm -> fbm(u * sc, v * sc, p)
            MatGeneratorKind.Voronoi -> voronoi(u * sc, v * sc, p)
            MatGeneratorKind.EdgeWear -> {
                val n = valueNoise(u * sc, v * sc, p) * WEAR_COARSE_W +
                    valueNoise(u * sc * 2f, v * sc * 2f, p * 2) * WEAR_FINE_W
                ((n - WEAR_LOW) / (WEAR_HIGH - WEAR_LOW)).coerceIn(0f, 1f)
            }
            MatGeneratorKind.DirtCavity -> (1f - fbm(u * sc, v * sc, p) * DIRT_GAIN).coerceIn(0f, 1f)
            MatGeneratorKind.Stripes -> {
                val wp = (p / 2).coerceAtLeast(1)
                val warp = valueNoise(u * wp.toFloat(), v * wp.toFloat(), wp) * STRIPE_WARP_AMP
                MASK_BIAS + MASK_BIAS * sin((u * sc + warp) * TWO_PI)
            }
            MatGeneratorKind.Bricks -> bricks(u * sc, v * sc)
            MatGeneratorKind.Checker -> {
                val cx = floor(u * sc).toInt()
                val cy = floor(v * sc).toInt()
                if ((cx + cy) and 1 == 0) 1f else 0f
            }
        }
    }

    private fun fbm(x: Float, y: Float, period: Int): Float {
        var sum = 0f
        var amp = MASK_BIAS
        var freq = 1f
        var p = period
        for (i in 0 until FBM_OCTAVES) {
            sum += valueNoise(x * freq, y * freq, p) * amp
            freq *= 2f
            p *= 2
            amp *= MASK_BIAS
        }
        return sum.coerceIn(0f, 1f)
    }

    private fun voronoi(x: Float, y: Float, period: Int): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        var minDist = 2f
        for (dy in -1..1) {
            for (dx in -1..1) {
                val cx = ix + dx
                val cy = iy + dy
                val wx = wrapMod(cx, period).toFloat()
                val wy = wrapMod(cy, period).toFloat()
                val px = cx.toFloat() + hash2(wx, wy)
                val py = cy.toFloat() + hash2(wx + VORONOI_OFF_X, wy + VORONOI_OFF_Y)
                val d = hypot((x - px).toDouble(), (y - py).toDouble()).toFloat()
                if (d < minDist) minDist = d
            }
        }
        return (1f - minDist).coerceIn(0f, 1f)
    }

    private fun bricks(x: Float, y: Float): Float {
        val row = floor(y).toInt()
        val bx = x + if ((row and 1) != 0) MASK_BIAS else 0f
        val fx = bx - floor(bx)
        val fy = y - floor(y)
        return if (fx in BRICK_MIN_X..BRICK_MAX_X && fy in BRICK_MIN_Y..BRICK_MAX_Y) 1f else 0f
    }

    private fun valueNoise(x: Float, y: Float, period: Int): Float {
        val ix = floor(x).toInt()
        val iy = floor(y).toInt()
        val fx = x - ix.toFloat()
        val fy = y - iy.toFloat()
        val sx = fx * fx * (SMOOTH_A - SMOOTH_B * fx)
        val sy = fy * fy * (SMOOTH_A - SMOOTH_B * fy)
        val x0 = wrapMod(ix, period).toFloat()
        val x1 = wrapMod(ix + 1, period).toFloat()
        val y0 = wrapMod(iy, period).toFloat()
        val y1 = wrapMod(iy + 1, period).toFloat()
        val a = hash2(x0, y0)
        val b = hash2(x1, y0)
        val c = hash2(x0, y1)
        val d = hash2(x1, y1)
        return (a * (1f - sx) + b * sx) * (1f - sy) + (c * (1f - sx) + d * sx) * sy
    }

    private fun wrapMod(v: Int, period: Int): Int {
        val r = v % period
        return if (r < 0) r + period else r
    }

    private fun hash2(x: Float, y: Float): Float {
        val raw = sin(x * HASH_A + y * HASH_B) * HASH_MULT
        return raw - floor(raw)
    }
}
