package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SmartMaterialPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.BakeMapFlags
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.viewport.PbrTextureSet
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit

internal sealed interface LayerEdit {
    sealed interface Create : LayerEdit
    data class Fill(val config: FillLayerConfig) : Create
    data object Paint : Create
    data class AddGroup(val name: String, val passThrough: Boolean = true) : Create
    data class ImportMaterialX(val xml: String) : Create
    data class Props(val layer: MaterialLayerItem) : LayerEdit
    data class Remove(val layerId: Int) : LayerEdit
    data class Move(val from: Int, val to: Int) : LayerEdit
    data class MoveToGroup(val layerId: Int, val groupId: Int) : LayerEdit
    data class Duplicate(val layerId: Int) : Create
    data class FillMask(val layerId: Int, val white: Boolean) : LayerEdit
    data class InvertMask(val layerId: Int) : LayerEdit
    data class ClearMask(val layerId: Int) : LayerEdit
    data class ConfigureFill(val layerId: Int, val config: FillLayerConfig, val changeMaps: Boolean) : LayerEdit {
        val angleRad = (config.rotationDeg * kotlin.math.PI / 180.0).toFloat()
        val normalizedHeight = (config.height * 0.5f + 0.5f).coerceIn(0f, 1f)
        val emissiveR = config.emissiveR * config.emissiveStrength
        val emissiveG = config.emissiveG * config.emissiveStrength
        val emissiveB = config.emissiveB * config.emissiveStrength
    }
    data class SeamBlend(val pixels: Int) : LayerEdit
    data class ActiveFaceGroup(val id: Int?) : LayerEdit
    data class FaceGroupMask(val layerId: Int, val group: Int, val featherPx: Float) : LayerEdit
    data class Dabs2d(
        val points: List<Pair<Float, Float>>,
        val radius: Float,
        val brush: PaintBrushState,
        val selected: Int?,
        val pen: PaintPen = PaintPen(1f, false, false),
    ) : LayerEdit {
        val falloff = FalloffCurve.entries.getOrElse(brush.falloffOrdinal) { FalloffCurve.Smooth }
        val mask = brush.tool == PaintToolKind.MaskPaint
        val eraser = brush.tool == PaintToolKind.Eraser ||
            (pen.isEraser && Ditto3dPreferencesPages.penPrefs.autoSwitchEraser)
        val emissive = if (brush.paintEmissive) brush.emissiveStrength else 0f
        val height = (brush.height * 0.5f + 0.5f).coerceIn(0f, 1f)
        val strength = (brush.strength * brush.flow * Ditto3dPreferencesPages.penPrefs.strengthMultiplier(pen.pressure, pen.isStylus))
            .coerceIn(0.04f, 1f)
    }
    data class Effect(val layerId: Int, val mask: PaintMask) : LayerEdit
    data class Filter(val layerId: Int, val kind: Int, val a: Float = 0f, val b: Float = 0f, val c: Float = 0f) : LayerEdit
    data class Name(val layerId: Int, val text: String, val anchor: Boolean) : LayerEdit
    data class ChannelOverride(
        val layerId: Int,
        val channelId: Int,
        val enabled: Boolean,
        val blendMode: Int = 0,
        val opacity: Float = 1f,
    ) : LayerEdit
    data class AnchorMaskRef(val layerId: Int, val anchorName: String, val channelCode: Int, val invert: Boolean = false) : LayerEdit
    data class ColorFormat(val colorDepth: Int, val colorSpace: Int, val hdrUnclamped: Boolean) : LayerEdit
    data class ResizeUdim(val tileResolution: Int, val cols: Int, val rows: Int) : LayerEdit
    data class CustomChannel(val name: String) : LayerEdit
    data class Bake(
        val force: Boolean = true,
        val highPolyMeshId: Long = 0L,
        val cageExtrusion: Float = BakeHighPolyParams.DEFAULT_CAGE_EXTRUSION,
        val aoRays: Int = BakeHighPolyParams.DEFAULT_AO_RAYS,
        val seamDilationPx: Int = BakeHighPolyParams.DEFAULT_SEAM_DILATION_PX,
        val mapMask: Int = BakeMapFlags.ALL,
        val flipGreen: Boolean = false,
    ) : LayerEdit
    data class Smart(val preset: SmartMaterialPreset) : Create
    data object Undo : LayerEdit
    data object Redo : LayerEdit
}

internal data class LayerEditResult(val id: Int?, val layers: List<MaterialLayerItem>, val textures: PbrTextureSet)

internal fun ScenePaintLayers.editLayer(meshId: Long, edit: LayerEdit, label: String = "") {
    doc.context.scope.launch {
        val result = executeEdit(meshId, edit, saveUndo = label.isNotEmpty())
        val id = result.id
        when (edit) {
            is LayerEdit.Fill -> if (id != null) fillConfigs[meshId to id] = edit.config
            is LayerEdit.Duplicate -> if (id != null) fillConfigs[meshId to edit.layerId]?.let { fillConfigs[meshId to id] = it }
            is LayerEdit.Remove -> fillConfigs.remove(meshId to edit.layerId)
            else -> Unit
        }
        if (doc.state.activeObjectId == meshId) {
            doc.materialLayers = result.layers
            if (id != null) doc.activePaintLayerId = id
            if (result.layers.none { it.id == doc.activePaintLayerId }) doc.activePaintLayerId = result.layers.lastOrNull()?.id
        }
        attachTexture(meshId, result.textures)
        if (label.isNotEmpty()) {
            recordPaintEdit(meshId, label)
            doc.announce(label)
        }
        if (doc.state.macroMode == MacroMode.Uv) doc.refreshUvPreview()
    }
}

internal fun ScenePaintLayers.editActive(edit: LayerEdit, label: String = "") {
    doc.state.activeObjectId?.let { editLayer(it, edit, label) }
}

internal fun ScenePaintLayers.setPaintLayerChannel(layerId: Int, channelId: Int, enabled: Boolean) =
    editActive(LayerEdit.ChannelOverride(layerId, channelId, enabled))

internal fun ScenePaintLayers.addFillLayer() {
    val brush = doc.state.paintBrush
    val config = FillLayerConfig(
        materialPresetName = brush.materialPresetName,
        baseR = brush.baseR,
        baseG = brush.baseG,
        baseB = brush.baseB,
        metallic = brush.metallic,
        roughness = brush.roughness,
        height = brush.height,
        opacity = brush.opacity,
        emissiveR = if (brush.paintEmissive) brush.emissiveR else 0f,
        emissiveG = if (brush.paintEmissive) brush.emissiveG else 0f,
        emissiveB = if (brush.paintEmissive) brush.emissiveB else 0f,
        emissiveStrength = if (brush.paintEmissive) brush.emissiveStrength else 0f,
    )
    editActive(LayerEdit.Fill(config), Ditto3dStrings.paintAddFill())
}

internal fun ScenePaintLayers.addPaintLayer() = editActive(LayerEdit.Paint, Ditto3dStrings.paintAddPaint())
internal fun ScenePaintLayers.duplicateActiveLayer(layerId: Int) =
    editActive(LayerEdit.Duplicate(layerId), Ditto3dStrings.paintLayerDuplicate())
internal fun ScenePaintLayers.moveLayer(fromIdx: Int, toIdx: Int) = editActive(LayerEdit.Move(fromIdx, toIdx))
internal fun ScenePaintLayers.removeLayer(layerId: Int) = editActive(LayerEdit.Remove(layerId), Ditto3dStrings.actionDelete())

internal fun ScenePaintLayers.recordPaintEdit(meshId: Long, label: String) {
    doc.undo.record(object : Edit {
        override val name: String = label
        override fun apply() = editLayer(meshId, LayerEdit.Redo)
        override fun revert() = editLayer(meshId, LayerEdit.Undo)
    })
}
