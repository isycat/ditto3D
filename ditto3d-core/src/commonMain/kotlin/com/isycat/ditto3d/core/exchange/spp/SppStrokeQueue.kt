package com.isycat.ditto3d.core.exchange.spp

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

/** A [canvas] for a [channel], or a mask if that is null, and what strokes put on it. Without [paint] they take away what is there. */
internal class SppStrokeTarget(val channel: SppChannel?, val canvas: SppCanvas, val paint: SppPaint?)

/** A step with strokes, which lie in the same places on all [targets]. */
internal class SppStrokeJob(val action: SppObject, val targets: List<SppStrokeTarget>) {
    val opacity: Float = opacityOf(action)
}

/**
 * Paints the strokes of steps in their order. Artists change the brush often, so that most steps have few strokes. Several cores have more
 * to do with those of many steps, so they are only sure to be painted once it is told to [finish].
 */
internal interface SppStrokeQueue {
    suspend fun add(job: SppStrokeJob)
    suspend fun finish()
}

/** Paints strokes without the kernel. */
internal class SppStampedStrokes(private val surface: SppSurface, private val stamper: SppStamper, private val tools: SppTools) :
    SppStrokeQueue {
    /** The [strokes] of a step that aren't painted yet, and what to do with what each of them adds up to. */
    private class Waiting(val strokes: List<SppObject>, val with: SppStamping, val use: SppStrokeUse, val whenDone: () -> Unit)

    private val waiting = ArrayList<Waiting>()

    override suspend fun add(job: SppStrokeJob) {
        val pictured = job.targets.filter { it.paint is SppPaint.Picture }
        for (target in pictured) {
            val paint = target.paint as SppPaint.Picture
            val canvas = target.canvas
            add(job, SppSampler(paint.picture, paint.reading, canvas.components)) { pixel, amount ->
                canvas.paint(pixel, amount * paint.opacity) { stamper.color(pixel, it) }
            }
        }
        val plain = job.targets - pictured.toSet()
        if (plain.isNotEmpty()) add(job) { pixel, amount -> plain.forEach { it.put(pixel, amount) } }
        if (waiting.sumOf { it.strokes.size } >= STROKES_TOGETHER) finish()
    }

    private fun SppStrokeTarget.put(pixel: Int, amount: Float) {
        if (paint is SppPaint.Plain) canvas.paint(pixel, amount * paint.opacity) { paint.value[it] } else canvas.erase(pixel, amount)
    }

    private suspend fun add(job: SppStrokeJob, picture: SppSampler? = null, use: (pixel: Int, amount: Float) -> Unit) {
        val action = job.action
        val opacity = job.opacity
        val known = if (picture == null) tools.strokes else null
        known?.get(action)?.let { strokes ->
            finish()
            return strokes.forEach { part -> part.use { pixel, amount -> use(pixel, amount * opacity) } }
        }
        val with = SppStamping(SppBrush(action.child("brush"), tools.sources.tip(action.tipSource)), picture, touched = null)
        val strokes = action.children("strokes")
        waiting += if (known == null) {
            Waiting(strokes, with, { _, pixel, amount -> use(pixel, amount * opacity) }) {}
        } else {
            val found = List(stamper.parts) { SppStrokeRecord() }
            val remember = SppStrokeUse { part, pixel, amount ->
                found[part].add(pixel, amount)
                use(pixel, amount * opacity)
            }
            Waiting(strokes, with, remember) { tools.remember(action, found.map { it.pixels() }) }
        }
    }

    override suspend fun finish() {
        for (some in waiting.flatMap { step -> step.strokes.map { step to it } }.chunked(STROKES_TOGETHER)) {
            currentCoroutineContext().ensureActive()
            val laid = some.onAllCores { (step, stroke) ->
                val stamps = tools.groundsOf(stroke, surface, step.with.brush).flatMap { ground ->
                    tools.together(buildList { SppStrokePath(ground, step.with.brush, stroke).walk { add(it) } })
                }
                SppLaidStroke(stamps, step.with, step.use)
            }
            stamper.paint(laid)
        }
        waiting.forEach { it.whenDone() }
        waiting.clear()
    }

    private companion object {
        /** The ways of so many strokes are found before any of them is painted. */
        const val STROKES_TOGETHER = 256
    }
}
