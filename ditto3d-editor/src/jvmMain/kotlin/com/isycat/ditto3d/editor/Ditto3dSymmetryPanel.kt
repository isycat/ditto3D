package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.SymmetryLinkMode
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.ChannelChipItem
import com.isycat.ditto3d.viewport.ChannelToggleChips
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.DittoNumberField
import com.isycat.ditto3d.viewport.DittoSliderField
import toolkit.ui.Button
import toolkit.ui.Checkbox
import toolkit.ui.FieldRow
import toolkit.ui.Icons
import toolkit.ui.LocalColors

private val RADIAL_AXES = listOf("X", "Y", "Z")
private const val MIN_RADIAL = 1.0
private const val MAX_RADIAL = 16.0
private const val ORIGIN_STEP = 0.05

/**
 * Unified, configurable, resettable 3D Symmetry inspector shared identically across Sculpt, Paint,
 * and Edit modes:
 * - Sculpt & Paint can **Link to Scene Symmetry**, use a **Custom** separate plane/axes, or turn **Off**
 * - Multi-axis X / Y / Z mirroring, Radial count (`1..16`) + axis, Origin offset, Plane preview, and Reset
 */
@Composable
internal fun SymmetryInspectorSection(
    doc: Ditto3dDocument,
    linkMode: SymmetryLinkMode? = null,
    onChangeLinkMode: ((SymmetryLinkMode) -> Unit)? = null,
    activeSettings: SymmetrySettings,
    onUpdateSettings: ((SymmetrySettings) -> SymmetrySettings) -> Unit,
) {
    val colors = LocalColors.current
    val editable = linkMode != SymmetryLinkMode.Off

    InspectorSection(title = Ditto3dStrings.brushSymmetry(), icon = Icons.Orbit) {
        if (linkMode != null && onChangeLinkMode != null) {
            FieldRow(Ditto3dStrings.symmetryMode()) {
                DittoDropdown(
                    selected = linkMode,
                    options = SymmetryLinkMode.entries,
                    label = { mode ->
                        when (mode) {
                            SymmetryLinkMode.Linked -> Ditto3dStrings.symmetryLinked()
                            SymmetryLinkMode.Custom -> Ditto3dStrings.symmetryCustom()
                            SymmetryLinkMode.Off -> Ditto3dStrings.symmetryOff()
                        }
                    },
                    onSelect = { mode ->
                        onChangeLinkMode(mode)
                        doc.requestFastRender()
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        if (editable) {
            FieldRow(Ditto3dStrings.symmetryAxes()) {
                ChannelToggleChips(
                    items = listOf(
                        ChannelChipItem("X", activeSettings.mirrorX, colors.axisX) {
                            onUpdateSettings { it.copy(mirrorX = !it.mirrorX) }
                            doc.requestFastRender()
                        },
                        ChannelChipItem("Y", activeSettings.mirrorY, colors.axisY) {
                            onUpdateSettings { it.copy(mirrorY = !it.mirrorY) }
                            doc.requestFastRender()
                        },
                        ChannelChipItem("Z", activeSettings.mirrorZ, colors.axisZ) {
                            onUpdateSettings { it.copy(mirrorZ = !it.mirrorZ) }
                            doc.requestFastRender()
                        },
                    ),
                    modifier = Modifier.weight(1f),
                )
            }
            FieldRow(Ditto3dStrings.symmetryRadial()) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DittoSliderField(
                        value = activeSettings.radialCount.toFloat(),
                        range = MIN_RADIAL.toFloat()..MAX_RADIAL.toFloat(),
                        onChange = { v ->
                            val count = v.toInt().coerceIn(MIN_RADIAL.toInt(), MAX_RADIAL.toInt())
                            onUpdateSettings { it.copy(radialCount = count) }
                            doc.requestFastRender()
                        },
                        decimals = 0,
                        modifier = Modifier.weight(1f),
                    )
                    DittoDropdown(
                        selected = activeSettings.radialAxis.coerceIn(0, RADIAL_AXES.lastIndex),
                        options = RADIAL_AXES.indices.toList(),
                        label = { RADIAL_AXES[it] },
                        onSelect = { axis ->
                            onUpdateSettings { it.copy(radialAxis = axis) }
                            doc.requestFastRender()
                        },
                        modifier = Modifier.weight(0.55f),
                    )
                }
            }
            FieldRow(Ditto3dStrings.symmetryOrigin()) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DittoNumberField(
                        value = activeSettings.origin.x,
                        onChange = { v ->
                            onUpdateSettings { it.copy(origin = Vec3(v, it.origin.y, it.origin.z)) }
                            doc.requestFastRender()
                        },
                        step = ORIGIN_STEP.toFloat(),
                        accent = colors.axisX,
                        modifier = Modifier.weight(1f),
                    )
                    DittoNumberField(
                        value = activeSettings.origin.y,
                        onChange = { v ->
                            onUpdateSettings { it.copy(origin = Vec3(it.origin.x, v, it.origin.z)) }
                            doc.requestFastRender()
                        },
                        step = ORIGIN_STEP.toFloat(),
                        accent = colors.axisY,
                        modifier = Modifier.weight(1f),
                    )
                    DittoNumberField(
                        value = activeSettings.origin.z,
                        onChange = { v ->
                            onUpdateSettings { it.copy(origin = Vec3(it.origin.x, it.origin.y, v)) }
                            doc.requestFastRender()
                        },
                        step = ORIGIN_STEP.toFloat(),
                        accent = colors.axisZ,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            FieldRow(Ditto3dStrings.symmetryShowPlane()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(activeSettings.showPlane, onChange = { on ->
                        onUpdateSettings { it.copy(showPlane = on) }
                        doc.requestFastRender()
                    })
                    Button(Ditto3dStrings.symmetryReset()) {
                        onUpdateSettings { it.reset() }
                        doc.requestFastRender()
                    }
                }
            }
        }
    }
}
