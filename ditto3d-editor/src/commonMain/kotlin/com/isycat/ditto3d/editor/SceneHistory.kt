package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.ditto3d.core.RunNotes
import com.isycat.ditto3d.core.SceneDocumentState
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.PbrTextureSet
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import toolkit.ui.model.DocumentHistory
import toolkit.ui.model.Edit
import toolkit.ui.model.HistoryStep
import toolkit.ui.model.UndoStack
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.TimeSource

private const val MAX_STEPS = 1000

/** What an edit is about. */
internal class EditScope(
    /** The meshes whose geometry, sculpt layers, shape keys or modifiers it may change. Ones that it creates don't belong here. */
    val meshes: Collection<Long> = emptyList(),
    /** The sets of paint layers that it may change. */
    val painted: Collection<PaintSet> = emptyList(),
    /** The meshes of which it may change all paint layers, in every look. */
    val repainted: Collection<Long> = emptyList(),
    /** Whether a painted set without layers gets some first. Of [repainted] meshes, those get some that show textures. */
    val createsLayers: Boolean = true,
    /** Edits with the same key that follow each other are one step, as those of a slider are. */
    val merge: Any? = null,
    /** How long after an edit the next one with its key still joins it. */
    val mergeWithin: Duration = MERGE_WITHIN,
) {
    val touched: Set<Long> = (meshes + painted.map { it.mesh } + repainted).toSet()

    /** An edit sets this when it changed something about the layers that does not show in their colors, such as a name. */
    var layersChanged = false

    /** The same, as part of [step]. */
    fun joinedBy(step: Any) = EditScope(meshes, painted, repainted, createsLayers, step)

    companion object {
        private val MERGE_WITHIN = 700.milliseconds
        fun mesh(id: Long, merge: Any? = null) = EditScope(listOf(id), merge = merge)

        /** A mesh together with its paint layers, if it has any. */
        fun meshAndPaint(id: Long) = EditScope(listOf(id), repainted = listOf(id), createsLayers = false)
        fun paint(set: PaintSet) = EditScope(painted = listOf(set))
    }
}

/**
 * The undo history of a scene document.
 *
 * The kernel changes meshes and layers in the background, so edits wait for each other here: each one is recorded before the next
 * one starts, and undoing waits for the edits before it. A step knows the scene on both of its sides, and undoing puts back what
 * differs between the two and nothing else. For geometry and paint that is a position in the kernel's own history.
 */
internal class SceneHistory(private val doc: SceneEditorDocument) : DocumentHistory {
    private var revision by mutableIntStateOf(0)
    private val stack = UndoStack(MAX_STEPS).apply { onChange = { revision++ } }

    /** The scene as it was saved, or null once no step leads back there. */
    private var saved by mutableStateOf<Point?>(Point(null))
    private val turn = Mutex()

    /** What undoing or redoing asked for and is still to be put back. */
    private val restores = ArrayDeque<Restore>()
    private var gesture: Gesture? = null

    /** While a result is taken back that was only being tried, which nobody needs to be told. */
    private var isQuiet = false
    private var lastMerge: Pair<Any, TimeSource.Monotonic.ValueTimeMark>? = null

    /** The settings that controls change at once, while their edits still wait for the kernel. */
    val modifiers = LiveValue(
        read = { doc.objectModifiers.toMap() },
        write = { doc.objectModifiers.replaceAll(it) },
    )
    val sculptLayers = LiveValue(read = { doc.shownSculptLayers }, write = { doc.shownSculptLayers = it })

    val organic = LiveValue(read = { doc.organicObjectsById }, write = { doc.organicObjectsById = it })
    val geoGraph = LiveValue(read = { doc.geoGraphState }, write = { doc.geoGraphState = it })

    /** Whether a stroke or drag is under way. */
    val inGesture: Boolean get() = gesture != null

    /** The scene right after [step], or before the oldest step that is kept. A step that a later edit joins makes a new point. */
    class Point private constructor(internal val step: Edit?, private val after: Any?) {
        constructor(step: Edit?) : this(step, (step as? SceneStep)?.after)

        override fun equals(other: Any?): Boolean = other is Point && step === other.step && after === other.after
        override fun hashCode(): Int = step.hashCode()
    }

    /** A step to go over, and how. [run] tells whether its other side could still be reached. */
    private class Restore(val step: Edit, val forward: Boolean, val run: suspend () -> Boolean)

    /** A drag or stroke that is one step from its start to its end. [complete] ends it in the kernel. */
    private class Gesture(val scope: EditScope, val before: SceneMark, val opensEdit: Boolean, val complete: suspend () -> Unit)

    override val canUndo: Boolean get() = revision >= 0 && stack.canUndo
    override val canRedo: Boolean get() = revision >= 0 && stack.canRedo
    override val history: List<HistoryStep> get() = stack.history
    override val future: List<HistoryStep> get() = stack.future
    override val savedAt: Int get() = saved?.let(::placeOf) ?: -1
    override val undoLabel: String get() = stack.undoLabel
    override val redoLabel: String get() = stack.redoLabel
    val isDirty: Boolean get() = revision >= 0 && saved != here

    /** Where the scene is between the steps. */
    val here: Point get() = Point(stack.nextUndo as? SceneStep)

    /** [at] can lie behind: edits go on while a scene is being written to its file. */
    fun markSaved(at: Point = here) {
        saved = at.takeIf { placeOf(it) != null }
    }

    /** How many steps lead from the oldest that is kept to [point]. */
    private fun placeOf(point: Point): Int? {
        if (point.step == null) return 0
        return (stack.history + stack.future).indexOf(point.step).takeIf { it >= 0 && point == Point(point.step) }?.plus(1)
    }

    override fun undo(): HistoryStep? {
        val step = stack.nextUndo
        step?.let { RunNotes.did("Undo: ${it.name}") }
        if (gesture == null && doc.openTools.undoOperation()) return step
        travel { stack.undo() }
        return step
    }

    override fun redo(): HistoryStep? {
        val step = stack.nextRedo
        step?.let { RunNotes.did("Redo: ${it.name}") }
        travel { stack.redo() }
        return step
    }

    override fun jumpTo(index: Int) {
        doc.openTools.stepRecorded(merge = null)
        travel { stack.jumpTo(index) }
    }

    /** Undoing in the middle of a stroke would pull the mesh out from under the brush. */
    private fun travel(move: () -> Unit) {
        if (gesture != null) return
        // The number beside a handle would still tell what is taken back.
        doc.transformField = null
        doc.context.scope.launch {
            turn.withLock {
                if (gesture != null) return@withLock
                goOver(move)
            }
        }
    }

    private suspend fun goOver(move: () -> Unit) {
        lastMerge = null
        move()
        while (restores.isNotEmpty()) {
            val next = restores.removeFirst()
            if (!next.run()) {
                restores.clear()
                forget(next.step, next.forward)
                doc.notice(Ditto3dStrings.undoOutOfReach())
            }
        }
    }

    /**
     * Takes back the last steps if they are the ones that [merge] joined, and forgets them, as Cancel does. Returns whether there
     * were any: a later edit keeps them.
     */
    suspend fun discard(merge: Any): Boolean = turn.withLock {
        settleGesture()
        var found = false
        while (true) {
            val step = (stack.nextUndo as? SceneStep)?.takeIf { it.merge == merge } ?: break
            found = true
            isQuiet = true
            try {
                goOver { stack.undo() }
            } finally {
                isQuiet = false
            }
            forget(step, forward = true)
        }
        found
    }

    /** Drops a step that the kernel no longer reaches, with the steps on its far side. The scene is on its near side. */
    private fun forget(step: Edit, forward: Boolean) {
        val steps = (stack.history + stack.future).filterIsInstance<Edit>()
        val savedAt = this.savedAt
        val at = steps.indexOf(step)
        val kept = if (forward) steps.take(at) else steps.drop(at + 1)
        stack.clear()
        kept.forEach(stack::record)
        if (!forward) {
            // The oldest step that is kept now starts where the dropped one ended.
            saved = if (savedAt == at + 1) Point(null) else saved?.takeIf { savedAt > at }
        } else if (savedAt > at) {
            saved = null
        }
        if (!forward) stack.jumpTo(0)
        restores.clear()
    }

    /** Runs [change] after the edits before it, and records what it did as one step. One that changed nothing leaves none. */
    fun edit(label: String, scope: EditScope, change: suspend () -> Unit): Job = doc.context.scope.launch { run(label, scope, change) }

    /** Like [edit], but returns once the step is recorded, and tells whether there was anything to record. */
    suspend fun run(label: String, scope: EditScope, change: suspend () -> Unit): Boolean = turn.withLock {
        RunNotes.did(label)
        settleGesture()
        prepareToPaint(scope)
        val merged = scope.merge?.let { stack.nextUndo as? SceneStep }?.takeIf { canJoin(it, scope) }
        val recorded = if (merged != null) {
            // Where the step holds no edit of the kernel yet, there is nothing to take this change back with.
            val unmoved = merged.unmovedPartOf(scope)
            open(unmoved)
            try {
                change()
            } finally {
                unmoved.layersChanged = scope.layersChanged
                withContext(NonCancellable) {
                    finishKernelEdits(unmoved)
                    merged.after = mark(scope)
                }
            }
            revision++
            true
        } else {
            open(scope)
            val before = mark(scope)
            try {
                change()
            } finally {
                // An edit that fails half way still changed what it changed, and that can be undone.
                lastMerge = null
                withContext(NonCancellable) { finishKernelEdits(scope) }
            }
            record(label, scope, before)
        }
        if (recorded) lastMerge = scope.merge?.let { it to TimeSource.Monotonic.markNow() }
        recorded
    }

    /** Runs a change that is a setting or follows from another edit, and leaves no step of its own. */
    suspend fun <T> unrecorded(change: suspend () -> T): T = turn.withLock { change() }

    /** Waits for the edits that were made so far, and ends a stroke or drag that is under way. */
    suspend fun settle() = turn.withLock { settleGesture() }

    /** Records a change of the objects that needs nothing from the kernel. It takes effect at once unless an edit is running. */
    fun commit(label: String, prev: SceneDocumentState, next: SceneDocumentState) {
        RunNotes.did(label)
        if (gesture == null && turn.tryLock()) {
            try {
                val before = sceneMark()
                doc.state = next
                push(label, emptySet(), before, sceneMark())
            } finally {
                turn.unlock()
            }
            return
        }
        val wanted = sceneMark(prev) to sceneMark(next)
        edit(label, EditScope()) { doc.state = doc.state.withDifferences(wanted.first, wanted.second) }
    }

    private fun String.unlessQuiet(): String? = takeUnless { isQuiet }

    private fun canJoin(step: SceneStep, scope: EditScope): Boolean {
        val (key, at) = lastMerge ?: return false
        val savedHere = saved == here
        return key == scope.merge && step.touched == scope.touched && !savedHere && at.elapsedNow() < scope.mergeWithin
    }

    /**
     * Starts a stroke or a drag, which is one step up to [endGesture]. The kernel records strokes by itself; [opensEdit] is for
     * drags that it doesn't record. An edit that comes before the end stops it with [complete], which ends it in the kernel.
     */
    suspend fun beginGesture(scope: EditScope, opensEdit: Boolean = false, complete: suspend () -> Unit = {}) = turn.withLock {
        settleGesture()
        start(scope, opensEdit, complete)
    }

    /** Makes [change] part of a drag that the kernel doesn't record, and starts that drag unless it has started already. */
    suspend fun continueGesture(scope: EditScope, change: suspend () -> Unit) = turn.withLock {
        if (gesture == null) start(scope, opensEdit = true)
        change()
    }

    private suspend fun start(scope: EditScope, opensEdit: Boolean, complete: suspend () -> Unit = {}) {
        lastMerge = null
        RunNotes.did("A stroke or drag begins")
        prepareToPaint(scope)
        if (opensEdit) open(scope)
        gesture = Gesture(scope, mark(scope), opensEdit, complete)
    }

    /** Ends the stroke or drag after [finish], which completes it in the kernel. A cancelled one is taken back without a trace. */
    suspend fun endGesture(label: String, cancelled: Boolean = false, finish: suspend () -> Unit = {}): Boolean = turn.withLock {
        val open = gesture
        RunNotes.did(if (cancelled) "Cancelled: $label" else label)
        try {
            finish()
        } finally {
            gesture = null
        }
        when {
            open == null -> false
            cancelled -> {
                takeBack(open)
                false
            }
            else -> {
                if (open.opensEdit) finishKernelEdits(open.scope)
                record(label, open.scope, open.before)
            }
        }
    }

    private suspend fun takeBack(open: Gesture) {
        if (open.opensEdit) finishKernelEdits(open.scope)
        for (id in open.scope.meshes) {
            open.before.meshes[id]?.let { doc.primitives.history.cancel(id, it) }
            doc.refreshGeometryAfterEdit(id)
        }
        val now = mark(open.scope)
        if (!open.before.describes(now)) doc.restore(from = now, to = open.before, label = null)
        doc.projectLayers.showPictures(open.before)
    }

    /** An edit that comes in the middle of a stroke ends the stroke first. */
    private suspend fun settleGesture() {
        val open = gesture ?: return
        gesture = null
        open.complete()
        if (open.opensEdit) finishKernelEdits(open.scope)
        for (id in open.scope.meshes) doc.refreshGeometryAfterEdit(id)
        record(Ditto3dStrings.toolMove(), open.scope, open.before)
    }

    /**
     * Gives the sets layers. Paint needs UVs, so a mesh without them is unwrapped first, as a step of its own: undoing the paint
     * leaves it unwrapped.
     */
    private suspend fun prepareToPaint(scope: EditScope) {
        doc.projectLayers.hiddenPaint.finish { it in scope.painted || it.mesh in scope.meshes || it.mesh in scope.repainted }
        if (!scope.createsLayers) return
        val sets = scope.painted + scope.repainted.flatMap(doc.projectLayers::texturedSets)
        for (id in sets.mapTo(LinkedHashSet()) { it.mesh }) {
            if (!doc.projectLayers.lacksUvs(id)) continue
            val own = EditScope.mesh(id)
            open(own)
            val before = mark(own)
            try {
                doc.projectLayers.unwrap(id)
            } finally {
                withContext(NonCancellable) { finishKernelEdits(own) }
            }
            record(Ditto3dStrings.uvSmartProject(), own, before)
        }
        for (set in sets) doc.projectLayers.ensureLayers(set)
    }

    /** The sets of layers that an edit may change. */
    private suspend fun setsIn(scope: EditScope): List<PaintSet> = scope.painted + scope.repainted.flatMap { doc.projectLayers.setsOf(it) }

    private suspend fun open(scope: EditScope) {
        for (id in scope.meshes) doc.primitives.history.beginEdit(id)
        for (set in setsIn(scope)) doc.projectLayers.beginPaintEdit(set, scope.createsLayers)
    }

    private suspend fun finishKernelEdits(scope: EditScope) {
        for (id in scope.meshes) doc.primitives.history.endEdit(id)
        for (set in setsIn(scope)) doc.projectLayers.endPaintEdit(set, always = scope.layersChanged)
    }

    /** Records the step from [before] to the scene as it is, if there is any difference. */
    private suspend fun record(label: String, scope: EditScope, before: SceneMark): Boolean =
        push(label, scope.touched, before, mark(scope), scope.merge)

    private fun push(label: String, touched: Set<Long>, before: SceneMark, after: SceneMark, merge: Any? = null): Boolean {
        val changed = !before.describes(after)
        if (changed) record(SceneStep(label, touched, before, after, merge))
        return changed
    }

    private fun record(step: SceneStep) {
        // The oldest step makes room for the new one.
        if (stack.history.size == MAX_STEPS) {
            saved = saved?.takeIf { it.step != null }?.let { if (it.step === stack.history.first()) Point(null) else it }
        }
        stack.record(step)
        doc.openTools.stepRecorded(step.merge)
        if (saved?.let(::placeOf) == null) saved = null
    }

    private suspend fun mark(scope: EditScope): SceneMark {
        val sets = setsIn(scope)
        return sceneMark(
            meshes = scope.meshes.associateWith { doc.primitives.history.position(it) },
            painted = sets.associateWith { doc.projectLayers.paintPosition(it) },
            pictures = sets.mapNotNull { set -> doc.projectLayers.picturesOf(set)?.let { set to it } }.toMap(),
            skeletons = doc.bonesBySkeletonId.keys.associateWith { doc.skeletons.position(it) },
        )
    }

    private fun sceneMark(
        state: SceneDocumentState = doc.state,
        meshes: Map<Long, Long> = emptyMap(),
        painted: Map<PaintSet, Long> = emptyMap(),
        pictures: Map<PaintSet, PbrTextureSet> = emptyMap(),
        skeletons: Map<Long, Long> = emptyMap(),
    ) = SceneMark(
        objects = state.objectsById,
        order = state.order,
        selection = state.selectedIds,
        active = state.activeObjectId,
        modifiers = modifiers.now,
        bones = doc.bonesBySkeletonId,
        poses = doc.bonePoses.ofSkeletons(doc.bonesBySkeletonId.keys),
        skeletons = skeletons,
        organic = organic.now,
        geoGraph = geoGraph.now,
        fills = doc.projectLayers.fills.now.filterKeys { it.first in painted },
        meshes = meshes,
        painted = painted,
        pictures = pictures,
        materials = doc.projectLayers.materials.revision,
    )

    private inner class SceneStep(
        override val name: String,
        val touched: Set<Long>,
        val before: SceneMark,
        var after: SceneMark,
        val merge: Any?,
    ) : Edit {
        /** The part of [scope] whose positions in the kernel are the same on both sides. */
        suspend fun unmovedPartOf(scope: EditScope) = EditScope(
            meshes = scope.meshes.filter { before.meshes[it] == after.meshes[it] },
            painted = setsIn(scope).filter { before.painted[it] == after.painted[it] },
            createsLayers = scope.createsLayers,
        )

        override fun apply() {
            restores += Restore(this, forward = true) { doc.restore(from = before, to = after, label = "Redo $name".unlessQuiet()) }
        }

        override fun revert() {
            restores += Restore(this, forward = false) { doc.restore(from = after, to = before, label = "Undo $name".unlessQuiet()) }
        }
    }
}
