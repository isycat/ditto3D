package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.isycat.ditto3d.core.SculptAutoMaskFlags
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.TippedFieldRow
import kotlinx.coroutines.launch
import toolkit.ui.Checkbox
import toolkit.ui.Icons

@Composable
internal fun SculptAutoMaskSection(doc: Ditto3dDocument) {
    val active = doc.state.activeObject()?.takeIf { it.isMesh && !it.locked } ?: return
    val meshId = active.id
    val flags = doc.state.brushPrefs.autoMaskFlags

    LaunchedEffect(meshId, flags) {
        doc.primitives.filters.setAutoMaskFlags(meshId, flags)
    }

    fun toggleFlag(bit: Int, on: Boolean) {
        val next = if (on) flags or bit else flags and bit.inv()
        doc.updateBrushPrefs { it.copy(autoMaskFlags = next) }
        doc.context.scope.launch { doc.primitives.filters.setAutoMaskFlags(meshId, next) }
    }

    InspectorSection(title = Ditto3dStrings.automaskSection(), icon = Icons.Filter, defaultCollapsed = true) {
        AutoMaskToggleRow(
            label = Ditto3dStrings.automaskTopology(),
            tip = Ditto3dStrings.automaskTopologyTip(),
            checked = (flags and SculptAutoMaskFlags.TOPOLOGY) != 0,
            onToggle = { toggleFlag(SculptAutoMaskFlags.TOPOLOGY, it) },
        )
        AutoMaskToggleRow(
            label = Ditto3dStrings.automaskFaceGroups(),
            tip = Ditto3dStrings.automaskFaceGroupsTip(),
            checked = (flags and SculptAutoMaskFlags.FACE_GROUPS) != 0,
            onToggle = { toggleFlag(SculptAutoMaskFlags.FACE_GROUPS, it) },
        )
        AutoMaskToggleRow(
            label = Ditto3dStrings.automaskBoundary(),
            tip = Ditto3dStrings.automaskBoundaryTip(),
            checked = (flags and SculptAutoMaskFlags.BOUNDARY_EDGES) != 0,
            onToggle = { toggleFlag(SculptAutoMaskFlags.BOUNDARY_EDGES, it) },
        )
        AutoMaskToggleRow(
            label = Ditto3dStrings.automaskCavity(),
            tip = Ditto3dStrings.automaskCavityTip(),
            checked = (flags and SculptAutoMaskFlags.CAVITY) != 0,
            onToggle = { toggleFlag(SculptAutoMaskFlags.CAVITY, it) },
        )
        AutoMaskToggleRow(
            label = Ditto3dStrings.automaskFrontFaces(),
            tip = Ditto3dStrings.automaskFrontFacesTip(),
            checked = (flags and SculptAutoMaskFlags.FRONT_FACES) != 0,
            onToggle = { toggleFlag(SculptAutoMaskFlags.FRONT_FACES, it) },
        )
    }
}

@Composable
private fun AutoMaskToggleRow(label: String, tip: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    TippedFieldRow(label, tip) {
        Checkbox(checked, onChange = onToggle)
    }
}
