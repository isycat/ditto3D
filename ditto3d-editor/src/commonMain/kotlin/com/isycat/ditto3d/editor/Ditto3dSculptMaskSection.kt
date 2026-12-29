package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch

/** Hands the brush's automatic masking to the kernel for each mesh sculpted. */
@Composable
internal fun AutoMaskSync(doc: Ditto3dDocument) {
    val meshId = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked }?.id ?: return
    val flags = doc.state.brushPrefs.autoMaskFlags
    LaunchedEffect(meshId, flags) { doc.primitives.filters.setAutoMaskFlags(meshId, flags) }
}

/** Whether the mask brush takes mask away, or paints it. */
internal fun Ditto3dDocument.setMaskErase(erase: Boolean) {
    updateBrushPrefs { it.copy(maskErase = erase) }
    announce(if (erase) Ditto3dStrings.sculptMaskModeErase() else Ditto3dStrings.sculptMaskModePaint())
}

fun Ditto3dDocumentActions.setSculptMaskEnabled(enabled: Boolean) {
    doc.updateBrushPrefs { it.copy(maskEnabled = enabled) }
    val id = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        doc.setMaskEnabled(id, enabled)
        doc.requestRender()
    }
    doc.announce(if (enabled) Ditto3dStrings.sculptMaskToggleOn() else Ditto3dStrings.sculptMaskToggleOff())
}
