package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.strokes.BrushStroke
import com.isycat.ditto3d.core.strokes.PaintSource
import com.isycat.ditto3d.core.strokes.SmudgedCanvases
import com.isycat.ditto3d.core.strokes.StrokeAmounts
import com.isycat.ditto3d.core.strokes.StrokeCanvas
import com.isycat.ditto3d.core.strokes.StrokeModel
import com.isycat.ditto3d.core.strokes.StrokePaint
import com.isycat.ditto3d.core.strokes.StrokeRun
import com.isycat.ditto3d.core.strokes.StrokeTriangles
import com.isycat.ditto3d.core.strokes.strokeModelOf
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/** Lends the model of a project to the kernel, which paints strokes on it. */
internal class SppKernel private constructor(private val triangles: SppTriangles, private var model: StrokeModel?) : AutoCloseable {
    var forms = newForms()
        private set

    /** Whether it can still be used. */
    val isOpen: Boolean get() = model != null

    /** Paints [runs] that were made with the latest [forms]. */
    suspend fun paint(runs: List<StrokeRun>, slot: Int, width: Int, height: Int): List<List<StrokeAmounts>> =
        checkNotNull(model) { "The project is closed" }.paint(runs, slot, width, height)

    /** Drags what is on [canvases] along with the strokes of [run], which was made with the latest [forms]. */
    suspend fun smudge(run: StrokeRun, slot: Int, canvases: SmudgedCanvases) =
        checkNotNull(model) { "The project is closed" }.smudge(listOf(run), slot, canvases)

    /** The kernel keeps every picture that it was given. Now and then it has to forget them, as projects can have many. */
    fun makeRoom() {
        if (forms.pictureBytes < MOST_BYTES) return
        close()
        model = lend(triangles)
        forms = newForms()
    }

    private fun newForms() = SppStrokeForms(triangles.modelCenter, triangles.modelRadius)

    override fun close() {
        model?.close()
        model = null
    }

    companion object {
        /** 256 MB. */
        private const val MOST_BYTES = 256L * 1024 * 1024
        private const val AXES = 3

        /** Null where the kernel can't do that. */
        fun of(surface: SppSurface): SppKernel? = lend(surface.triangles)?.let { SppKernel(surface.triangles, it) }

        private fun lend(triangles: SppTriangles): StrokeModel? {
            val corners = triangles.corners
            val cornerCount = corners.size
            val srcPos = triangles.positions
            val srcNorm = triangles.normals
            val radius = triangles.modelRadius
            val cx = triangles.modelCenter.x
            val cy = triangles.modelCenter.y
            val cz = triangles.modelCenter.z
            val positions = FloatArray(cornerCount * AXES)
            val normals = FloatArray(cornerCount * AXES)
            val uvs = FloatArray(cornerCount * 2)
            var p = 0
            var u = 0
            for (i in 0 until cornerCount) {
                val c = corners[i]
                val base = c * AXES
                positions[p] = cx + srcPos[base] * radius
                positions[p + 1] = cy + srcPos[base + 1] * radius
                positions[p + 2] = cz + srcPos[base + 2] * radius
                normals[p] = srcNorm[base]
                normals[p + 1] = srcNorm[base + 1]
                normals[p + 2] = srcNorm[base + 2]
                uvs[u] = triangles.u(c)
                uvs[u + 1] = triangles.v(c)
                p += AXES
                u += 2
            }
            return strokeModelOf(StrokeTriangles(positions = positions, normals = normals, uvs = uvs, slots = triangles.materials))
        }
    }
}

/** Has the kernel paint the strokes. */
internal class SppKernelStrokes(
    private val kernel: SppKernel,
    private val surface: SppSurface,
    private val place: SppWorkplace,
    private val tools: SppTools,
) : SppStrokeQueue {
    private val waiting = ArrayList<SppStrokeJob>()

    /** What strokes of a job add up to on each of its targets. */
    private class Painted(val job: SppStrokeJob, val amounts: List<StrokeAmounts>)

    override suspend fun add(job: SppStrokeJob) {
        waiting += job
    }

    override suspend fun finish() {
        kernel.makeRoom()
        var next = 0
        var together = FIRST_JOBS
        while (next < waiting.size) {
            currentCoroutineContext().ensureActive()
            val jobs = waiting.subList(next, minOf(next + together, waiting.size))
            val painted = paint(jobs)
            mix(painted)
            next += jobs.size
            // A large brush can reach every pixel, and many such steps at once would need too much memory.
            val each = painted.sumOf { step -> step.amounts.distinct().sumOf { it.texels.size.toLong() } } / jobs.size + 1
            together = minOf(jobs.size * GROWTH, (MOST_TEXELS / each).toInt()).coerceAtLeast(1)
        }
        waiting.clear()
    }

    /** Drags along what was painted on [canvases]. Everything before has to be finished. */
    suspend fun smudge(action: SppObject, canvases: Collection<SppCanvas>, gaps: SppGaps) {
        val painted = canvases.filter { canvas -> canvas.coverage.any { it > 0f } }
        if (painted.isEmpty()) return
        kernel.makeRoom()
        val brush = SppBrush(action.child("brush"), tools.sources.tip(action.tipSource))
        val dragged = painted.map { StrokeCanvas(it.components, it.values, it.coverage) }
        val everything = SmudgedCanvases(place.width, place.height, gaps.sources, gaps.clear, dragged)
        for (strokes in strokesOf(action, brush).chunked(SMUDGES_TOGETHER)) {
            currentCoroutineContext().ensureActive()
            val run = StrokeRun(kernel.forms.brush(brush), paints = emptyList(), strokes, opacityOf(action))
            kernel.smudge(run, place.material, everything)
        }
    }

    private fun strokesOf(action: SppObject, brush: SppBrush): List<BrushStroke> =
        action.children("strokes").filter { tools.groundsOf(it, surface, brush).isNotEmpty() }.mapNotNull { kernel.forms.stroke(it) }

    /** Leaves out the jobs without any strokes. */
    private suspend fun paint(jobs: List<SppStrokeJob>): List<Painted> {
        val kept = tools.paintedRuns
        val known = arrayOfNulls<List<StrokeAmounts>>(jobs.size)
        val new = ArrayList<Pair<Int, StrokeRun>>()
        jobs.forEachIndexed { i, job ->
            val paints = job.targets.map(::paintOf)
            known[i] = kept?.find(job.action, paints)
            val run = if (known[i] == null) runOf(job, paints) else null
            if (run != null) known[i] = kept?.find(job.action, run)
            if (run != null && known[i] == null) new += i to run
        }
        if (new.isNotEmpty()) {
            val painted = kernel.paint(new.map { it.second }, place.material, place.width, place.height)
            new.forEachIndexed { at, (i, run) ->
                known[i] = painted[at]
                kept?.keep(jobs[i].action, run, painted[at])
            }
        }
        return jobs.mapIndexedNotNull { i, job -> known[i]?.let { Painted(job, it) } }
    }

    private suspend fun runOf(job: SppStrokeJob, paints: List<StrokePaint>): StrokeRun? {
        val brush = SppBrush(job.action.child("brush"), tools.sources.tip(job.action.tipSource))
        val strokes = strokesOf(job.action, brush)
        return if (strokes.isEmpty()) null else StrokeRun(kernel.forms.brush(brush), paints, strokes, job.opacity)
    }

    /** Colors as they are in the file. */
    private fun paintOf(target: SppStrokeTarget): StrokePaint {
        val paint = target.paint
        // Only how much there is of a plain one counts.
        if (paint !is SppPaint.Picture) return StrokePaint(channel = null, PaintSource.Color(1f), paint?.opacity ?: 1f)
        val isAroundHalf = paint.reading == SppReading.Height && paint.picture.isWhole
        val picture = kernel.forms.picture(paint.picture, isFlipped = false, isColor = paint.reading == SppReading.Color)
        val source = if (isAroundHalf) PaintSource.Picture(picture, gain = 2f, bias = -1f) else PaintSource.Picture(picture)
        return StrokePaint(target.channel?.target, source, paint.opacity)
    }

    /** Puts what was painted on the canvases, each of them on a core of its own. */
    private suspend fun mix(painted: List<Painted>) = coroutineScope {
        val byCanvas = painted.flatMap { step -> step.job.targets.mapIndexed { i, target -> target to step.amounts[i] } }
            .groupBy { (target, _) -> target.canvas }
        for (steps in byCanvas.values) launch { steps.forEach { (target, amounts) -> target.put(amounts) } }
    }

    private fun SppStrokeTarget.put(new: StrokeAmounts) {
        val texels = new.texels
        val amounts = new.amounts
        when (val source = paint) {
            null -> for (i in texels.indices) canvas.erase(texels[i], amounts[i])
            is SppPaint.Plain -> {
                val values = source.value
                for (i in texels.indices) canvas.paint(texels[i], amounts[i]) { values[it] }
            }
            is SppPaint.Picture -> {
                val colors = new.colors
                val components = new.components
                for (i in texels.indices) {
                    val base = i * components
                    canvas.paint(texels[i], amounts[i]) { colors[base + it] }
                }
            }
        }
    }

    private companion object {
        /** So many steps are painted at once in the beginning, and then at most so many times more each time. */
        const val FIRST_JOBS = 16
        const val GROWTH = 4

        /** The import can be stopped after so many strokes. */
        const val SMUDGES_TOGETHER = 256

        /** Two copies of each amount and its place need 128 MB. */
        const val MOST_TEXELS = 8L * 1024 * 1024
    }
}
