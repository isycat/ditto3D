@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.kernel

import cnames.structs.DmMatGraphRunner
import com.isycat.ditto3d.kernel.cinterop.DmMatGraphEvalStats
import com.isycat.ditto3d.kernel.cinterop.DmMatGraphNodeDesc
import com.isycat.ditto3d.kernel.cinterop.dm_mat_graph_eval_clear_cache
import com.isycat.ditto3d.kernel.cinterop.dm_mat_graph_eval_create
import com.isycat.ditto3d.kernel.cinterop.dm_mat_graph_eval_reset_stats
import com.isycat.ditto3d.kernel.cinterop.dm_mat_graph_eval_stats
import com.isycat.ditto3d.kernel.cinterop.dm_mat_graph_eval_sync
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned

/**
 * Direct Kotlin/Native 16-core incremental Substance Designer `MaterialGraph` evaluator
 * statically linked via `libdittomesh.a`.
 */
class NativeMatGraphEvaluator {
    private var handle: CPointer<DmMatGraphRunner>? = null

    private fun ensureHandle(): CPointer<DmMatGraphRunner>? = handle ?: dm_mat_graph_eval_create()?.also { handle = it }

    fun evaluate(req: MatGraphEvalRequest): MatGraphEvalResult? {
        val h = ensureHandle() ?: return null
        if (req.size <= 0) return null
        val count = req.size * req.size
        val base = IntArray(count)
        val aorm = IntArray(count)
        val em = IntArray(count)
        val norm = IntArray(count)
        val outs = IntArray(MAT_GRAPH_OUTPUT_SLOTS) { i -> req.outputs.getOrElse(i) { -1 } }
        val flags = memScoped {
            val nodesPtr = allocNodes(req.nodes)
            invokeSync(h, req, nodesPtr, outs, OutputBufs(base, aorm, em, norm))
        }
        if (flags < 0) return null
        return MatGraphEvalResult(
            size = req.size,
            basePixels = base,
            aormPixels = aorm,
            emissivePixels = if ((flags and MatGraphKernelFlags.HAS_EMISSIVE) != 0) em else null,
            normalPixels = if ((flags and MatGraphKernelFlags.HAS_NORMAL) != 0) norm else null,
        )
    }

    fun clearCache() {
        handle?.let { dm_mat_graph_eval_clear_cache(it) }
    }

    fun stats(reset: Boolean = false): MatGraphEvalStats {
        val h = ensureHandle() ?: return MatGraphEvalStats()
        val res = memScoped {
            val raw = alloc<DmMatGraphEvalStats>()
            if (dm_mat_graph_eval_stats(h, raw.ptr) == 0) {
                MatGraphEvalStats()
            } else {
                MatGraphEvalStats(
                    cacheHits = raw.cache_hits.toLong(),
                    nodesEvaluated = raw.nodes_evaluated.toLong(),
                    nodesReused = raw.nodes_reused.toLong(),
                    packsComputed = raw.packs_computed.toLong(),
                )
            }
        }
        if (reset) dm_mat_graph_eval_reset_stats(h)
        return res
    }

    private class OutputBufs(val base: IntArray, val aorm: IntArray, val em: IntArray, val norm: IntArray)

    private fun invokeSync(
        h: CPointer<DmMatGraphRunner>,
        req: MatGraphEvalRequest,
        nodesPtr: CPointer<DmMatGraphNodeDesc>?,
        outs: IntArray,
        bufs: OutputBufs,
    ): Int = bufs.base.usePinned { basePin ->
        bufs.aorm.usePinned { aormPin ->
            bufs.em.usePinned { emPin ->
                bufs.norm.usePinned { normPin ->
                    outs.usePinned { outPin ->
                        dm_mat_graph_eval_sync(
                            h,
                            req.size.toUInt(),
                            nodesPtr,
                            req.nodes.size.toUInt(),
                            outPin.addressOf(0),
                            basePin.addressOf(0).reinterpret(),
                            aormPin.addressOf(0).reinterpret(),
                            emPin.addressOf(0).reinterpret(),
                            normPin.addressOf(0).reinterpret(),
                        )
                    }
                }
            }
        }
    }

    private fun MemScope.allocNodes(nodes: List<MatGraphNodeSpec>): CPointer<DmMatGraphNodeDesc>? {
        if (nodes.isEmpty()) return null
        val arr = allocArray<DmMatGraphNodeDesc>(nodes.size)
        nodes.forEachIndexed { idx, node ->
            val dst = arr[idx]
            dst.kind = node.kind.toUInt()
            for (i in 0 until MAT_GRAPH_INPUT_SLOTS) {
                dst.inputs[i] = node.inputs.getOrElse(i) { -1 }
            }
            for (i in 0 until MAT_GRAPH_PARAM_SLOTS) {
                dst.params[i] = node.params.getOrElse(i) { 0f }
            }
        }
        return arr
    }
}
