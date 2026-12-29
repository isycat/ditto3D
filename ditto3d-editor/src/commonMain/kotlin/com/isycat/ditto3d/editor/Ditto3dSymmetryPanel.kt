package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Axis
import com.isycat.compose.ditto.AxisChoice
import com.isycat.compose.ditto.AxisField
import com.isycat.compose.ditto.AxisToggles
import com.isycat.compose.ditto.Button
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.NumberField
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.Part
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SwitchRow
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SymmetryKind
import com.isycat.ditto3d.core.SymmetryLinkMode
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.i18n.Ditto3dStrings

private const val MAX_RADIAL = 16.0
private const val ORIGIN_STEP = 0.05

/** The symmetry that the mode in use works with, and how to change it. [link] is null where only the scene's is used. */
private class SymmetryInUse(
    val settings: SymmetrySettings,
    val link: SymmetryLinkMode?,
    val setLink: (SymmetryLinkMode) -> Unit,
    val update: ((SymmetrySettings) -> SymmetrySettings) -> Unit,
)

private fun symmetryInUse(doc: Ditto3dDocument): SymmetryInUse {
    fun updateScene(change: (SymmetrySettings) -> SymmetrySettings) {
        doc.state = doc.state.copy(sceneSymmetry = change(doc.state.sceneSymmetry))
    }
    return when (doc.state.toolMode) {
        ModelToolMode.MeshEdit -> SymmetryInUse(doc.state.sceneSymmetry, link = null, setLink = {}, update = { updateScene(it) })
        ModelToolMode.Sculpt -> {
            val prefs = doc.state.brushPrefs
            SymmetryInUse(
                settings = prefs.effectiveSymmetry(doc.state.sceneSymmetry),
                link = prefs.symmetryLink,
                setLink = { mode -> doc.updateBrushPrefs { it.copy(symmetryLink = mode) } },
                update = { change ->
                    if (prefs.symmetryLink == SymmetryLinkMode.Linked) {
                        updateScene(change)
                    } else {
                        doc.updateBrushPrefs { it.copy(customSymmetry = change(it.customSymmetry)) }
                    }
                },
            )
        }
        ModelToolMode.Paint -> {
            val brush = doc.state.paintBrush
            SymmetryInUse(
                settings = brush.effectiveSymmetry(doc.state.sceneSymmetry),
                link = brush.symmetryLink,
                setLink = { mode -> doc.paint.updateBrush { it.copy(symmetryLink = mode) } },
                update = { change ->
                    if (brush.symmetryLink == SymmetryLinkMode.Linked) {
                        updateScene(change)
                    } else {
                        doc.paint.updateBrush { it.copy(customSymmetry = change(it.customSymmetry)) }
                    }
                },
            )
        }
    }
}

/** The panel of the symmetry, while the button under the orientation cube has it open. */
internal fun symmetryPanel(doc: Ditto3dDocument): PanelSpec? = if (doc.symmetryPanelOpen) {
    workspacePanel(PanelKey.Symmetry, Ditto3dStrings.brushSymmetry(), Ditto3dActionIcons.symmetry) {
        SymmetryRows(doc)
    }
} else {
    null
}

/**
 * Symmetry, the same in Sculpt, Paint and Edit: planes, or an axis with a count, with their origin and a preview.
 * Sculpt and Paint use the scene's, one of their own, or none.
 */
@Composable
internal fun ColumnScope.SymmetryRows(doc: Ditto3dDocument) {
    val symmetry = symmetryInUse(doc)
    fun update(change: (SymmetrySettings) -> SymmetrySettings) {
        symmetry.update(change)
        doc.requestFastRender()
    }
    if (symmetry.link != null) {
        val mode = Ditto3dStrings.symmetryMode()
        PropertyRow(mode) {
            SelectField(
                options = SymmetryLinkMode.entries.map { Option(it, it.localizedLabel()) },
                chosen = symmetry.link,
                onChoose = {
                    symmetry.setLink(it)
                    doc.requestFastRender()
                },
                name = mode,
                modifier = Modifier.weight(1f),
            )
        }
        if (symmetry.link == SymmetryLinkMode.Off) return
    }
    val settings = symmetry.settings
    PropertyRow("Type") {
        SegmentedChoice(
            choices = SymmetryKind.entries.map { Choice(it, it.label) },
            chosen = settings.kind,
            onChoose = { kind -> update { it.copy(kind = kind) } },
            modifier = Modifier.weight(1f),
            fill = true,
        )
    }
    if (settings.kind == SymmetryKind.Planar) PlanesRow(settings, { update(it) }) else RadialRows(settings, { update(it) })
    OriginRow(settings, { update(it) })
    SwitchRow(Ditto3dStrings.symmetryShowPlane(), settings.showPlane, { on -> update { it.copy(showPlane = on) } })
    Button(Ditto3dStrings.symmetryReset(), { update { it.reset() } })
}

private fun SymmetryLinkMode.localizedLabel(): String = when (this) {
    SymmetryLinkMode.Linked -> Ditto3dStrings.symmetryLinked()
    SymmetryLinkMode.Custom -> Ditto3dStrings.symmetryCustom()
    SymmetryLinkMode.Off -> Ditto3dStrings.symmetryOff()
}

@Composable
private fun PlanesRow(settings: SymmetrySettings, update: ((SymmetrySettings) -> SymmetrySettings) -> Unit) {
    val mirrored = mapOf(Axis.X to settings.mirrorX, Axis.Y to settings.mirrorY, Axis.Z to settings.mirrorZ)
    PropertyRow("Planes") {
        AxisToggles(
            on = mirrored.filterValues { it }.keys,
            onChange = { on -> update { it.copy(mirrorX = Axis.X in on, mirrorY = Axis.Y in on, mirrorZ = Axis.Z in on) } },
            modifier = Modifier.weight(1f),
            planes = true,
            fill = true,
        )
    }
}

@Composable
private fun RadialRows(settings: SymmetrySettings, update: ((SymmetrySettings) -> SymmetrySettings) -> Unit) {
    PropertyRow("Axis") {
        AxisChoice(
            chosen = Axis.entries[settings.radialAxis.coerceIn(0, Axis.entries.lastIndex)],
            onChoose = { axis -> update { it.copy(radialAxis = axis.ordinal) } },
            modifier = Modifier.weight(1f),
            fill = true,
        )
    }
    PropertyRow("Count") {
        fun set(count: Double) = update { it.copy(radialCount = count.toInt()) }
        NumberField(
            value = settings.radialCount.toDouble(),
            onSet = { set(it) },
            name = "Count",
            modifier = Modifier.weight(1f),
            onLive = { set(it) },
            limits = Limits(0.0, MAX_RADIAL),
            decimals = 0,
        )
    }
}

@Composable
private fun OriginRow(settings: SymmetrySettings, update: ((SymmetrySettings) -> SymmetrySettings) -> Unit) {
    fun part(value: Float, set: SymmetrySettings.(Float) -> SymmetrySettings): Part {
        val change = { next: Double -> update { it.set(next.toFloat()) } }
        return Part(value.toDouble(), change, change)
    }
    AxisField(
        name = Ditto3dStrings.symmetryOrigin(),
        x = part(settings.origin.x) { copy(origin = origin.copy(x = it)) },
        y = part(settings.origin.y) { copy(origin = origin.copy(y = it)) },
        z = part(settings.origin.z) { copy(origin = origin.copy(z = it)) },
        step = ORIGIN_STEP,
    )
}
