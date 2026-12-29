package com.isycat.ditto3d.editor

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.isycat.ditto3d.core.MeshTransferFlags
import com.isycat.ditto3d.core.SceneObjectInfo

/** A one-off panel of the Edit mode that is open. The modeling tools and the mesh tools keep states of their own. */
internal sealed interface EditTool

/**
 * The settings of a modifier. [before] is what they were when the panel opened, or null where it was opened to add the modifier.
 * All edits of the modifier until the panel closes are one undo step, which this object stands for.
 */
internal class ModifierEdit(val meshId: Long, val uid: Long, val before: ObjectModifierItem?) : EditTool

/** Copies attributes from another mesh to [targetId]. */
internal class DataTransfer(val targetId: Long) : EditTool {
    var sourceId: Long? by mutableStateOf(null)
    var flags: Int by mutableIntStateOf(MeshTransferFlags.ALL)
    var maxDistance: Float by mutableFloatStateOf(0f)

    /** Set while its result shows. */
    var result: LiveOperation? = null
}

/** What a mesh lacks to be printed. */
internal class PrintAudit(val meshId: Long) : EditTool

/** Opens the panel of [tool] in place of the one that is open. */
internal fun Ditto3dDocument.openEditTool(tool: EditTool) {
    closeOpenTools()
    editTool = tool
    if (tool is DataTransfer) startTransfer(tool)
}

/** Only one tool is open or drawing at a time. What the open one shows is kept, as nothing but Cancel and Escape takes work back. */
internal fun Ditto3dDocument.closeOpenTools() {
    openTools.leaveOperation()
    constructionTool = null
    if (retopoSession.isActive) Ditto3dRetopoTool.end(this)
    editTool = null
}

/** The tool whose panel shows, with the mesh that it works on. */
internal fun Ditto3dDocument.shownEditTool(): Pair<EditTool, SceneObjectInfo>? {
    val tool = editTool ?: return null
    val mesh = state.activeObject()?.takeIf { it.isMesh } ?: return null
    val shows = when (tool) {
        is ModifierEdit -> tool.meshId == mesh.id && editedModifier(tool) != null
        is DataTransfer -> tool.targetId == mesh.id
        is PrintAudit -> tool.meshId == mesh.id
    }
    return if (shows) tool to mesh else null
}

/** What Enter does, and the main button of the panel. */
internal fun Ditto3dDocument.confirmEditTool() {
    val (tool, mesh) = shownEditTool() ?: return
    when {
        tool is DataTransfer -> if (tool.flags != 0 && otherMeshes(tool.targetId).isNotEmpty()) {
            // The mesh that it takes from may have come after the panel opened.
            if (tool.result?.isWanting == true) showTransfer(tool)
            closeEditTool()
            tool.result?.keep()
        }
        tool is PrintAudit && auditOf(mesh.id)?.needsRepair() == true -> Ditto3dProductionTools.runRepairManifold(this, mesh.id)
        else -> closeEditTool()
    }
}

/** What Escape does, and Cancel. */
internal fun Ditto3dDocument.cancelEditTool() {
    val tool = editTool
    if (tool is DataTransfer) tool.result?.cancel()
    if (tool is ModifierEdit) cancelModifierEdit(tool) else closeEditTool()
}

internal fun Ditto3dDocument.closeEditTool() {
    editTool = null
}
