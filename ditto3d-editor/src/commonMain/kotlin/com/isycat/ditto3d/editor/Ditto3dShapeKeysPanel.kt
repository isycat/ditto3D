package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.ShapeKeyInfo
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.launch
import toolkit.ui.Button
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType

private val SHAPEKEY_NAME_WIDTH = 72.dp

@Composable
internal fun ObjectShapeKeysSection(doc: SceneEditorDocument, meshId: Long) {
    val colors = LocalColors.current
    LaunchedEffect(meshId) {
        doc.activeShapeKeys = doc.primitives.shapeKeys.list(meshId)
    }
    val keys = doc.activeShapeKeys

    InspectorSection(title = Ditto3dStrings.shapekeysSection(), icon = Icons.Smooth, defaultCollapsed = true) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(Ditto3dStrings.shapekeysCaptureBasis(), modifier = Modifier.weight(1f)) {
                doc.context.scope.launch {
                    doc.primitives.shapeKeys.captureBasis(meshId)
                    doc.activeShapeKeys = doc.primitives.shapeKeys.list(meshId)
                    doc.announce(Ditto3dStrings.shapekeysCaptureBasis())
                }
            }
            Button(Ditto3dStrings.shapekeysAddKey(), modifier = Modifier.weight(1f)) {
                val nextName = "Key ${keys.size + 1}"
                doc.context.scope.launch {
                    doc.primitives.shapeKeys.addFromCurrent(meshId, nextName)
                    doc.activeShapeKeys = doc.primitives.shapeKeys.list(meshId)
                    doc.announce(nextName)
                }
            }
        }
        if (keys.isEmpty()) {
            Label(Ditto3dStrings.shapekeysEmptyHint(), style = LocalType.current.small, color = colors.textMuted)
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                for (key in keys) {
                    ShapeKeyRow(doc, meshId, key)
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Button(Ditto3dStrings.shapekeysBakeMix(), modifier = Modifier.weight(1f)) {
                    val mixName = "Mix ${keys.size + 1}"
                    doc.context.scope.launch {
                        doc.primitives.shapeKeys.bakeMix(meshId, mixName)
                        doc.activeShapeKeys = doc.primitives.shapeKeys.list(meshId)
                        doc.announce(mixName)
                    }
                }
                Button(Ditto3dStrings.shapekeysResetBasis(), modifier = Modifier.weight(1f)) {
                    doc.context.scope.launch {
                        doc.primitives.shapeKeys.resetToBasis(meshId)
                        doc.refreshGeometryAfterEdit(meshId)
                        doc.announce(Ditto3dStrings.shapekeysResetBasis())
                    }
                }
            }
        }
    }
}

@Composable
private fun ShapeKeyRow(doc: SceneEditorDocument, meshId: Long, key: ShapeKeyInfo) {
    val colors = LocalColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        IconButton(
            icon = if (key.muted) Icons.EyeOff else Icons.Eye,
            tooltip = Ditto3dStrings.shapekeysMuteTip(),
            tint = if (key.muted) colors.textDisabled else colors.textSecondary,
            size = 20.dp,
            iconSize = 12.dp,
        ) {
            val nextMuted = !key.muted
            doc.activeShapeKeys = doc.activeShapeKeys.map { if (it.index == key.index) it.copy(muted = nextMuted) else it }
            doc.context.scope.launch {
                doc.primitives.shapeKeys.setMuted(meshId, key.index, nextMuted)
                doc.refreshGeometryAfterEdit(meshId)
            }
        }
        Label(
            key.name,
            style = LocalType.current.small,
            color = if (key.muted) colors.textMuted else colors.text,
            modifier = Modifier.width(SHAPEKEY_NAME_WIDTH),
        )
        DpiPercentSlider(
            value = key.weight,
            onChange = { w ->
                doc.activeShapeKeys = doc.activeShapeKeys.map { if (it.index == key.index) it.copy(weight = w) else it }
                doc.context.scope.launch {
                    doc.primitives.shapeKeys.setWeight(meshId, key.index, w)
                    doc.refreshGeometryAfterEdit(meshId)
                }
            },
            modifier = Modifier.weight(1f),
        )
        IconButton(
            icon = Icons.Close,
            tooltip = Ditto3dStrings.shapekeysRemoveTip(),
            size = 20.dp,
            iconSize = 10.dp,
        ) {
            doc.context.scope.launch {
                doc.primitives.shapeKeys.remove(meshId, key.index)
                doc.activeShapeKeys = doc.primitives.shapeKeys.list(meshId)
                doc.refreshGeometryAfterEdit(meshId)
            }
        }
    }
}
