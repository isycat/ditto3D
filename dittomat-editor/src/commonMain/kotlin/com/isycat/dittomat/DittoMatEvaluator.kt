package com.isycat.dittomat

import com.isycat.ditto3d.kernel.DittoMatEvalStats
import com.isycat.ditto3d.kernel.DittoMatKernelCustomSlot
import com.isycat.ditto3d.kernel.DittoMatKernelEvalRequest
import com.isycat.ditto3d.kernel.DittoMatKernelEvalResult
import com.isycat.ditto3d.kernel.DittoMatKernelFlags
import com.isycat.ditto3d.kernel.DittoMatKernelLayer
import com.isycat.ditto3d.kernel.MatGraphCancel
import com.isycat.ditto3d.kernel.MatGraphMeshMap
import com.isycat.ditto3d.viewport.PbrTextureSet
import com.isycat.ditto3d.viewport.Texture2D
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.floor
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
    fun evaluate(
        material: DittoMatData,
        size: Int = DEFAULT_PREVIEW_SIZE,
        soloCustomChannel: String? = null,
        meshMaps: List<MatGraphMeshMap> = emptyList(),
        cancel: MatGraphCancel? = null,
    ): PbrTextureSet {
        material.substance?.let { return SubstanceMaps.ready(it, size) ?: material.plainMaps() }
        val graph = material.graph
        if (material.useGraph && graph != null && soloCustomChannel == null) {
            return DittoMatGraphEvaluator.evaluate(graph, size, meshMaps, cancel)
        }
        val req = buildKernelRequest(material, size, soloCustomChannel)
        val native = evaluateNativeDittoMat(req, detail = false)
        return if (native != null) {
            toPbrTextures(native)
        } else {
            DittoMatCommonCache.evaluate(material, size, soloCustomChannel)
        }
    }

    /** Evaluates large maps in the background: previews neither wait for them nor lose their cached layers to them. */
    fun evaluateDetail(material: DittoMatData, size: Int, meshMaps: List<MatGraphMeshMap> = emptyList()): PbrTextureSet {
        material.substance?.let { return SubstanceMaps.ready(it, size) ?: material.plainMaps() }
        val graph = material.graph
        if (material.useGraph && graph != null) return DittoMatGraphEvaluator.evaluateDetail(graph, size, meshMaps)
        val native = evaluateNativeDittoMat(buildKernelRequest(material, size, null), detail = true)
        return if (native != null) toPbrTextures(native) else DittoMatCommonCache.evaluate(material, size, null)
    }

    /** Uncached pure-Kotlin reference evaluation used for bit-parity and speedup verification. */
    fun evaluateReference(material: DittoMatData, size: Int = DEFAULT_PREVIEW_SIZE, soloCustomChannel: String? = null): PbrTextureSet {
        val channels = DittoMatChannelState.create(size * size, material.customChannels)
        for (layer in flattenVisible(material.layers)) {
            val opacity = layer.opacity.coerceIn(0f, 1f)
            if (opacity <= 0f) continue
            if (needsPattern(layer)) {
                applyPatternLayer(channels, layer, computePatternBufferReference(layer, size), opacity)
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

    private fun computePatternBufferReference(layer: MatLayer, size: Int): FloatArray {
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

    internal fun computePatternBuffer(layer: MatLayer, size: Int): FloatArray {
        val inv = 1f / size.toFloat()
        val out = FloatArray(size * size)
        val evaluator = DittoMatNoise.createEvaluator(layer)
        var idx = 0
        for (y in 0 until size) {
            val v = (y + MASK_BIAS) * inv
            evaluator.prepareRow(v)
            for (x in 0 until size) {
                val u = (x + MASK_BIAS) * inv
                out[idx++] = evaluator.sampleX(u)
            }
        }
        return out
    }

    internal fun applyPatternLayer(ch: DittoMatChannelState, layer: MatLayer, pattern: FloatArray, opacity: Float) {
        val customTargets = resolveCustomTargets(ch, layer)
        val mode = layer.blendMode
        if (layer.enableBaseColor) blendRgbPattern(ch, layer, pattern, opacity)
        if (layer.enableRoughness) blendChannelPattern(ch.rough, layer.roughness, mode, pattern, opacity)
        if (layer.enableMetallic) blendChannelPattern(ch.metal, layer.metallic, mode, pattern, opacity)
        if (layer.enableEmissive) blendChannelPattern(ch.em, layer.emissive, mode, pattern, opacity)
        if (layer.enableHeight) {
            val aoScale = abs(layer.height) * AO_HEIGHT_STRENGTH
            if (aoScale > 0f) {
                blendHeightAndAoPattern(ch, layer, pattern, opacity, aoScale)
            } else {
                blendChannelPattern(ch.height, layer.height, mode, pattern, opacity)
            }
        }
        for (c in customTargets.indices) {
            val (buf, targetVal) = customTargets[c]
            blendChannelPattern(buf, targetVal, mode, pattern, opacity)
        }
    }

    private fun blendRgbPattern(ch: DittoMatChannelState, layer: MatLayer, pattern: FloatArray, opacity: Float) {
        val mode = layer.blendMode
        if (mode == MatBlendMode.Normal) {
            val dstR = ch.r
            val dstG = ch.g
            val dstB = ch.b
            val srcR = layer.baseR
            val srcG = layer.baseG
            val srcB = layer.baseB
            for (i in pattern.indices) {
                val mask = (pattern[i] * opacity).coerceIn(0f, 1f)
                if (mask > 0f) {
                    val inv = 1f - mask
                    dstR[i] = (dstR[i] * inv + srcR * mask).coerceIn(0f, 2f)
                    dstG[i] = (dstG[i] * inv + srcG * mask).coerceIn(0f, 2f)
                    dstB[i] = (dstB[i] * inv + srcB * mask).coerceIn(0f, 2f)
                }
            }
            return
        }
        blendChannelPattern(ch.r, layer.baseR, mode, pattern, opacity)
        blendChannelPattern(ch.g, layer.baseG, mode, pattern, opacity)
        blendChannelPattern(ch.b, layer.baseB, mode, pattern, opacity)
    }

    private fun blendHeightAndAoPattern(ch: DittoMatChannelState, layer: MatLayer, pattern: FloatArray, opacity: Float, aoScale: Float) {
        val dstH = ch.height
        val dstAo = ch.ao
        val srcH = layer.height
        val mode = layer.blendMode
        if (mode == MatBlendMode.Normal) {
            for (i in pattern.indices) {
                val mask = (pattern[i] * opacity).coerceIn(0f, 1f)
                if (mask > 0f) {
                    dstH[i] = (dstH[i] * (1f - mask) + srcH * mask).coerceIn(0f, 2f)
                    dstAo[i] = (dstAo[i] - aoScale * mask).coerceIn(MIN_AO, 1f)
                }
            }
            return
        }
        blendChannelPattern(dstH, srcH, mode, pattern, opacity)
        for (i in pattern.indices) {
            val mask = (pattern[i] * opacity).coerceIn(0f, 1f)
            if (mask > 0f) dstAo[i] = (dstAo[i] - aoScale * mask).coerceIn(MIN_AO, 1f)
        }
    }

    internal fun applyUniformLayer(ch: DittoMatChannelState, layer: MatLayer, mask: Float) {
        val customTargets = resolveCustomTargets(ch, layer)
        val mode = layer.blendMode
        if (mode == MatBlendMode.Normal && mask >= 1f) {
            fillUniformNormal(ch, layer, mask, customTargets)
            return
        }
        if (layer.enableBaseColor) {
            blendChannelUniform(ch.r, layer.baseR, mode, mask)
            blendChannelUniform(ch.g, layer.baseG, mode, mask)
            blendChannelUniform(ch.b, layer.baseB, mode, mask)
        }
        if (layer.enableRoughness) blendChannelUniform(ch.rough, layer.roughness, mode, mask)
        if (layer.enableMetallic) blendChannelUniform(ch.metal, layer.metallic, mode, mask)
        if (layer.enableEmissive) blendChannelUniform(ch.em, layer.emissive, mode, mask)
        if (layer.enableHeight) {
            blendChannelUniform(ch.height, layer.height, mode, mask)
            val aoDelta = abs(layer.height) * mask * AO_HEIGHT_STRENGTH
            if (aoDelta > 0f) {
                val ao = ch.ao
                for (i in ao.indices) ao[i] = (ao[i] - aoDelta).coerceIn(MIN_AO, 1f)
            }
        }
        for (c in customTargets.indices) {
            val (buf, targetVal) = customTargets[c]
            blendChannelUniform(buf, targetVal, mode, mask)
        }
    }

    private fun fillUniformNormal(ch: DittoMatChannelState, layer: MatLayer, mask: Float, customTargets: List<Pair<FloatArray, Float>>) {
        if (layer.enableBaseColor) {
            ch.r.fill(layer.baseR.coerceIn(0f, 2f))
            ch.g.fill(layer.baseG.coerceIn(0f, 2f))
            ch.b.fill(layer.baseB.coerceIn(0f, 2f))
        }
        if (layer.enableRoughness) ch.rough.fill(layer.roughness.coerceIn(0f, 2f))
        if (layer.enableMetallic) ch.metal.fill(layer.metallic.coerceIn(0f, 2f))
        if (layer.enableEmissive) ch.em.fill(layer.emissive.coerceIn(0f, 2f))
        if (layer.enableHeight) {
            ch.height.fill(layer.height.coerceIn(0f, 2f))
            val aoDelta = abs(layer.height) * mask * AO_HEIGHT_STRENGTH
            if (aoDelta > 0f) {
                for (i in ch.ao.indices) ch.ao[i] = (ch.ao[i] - aoDelta).coerceIn(MIN_AO, 1f)
            }
        }
        for (c in customTargets.indices) {
            val (buf, targetVal) = customTargets[c]
            buf.fill(targetVal.coerceIn(0f, 2f))
        }
    }

    private fun resolveCustomTargets(ch: DittoMatChannelState, layer: MatLayer): List<Pair<FloatArray, Float>> {
        if (layer.customValues.isEmpty()) return emptyList()
        return layer.customValues.entries.mapNotNull { (name, targetVal) ->
            ch.custom[name]?.let { it to targetVal }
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

    private fun blendChannelPattern(dst: FloatArray, src: Float, mode: MatBlendMode, pattern: FloatArray, opacity: Float) {
        when (mode) {
            MatBlendMode.Normal -> blendPatternInline(dst, pattern, opacity) { src }
            MatBlendMode.Multiply -> blendPatternInline(dst, pattern, opacity) { d -> d * src }
            MatBlendMode.Screen -> blendPatternInline(dst, pattern, opacity) { d -> 1f - (1f - d) * (1f - src) }
            MatBlendMode.Overlay -> blendPatternInline(dst, pattern, opacity) { d ->
                if (d < MASK_BIAS) 2f * d * src else 1f - 2f * (1f - d) * (1f - src)
            }
            MatBlendMode.SoftLight -> blendPatternInline(dst, pattern, opacity) { d -> (1f - 2f * src) * d * d + 2f * src * d }
            MatBlendMode.Add -> blendPatternInline(dst, pattern, opacity) { d -> (d + src).coerceAtMost(2f) }
            MatBlendMode.Max -> blendPatternInline(dst, pattern, opacity) { d -> max(d, src) }
            MatBlendMode.Min -> blendPatternInline(dst, pattern, opacity) { d -> min(d, src) }
        }
    }

    private inline fun blendPatternInline(dst: FloatArray, pattern: FloatArray, opacity: Float, blend: (Float) -> Float) {
        for (i in pattern.indices) {
            val mask = (pattern[i] * opacity).coerceIn(0f, 1f)
            if (mask > 0f) {
                val d = dst[i]
                dst[i] = (d * (1f - mask) + blend(d) * mask).coerceIn(0f, 2f)
            }
        }
    }

    private fun blendChannelUniform(dst: FloatArray, src: Float, mode: MatBlendMode, mask: Float) {
        when (mode) {
            MatBlendMode.Normal -> {
                val invMask = 1f - mask
                val srcScaled = src * mask
                for (i in dst.indices) dst[i] = (dst[i] * invMask + srcScaled).coerceIn(0f, 2f)
            }
            MatBlendMode.Multiply -> blendUniformInline(dst, mask) { d -> d * src }
            MatBlendMode.Screen -> blendUniformInline(dst, mask) { d -> 1f - (1f - d) * (1f - src) }
            MatBlendMode.Overlay -> blendUniformInline(dst, mask) { d ->
                if (d < MASK_BIAS) 2f * d * src else 1f - 2f * (1f - d) * (1f - src)
            }
            MatBlendMode.SoftLight -> blendUniformInline(dst, mask) { d -> (1f - 2f * src) * d * d + 2f * src * d }
            MatBlendMode.Add -> blendUniformInline(dst, mask) { d -> (d + src).coerceAtMost(2f) }
            MatBlendMode.Max -> blendUniformInline(dst, mask) { d -> max(d, src) }
            MatBlendMode.Min -> blendUniformInline(dst, mask) { d -> min(d, src) }
        }
    }

    private inline fun blendUniformInline(dst: FloatArray, mask: Float, blend: (Float) -> Float) {
        val invMask = 1f - mask
        for (i in dst.indices) {
            val d = dst[i]
            dst[i] = (d * invMask + blend(d) * mask).coerceIn(0f, 2f)
        }
    }

    private fun packTextures(ch: DittoMatChannelState, size: Int): PbrTextureSet {
        val count = size * size
        val basePixels = IntArray(count)
        val aormPixels = IntArray(count)
        var emPixels: IntArray? = null
        val opacityBuf = findCustom(ch, "opacity")
        val rBuf = ch.r
        val gBuf = ch.g
        val bBuf = ch.b
        val aoBuf = ch.ao
        val roughBuf = ch.rough
        val metalBuf = ch.metal
        val heightBuf = ch.height
        val emBuf = ch.em
        var minH = heightBuf[0]
        var maxH = minH
        for (i in 0 until count) {
            val r = rBuf[i]
            val g = gBuf[i]
            val b = bBuf[i]
            val h = heightBuf[i]
            if (h < minH) minH = h
            if (h > maxH) maxH = h
            val alpha = opacityBuf?.get(i) ?: 1f
            basePixels[i] = packRgba(r, g, b, alpha)
            aormPixels[i] = packRgba(aoBuf[i], roughBuf[i], metalBuf[i], h)
            val e = emBuf[i]
            if (e > EMISSIVE_EPSILON) {
                val dst = emPixels ?: IntArray(count).apply { fill(ALPHA_OPAQUE) }.also { emPixels = it }
                dst[i] = packRgb(r * e, g * e, b * e)
            }
        }
        val normalPixels = if (maxH - minH < NORMAL_EPS) null else buildSobelNormals(heightBuf, size)
        return PbrTextureSet(
            baseColor = Texture2D(size, size, basePixels),
            aorm = Texture2D(size, size, aormPixels),
            emissive = emPixels?.let { Texture2D(size, size, it) },
            normal = normalPixels?.let { Texture2D(size, size, it) },
            openPbr = packOpenPbrTexture(ch, size),
        )
    }

    private fun packOpenPbrTexture(ch: DittoMatChannelState, size: Int): Texture2D? {
        val coatBuf = findCustom(ch, "coat", "clearcoat")
        val fuzzBuf = findCustom(ch, "sheen", "fuzz")
        val sssBuf = findCustom(ch, "subsurface")
        if (coatBuf == null && fuzzBuf == null && sssBuf == null) return null
        val coatRBuf = findCustom(ch, "coat_roughness", "coat roughness")
        val count = size * size
        var lobePixels: IntArray? = null
        for (i in 0 until count) {
            val coat = coatBuf?.get(i) ?: 0f
            val fuzz = fuzzBuf?.get(i) ?: 0f
            val sss = sssBuf?.get(i) ?: 0f
            if (lobePixels == null && hasOpenPbrLobe(coat, fuzz, sss)) {
                lobePixels = allocateOpenPbrPrefix(count, i, coatRBuf)
            }
            lobePixels?.set(i, packRgba(coat, coatRBuf?.get(i) ?: DEFAULT_COAT_ROUGH, fuzz, sss))
        }
        return lobePixels?.let { Texture2D(size, size, it) }
    }

    private fun hasOpenPbrLobe(coat: Float, fuzz: Float, sss: Float): Boolean =
        coat > LOBE_EPSILON || fuzz > LOBE_EPSILON || sss > LOBE_EPSILON

    private fun allocateOpenPbrPrefix(count: Int, upto: Int, coatRBuf: FloatArray?): IntArray {
        val arr = IntArray(count)
        if (coatRBuf == null) {
            arr.fill(packRgba(0f, DEFAULT_COAT_ROUGH, 0f, 0f), 0, upto)
        } else {
            for (prev in 0 until upto) {
                arr[prev] = packRgba(0f, coatRBuf[prev], 0f, 0f)
            }
        }
        return arr
    }

    private fun findCustom(ch: DittoMatChannelState, vararg names: String): FloatArray? =
        ch.custom.entries.firstOrNull { entry -> names.any { entry.key.equals(it, ignoreCase = true) } }?.value

    private fun buildSobelNormals(height: FloatArray, size: Int): IntArray {
        val out = IntArray(size * size)
        val last = size - 1
        for (y in 0 until size) {
            val rowUp = (if (y == 0) last else y - 1) * size
            val row = y * size
            val rowDn = (if (y == last) 0 else y + 1) * size
            if (size == 1) {
                out[row] = packNormal(0f, 0f)
            } else {
                out[row] = packNormal(height[row + 1] - height[row + last], height[rowDn] - height[rowUp])
                for (x in 1 until last) {
                    out[row + x] = packNormal(height[row + x + 1] - height[row + x - 1], height[rowDn + x] - height[rowUp + x])
                }
                out[row + last] = packNormal(height[row] - height[row + last - 1], height[rowDn + last] - height[rowUp + last])
            }
        }
        return out
    }

    private fun packNormal(rawDx: Float, rawDy: Float): Int {
        if (rawDx == 0f && rawDy == 0f) return FLAT_NORMAL
        val dx = rawDx * NORMAL_STRENGTH
        val dy = rawDy * NORMAL_STRENGTH
        val half = MASK_BIAS / sqrt(dx * dx + dy * dy + 1f)
        return packRgb(-dx * half + MASK_BIAS, -dy * half + MASK_BIAS, half + MASK_BIAS)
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
    private val FLAT_NORMAL = packRgb(MASK_BIAS, MASK_BIAS, 1f)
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
    private const val VORONOI_INIT_DIST_SQ = 4f
    private const val VORONOI_OFF_X = 17.3f
    private const val VORONOI_OFF_Y = 31.7f
    private const val BRICK_MIN_X = 0.06f
    private const val BRICK_MAX_X = 0.94f
    private const val BRICK_MIN_Y = 0.08f
    private const val BRICK_MAX_Y = 0.92f
    private const val MAX_LUT_PERIOD = 256
    private const val INV_WEAR_SPAN = 1f / (WEAR_HIGH - WEAR_LOW)

    fun createEvaluator(layer: MatLayer): LayerPatternEvaluator = LayerPatternEvaluator(layer)

    internal class LayerPatternEvaluator(private val layer: MatLayer) {
        private val isFillLike = layer.kind == MatLayerKind.Fill ||
            layer.kind == MatLayerKind.Paint ||
            layer.kind == MatLayerKind.Adjustment
        private val hasPattern = !isFillLike && layer.generator != MatGeneratorKind.None
        private val hasMask = layer.maskKind != MatMaskKind.None
        private val sc = round(layer.scale.coerceAtLeast(1f))
        private val p = sc.toInt().coerceAtLeast(1)
        private val pMask = if (p and (p - 1) == 0) p - 1 else -1
        private val maskBias = 1f - layer.maskBalance
        private val maskContrastScale = 1f + layer.maskContrast * MASK_CONTRAST_GAIN
        private val octaves: Array<FloatArray?> = buildOctaveLuts()
        private val octMask = IntArray(FBM_OCTAVES) { oct ->
            val op = p shl oct
            if (op and (op - 1) == 0) op - 1 else -1
        }
        private val voronoiLut: FloatArray? = if (hasPattern && layer.generator == MatGeneratorKind.Voronoi) buildVoronoiLut(p) else null
        private val warpPeriod = (p / 2).coerceAtLeast(1)
        private val warpMask = if (warpPeriod and (warpPeriod - 1) == 0) warpPeriod - 1 else -1
        private val warpLut: FloatArray? = if (hasPattern && layer.generator == MatGeneratorKind.Stripes) buildHashLut(warpPeriod) else null

        // Row-hoisted Y state updated once per scanline in prepareRow(v) (zero allocations per row/pixel).
        private var rowV = 0f
        private var rowVy = 0f
        private val octR0 = IntArray(FBM_OCTAVES)
        private val octR1 = IntArray(FBM_OCTAVES)
        private val octSy = FloatArray(FBM_OCTAVES)
        private val octInvSy = FloatArray(FBM_OCTAVES)
        private var warpR0 = 0
        private var warpR1 = 0
        private var warpSy = 0f
        private var warpInvSy = 1f
        private val vorRowOff = IntArray(3)
        private val vorCy = FloatArray(3)
        private val vorWx = IntArray(3)
        private val vorCx = FloatArray(3)
        private var hasCachedFbm = false
        private var cachedFbm = 0f
        private var hasCachedOct0 = false
        private var cachedOct0 = 0f

        private fun buildOctaveLuts(): Array<FloatArray?> {
            val genFbm = hasPattern && (layer.generator == MatGeneratorKind.Fbm || layer.generator == MatGeneratorKind.DirtCavity)
            val maskFbm = hasMask && (layer.maskKind == MatMaskKind.Curvature || layer.maskKind == MatMaskKind.AmbientOcclusion)
            val needTwo = hasPattern && layer.generator == MatGeneratorKind.EdgeWear
            val needOne = (hasPattern && layer.generator == MatGeneratorKind.Noise) || (hasMask && layer.maskKind == MatMaskKind.Noise)
            val count = when {
                genFbm || maskFbm -> FBM_OCTAVES
                needTwo -> 2
                needOne -> 1
                else -> 0
            }
            return Array(FBM_OCTAVES) { oct ->
                if (oct < count) buildHashLut(p shl oct) else null
            }
        }

        fun prepareRow(v: Float) {
            rowV = v
            rowVy = v * sc
            var freq = 1f
            var period = p
            for (oct in 0 until FBM_OCTAVES) {
                if (octaves[oct] != null) {
                    val y = rowVy * freq
                    val iy = floor(y).toInt()
                    val fy = y - iy.toFloat()
                    val sy = fy * fy * (SMOOTH_A - SMOOTH_B * fy)
                    octSy[oct] = sy
                    octInvSy[oct] = 1f - sy
                    val mask = octMask[oct]
                    val y0 = if (mask >= 0) iy and mask else wrapFast(iy, period)
                    val y1 = if (mask >= 0) (iy + 1) and mask else wrapNext(y0, period)
                    octR0[oct] = y0 * period
                    octR1[oct] = y1 * period
                }
                freq *= 2f
                period = period shl 1
            }
            if (warpLut != null) {
                val wy = v * warpPeriod.toFloat()
                val iy = floor(wy).toInt()
                val fy = wy - iy.toFloat()
                warpSy = fy * fy * (SMOOTH_A - SMOOTH_B * fy)
                warpInvSy = 1f - warpSy
                val y0 = if (warpMask >= 0) iy and warpMask else wrapFast(iy, warpPeriod)
                val y1 = if (warpMask >= 0) (iy + 1) and warpMask else wrapNext(y0, warpPeriod)
                warpR0 = y0 * warpPeriod
                warpR1 = y1 * warpPeriod
            }
            if (voronoiLut != null) {
                val iy = floor(rowVy).toInt()
                for (i in 0 until 3) {
                    val cy = iy + i - 1
                    vorCy[i] = cy.toFloat()
                    val wy = if (pMask >= 0) cy and pMask else wrapFast(cy, p)
                    vorRowOff[i] = wy * p
                }
            }
        }

        fun sample(u: Float, v: Float): Float {
            prepareRow(v)
            return sampleX(u)
        }

        fun sampleX(u: Float): Float {
            hasCachedFbm = false
            hasCachedOct0 = false
            val pat = if (hasPattern) samplePatternRow(u) else 1f
            val mask = if (hasMask) sampleMaskRow(u) else 1f
            return pat * mask
        }

        private fun samplePatternRow(u: Float): Float {
            val ux = u * sc
            return when (layer.generator) {
                MatGeneratorKind.None -> 1f
                MatGeneratorKind.Noise -> sampleOct0(ux)
                MatGeneratorKind.Fbm -> sampleFbmCached(ux)
                MatGeneratorKind.Voronoi -> voronoiRow(ux)
                MatGeneratorKind.EdgeWear -> {
                    val n = sampleOct0(ux) * WEAR_COARSE_W +
                        sampleOctRow(ux * 2f, rowVy * 2f, p * 2, 1) * WEAR_FINE_W
                    ((n - WEAR_LOW) * INV_WEAR_SPAN).coerceIn(0f, 1f)
                }
                MatGeneratorKind.DirtCavity -> (1f - sampleFbmCached(ux) * DIRT_GAIN).coerceIn(0f, 1f)
                MatGeneratorKind.Stripes -> {
                    val wpf = warpPeriod.toFloat()
                    val warp = sampleWarpRow(u * wpf, rowV * wpf) * STRIPE_WARP_AMP
                    MASK_BIAS + MASK_BIAS * sin((ux + warp) * TWO_PI)
                }
                MatGeneratorKind.Bricks -> bricks(ux, rowVy)
                MatGeneratorKind.Checker -> if ((floor(ux).toInt() + floor(rowVy).toInt()) and 1 == 0) 1f else 0f
            }
        }

        private fun sampleMaskRow(u: Float): Float {
            val ux = u * sc
            val raw = when (layer.maskKind) {
                MatMaskKind.None -> 1f
                MatMaskKind.Curvature -> sampleFbmCached(ux) * WEAR_COARSE_W +
                    sampleOctRow(ux * 2f, rowVy * 2f, p * 2, 1) * WEAR_FINE_W
                MatMaskKind.AmbientOcclusion -> 1f - sampleFbmCached(ux)
                MatMaskKind.Noise -> sampleOct0(ux)
                MatMaskKind.Gradient -> rowV
            }
            val clamped = ((raw - maskBias) * maskContrastScale + MASK_BIAS).coerceIn(0f, 1f)
            return if (layer.maskInvert) 1f - clamped else clamped
        }

        private fun sampleOct0(ux: Float): Float {
            if (!hasCachedOct0) {
                cachedOct0 = sampleOctRow(ux, rowVy, p, 0)
                hasCachedOct0 = true
            }
            return cachedOct0
        }

        private fun sampleFbmCached(ux: Float): Float {
            if (!hasCachedFbm) {
                var sum = 0f
                var amp = MASK_BIAS
                var freq = 1f
                var period = p
                for (oct in 0 until FBM_OCTAVES) {
                    sum += sampleOctRow(ux * freq, rowVy * freq, period, oct) * amp
                    freq *= 2f
                    period = period shl 1
                    amp *= MASK_BIAS
                }
                cachedFbm = sum.coerceIn(0f, 1f)
                hasCachedFbm = true
            }
            return cachedFbm
        }

        private fun sampleOctRow(x: Float, y: Float, period: Int, oct: Int): Float {
            val lut = octaves[oct] ?: return valueNoise(x, y, period)
            val ix = floor(x).toInt()
            val fx = x - ix.toFloat()
            val sx = fx * fx * (SMOOTH_A - SMOOTH_B * fx)
            val invSx = 1f - sx
            val sy = octSy[oct]
            val invSy = octInvSy[oct]
            val mask = octMask[oct]
            val x0 = if (mask >= 0) ix and mask else wrapFast(ix, period)
            val x1 = if (mask >= 0) (ix + 1) and mask else wrapNext(x0, period)
            val r0 = octR0[oct]
            val r1 = octR1[oct]
            return (lut[r0 + x0] * invSx + lut[r0 + x1] * sx) * invSy +
                (lut[r1 + x0] * invSx + lut[r1 + x1] * sx) * sy
        }

        private fun sampleWarpRow(x: Float, y: Float): Float {
            val lut = warpLut ?: return valueNoise(x, y, warpPeriod)
            val ix = floor(x).toInt()
            val fx = x - ix.toFloat()
            val sx = fx * fx * (SMOOTH_A - SMOOTH_B * fx)
            val invSx = 1f - sx
            val x0 = if (warpMask >= 0) ix and warpMask else wrapFast(ix, warpPeriod)
            val x1 = if (warpMask >= 0) (ix + 1) and warpMask else wrapNext(x0, warpPeriod)
            return (lut[warpR0 + x0] * invSx + lut[warpR0 + x1] * sx) * warpInvSy +
                (lut[warpR1 + x0] * invSx + lut[warpR1 + x1] * sx) * warpSy
        }

        private fun wrapNext(idx: Int, period: Int): Int = if (idx + 1 == period) 0 else idx + 1

        private fun voronoiRow(x: Float): Float {
            val lut = voronoiLut ?: return voronoi(x, rowVy, p)
            val ix = floor(x).toInt()
            for (i in 0 until 3) {
                val cx = ix + i - 1
                vorCx[i] = cx.toFloat()
                vorWx[i] = if (pMask >= 0) cx and pMask else wrapFast(cx, p)
            }
            var minDistSq = VORONOI_INIT_DIST_SQ
            for (ri in 0 until 3) {
                val rowOff = vorRowOff[ri]
                val cy = vorCy[ri]
                for (ci in 0 until 3) {
                    val at = (rowOff + vorWx[ci]) shl 1
                    val ddx = x - (vorCx[ci] + lut[at])
                    val ddy = rowVy - (cy + lut[at + 1])
                    val d2 = ddx * ddx + ddy * ddy
                    if (d2 < minDistSq) minDistSq = d2
                }
            }
            return (1f - sqrt(minDistSq)).coerceIn(0f, 1f)
        }
    }

    private fun buildHashLut(period: Int): FloatArray? {
        if (period !in 1..MAX_LUT_PERIOD) return null
        val out = FloatArray(period * period)
        var i = 0
        for (wy in 0 until period) {
            val yf = wy.toFloat()
            for (wx in 0 until period) out[i++] = hash2(wx.toFloat(), yf)
        }
        return out
    }

    private fun buildVoronoiLut(period: Int): FloatArray? {
        if (period !in 1..MAX_LUT_PERIOD) return null
        val out = FloatArray(period * period * 2)
        var i = 0
        for (wy in 0 until period) {
            val yf = wy.toFloat()
            for (wx in 0 until period) {
                val xf = wx.toFloat()
                out[i++] = hash2(xf, yf)
                out[i++] = hash2(xf + VORONOI_OFF_X, yf + VORONOI_OFF_Y)
            }
        }
        return out
    }

    private fun wrapFast(v: Int, period: Int): Int = when {
        v in 0 until period -> v
        v == -1 -> period - 1
        v == period -> 0
        else -> wrapMod(v, period)
    }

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
        var minDistSq = VORONOI_INIT_DIST_SQ
        for (dy in -1..1) {
            for (dx in -1..1) {
                val cx = ix + dx
                val cy = iy + dy
                val wx = wrapMod(cx, period).toFloat()
                val wy = wrapMod(cy, period).toFloat()
                val ddx = x - (cx.toFloat() + hash2(wx, wy))
                val ddy = y - (cy.toFloat() + hash2(wx + VORONOI_OFF_X, wy + VORONOI_OFF_Y))
                val d2 = ddx * ddx + ddy * ddy
                if (d2 < minDistSq) minDistSq = d2
            }
        }
        return (1f - sqrt(minDistSq)).coerceIn(0f, 1f)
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
