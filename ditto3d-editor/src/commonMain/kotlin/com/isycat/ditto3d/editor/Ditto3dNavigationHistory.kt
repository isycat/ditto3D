package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.isSubElement
import com.isycat.ditto3d.kernel.MeshMode
import kotlinx.coroutines.launch

/** Snapshot of UI mode + selection state for Back / Forward navigation (separate from document undo). */
internal data class NavigationVisit(
    val macroMode: MacroMode,
    val toolMode: ModelToolMode,
    val editContext: EditContext,
    val selectedIds: Set<Long>,
    val activeObjectId: Long?,
)

/**
 * Navigation history matching dittoCAD's `PartView.Steps`: records each user navigation or
 * selection visit up to [HISTORY_STEPS] entries and steps back/forward via mouse side buttons,
 * `Ctrl+Alt+Left`/`Right`, `Alt+Left`/`Right`, or Command Search without mutating document undo.
 */
internal class Ditto3dNavigationHistory(private val doc: SceneEditorDocument) {
    private val visits: ArrayList<NavigationVisit> = ArrayList()
    private var at: Int = -1
    private var acting: Int = 0
    private var revision: Int by mutableIntStateOf(0)

    val canGoBack: Boolean
        get() = revision >= 0 && at > 0

    val canGoForward: Boolean
        get() = revision >= 0 && at >= 0 && at < visits.lastIndex

    fun recordCurrent() {
        if (acting > 0) return
        val now = capture()
        if (at in visits.indices && visits[at] == now) return
        while (visits.lastIndex > at) {
            visits.removeAt(visits.lastIndex)
        }
        visits.add(now)
        if (visits.size > HISTORY_STEPS) {
            visits.removeAt(0)
        }
        at = visits.lastIndex
        revision++
    }

    fun back() {
        if (at <= 0) return
        goTo(at - 1)
    }

    fun forward() {
        if (at < 0 || at >= visits.lastIndex) return
        goTo(at + 1)
    }

    private fun goTo(index: Int) {
        val visit = visits.getOrNull(index) ?: return
        at = index
        revision++
        acting++
        try {
            applyVisit(visit)
        } finally {
            acting--
        }
    }

    private fun applyVisit(visit: NavigationVisit) {
        val existingIds = visit.selectedIds.filterTo(LinkedHashSet()) { it in doc.state.objectsById }
        val activeId = visit.activeObjectId?.takeIf { it in existingIds } ?: existingIds.firstOrNull()
        val activeIsMesh = activeId != null && doc.state.objectById(activeId)?.isMesh == true
        val effectiveCtx = if (!activeIsMesh && visit.editContext.isSubElement) {
            EditContext.Object
        } else {
            visit.editContext
        }
        doc.clearHoverCursor()
        doc.clearSubPickAnchor()
        doc.state = doc.state.copy(
            macroMode = visit.macroMode,
            toolMode = visit.toolMode,
            editContext = effectiveCtx,
            selectedIds = existingIds,
            activeObjectId = activeId,
        )
        doc.refreshFaceGroups()
        doc.showLayersOfSelection()
        val meshIds = existingIds.filter { doc.state.objectById(it)?.isMesh == true }
        if (meshIds.isNotEmpty()) {
            val meshMode = when {
                visit.macroMode == MacroMode.Model && visit.toolMode == ModelToolMode.Sculpt -> MeshMode.Sculpt
                visit.macroMode == MacroMode.Model && visit.toolMode == ModelToolMode.Paint -> MeshMode.Paint
                effectiveCtx.isSubElement -> MeshMode.Edit
                else -> MeshMode.Object
            }
            doc.context.scope.launch {
                for (id in meshIds) doc.primitives.setMode(id, meshMode)
                if (visit.macroMode == MacroMode.Uv) doc.refreshUvPreview()
                doc.requestRender()
            }
        } else {
            doc.requestRender()
        }
    }

    private fun capture(): NavigationVisit = NavigationVisit(
        macroMode = doc.state.macroMode,
        toolMode = doc.state.toolMode,
        editContext = doc.state.editContext,
        selectedIds = doc.state.selectedIds,
        activeObjectId = doc.state.activeObjectId,
    )

    private companion object {
        const val HISTORY_STEPS = 50
    }
}
