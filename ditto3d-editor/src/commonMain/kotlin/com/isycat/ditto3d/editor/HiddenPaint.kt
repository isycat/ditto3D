package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** A layer that doesn't show, and has all but its paint. [paint] gives it that. */
internal class UnpaintedLayer(val set: PaintSet, val id: Int, val name: String, val paint: suspend () -> Unit) {
    val painted = CompletableDeferred<Unit>()
}

/**
 * Paints the hidden layers of an imported painting after it shows. Nothing may change, copy or save a layer before it has its paint,
 * so whatever does so calls [finish] first. That also keeps the positions in the kernel's undo history right: these layers are the
 * last thing that happened to their set before the first edit of it.
 */
internal class HiddenPaint(private val layers: ScenePaintLayers) {
    private val doc = layers.doc
    private val waiting = MutableStateFlow<List<UnpaintedLayer>>(emptyList())
    private val jobs = MutableStateFlow<Set<Job>>(emptySet())

    /** The sets that something waits for, which get their paint first. */
    private val wanted = MutableStateFlow<List<(PaintSet) -> Boolean>>(emptyList())

    /** Starts to paint [unpainted] layers, and calls [close] when there is nothing left to do. */
    fun start(unpainted: List<UnpaintedLayer>, close: () -> Unit) {
        if (unpainted.isEmpty()) return close()
        waiting.update { it + unpainted }
        // It starts at once, so that it also closes what is cancelled right away.
        val job = doc.context.scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                paint(unpainted)
            } finally {
                // They stay in the list, so that nobody takes them for finished.
                unpainted.forEach { it.painted.cancel() }
                close()
            }
        }
        jobs.update { it + job }
        job.invokeOnCompletion { jobs.update { all -> all - job } }
    }

    private suspend fun paint(unpainted: List<UnpaintedLayer>) {
        val left = unpainted.toMutableList()
        val failed = LinkedHashSet<String>()
        while (left.isNotEmpty()) {
            val next = left.firstOrNull { layer -> wanted.value.any { it(layer.set) } } ?: left.first()
            runCatching { next.paint() }.onFailure { failure ->
                if (failure is CancellationException) throw failure
                currentCoroutineContext().ensureActive()
                // Half of its paint would look like all of it.
                layers.applyEdit(next.set, LayerEdit.Remove(next.id))
                layers.fills.change { it - (next.set to next.id) }
                failed += next.name
            }
            left -= next
            waiting.update { it - next }
            next.painted.complete(Unit)
            if (left.none { it.set == next.set } && doc.activePaintSet == next.set) {
                layers.shownSteps.mayHaveChanged()
                layers.syncActiveMeshLayers(create = false)
            }
        }
        if (failed.isNotEmpty()) doc.notice(Ditto3dStrings.importPaintingChanged(failed.joinToString()))
    }

    /** Waits until all layers have their paint in the sets that [concerns] holds for. */
    suspend fun finish(concerns: (PaintSet) -> Boolean = { true }) {
        val needed = waiting.value.filter { concerns(it.set) }
        if (needed.isEmpty()) return
        wanted.update { it + concerns }
        var said: Announcement? = null
        try {
            for ((done, layer) in needed.withIndex()) {
                if (said == null || doc.announcement === said) {
                    doc.announceRunning(Ditto3dStrings.importPaintingHidden(), share = done.toFloat() / needed.size)
                    said = doc.announcement
                }
                layer.painted.await()
            }
        } finally {
            wanted.update { it - concerns }
            if (doc.announcement === said) doc.announcement = null
        }
    }

    fun close() = jobs.value.forEach { it.cancel() }
}

/** Waits for all edits that were made so far, and for the full detail of fills, before layers are exported. */
internal suspend fun ScenePaintLayers.finishEdits() {
    liveEdits.finish()
    doc.history.unrecorded { }
    fillDetail.finish()
}
