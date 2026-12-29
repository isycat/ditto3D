@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.kernel

import cnames.structs.DmMatGraphRunner
import com.isycat.ditto3d.kernel.cinterop.DmMatGraphEvalStats
import com.isycat.ditto3d.kernel.cinterop.DmMatGraphMeshMap
import com.isycat.ditto3d.kernel.cinterop.DmMatGraphNodeDesc
import com.isycat.ditto3d.kernel.cinterop.dm_mat_graph_eval
import com.isycat.ditto3d.kernel.cinterop.dm_mat_graph_eval_clear_cache
import com.isycat.ditto3d.kernel.cinterop.dm_mat_graph_eval_create
import com.isycat.ditto3d.kernel.cinterop.dm_mat_graph_eval_reset_stats
import com.isycat.ditto3d.kernel.cinterop.dm_mat_graph_eval_stats
import kotlinx.atomicfu.locks.SynchronizedObject
import kotlinx.atomicfu.locks.synchronized
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.FloatVar
import kotlinx.cinterop.IntVar
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.Pinned
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArray
import kotlinx.cinterop.get
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.pin
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.set
import kotlinx.cinterop.usePinned

/**
 * Direct Kotlin/Native 16-core incremental Substance Designer `MaterialGraph` evaluator
 * statically linked via `libdittomesh.a`.
 */
class NativeMatGraphEvaluator {
    /** The kernel keeps its cache behind the handle, so one thread at a time may use it. */
    private val lock = SynchronizedObject()
    private var handle: CPointer<DmMatGraphRunner>? = null

    private fun ensureHandle(): CPointer<DmMatGraphRunner>? = handle ?: dm_mat_graph_eval_create()?.also { handle = it }

    fun evaluate(req: MatGraphEvalRequest): MatGraphEvalResult? = synchronized(lock) { evaluateAlone(req) }

    private fun evaluateAlone(req: MatGraphEvalRequest): MatGraphEvalResult? {
        val h = ensureHandle() ?: return null
        if (req.size <= 0) return null
        val count = req.size * req.size
        val outs = IntArray(MAT_GRAPH_OUTPUT_SLOTS) { i -> req.outputs.getOrElse(i) { -1 } }
        val nodeRange = req.nodes.indices
        val needEmissive = outs[OUT_EMISSIVE] in nodeRange
        val needNormal = outs[OUT_NORMAL] in nodeRange || outs[OUT_HEIGHT] in nodeRange
        val base = IntArray(count)
        val aorm = IntArray(count)
        val em = if (needEmissive) IntArray(count) else null
        val norm = if (needNormal) IntArray(count) else null
        val pins = ArrayList<Pinned<FloatArray>>(req.meshMaps.size + 1)
        val flags = try {
            memScoped {
                val nodesPtr = allocNodes(req.nodes)
                val sources = Sources(
                    nodes = nodesPtr,
                    programs = pinFloats(req.programs, pins),
                    meshMaps = allocMeshMaps(req.meshMaps, pins),
                )
                invoke(h, req, sources, OutputBufs(outs, base, aorm, em, norm))
            }
        } finally {
            pins.forEach { it.unpin() }
        }
        if (flags < 0) return null
        return MatGraphEvalResult(
            size = req.size,
            basePixels = base,
            aormPixels = aorm,
            emissivePixels = if (em != null && (flags and MatGraphKernelFlags.HAS_EMISSIVE) != 0) em else null,
            normalPixels = if (norm != null && (flags and MatGraphKernelFlags.HAS_NORMAL) != 0) norm else null,
        )
    }

    fun clearCache() {
        synchronized(lock) { handle?.let { dm_mat_graph_eval_clear_cache(it) } }
    }

    fun stats(reset: Boolean = false): MatGraphEvalStats = synchronized(lock) { readStats(reset) }

    private fun readStats(reset: Boolean): MatGraphEvalStats {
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

    private class OutputBufs(val nodes: IntArray, val base: IntArray, val aorm: IntArray, val em: IntArray?, val norm: IntArray?)

    private class Sources(
        val nodes: CPointer<DmMatGraphNodeDesc>?,
        val programs: CPointer<FloatVar>?,
        val meshMaps: CPointer<DmMatGraphMeshMap>?,
    )

    private fun invoke(h: CPointer<DmMatGraphRunner>, req: MatGraphEvalRequest, sources: Sources, bufs: OutputBufs): Int {
        val stop = IntArray(1)
        req.cancel?.onCancel { stop[0] = 1 }
        return stop.usePinned { stopPin -> invokePinned(h, req, sources, bufs, stopPin.addressOf(0)) }
    }

    private fun invokePinned(
        h: CPointer<DmMatGraphRunner>,
        req: MatGraphEvalRequest,
        sources: Sources,
        bufs: OutputBufs,
        stop: CPointer<IntVar>,
    ): Int = bufs.base.usePinned { basePin ->
        bufs.aorm.usePinned { aormPin ->
            (bufs.em ?: EMPTY_INTS).usePinned { emPin ->
                (bufs.norm ?: EMPTY_INTS).usePinned { normPin ->
                    bufs.nodes.usePinned { outPin ->
                        dm_mat_graph_eval(
                            h,
                            req.size.toUInt(),
                            sources.nodes,
                            req.nodes.size.toUInt(),
                            outPin.addressOf(0),
                            sources.programs,
                            req.programs.size.toUInt(),
                            sources.meshMaps,
                            req.meshMaps.size.toUInt(),
                            stop,
                            basePin.addressOf(0).reinterpret(),
                            aormPin.addressOf(0).reinterpret(),
                            if (bufs.em != null) emPin.addressOf(0).reinterpret() else null,
                            if (bufs.norm != null) normPin.addressOf(0).reinterpret() else null,
                        )
                    }
                }
            }
        }
    }

    private fun pinFloats(values: FloatArray, pins: MutableList<Pinned<FloatArray>>): CPointer<FloatVar>? {
        if (values.isEmpty()) return null
        val pinned = values.pin()
        pins.add(pinned)
        return pinned.addressOf(0)
    }

    private fun MemScope.allocMeshMaps(maps: List<MatGraphMeshMap>, pins: MutableList<Pinned<FloatArray>>): CPointer<DmMatGraphMeshMap>? {
        if (maps.isEmpty()) return null
        val array = allocArray<DmMatGraphMeshMap>(maps.size)
        maps.forEachIndexed { index, map ->
            val target = array[index]
            target.kind = map.kind.toUInt()
            target.width = map.width.toUInt()
            target.height = map.height.toUInt()
            target.rgba = pinFloats(map.rgba, pins)
        }
        return array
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

    private companion object {
        const val OUT_HEIGHT = 3
        const val OUT_NORMAL = 4
        const val OUT_EMISSIVE = 6
        val EMPTY_INTS = IntArray(1)
    }
}
