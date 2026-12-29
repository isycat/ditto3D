package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.FunctionDescriptor
import java.lang.foreign.Linker
import java.lang.foreign.MemoryLayout
import java.lang.foreign.MemorySegment
import java.lang.foreign.StructLayout
import java.lang.foreign.SymbolLookup
import java.lang.foreign.ValueLayout
import java.lang.invoke.MethodHandle

/**
 * Process-wide 16-core Rust `.dittomat` layer-stack evaluator (Java 25 Panama FFM bindings over
 * `dm_dittomat_eval_*` in `dittomesh.dll`) with bounded full-result, prefix-DAG, and pattern caching.
 */
sealed class DittoMatEvaluatorHandle {
    private val lock = Any()
    private val bindings: Bindings? by lazy { loadBindings() }
    private var handle: MemorySegment = MemorySegment.NULL
    private val outputStage = DittoMatOutputStage()

    val isAvailable: Boolean get() = bindings != null

    fun evaluate(req: DittoMatKernelEvalRequest): DittoMatKernelEvalResult? {
        val b = bindings ?: return null
        val size = req.size
        if (size <= 0) return null
        val count = size * size
        synchronized(lock) {
            val h = ensureHandle(b) ?: return null
            return Arena.ofConfined().use { arena ->
                evalInArena(b, h, arena, req, count)
            }
        }
    }

    fun clearCache() {
        val b = bindings ?: return
        synchronized(lock) {
            outputStage.release()
            if (handle != MemorySegment.NULL) {
                b.clearCache.invokeExact(handle)
            }
        }
    }

    fun stats(reset: Boolean = false): DittoMatEvalStats {
        val b = bindings ?: return DittoMatEvalStats()
        synchronized(lock) {
            val h = ensureHandle(b) ?: return DittoMatEvalStats()
            val out = Arena.ofConfined().use { arena ->
                val seg = arena.allocate(statsLayout)
                val ok = (b.stats.invokeExact(h, seg) as Int) != 0
                if (!ok) DittoMatEvalStats() else decodeStats(seg)
            }
            if (reset) {
                b.resetStats.invokeExact(h)
            }
            return out
        }
    }

    private fun ensureHandle(b: Bindings): MemorySegment? {
        if (handle == MemorySegment.NULL) {
            handle = b.create.invokeExact() as MemorySegment
        }
        return handle.takeIf { it != MemorySegment.NULL }
    }

    private fun evalInArena(
        b: Bindings,
        h: MemorySegment,
        arena: Arena,
        req: DittoMatKernelEvalRequest,
        count: Int,
    ): DittoMatKernelEvalResult? {
        val layersSeg = marshalLayers(arena, req.layers)
        val defaultsSeg = marshalFloats(arena, req.customDefaults)
        val slotsSeg = marshalCustomSlots(arena, req.customSlots)
        val rolesSeg = marshalRoles(arena, req.roleIndices)
        val isSolo = req.soloCustomIndex >= 0
        val out = outputStage.acquire(count, isSolo)

        val flags = b.evalStack.invokeExact(
            h,
            req.size,
            layersSeg,
            req.layers.size,
            defaultsSeg,
            req.customDefaults.size,
            slotsSeg,
            req.customSlots.size,
            rolesSeg,
            req.soloCustomIndex,
            out.base,
            out.aorm,
            out.emissive,
            out.normal,
            out.openPbr,
        ) as Int
        if (flags < 0) return null
        return unpackResult(req.size, count, isSolo, flags, out)
    }

    private fun unpackResult(size: Int, count: Int, isSolo: Boolean, flags: Int, out: DittoMatOutputSegs): DittoMatKernelEvalResult {
        val base = copyInts(out.base, count)
        if (isSolo) {
            return DittoMatKernelEvalResult(size, base, null, null, null, null)
        }
        return DittoMatKernelEvalResult(
            size = size,
            basePixels = base,
            aormPixels = copyInts(out.aorm, count),
            emissivePixels = if ((flags and DittoMatKernelFlags.HAS_EMISSIVE) != 0) copyInts(out.emissive, count) else null,
            normalPixels = if ((flags and DittoMatKernelFlags.HAS_NORMAL) != 0) copyInts(out.normal, count) else null,
            openPbrPixels = if ((flags and DittoMatKernelFlags.HAS_OPENPBR) != 0) copyInts(out.openPbr, count) else null,
        )
    }

    private fun copyInts(seg: MemorySegment, count: Int): IntArray {
        val dst = IntArray(count)
        MemorySegment.copy(seg, ValueLayout.JAVA_INT, 0L, dst, 0, count)
        return dst
    }

    private class Bindings(
        val create: MethodHandle,
        val clearCache: MethodHandle,
        val stats: MethodHandle,
        val resetStats: MethodHandle,
        val evalStack: MethodHandle,
    )

    private fun loadBindings(): Bindings? = runCatching {
        val libPath = DittoMeshLibrary.locate()
        val linker = Linker.nativeLinker()
        val lookup = SymbolLookup.libraryLookup(libPath, Arena.global())
        fun fn(name: String, desc: FunctionDescriptor): MethodHandle = linker.downcallHandle(lookup.find(name).orElseThrow(), desc)
        Bindings(
            create = fn("dm_dittomat_eval_create", FunctionDescriptor.of(ValueLayout.ADDRESS)),
            clearCache = fn("dm_dittomat_eval_clear_cache", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS)),
            stats = fn("dm_dittomat_eval_stats", FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS)),
            resetStats = fn("dm_dittomat_eval_reset_stats", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS)),
            evalStack = fn(
                "dm_dittomat_eval_stack",
                FunctionDescriptor.of(
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                    ValueLayout.ADDRESS,
                ),
            ),
        )
    }.getOrNull()

    private fun marshalLayers(arena: Arena, layers: List<DittoMatKernelLayer>): MemorySegment {
        if (layers.isEmpty()) return MemorySegment.NULL
        val stride = layerLayout.byteSize()
        val seg = arena.allocate(layerLayout, layers.size.toLong())
        for (i in layers.indices) {
            val l = layers[i]
            val b = i.toLong() * stride
            seg.set(ValueLayout.JAVA_INT, b + OFF_KIND, l.kind)
            seg.set(ValueLayout.JAVA_INT, b + OFF_BLEND, l.blendMode)
            seg.set(ValueLayout.JAVA_INT, b + OFF_GEN, l.generator)
            seg.set(ValueLayout.JAVA_INT, b + OFF_MASK_KIND, l.maskKind)
            seg.set(ValueLayout.JAVA_INT, b + OFF_ENABLE, l.enableFlags)
            seg.set(ValueLayout.JAVA_INT, b + OFF_MASK_INV, if (l.maskInvert) 1 else 0)
            seg.set(ValueLayout.JAVA_FLOAT, b + OFF_OPACITY, l.opacity)
            seg.set(ValueLayout.JAVA_FLOAT, b + OFF_BASE_R, l.baseR)
            seg.set(ValueLayout.JAVA_FLOAT, b + OFF_BASE_G, l.baseG)
            seg.set(ValueLayout.JAVA_FLOAT, b + OFF_BASE_B, l.baseB)
            seg.set(ValueLayout.JAVA_FLOAT, b + OFF_ROUGH, l.roughness)
            seg.set(ValueLayout.JAVA_FLOAT, b + OFF_METAL, l.metallic)
            seg.set(ValueLayout.JAVA_FLOAT, b + OFF_HEIGHT, l.height)
            seg.set(ValueLayout.JAVA_FLOAT, b + OFF_EMISSIVE, l.emissive)
            seg.set(ValueLayout.JAVA_FLOAT, b + OFF_SCALE, l.scale)
            seg.set(ValueLayout.JAVA_FLOAT, b + OFF_MASK_BAL, l.maskBalance)
            seg.set(ValueLayout.JAVA_FLOAT, b + OFF_MASK_CON, l.maskContrast)
            seg.set(ValueLayout.JAVA_INT, b + OFF_CUSTOM_OFF, l.customOffset)
            seg.set(ValueLayout.JAVA_INT, b + OFF_CUSTOM_CNT, l.customCount)
            seg.set(ValueLayout.JAVA_INT, b + OFF_PAD, 0)
        }
        return seg
    }

    private fun marshalFloats(arena: Arena, arr: FloatArray): MemorySegment {
        if (arr.isEmpty()) return MemorySegment.NULL
        val seg = arena.allocate(ValueLayout.JAVA_FLOAT, arr.size.toLong())
        MemorySegment.copy(arr, 0, seg, ValueLayout.JAVA_FLOAT, 0L, arr.size)
        return seg
    }

    private fun marshalCustomSlots(arena: Arena, slots: List<DittoMatKernelCustomSlot>): MemorySegment {
        if (slots.isEmpty()) return MemorySegment.NULL
        val stride = customSlotLayout.byteSize()
        val seg = arena.allocate(customSlotLayout, slots.size.toLong())
        for (i in slots.indices) {
            val b = i.toLong() * stride
            seg.set(ValueLayout.JAVA_INT, b, slots[i].channelIndex)
            seg.set(ValueLayout.JAVA_FLOAT, b + SLOT_VAL_OFF, slots[i].value)
        }
        return seg
    }

    private fun marshalRoles(arena: Arena, roles: IntArray): MemorySegment {
        val seg = arena.allocate(ValueLayout.JAVA_INT, ROLE_COUNT.toLong())
        for (i in 0 until ROLE_COUNT) {
            seg.set(ValueLayout.JAVA_INT, i.toLong() * INT_BYTES, roles.getOrElse(i) { -1 })
        }
        return seg
    }

    private fun decodeStats(seg: MemorySegment): DittoMatEvalStats = DittoMatEvalStats(
        cacheHits = seg.get(ValueLayout.JAVA_LONG, STAT_CACHE_HITS),
        prefixLayersReused = seg.get(ValueLayout.JAVA_LONG, STAT_PREFIX_REUSED),
        patternsComputed = seg.get(ValueLayout.JAVA_LONG, STAT_PATTERNS_COMPUTED),
        patternsReused = seg.get(ValueLayout.JAVA_LONG, STAT_PATTERNS_REUSED),
        layersBlended = seg.get(ValueLayout.JAVA_LONG, STAT_LAYERS_BLENDED),
        packsComputed = seg.get(ValueLayout.JAVA_LONG, STAT_PACKS_COMPUTED),
    )

    private val customSlotLayout: StructLayout = MemoryLayout.structLayout(
        ValueLayout.JAVA_INT.withName("channel_index"),
        ValueLayout.JAVA_FLOAT.withName("value"),
    )

    private val layerLayout: StructLayout = MemoryLayout.structLayout(
        ValueLayout.JAVA_INT.withName("kind"),
        ValueLayout.JAVA_INT.withName("blend_mode"),
        ValueLayout.JAVA_INT.withName("generator"),
        ValueLayout.JAVA_INT.withName("mask_kind"),
        ValueLayout.JAVA_INT.withName("enable_flags"),
        ValueLayout.JAVA_INT.withName("mask_invert"),
        ValueLayout.JAVA_FLOAT.withName("opacity"),
        ValueLayout.JAVA_FLOAT.withName("base_r"),
        ValueLayout.JAVA_FLOAT.withName("base_g"),
        ValueLayout.JAVA_FLOAT.withName("base_b"),
        ValueLayout.JAVA_FLOAT.withName("roughness"),
        ValueLayout.JAVA_FLOAT.withName("metallic"),
        ValueLayout.JAVA_FLOAT.withName("height"),
        ValueLayout.JAVA_FLOAT.withName("emissive"),
        ValueLayout.JAVA_FLOAT.withName("scale"),
        ValueLayout.JAVA_FLOAT.withName("mask_balance"),
        ValueLayout.JAVA_FLOAT.withName("mask_contrast"),
        ValueLayout.JAVA_INT.withName("custom_offset"),
        ValueLayout.JAVA_INT.withName("custom_count"),
        ValueLayout.JAVA_INT.withName("_pad"),
    )

    private val statsLayout: StructLayout = MemoryLayout.structLayout(
        ValueLayout.JAVA_LONG.withName("cache_hits"),
        ValueLayout.JAVA_LONG.withName("prefix_layers_reused"),
        ValueLayout.JAVA_LONG.withName("patterns_computed"),
        ValueLayout.JAVA_LONG.withName("patterns_reused"),
        ValueLayout.JAVA_LONG.withName("layers_blended"),
        ValueLayout.JAVA_LONG.withName("packs_computed"),
    )

    private companion object {
        private const val INT_BYTES = 4L
        private const val SLOT_VAL_OFF = 4L
        private const val ROLE_COUNT = 5

        private const val OFF_KIND = 0L
        private const val OFF_BLEND = 4L
        private const val OFF_GEN = 8L
        private const val OFF_MASK_KIND = 12L
        private const val OFF_ENABLE = 16L
        private const val OFF_MASK_INV = 20L
        private const val OFF_OPACITY = 24L
        private const val OFF_BASE_R = 28L
        private const val OFF_BASE_G = 32L
        private const val OFF_BASE_B = 36L
        private const val OFF_ROUGH = 40L
        private const val OFF_METAL = 44L
        private const val OFF_HEIGHT = 48L
        private const val OFF_EMISSIVE = 52L
        private const val OFF_SCALE = 56L
        private const val OFF_MASK_BAL = 60L
        private const val OFF_MASK_CON = 64L
        private const val OFF_CUSTOM_OFF = 68L
        private const val OFF_CUSTOM_CNT = 72L
        private const val OFF_PAD = 76L

        private const val STAT_CACHE_HITS = 0L
        private const val STAT_PREFIX_REUSED = 8L
        private const val STAT_PATTERNS_COMPUTED = 16L
        private const val STAT_PATTERNS_REUSED = 24L
        private const val STAT_LAYERS_BLENDED = 32L
        private const val STAT_PACKS_COMPUTED = 40L
    }
}

object DittoMatNativeEvaluator : DittoMatEvaluatorHandle()

/** Evaluates large maps in the background. Previews never wait for it, because each evaluator has its own lock and cache. */
object DittoMatDetailEvaluator : DittoMatEvaluatorHandle()

private class DittoMatOutputSegs(
    val base: MemorySegment,
    val aorm: MemorySegment,
    val emissive: MemorySegment,
    val normal: MemorySegment,
    val openPbr: MemorySegment,
)

private class DittoMatOutputStage {
    private var arena: Arena? = null
    private var seg: MemorySegment = MemorySegment.NULL
    private var capInts: Long = 0L

    fun acquire(count: Int, isSolo: Boolean): DittoMatOutputSegs {
        val countL = count.toLong()
        val needed = if (isSolo) countL else countL * OUT_PLANES
        if (needed > capInts || seg == MemorySegment.NULL) {
            arena?.close()
            val newArena = Arena.ofShared()
            arena = newArena
            seg = newArena.allocate(ValueLayout.JAVA_INT, needed)
            capInts = needed
        }
        val planeBytes = countL * INT_BYTES
        val base = seg.asSlice(0L, planeBytes)
        if (isSolo) {
            return DittoMatOutputSegs(base, MemorySegment.NULL, MemorySegment.NULL, MemorySegment.NULL, MemorySegment.NULL)
        }
        return DittoMatOutputSegs(
            base = base,
            aorm = seg.asSlice(planeBytes, planeBytes),
            emissive = seg.asSlice(planeBytes * EMISSIVE_PLANE, planeBytes),
            normal = seg.asSlice(planeBytes * NORMAL_PLANE, planeBytes),
            openPbr = seg.asSlice(planeBytes * OPENPBR_PLANE, planeBytes),
        )
    }

    fun release() {
        arena?.close()
        arena = null
        seg = MemorySegment.NULL
        capInts = 0L
    }

    private companion object {
        private const val INT_BYTES = 4L
        private const val OUT_PLANES = 5L
        private const val EMISSIVE_PLANE = 2L
        private const val NORMAL_PLANE = 3L
        private const val OPENPBR_PLANE = 4L
    }
}
