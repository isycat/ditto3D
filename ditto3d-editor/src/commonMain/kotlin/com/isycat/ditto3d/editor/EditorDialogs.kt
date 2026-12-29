package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import toolkit.ui.OverWindow

/** The dialogs of [doc], over the whole window. */
@Composable
internal fun EditorDialogs(doc: Ditto3dDocument) {
    PaintDialogs(doc)
    if (doc.bakeMapsDialogOpen) OverWindow { BakeMeshMapsDialog(doc) }
    doc.saveQuestion?.let { OverWindow { SaveQuestionDialog(it) } }
    doc.exportDialog?.let { OverWindow { Ditto3dExportDialog(doc, it) } }
}
