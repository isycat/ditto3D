package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.measureTimedValue

/**
 * Edits from controls that are being dragged. Where the full textures take long to make, a small copy stands in for them until
 * the control rests.
 */
internal class LiveEdits(private val layers: ScenePaintLayers) {
    private val doc = layers.doc

    /** What waits for the kernel. An edit replaces the one before it, unless it starts an undo step of its own. */
    private val pending = mutableMapOf<Pair<PaintSet, Int>, List<LayerEdit>>()
    private var draining = false
    private var drain: Job? = null

    /** Counts the drags of mask and filter settings, each of which is an undo step however long it rests. */
    private var listDrags = 0
    private var listLabel = ""

    /** Sets that show their small copy. */
    private val unsettled = mutableSetOf<PaintSet>()

    /** How long the full textures of a set took last time. */
    private val fullCost = mutableMapOf<PaintSet, Duration>()

    /** Edits that take longer than this are shown on a small copy. */
    var slowEdit: Duration = SLOW_EDIT

    fun add(set: PaintSet, slot: Int, edit: LayerEdit) {
        val key = set to slot
        val waiting = pending[key].orEmpty()
        val previous = waiting.lastOrNull()
        val next = when {
            edit is LayerEdit.ConfigureFill && previous is LayerEdit.ConfigureFill && previous.changeMaps -> edit.copy(changeMaps = true)
            edit is LayerEdit.Listed && previous is LayerEdit.Listed -> edit.after(previous)
            edit is LayerEdit.RefreshFillMaps && previous is LayerEdit.RefreshFillMaps -> edit.after(previous)
            else -> edit
        }
        val startsStep = edit is LayerEdit.Listed && edit.undoLabel != null
        pending[key] = if (startsStep) waiting + edit else waiting.dropLast(1) + next
        if (draining) return
        draining = true
        drain = doc.context.scope.launch {
            try {
                do drain() while (settleNext())
            } finally {
                draining = false
            }
            layers.fillDetail.refresh()
        }
    }

    /** Waits for the edits that were made so far. */
    suspend fun finish() {
        drain?.join()
    }

    /** Whether an edit of what is at [slot] still waits for the kernel. */
    fun isWaiting(set: PaintSet, slot: Int): Boolean = set to slot in pending

    private suspend fun drain() {
        while (pending.isNotEmpty()) {
            val key = pending.keys.first()
            val waiting = pending.getValue(key)
            if (waiting.size > 1) pending[key] = waiting.drop(1) else pending.remove(key)
            execute(key.first, key.second, waiting.first())
        }
    }

    /** The edits of one drag, or of one slider that moves, are one undo step. */
    private suspend fun execute(set: PaintSet, slot: Int, edit: LayerEdit) {
        val label = undoLabel(edit)
        if (label == null) {
            doc.history.unrecorded { current(set, edit)?.let { make(set, it) } }
        } else {
            val scope = EditScope(
                painted = listOf(set),
                merge = Triple(set, slot, listDrags.takeIf { edit is LayerEdit.Listed }),
                mergeWithin = if (edit is LayerEdit.Listed) Duration.INFINITE else SLIDER_REST,
            )
            doc.history.run(label, scope) {
                make(set, edit)
                scope.layersChanged = true
            }
        }
        if (set to slot !in pending) layers.fills.done(set to slot)
    }

    /** What is left to do of an edit once its turn has come. Fills may have been removed or given another material while it waited. */
    private fun current(set: PaintSet, edit: LayerEdit): LayerEdit? = when {
        edit !is LayerEdit.RefreshFillMaps -> edit
        doc.state.objectById(set.mesh) == null -> null
        else -> edit.stillLinked(set, layers.fills.now)
    }

    private fun undoLabel(edit: LayerEdit): String? = when (edit) {
        is LayerEdit.Listed -> {
            edit.undoLabel?.let {
                listDrags++
                listLabel = it
            }
            listLabel
        }
        is LayerEdit.HeightStrength -> Ditto3dStrings.paintBumpStrength()
        is LayerEdit.ConfigureFill -> Ditto3dStrings.paintFillProperties()
        is LayerEdit.Props -> Ditto3dStrings.paintLayerProperties()
        else -> null
    }

    private suspend fun make(set: PaintSet, edit: LayerEdit) {
        val slow = (fullCost[set] ?: Duration.ZERO) > slowEdit
        val (result, cost) = measureTimedValue { layers.executeEdit(set, edit, live = slow) }
        if (result.settled) {
            unsettled -= set
            fullCost[set] = cost
        } else {
            unsettled += set
        }
        layers.attachTexture(set, result.textures)
        when (edit) {
            is LayerEdit.ConfigureFill -> layers.fills.change { it + ((set to edit.layerId) to edit.config) }
            is LayerEdit.RefreshFillMaps -> layers.fills.change { it + edit.renamed(set, it) }
            else -> Unit
        }
        if (pending.isEmpty() && doc.activePaintSet == set) {
            doc.materialLayers = result.layers
            doc.heightStrength = result.heightStrength
        }
        if (doc.state.macroMode == MacroMode.Uv) doc.refreshUvPreview()
    }

    /** Makes the full textures of a set that shows its small copy, once no edit has come for a moment. Returns false when none is left. */
    private suspend fun settleNext(): Boolean {
        val set = unsettled.firstOrNull() ?: return false
        delay(REST)
        if (pending.isNotEmpty()) return true
        unsettled -= set
        // An undo that ran at the same time would have its result replaced by textures from before it.
        doc.history.unrecorded { showFull(set) }
        if (doc.state.macroMode == MacroMode.Uv) doc.refreshUvPreview()
        return true
    }

    private suspend fun showFull(set: PaintSet) {
        // Undoing the edits may have brought back the pictures that the model came with.
        if (doc.state.objectById(set.mesh) == null || layers.picturesOf(set) != null) return
        val (stack, cost) = measureTimedValue { layers.readStack(set) }
        fullCost[set] = cost
        layers.attachTexture(set, stack.second)
    }

    companion object {
        private val SLOW_EDIT = 60.milliseconds
        private val REST = 200.milliseconds

        /** A slider that rests this long starts a new undo step. */
        private val SLIDER_REST = 700.milliseconds

        /** The longest edge of a small copy. */
        const val EDGE = 1024
    }
}

internal fun ScenePaintLayers.updateLive(set: PaintSet, slot: Int, edit: LayerEdit) = liveEdits.add(set, slot, edit)

/** The small copies show no custom channel by itself, and no coat or sheen, so a set that shows one keeps its full textures. */
internal fun ScenePaintLayers.showsPlainTextures(set: PaintSet): Boolean = doc.customChannelSolo == null && texturesOf(set)?.openPbr == null
