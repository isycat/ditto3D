@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.kernel

import cnames.structs.DmDittoMatEvaluator
import com.isycat.ditto3d.kernel.cinterop.DmDittoMatCustomSlot
import com.isycat.ditto3d.kernel.cinterop.DmDittoMatEvalLayer
import com.isycat.ditto3d.kernel.cinterop.DmDittoMatEvalStats
import com.isycat.ditto3d.kernel.cinterop.dm_dittomat_eval_clear_cache
import com.isycat.ditto3d.kernel.cinterop.dm_dittomat_eval_create
import com.isycat.ditto3d.kernel.cinterop.dm_dittomat_eval_reset_stats
import com.isycat.ditto3d.kernel.cinterop.dm_dittomat_eval_stack
import com.isycat.ditto3d.kernel.cinterop.dm_dittomat_eval_stats
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned

/**
 * Direct Kotlin/Native 16-core Rust `.dittomat` evaluator statically linked via `libdittomesh.a`
 * with bounded full-result, prefix-DAG, and pattern×mask caching.
 */
class NativeDittoMatEvaluator {
    /** The kernel keeps its cache behind the handle, so one thread at a time may use it. */
    private val lock = SynchronizedObject()
    private var handle: CPointer<DmDittoMatEvaluator>? = null

    private fun ensureHandle(): CPointer<DmDittoMatEvaluator>? = handle ?: dm_dittomat_eval_create()?.also { handle = it }

    fun evaluate(req: DittoMatKernelEvalRequest): DittoMatKernelEvalResult? = synchronized(lock) { evaluateAlone(req) }

    private fun evaluateAlone(req: DittoMatKernelEvalRequest): DittoMatKernelEvalResult? {
        val h = ensureHandle() ?: return null
        val size = req.size
        if (size <= 0) return null
        val count = size * size
        val isSolo = req.soloCustomIndex >= 0
        val bufs = OutputBufs(
            base = IntArray(count),
            aorm = if (isSolo) EMPTY_INTS else IntArray(count),
            em = if (isSolo) EMPTY_INTS else IntArray(count),
            norm = if (isSolo) EMPTY_INTS else IntArray(count),
            openPbr = if (isSolo) EMPTY_INTS else IntArray(count),
        )
        val flags = memScoped {
            val nativeIn = NativeInputs(
                layersPtr = allocLayers(req.layers),
                slotsPtr = allocCustomSlots(req.customSlots),
                defaults = if (req.customDefaults.isEmpty()) EMPTY_FLOATS else req.customDefaults,
                roles = IntArray(ROLE_COUNT) { i -> req.roleIndices.getOrElse(i) { -1 } },
            )
            invokeEval(h, req, nativeIn, bufs)
        }
        return when {
            flags < 0 -> null
            isSolo -> DittoMatKernelEvalResult(size, bufs.base, null, null, null, null)
            else -> DittoMatKernelEvalResult(
                size = size,
                basePixels = bufs.base,
                aormPixels = bufs.aorm,
                emissivePixels = if ((flags and DittoMatKernelFlags.HAS_EMISSIVE) != 0) bufs.em else null,
                normalPixels = if ((flags and DittoMatKernelFlags.HAS_NORMAL) != 0) bufs.norm else null,
                openPbrPixels = if ((flags and DittoMatKernelFlags.HAS_OPENPBR) != 0) bufs.openPbr else null,
            )
        }
    }

    fun clearCache() {
        synchronized(lock) { handle?.let { dm_dittomat_eval_clear_cache(it) } }
    }

    fun stats(reset: Boolean = false): DittoMatEvalStats = synchronized(lock) { readStats(reset) }

    private fun readStats(reset: Boolean): DittoMatEvalStats {
        val h = ensureHandle() ?: return DittoMatEvalStats()
        val res = memScoped {
            val raw = alloc<DmDittoMatEvalStats>()
            if (dm_dittomat_eval_stats(h, raw.ptr) == 0) {
                DittoMatEvalStats()
            } else {
                DittoMatEvalStats(
                    cacheHits = raw.cache_hits.toLong(),
                    prefixLayersReused = raw.prefix_layers_reused.toLong(),
                    patternsComputed = raw.patterns_computed.toLong(),
                    patternsReused = raw.patterns_reused.toLong(),
                    layersBlended = raw.layers_blended.toLong(),
                    packsComputed = raw.packs_computed.toLong(),
                )
            }
        }
        if (reset) dm_dittomat_eval_reset_stats(h)
        return res
    }

    private class NativeInputs(
        val layersPtr: CPointer<DmDittoMatEvalLayer>?,
        val slotsPtr: CPointer<DmDittoMatCustomSlot>?,
        val defaults: FloatArray,
        val roles: IntArray,
    )

    private class OutputBufs(val base: IntArray, val aorm: IntArray, val em: IntArray, val norm: IntArray, val openPbr: IntArray)

    private fun invokeEval(h: CPointer<DmDittoMatEvaluator>, req: DittoMatKernelEvalRequest, input: NativeInputs, bufs: OutputBufs): Int =
        bufs.base.usePinned { basePin ->
            bufs.aorm.usePinned { aormPin ->
                bufs.em.usePinned { emPin ->
                    bufs.norm.usePinned { normPin ->
                        bufs.openPbr.usePinned { openPin ->
                            input.defaults.usePinned { defPin ->
                                input.roles.usePinned { rolePin ->
                                    val isSolo = req.soloCustomIndex >= 0
                                    dm_dittomat_eval_stack(
                                        h,
                                        req.size.toUInt(),
                                        input.layersPtr,
                                        req.layers.size.toUInt(),
                                        if (req.customDefaults.isEmpty()) null else defPin.addressOf(0),
                                        req.customDefaults.size.toUInt(),
                                        input.slotsPtr,
                                        req.customSlots.size.toUInt(),
                                        rolePin.addressOf(0),
                                        req.soloCustomIndex,
                                        basePin.addressOf(0).reinterpret(),
                                        if (isSolo) null else aormPin.addressOf(0).reinterpret(),
                                        if (isSolo) null else emPin.addressOf(0).reinterpret(),
                                        if (isSolo) null else normPin.addressOf(0).reinterpret(),
                                        if (isSolo) null else openPin.addressOf(0).reinterpret(),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

    private fun MemScope.allocLayers(layers: List<DittoMatKernelLayer>): CPointer<DmDittoMatEvalLayer>? {
        if (layers.isEmpty()) return null
        val arr = allocArray<DmDittoMatEvalLayer>(layers.size)
        for (i in layers.indices) {
            val s = layers[i]
            val d = arr[i]
            d.kind = s.kind.toUInt()
            d.blend_mode = s.blendMode.toUInt()
            d.generator = s.generator.toUInt()
            d.mask_kind = s.maskKind.toUInt()
            d.enable_flags = s.enableFlags.toUInt()
            d.mask_invert = if (s.maskInvert) 1u else 0u
            d.opacity = s.opacity
            d.base_r = s.baseR
            d.base_g = s.baseG
            d.base_b = s.baseB
            d.roughness = s.roughness
            d.metallic = s.metallic
            d.height = s.height
            d.emissive = s.emissive
            d.scale = s.scale
            d.mask_balance = s.maskBalance
            d.mask_contrast = s.maskContrast
            d.custom_offset = s.customOffset.toUInt()
            d.custom_count = s.customCount.toUInt()
            d._pad = 0u
        }
        return arr
    }

    private fun MemScope.allocCustomSlots(slots: List<DittoMatKernelCustomSlot>): CPointer<DmDittoMatCustomSlot>? {
        if (slots.isEmpty()) return null
        val arr = allocArray<DmDittoMatCustomSlot>(slots.size)
        for (i in slots.indices) {
            arr[i].channel_index = slots[i].channelIndex.toUInt()
            arr[i].value = slots[i].value
        }
        return arr
    }

    private companion object {
        const val ROLE_COUNT = 5
        val EMPTY_INTS = IntArray(1)
        val EMPTY_FLOATS = FloatArray(1)
    }
}
