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

private const val NODE_DESC_BYTES = 72L
private const val INPUTS_OFFSET = 4L
private const val PARAMS_OFFSET = 24L
private const val INT_BYTES = 4L
private const val FLOAT_BYTES = 4L
private const val MESH_MAP_BYTES = 24L
private const val MESH_MAP_WIDTH_OFFSET = 4L
private const val MESH_MAP_HEIGHT_OFFSET = 8L
private const val MESH_MAP_PIXELS_OFFSET = 16L
private const val STATS_EVAL_OFF = 8L
private const val STATS_REUSED_OFF = 16L
private const val STATS_PACKS_OFF = 24L

/**
 * Process-wide 16-core incremental Substance Designer `MaterialGraph` evaluator
 * (Java 25 Panama FFM bindings over `dm_mat_graph_eval*`).
 */
sealed class MatGraphEvaluatorHandle {
    private val lock = Any()
    private val bindings: Bindings? by lazy { loadBindings() }
    private var handle: MemorySegment = MemorySegment.NULL
    private val outputStage = MatGraphOutputStage()
    private val meshMapStage = MatGraphMeshMapStage()

    val isAvailable: Boolean get() = bindings != null

    fun evaluate(req: MatGraphEvalRequest): MatGraphEvalResult? {
        val b = bindings ?: return null
        if (req.size <= 0) return null
        val count = req.size * req.size
        synchronized(lock) {
            val h = ensureHandle(b) ?: return null
            return Arena.ofConfined().use { arena -> evalInArena(b, h, arena, req, count) }
        }
    }

    fun clearCache() {
        val b = bindings ?: return
        synchronized(lock) {
            outputStage.release()
            meshMapStage.release()
            if (handle != MemorySegment.NULL) {
                b.clearCache.invokeExact(handle)
            }
        }
    }

    fun stats(reset: Boolean = false): MatGraphEvalStats {
        val b = bindings ?: return MatGraphEvalStats()
        synchronized(lock) {
            val h = ensureHandle(b) ?: return MatGraphEvalStats()
            val out = Arena.ofConfined().use { arena ->
                val seg = arena.allocate(statsLayout)
                val ok = (b.stats.invokeExact(h, seg) as Int) != 0
                if (!ok) MatGraphEvalStats() else decodeStats(seg)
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

    private fun evalInArena(b: Bindings, h: MemorySegment, arena: Arena, req: MatGraphEvalRequest, count: Int): MatGraphEvalResult? {
        val nodesSeg = marshalNodes(arena, req.nodes)
        val outputsSeg = arena.allocate(ValueLayout.JAVA_INT, MAT_GRAPH_OUTPUT_SLOTS.toLong())
        for (i in 0 until MAT_GRAPH_OUTPUT_SLOTS) {
            outputsSeg.set(ValueLayout.JAVA_INT, i * INT_BYTES, req.outputs.getOrElse(i) { -1 })
        }
        val out = outputStage.acquire(count)

        val mapsSeg = meshMapStage.stage(req.meshMaps)
        val programsSeg = marshalFloats(arena, req.programs)
        val flags = b.eval.invokeExact(
            h,
            req.size,
            nodesSeg,
            req.nodes.size,
            outputsSeg,
            programsSeg,
            req.programs.size,
            mapsSeg,
            req.meshMaps.size,
            cancelFlag(req.cancel),
            out.base,
            out.aorm,
            out.emissive,
            out.normal,
        ) as Int
        if (flags < 0) return null
        return MatGraphEvalResult(
            size = req.size,
            basePixels = copyInts(out.base, count),
            aormPixels = copyInts(out.aorm, count),
            emissivePixels = if ((flags and MatGraphKernelFlags.HAS_EMISSIVE) != 0) copyInts(out.emissive, count) else null,
            normalPixels = if ((flags and MatGraphKernelFlags.HAS_NORMAL) != 0) copyInts(out.normal, count) else null,
        )
    }

    private fun copyInts(seg: MemorySegment, count: Int): IntArray {
        val dst = IntArray(count)
        MemorySegment.copy(seg, ValueLayout.JAVA_INT, 0L, dst, 0, count)
        return dst
    }

    /** Another thread writes this flag, possibly after the evaluation ended, so its memory belongs to the garbage collector. */
    private fun cancelFlag(cancel: MatGraphCancel?): MemorySegment {
        if (cancel == null) return MemorySegment.NULL
        val flag = Arena.ofAuto().allocate(ValueLayout.JAVA_INT)
        cancel.onCancel { flag.set(ValueLayout.JAVA_INT, 0L, 1) }
        return flag
    }

    private fun marshalFloats(arena: Arena, values: FloatArray): MemorySegment {
        if (values.isEmpty()) return MemorySegment.NULL
        val seg = arena.allocate(ValueLayout.JAVA_FLOAT, values.size.toLong())
        MemorySegment.copy(values, 0, seg, ValueLayout.JAVA_FLOAT, 0L, values.size)
        return seg
    }

    private fun marshalNodes(arena: Arena, nodes: List<MatGraphNodeSpec>): MemorySegment {
        if (nodes.isEmpty()) return MemorySegment.NULL
        val seg = arena.allocate(NODE_DESC_BYTES * nodes.size, INT_BYTES)
        nodes.forEachIndexed { idx, node ->
            val base = idx * NODE_DESC_BYTES
            seg.set(ValueLayout.JAVA_INT, base, node.kind)
            for (i in 0 until MAT_GRAPH_INPUT_SLOTS) {
                seg.set(ValueLayout.JAVA_INT, base + INPUTS_OFFSET + i * INT_BYTES, node.inputs.getOrElse(i) { -1 })
            }
            for (i in 0 until MAT_GRAPH_PARAM_SLOTS) {
                seg.set(ValueLayout.JAVA_FLOAT, base + PARAMS_OFFSET + i * FLOAT_BYTES, node.params.getOrElse(i) { 0f })
            }
        }
        return seg
    }

    private fun decodeStats(seg: MemorySegment): MatGraphEvalStats = MatGraphEvalStats(
        cacheHits = seg.get(ValueLayout.JAVA_LONG, 0L),
        nodesEvaluated = seg.get(ValueLayout.JAVA_LONG, STATS_EVAL_OFF),
        nodesReused = seg.get(ValueLayout.JAVA_LONG, STATS_REUSED_OFF),
        packsComputed = seg.get(ValueLayout.JAVA_LONG, STATS_PACKS_OFF),
    )

    private class Bindings(
        val create: MethodHandle,
        val clearCache: MethodHandle,
        val stats: MethodHandle,
        val resetStats: MethodHandle,
        val eval: MethodHandle,
    )

    private val statsLayout: StructLayout = MemoryLayout.structLayout(
        ValueLayout.JAVA_LONG.withName("cache_hits"),
        ValueLayout.JAVA_LONG.withName("nodes_evaluated"),
        ValueLayout.JAVA_LONG.withName("nodes_reused"),
        ValueLayout.JAVA_LONG.withName("packs_computed"),
    )

    private fun loadBindings(): Bindings? = runCatching {
        val libPath = DittoMeshLibrary.locate()
        val linker = Linker.nativeLinker()
        val lookup = SymbolLookup.libraryLookup(libPath, Arena.global())
        fun fn(name: String, desc: FunctionDescriptor): MethodHandle = linker.downcallHandle(lookup.find(name).orElseThrow(), desc)
        Bindings(
            create = fn("dm_mat_graph_eval_create", FunctionDescriptor.of(ValueLayout.ADDRESS)),
            clearCache = fn("dm_mat_graph_eval_clear_cache", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS)),
            stats = fn(
                "dm_mat_graph_eval_stats",
                FunctionDescriptor.of(ValueLayout.JAVA_INT, ValueLayout.ADDRESS, ValueLayout.ADDRESS),
            ),
            resetStats = fn("dm_mat_graph_eval_reset_stats", FunctionDescriptor.ofVoid(ValueLayout.ADDRESS)),
            eval = fn(
                "dm_mat_graph_eval",
                FunctionDescriptor.of(
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
                    ValueLayout.JAVA_INT,
                    ValueLayout.ADDRESS,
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
}

object MatGraphNativeEvaluator : MatGraphEvaluatorHandle()

/** Evaluates large maps in the background. Previews never wait for it, because each evaluator has its own lock and cache. */
object MatGraphDetailEvaluator : MatGraphEvaluatorHandle()

private class MatGraphOutputSegs(val base: MemorySegment, val aorm: MemorySegment, val emissive: MemorySegment, val normal: MemorySegment)

private class MatGraphOutputStage {
    private var arena: Arena? = null
    private var seg: MemorySegment = MemorySegment.NULL
    private var capInts: Long = 0L

    fun acquire(count: Int): MatGraphOutputSegs {
        val countL = count.toLong()
        val needed = countL * OUT_PLANES
        if (needed > capInts || seg == MemorySegment.NULL) {
            arena?.close()
            val newArena = Arena.ofShared()
            arena = newArena
            seg = newArena.allocate(ValueLayout.JAVA_INT, needed)
            capInts = needed
        }
        val planeBytes = countL * INT_BYTES
        return MatGraphOutputSegs(
            base = seg.asSlice(0L, planeBytes),
            aorm = seg.asSlice(planeBytes, planeBytes),
            emissive = seg.asSlice(planeBytes * EMISSIVE_PLANE, planeBytes),
            normal = seg.asSlice(planeBytes * NORMAL_PLANE, planeBytes),
        )
    }

    fun release() {
        arena?.close()
        arena = null
        seg = MemorySegment.NULL
        capInts = 0L
    }

    private companion object {
        private const val OUT_PLANES = 4L
        private const val EMISSIVE_PLANE = 2L
        private const val NORMAL_PLANE = 3L
    }
}

/** Caches staged off-heap mesh maps by array identity across live slider drags, released on change or [release]. */
private class MatGraphMeshMapStage {
    private var arena: Arena? = null
    private var tableSeg: MemorySegment = MemorySegment.NULL
    private var staged: List<MatGraphMeshMap> = emptyList()

    fun stage(maps: List<MatGraphMeshMap>): MemorySegment {
        if (maps.isEmpty()) {
            if (arena != null) release()
            return MemorySegment.NULL
        }
        if (matches(maps)) return tableSeg
        release()
        val newArena = Arena.ofShared()
        val seg = newArena.allocate(MESH_MAP_BYTES * maps.size, ValueLayout.ADDRESS.byteAlignment())
        maps.forEachIndexed { index, map ->
            val base = index * MESH_MAP_BYTES
            seg.set(ValueLayout.JAVA_INT, base, map.kind)
            seg.set(ValueLayout.JAVA_INT, base + MESH_MAP_WIDTH_OFFSET, map.width)
            seg.set(ValueLayout.JAVA_INT, base + MESH_MAP_HEIGHT_OFFSET, map.height)
            val pixSeg = if (map.rgba.isEmpty()) {
                MemorySegment.NULL
            } else {
                newArena.allocate(ValueLayout.JAVA_FLOAT, map.rgba.size.toLong()).also {
                    MemorySegment.copy(map.rgba, 0, it, ValueLayout.JAVA_FLOAT, 0L, map.rgba.size)
                }
            }
            seg.set(ValueLayout.ADDRESS, base + MESH_MAP_PIXELS_OFFSET, pixSeg)
        }
        arena = newArena
        tableSeg = seg
        staged = maps.toList()
        return seg
    }

    private fun matches(maps: List<MatGraphMeshMap>): Boolean {
        if (arena == null || staged.size != maps.size) return false
        for (i in maps.indices) {
            val a = staged[i]
            val b = maps[i]
            if (a.rgba !== b.rgba || a.kind != b.kind) return false
            if (a.width != b.width || a.height != b.height) return false
        }
        return true
    }

    fun release() {
        arena?.close()
        arena = null
        tableSeg = MemorySegment.NULL
        staged = emptyList()
    }
}
