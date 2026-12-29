package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import com.isycat.ditto3d.core.SceneObjectInfo

/**
 * The one place for the panel of something done once, on top of the right-hand column. Each such tool adds its own
 * case here with a shared `OneOffPanel`, and only the first that is open shows.
 */
internal fun Ditto3dDocument.oneOffPanel(): (@Composable () -> Unit)? {
    val actionTool = activeActionTool
    val editing = shownEditTool()
    val transfer = weightTransfer?.takeIf { state.objectById(it.target)?.isMesh == true }
    val construction = constructionTool
    val retopo = retopoSession.takeIf { state.objectById(it.meshId)?.isMesh == true }
    return when {
        construction != null -> ({ ConstructionToolPanel(this, construction) })
        actionTool != null -> ({ ActionToolPanel(this, actionTool) })
        retopo != null -> ({ RetopologyPanel(this, retopo) })
        modelingSession.isActive -> ({ ModelingToolPanel(this, modelingSession) })
        editing != null -> ({ EditToolPanel(this, editing.first, editing.second) })
        transfer != null -> ({ WeightTransferPanel(this, transfer) })
        else -> null
    }
}

@Composable
private fun EditToolPanel(doc: Ditto3dDocument, tool: EditTool, mesh: SceneObjectInfo) = when (tool) {
    is ModifierEdit -> doc.editedModifier(tool)?.let { ModifierPanel(doc, tool, it) } ?: Unit
    is DataTransfer -> DataTransferPanel(doc, tool)
    is PrintAudit -> PrintAuditPanel(doc, mesh.id)
}
