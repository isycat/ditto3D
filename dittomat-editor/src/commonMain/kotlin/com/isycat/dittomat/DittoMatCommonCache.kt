package com.isycat.dittomat

import com.isycat.ditto3d.kernel.DittoMatEvalStats
import com.isycat.ditto3d.viewport.PbrTextureSet

/**
 * Bounded 3-level DAG cache (full result, per-layer channel prefix snapshots, and per-layer
 * procedural pattern×mask arrays) used on Wasm and whenever native evaluation is unavailable.
 */
internal object DittoMatCommonCache {
    private const val MAX_CACHE_BYTES = 48 * 1024 * 1024
    private const val FNV_BASIS = -3750763034362895579L
    private const val FNV_PRIME = 1099511628211L
    private const val PAT_SEED = -7046029254386353131L
    private const val BYTES_PER_FLOAT = 4
    private const val BYTES_PER_INT = 4
    private const val BASE_CHANNEL_COUNT = 8

    private class PatternEntry(val data: FloatArray, var lastUsed: Long)
    private class PrefixEntry(val snapshot: DittoMatChannelState, var lastUsed: Long)
    private class ResultEntry(val textures: PbrTextureSet, val bytes: Int, var lastUsed: Long)

    private val patterns = LinkedHashMap<Long, PatternEntry>()
    private val prefixes = LinkedHashMap<Long, PrefixEntry>()
    private val results = LinkedHashMap<Long, ResultEntry>()
    private var cacheBytes: Int = 0
    private var tick: Long = 0L

    private var cacheHits: Long = 0L
    private var prefixLayersReused: Long = 0L
    private var patternsComputed: Long = 0L
    private var patternsReused: Long = 0L
    private var layersBlended: Long = 0L
    private var packsComputed: Long = 0L

    fun clear() {
        patterns.clear()
        prefixes.clear()
        results.clear()
        cacheBytes = 0
    }

    fun stats(reset: Boolean = false): DittoMatEvalStats {
        val current = DittoMatEvalStats(
            cacheHits = cacheHits,
            prefixLayersReused = prefixLayersReused,
            patternsComputed = patternsComputed,
            patternsReused = patternsReused,
            layersBlended = layersBlended,
            packsComputed = packsComputed,
        )
        if (reset) {
            cacheHits = 0L
            prefixLayersReused = 0L
            patternsComputed = 0L
            patternsReused = 0L
            layersBlended = 0L
            packsComputed = 0L
        }
        return current
    }

    fun evaluate(material: DittoMatData, size: Int, soloCustomChannel: String?): PbrTextureSet {
        val flatLayers = DittoMatEvaluator.flattenVisible(material.layers)
        val prefixHashes = computePrefixHashes(material, flatLayers, size)
        val resultKey = mix(prefixHashes.last(), (soloCustomChannel ?: "").hashCode().toLong())
        val now = nextTick()

        results[resultKey]?.let { hit ->
            hit.lastUsed = now
            results.touch(resultKey, hit)
            cacheHits++
            return hit.textures
        }

        val (startIdx, channels) = restoreDeepestPrefix(material, flatLayers, prefixHashes, size, now)
        for (i in startIdx until flatLayers.size) {
            applyCachedLayer(channels, flatLayers[i], size)
            layersBlended++
            if (i + 1 < flatLayers.size) {
                storePrefix(prefixHashes[i + 1], channels)
            }
        }

        packsComputed++
        val packed = DittoMatEvaluator.packOutput(channels, size, soloCustomChannel)
        storeResult(resultKey, packed)
        return packed
    }

    private fun restoreDeepestPrefix(
        material: DittoMatData,
        flatLayers: List<MatLayer>,
        prefixHashes: LongArray,
        size: Int,
        now: Long,
    ): Pair<Int, DittoMatChannelState> {
        for (i in flatLayers.size downTo 1) {
            val entry = prefixes[prefixHashes[i]]
            if (entry != null) {
                entry.lastUsed = now
                prefixes.touch(prefixHashes[i], entry)
                prefixLayersReused += i.toLong()
                // When every layer is already in the prefix, packOutput only reads the snapshot.
                return i to if (i == flatLayers.size) entry.snapshot else entry.snapshot.deepCopy()
            }
        }
        val first = flatLayers.firstOrNull()
        if (first != null && isOpaqueUniformNormal(first)) {
            val folded = DittoMatChannelState.createForOpaqueLayer(size * size, material.customChannels, first)
            layersBlended++
            if (flatLayers.size > 1) storePrefix(prefixHashes[1], folded)
            return 1 to folded
        }
        return 0 to DittoMatChannelState.create(size * size, material.customChannels)
    }

    private fun isOpaqueUniformNormal(layer: MatLayer): Boolean =
        layer.opacity.coerceIn(0f, 1f) >= 1f && layer.blendMode == MatBlendMode.Normal && !needsPattern(layer)

    private fun applyCachedLayer(channels: DittoMatChannelState, layer: MatLayer, size: Int) {
        val opacity = layer.opacity.coerceIn(0f, 1f)
        if (opacity <= 0f) return
        if (!needsPattern(layer)) {
            DittoMatEvaluator.applyUniformLayer(channels, layer, opacity)
            return
        }
        val patKey = hashPattern(size, layer)
        val now = nextTick()
        val existing = patterns[patKey]
        val pat = if (existing != null) {
            existing.lastUsed = now
            patterns.touch(patKey, existing)
            patternsReused++
            existing.data
        } else {
            val computed = DittoMatEvaluator.computePatternBuffer(layer, size)
            patternsComputed++
            storePattern(patKey, computed, now)
            computed
        }
        DittoMatEvaluator.applyPatternLayer(channels, layer, pat, opacity)
    }

    private fun storePattern(key: Long, data: FloatArray, now: Long) {
        val bytes = data.size * BYTES_PER_FLOAT
        if (bytes > MAX_CACHE_BYTES / 2) return
        patterns.remove(key)?.let { old ->
            cacheBytes = (cacheBytes - old.data.size * BYTES_PER_FLOAT).coerceAtLeast(0)
        }
        evictIfNeeded(bytes)
        patterns[key] = PatternEntry(data, now)
        cacheBytes += bytes
    }

    private fun storePrefix(key: Long, channels: DittoMatChannelState) {
        if (key in prefixes) return
        val bytes = (BASE_CHANNEL_COUNT + channels.custom.size) * channels.r.size * BYTES_PER_FLOAT
        if (bytes > MAX_CACHE_BYTES / 2) return
        evictIfNeeded(bytes)
        prefixes[key] = PrefixEntry(channels.deepCopy(), nextTick())
        cacheBytes += bytes
    }

    private fun storeResult(key: Long, textures: PbrTextureSet) {
        val pixelTotal = (textures.baseColor?.pixels?.size ?: 0) +
            (textures.aorm?.pixels?.size ?: 0) +
            (textures.emissive?.pixels?.size ?: 0) +
            (textures.normal?.pixels?.size ?: 0) +
            (textures.openPbr?.pixels?.size ?: 0)
        val bytes = pixelTotal * BYTES_PER_INT
        if (bytes > MAX_CACHE_BYTES / 2) return
        results.remove(key)?.let { old ->
            cacheBytes = (cacheBytes - old.bytes).coerceAtLeast(0)
        }
        evictIfNeeded(bytes)
        results[key] = ResultEntry(textures, bytes, nextTick())
        cacheBytes += bytes
    }

    private fun <V> LinkedHashMap<Long, V>.touch(key: Long, value: V) {
        remove(key)
        put(key, value)
    }

    private fun evictIfNeeded(incoming: Int) {
        while (cacheBytes + incoming > MAX_CACHE_BYTES) {
            val pat = patterns.entries.firstOrNull()
            val pre = prefixes.entries.firstOrNull()
            val res = results.entries.firstOrNull()
            val patT = pat?.value?.lastUsed ?: Long.MAX_VALUE
            val preT = pre?.value?.lastUsed ?: Long.MAX_VALUE
            val resT = res?.value?.lastUsed ?: Long.MAX_VALUE
            when {
                pat != null && patT <= preT && patT <= resT -> {
                    patterns.remove(pat.key)
                    cacheBytes = (cacheBytes - pat.value.data.size * BYTES_PER_FLOAT).coerceAtLeast(0)
                }
                pre != null && preT <= resT -> {
                    prefixes.remove(pre.key)
                    val sz = (BASE_CHANNEL_COUNT + pre.value.snapshot.custom.size) * pre.value.snapshot.r.size * BYTES_PER_FLOAT
                    cacheBytes = (cacheBytes - sz).coerceAtLeast(0)
                }
                res != null -> {
                    results.remove(res.key)
                    cacheBytes = (cacheBytes - res.value.bytes).coerceAtLeast(0)
                }
                else -> return
            }
        }
    }

    private fun nextTick(): Long = ++tick

    private fun mix(h: Long, v: Long): Long = (h xor v) * FNV_PRIME

    private fun computePrefixHashes(material: DittoMatData, flatLayers: List<MatLayer>, size: Int): LongArray {
        val hashes = LongArray(flatLayers.size + 1)
        var h = mix(FNV_BASIS, size.toLong())
        for (ch in material.customChannels) {
            h = mix(mix(h, ch.name.hashCode().toLong()), ch.defaultValue.toRawBits().toLong())
        }
        hashes[0] = h
        for (i in flatLayers.indices) {
            h = hashLayer(h, flatLayers[i])
            hashes[i + 1] = h
        }
        return hashes
    }

    private fun hashPattern(size: Int, l: MatLayer): Long {
        var h = mix(PAT_SEED, size.toLong())
        h = mix(h, l.kind.ordinal.toLong())
        h = mix(h, l.generator.ordinal.toLong())
        h = mix(h, l.maskKind.ordinal.toLong())
        h = mix(h, if (l.maskInvert) 1L else 0L)
        h = mix(h, l.scale.toRawBits().toLong())
        h = mix(h, l.maskBalance.toRawBits().toLong())
        return mix(h, l.maskContrast.toRawBits().toLong())
    }

    private fun hashLayer(prev: Long, l: MatLayer): Long {
        var h = mix(prev, l.kind.ordinal.toLong())
        h = mix(h, l.blendMode.ordinal.toLong())
        h = mix(h, l.generator.ordinal.toLong())
        h = mix(h, l.maskKind.ordinal.toLong())
        h = mix(h, l.opacity.toRawBits().toLong())
        h = mix(h, l.baseR.toRawBits().toLong())
        h = mix(h, l.baseG.toRawBits().toLong())
        h = mix(h, l.baseB.toRawBits().toLong())
        h = mix(h, l.roughness.toRawBits().toLong())
        h = mix(h, l.metallic.toRawBits().toLong())
        h = mix(h, l.height.toRawBits().toLong())
        h = mix(h, l.emissive.toRawBits().toLong())
        h = mix(h, l.scale.toRawBits().toLong())
        h = mix(h, l.maskBalance.toRawBits().toLong())
        h = mix(h, l.maskContrast.toRawBits().toLong())
        h = mix(h, if (l.maskInvert) 1L else 0L)
        h = mix(h, enableFlagsOf(l).toLong())
        if (l.customValues.size == 1) {
            val entry = l.customValues.entries.first()
            h = mix(mix(h, entry.key.hashCode().toLong()), entry.value.toRawBits().toLong())
        } else if (l.customValues.isNotEmpty()) {
            for ((k, v) in l.customValues.entries.sortedBy { it.key }) {
                h = mix(mix(h, k.hashCode().toLong()), v.toRawBits().toLong())
            }
        }
        return h
    }
}

internal class ColorBufs(val r: FloatArray, val g: FloatArray, val b: FloatArray) {
    fun deepCopy(): ColorBufs = ColorBufs(r.copyOf(), g.copyOf(), b.copyOf())
}

internal class SurfaceBufs(val ao: FloatArray, val rough: FloatArray, val metal: FloatArray, val height: FloatArray, val em: FloatArray) {
    fun deepCopy(): SurfaceBufs = SurfaceBufs(ao.copyOf(), rough.copyOf(), metal.copyOf(), height.copyOf(), em.copyOf())
}

internal class DittoMatChannelState(val color: ColorBufs, val surface: SurfaceBufs, val custom: Map<String, FloatArray>) {
    val r: FloatArray get() = color.r
    val g: FloatArray get() = color.g
    val b: FloatArray get() = color.b
    val ao: FloatArray get() = surface.ao
    val rough: FloatArray get() = surface.rough
    val metal: FloatArray get() = surface.metal
    val height: FloatArray get() = surface.height
    val em: FloatArray get() = surface.em

    fun deepCopy(): DittoMatChannelState = DittoMatChannelState(
        color = color.deepCopy(),
        surface = surface.deepCopy(),
        custom = custom.mapValues { (_, arr) -> arr.copyOf() },
    )

    companion object {
        private const val DEFAULT_BASE = 0.72f
        private const val DEFAULT_ROUGH = 0.5f
        private const val AO_HEIGHT_STRENGTH = 0.35f
        private const val MIN_AO = 0.25f

        fun create(count: Int, customChannels: List<CustomChannelDef>): DittoMatChannelState = DittoMatChannelState(
            color = ColorBufs(
                r = filledFloatArray(count, DEFAULT_BASE),
                g = filledFloatArray(count, DEFAULT_BASE),
                b = filledFloatArray(count, DEFAULT_BASE),
            ),
            surface = SurfaceBufs(
                ao = filledFloatArray(count, 1f),
                rough = filledFloatArray(count, DEFAULT_ROUGH),
                metal = FloatArray(count),
                height = FloatArray(count),
                em = FloatArray(count),
            ),
            custom = customChannels.associate { ch -> ch.name to filledFloatArray(count, ch.defaultValue.coerceIn(0f, 1f)) },
        )

        fun createForOpaqueLayer(count: Int, customChannels: List<CustomChannelDef>, layer: MatLayer): DittoMatChannelState {
            val aoDelta = if (layer.enableHeight) kotlin.math.abs(layer.height) * AO_HEIGHT_STRENGTH else 0f
            val aoVal = if (aoDelta > 0f) (1f - aoDelta).coerceIn(MIN_AO, 1f) else 1f
            return DittoMatChannelState(
                color = ColorBufs(
                    r = filledFloatArray(count, if (layer.enableBaseColor) layer.baseR.coerceIn(0f, 2f) else DEFAULT_BASE),
                    g = filledFloatArray(count, if (layer.enableBaseColor) layer.baseG.coerceIn(0f, 2f) else DEFAULT_BASE),
                    b = filledFloatArray(count, if (layer.enableBaseColor) layer.baseB.coerceIn(0f, 2f) else DEFAULT_BASE),
                ),
                surface = SurfaceBufs(
                    ao = filledFloatArray(count, aoVal),
                    rough = filledFloatArray(count, if (layer.enableRoughness) layer.roughness.coerceIn(0f, 2f) else DEFAULT_ROUGH),
                    metal = filledFloatArray(count, if (layer.enableMetallic) layer.metallic.coerceIn(0f, 2f) else 0f),
                    height = filledFloatArray(count, if (layer.enableHeight) layer.height.coerceIn(0f, 2f) else 0f),
                    em = filledFloatArray(count, if (layer.enableEmissive) layer.emissive.coerceIn(0f, 2f) else 0f),
                ),
                custom = customChannels.associate { ch ->
                    val value = layer.customValues[ch.name]?.coerceIn(0f, 2f) ?: ch.defaultValue.coerceIn(0f, 1f)
                    ch.name to filledFloatArray(count, value)
                },
            )
        }

        private fun filledFloatArray(count: Int, value: Float): FloatArray =
            if (value == 0f) FloatArray(count) else FloatArray(count).apply { fill(value) }
    }
}
