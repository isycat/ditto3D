package com.isycat.ditto3d.editor

import androidx.compose.runtime.Composable
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.Limits
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PairField
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.Part
import com.isycat.compose.ditto.Tooltip
import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.FillProjectionKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import toolkit.ui.Icons

/** What the chosen fill layer is filled with, in the place of the brush. */
internal fun fillLayerPanel(doc: Ditto3dDocument, layerId: Int): PanelSpec = workspacePanel(
    key = PanelKey.PaintBrush,
    title = Ditto3dStrings.paintFillProperties(),
    actions = {
        val link = doc.paint.fillConfigFor(layerId).materialLink
        if (link?.let(doc.paint.materials::find) != null) {
            IconButton(
                Icons.Duplicate,
                Ditto3dStrings.paintMaterialIndependentTip(),
                { doc.paint.makeFillMaterialIndependent(layerId) },
            )
        }
        MaterialActions(doc, link)
    },
) { FillLayerRows(doc, layerId) }

@Composable
private fun FillLayerRows(doc: Ditto3dDocument, layerId: Int) {
    val fill = doc.paint.fillConfigFor(layerId)

    // A field says once more what it has already shown while it changed, which is no step to undo of its own.
    fun change(edit: FillLayerConfig.() -> FillLayerConfig) {
        val now = doc.paint.fillConfigFor(layerId)
        if (now.edit() != now) doc.paint.updateFillLayer(layerId) { it.edit() }
    }
    MaterialRow(doc, fill.materialLink, shownColor(fill.baseR, fill.baseG, fill.baseB)) { doc.paint.setFillMaterial(layerId, it) }
    val substance = fill.materialLink?.let(doc.paint.materials::find)?.substance
    val set = doc.activePaintSet
    if (substance != null && set != null) SubstanceRows(doc, SubstancePlace.Fill(set, layerId), substance)
    SelectRow(
        Ditto3dStrings.paintProjection(),
        FillProjectionKind.entries.map { Option(it, it.label()) },
        fill.projection,
        { change { copy(projection = it) } },
        Ditto3dStrings.paintProjectionTip(),
    )
    AmountRow(Ditto3dStrings.paintTiling(), Ditto3dStrings.paintTilingTip(), fill.tiling, MIN_TILING..MAX_TILING, Shown.plain()) {
        change { copy(tiling = it) }
    }
    OffsetRow(fill, { change(it) })
    AmountRow(Ditto3dStrings.paintUvRotation(), Ditto3dStrings.paintRotationTip(), fill.rotationDeg, -180.0..180.0, Shown.Degrees) {
        change { copy(rotationDeg = it) }
    }
    if (fill.projection == FillProjectionKind.Triplanar) {
        AmountRow(
            Ditto3dStrings.paintTriplanarBlend(),
            Ditto3dStrings.paintTriplanarTip(),
            fill.triplanarHardness,
            0.5..16.0,
            Shown.plain(decimals = 1),
        ) { change { copy(triplanarHardness = it) } }
    }
    ShareRow(Ditto3dStrings.paintEdgeBlend(), Ditto3dStrings.paintEdgeTip(), fill.tileEdgeBlend, 0.0..0.45) {
        change { copy(tileEdgeBlend = it) }
    }
    if (fill.materialPresetName == null) {
        ColorRow(Ditto3dStrings.channelBaseColor(), Ditto3dStrings.paintBaseTip(), fill.baseR, fill.baseG, fill.baseB) { r, g, b ->
            change { copy(baseR = r, baseG = g, baseB = b) }
        }
        ShareRow(Ditto3dStrings.channelRoughness(), Ditto3dStrings.paintRoughnessTip(), fill.roughness, 0.02..1.0) {
            change { copy(roughness = it) }
        }
        ShareRow(Ditto3dStrings.channelMetallic(), Ditto3dStrings.paintMetallicTip(), fill.metallic) { change { copy(metallic = it) } }
        ShareRow(Ditto3dStrings.channelHeight(), Ditto3dStrings.paintHeightTip(), fill.height, -1.0..1.0) { change { copy(height = it) } }
        ShareRow(Ditto3dStrings.paintOpacity(), Ditto3dStrings.paintFillOpacityTip(), fill.opacity) { change { copy(opacity = it) } }
    }
    ColorRow(
        Ditto3dStrings.channelEmissive(),
        Ditto3dStrings.paintEmissionTip(),
        fill.emissiveR,
        fill.emissiveG,
        fill.emissiveB,
    ) { r, g, b ->
        change { copy(emissiveR = r, emissiveG = g, emissiveB = b) }
    }
    AmountRow(Ditto3dStrings.paintGlow(), Ditto3dStrings.paintGlowTip(), fill.emissiveStrength, 0.0..MAX_GLOW, Shown.plain()) {
        change { copy(emissiveStrength = it) }
    }
    for (channel in doc.state.projectSettings.customChannels()) {
        ShareRow(channel.name, Ditto3dStrings.paintFillCustomTip(), fill.customValues[channel.name] ?: channel.defaultValue) {
            change { copy(customValues = customValues + (channel.name to it)) }
        }
    }
}

@Composable
private fun OffsetRow(fill: FillLayerConfig, change: (FillLayerConfig.() -> FillLayerConfig) -> Unit) {
    val shown = Shown.Percent
    fun part(value: Float, set: FillLayerConfig.(Float) -> FillLayerConfig): Part {
        val told = { next: Double -> change { set((next / shown.scale).toFloat()) } }
        return Part(value * shown.scale, told, told, limits = Limits(-shown.scale, shown.scale))
    }
    Tooltip(Ditto3dStrings.paintOffsetTip()) {
        PairField(
            Ditto3dStrings.paintOffset(),
            "U" to "V",
            part(fill.offsetU) { copy(offsetU = it) },
            part(fill.offsetV) { copy(offsetV = it) },
            unit = shown.measure,
            decimals = shown.decimals,
        )
    }
}

internal fun FillProjectionKind.label(): String = when (this) {
    FillProjectionKind.Uv -> Ditto3dStrings.paintProjectionUv()
    FillProjectionKind.Triplanar -> Ditto3dStrings.paintProjectionTriplanar()
    FillProjectionKind.Planar -> Ditto3dStrings.paintProjectionPlanar()
    FillProjectionKind.Cylindrical -> Ditto3dStrings.paintProjectionCylindrical()
    FillProjectionKind.Spherical -> Ditto3dStrings.paintProjectionSpherical()
}
