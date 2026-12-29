package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.LayerFilter
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SmartLayer
import com.isycat.ditto3d.core.painting.PaintingPixels
import com.isycat.ditto3d.core.strokes.EncodedSteps
import com.isycat.ditto3d.core.strokes.LayerStepBytes
import com.isycat.ditto3d.core.strokes.LayerSteps
import com.isycat.ditto3d.core.strokes.StepPicture
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BakeAoOcclusion
import com.isycat.ditto3d.kernel.BakeHighPolyParams
import com.isycat.ditto3d.kernel.BakeMapFlags
import com.isycat.ditto3d.kernel.BakeMatchMode
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.viewport.PbrTextureSet
import kotlinx.coroutines.launch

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

    /** Puts a layer directly above or below another one, in the group that the other one is in. */
    data class Place(val layerId: Int, val targetId: Int, val above: Boolean) : LayerEdit
    data class Duplicate(val layerId: Int) : Create
    data class FillMask(val layerId: Int, val white: Boolean) : LayerEdit
    data class InvertMask(val layerId: Int) : LayerEdit
    data class ClearMask(val layerId: Int) : LayerEdit

    /**
     * Gives several fills of one object, and the masks that read [maskMaterials], the current maps of their materials, so that
     * the stack is blended once for all of them.
     */
    data class RefreshFillMaps(val links: Map<Int, MaterialLink>, val maskMaterials: Set<String> = emptySet()) : LayerEdit
    data class ConfigureFill(val layerId: Int, val config: FillLayerConfig, val changeMaps: Boolean) : LayerEdit {
        val angleRad = (config.rotationDeg * kotlin.math.PI / 180.0).toFloat()
        val normalizedHeight = (config.height * 0.5f + 0.5f).coerceIn(0f, 1f)
        val emissiveR = config.emissiveR * config.emissiveStrength
        val emissiveG = config.emissiveG * config.emissiveStrength
        val emissiveB = config.emissiveB * config.emissiveStrength
    }
    data class SeamBlend(val pixels: Int) : LayerEdit

    /** How steep the bumps are that painted height makes. */
    data class HeightStrength(val strength: Float) : LayerEdit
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
        val strength = with(Ditto3dPreferencesPages.penPrefs) {
            // Painting on the mesh applies the pen's opacity to the colour's alpha, which 2D dabs do not have.
            val opacity = if (brush.paintOpacity || mask || eraser) 1f else opacityMultiplier(pen.pressure, pen.isStylus)
            (brush.strength * brush.flow * strengthMultiplier(pen.pressure, pen.isStylus) * opacity).coerceIn(0.04f, 1f)
        }
    }

    /** Replaces a list whose settings are dragged. With an [undoLabel] it starts an undo step, and without one it goes on with the last. */
    sealed interface Listed : LayerEdit {
        val undoLabel: String?

        /** This edit made to a list that [before] never reached, because this one replaced it while it waited. */
        fun after(before: Listed): Listed
    }

    /** [pictures] holds the pixels of the pictures that are new, by the names that the effects know them by. */
    data class MaskEffects(
        val layerId: Int,
        val effects: List<MaskEffect>,
        override val undoLabel: String? = null,
        val pictures: Map<String, FillMapPixels> = emptyMap(),
    ) : Listed {
        val usesBakedMaps = effects.any { it.enabled && it.usesBakedMaps }

        override fun after(before: Listed) = if (before !is MaskEffects) {
            this
        } else {
            copy(
                effects = effects.map { it.copy(source = before.effects.getOrNull(it.source)?.source ?: it.source) },
                undoLabel = before.undoLabel,
                pictures = before.pictures + pictures,
            )
        }
    }
    data class Filters(val layerId: Int, val filters: List<LayerFilter>, override val undoLabel: String? = null) : Listed {
        override fun after(before: Listed) = if (before !is Filters) {
            this
        } else {
            copy(
                filters = filters.map { it.copy(source = before.filters.getOrNull(it.source)?.source ?: it.source) },
                undoLabel = before.undoLabel,
            )
        }
    }

    /** Replaces a channel of a paint layer, or the mask of any layer. Both pictures have the same size and the row at v = 0 first. */
    class Pixels(val layerId: Int, val channel: PixelChannel, val pixels: PaintingPixels, val coverage: PaintingPixels?) : LayerEdit

    /**
     * Changes how a paint layer was painted, or the mask of any layer, and paints it again. [change] gets the steps as they are when
     * the edit has its turn, or none. [pictures] holds the pixels of each picture that is new in them.
     */
    class Steps(
        val layerId: Int,
        val ofMask: Boolean,
        override val undoLabel: String? = null,
        val pictures: Map<StepPicture.New, PaintingPixels> = emptyMap(),
        val change: (LayerSteps) -> LayerSteps,
    ) : Listed {
        override fun after(before: Listed) = if (before !is Steps) {
            this
        } else {
            Steps(layerId, ofMask, before.undoLabel, before.pictures + pictures) { change(before.change(it)) }
        }

        /** The new steps for a layer whose steps are [now] in the kernel's bytes, which are empty without any. */
        fun encode(now: ByteArray): EncodedSteps =
            LayerStepBytes.encode(change(if (now.isEmpty()) LayerSteps(emptyList()) else LayerStepBytes.decode(now)))

        fun pixelsOf(picture: StepPicture.New): PaintingPixels =
            checkNotNull(pictures[picture] ?: picture.picture as? PaintingPixels) { "The picture is not loaded" }
    }

    /** Gives a fill pictures of its own in place of a material. */
    class FillPixels(val layerId: Int, val maps: FillMapPixels) : LayerEdit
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

    /** Bakes the maps of a mesh. Without [force], only those that are missing, from the mesh itself. */
    data class Bake(
        val force: Boolean = true,
        val highPolyMeshId: Long = 0L,
        val cageExtrusion: Float = BakeHighPolyParams.AUTOMATIC_CAGE,
        val aoRays: Int = BakeHighPolyParams.DEFAULT_AO_RAYS,
        val seamDilationPx: Int = BakeHighPolyParams.DEFAULT_SEAM_DILATION_PX,
        val mapMask: Int = BakeMapFlags.ALL,
        val highPolyMeshIds: List<Long> = emptyList(),
        val occluderMeshIds: List<Long> = emptyList(),
        val matchMode: BakeMatchMode = BakeMatchMode.ALL,
        val aoOcclusion: BakeAoOcclusion = BakeAoOcclusion.ALWAYS,
        val cageMeshId: Long = 0L,
    ) : LayerEdit
    data class Smart(val layers: List<SmartLayer>, val group: String? = null, val active: Int = layers.lastIndex) : Create

    /** Goes to a position in the undo history of the layers. */
    data class Seek(val position: Long) : LayerEdit

    /** Takes back the open stroke, and leaves the undo and redo history alone. */
    data object CancelStroke : LayerEdit
}

/** A channel as the kernel's `dm_mat_stack_set_layer_pixels` numbers it. Only custom ones have a [name]. */
internal class PixelChannel(val code: Int, val isSrgb: Boolean = false, val name: String? = null) {
    companion object {
        const val CUSTOM = 8
        val MASK = PixelChannel(code = 9)
    }
}

internal data class LayerEditResult(
    val id: Int?,
    val layers: List<MaterialLayerItem>,
    val textures: PbrTextureSet,
    val heightStrength: Float,
    /** False when [textures] are the small live copy, so that the full ones still have to follow. */
    val settled: Boolean = true,
)

internal fun ScenePaintLayers.editLayer(set: PaintSet, edit: LayerEdit, label: String = "") {
    when (edit) {
        is LayerEdit.Fill -> materials.keep(edit.config.materialLink)
        is LayerEdit.ConfigureFill -> materials.keep(edit.config.materialLink)
        else -> Unit
    }
    val scope = EditScope.paint(set)
    if (label.isEmpty()) {
        doc.context.scope.launch {
            doc.history.unrecorded {
                hiddenPaint.finish { it == set }
                runEdit(set, edit)
            }
        }
    } else {
        doc.history.edit(label, scope) {
            runEdit(set, edit)
            scope.layersChanged = edit !is LayerEdit.Dabs2d
            doc.announce(label)
        }
    }
}

/** Makes an edit and shows its result before it returns. */
internal suspend fun ScenePaintLayers.runEdit(set: PaintSet, edit: LayerEdit) {
    val result = executeEdit(set, edit)
    val id = result.id
    when (edit) {
        is LayerEdit.Fill -> if (id != null) fills.change { it + ((set to id) to edit.config) }
        is LayerEdit.Duplicate -> if (id != null) fills.change { it + it.copied(set, edit.layerId, id, result.layers) }
        is LayerEdit.ConfigureFill -> fills.change { it + ((set to edit.layerId) to edit.config) }
        is LayerEdit.Remove -> fills.change { it - (set to edit.layerId) }
        else -> Unit
    }
    if (doc.activePaintSet == set) {
        doc.materialLayers = result.layers
        doc.heightStrength = result.heightStrength
        if (id != null) doc.activePaintLayerId = id
        if (result.layers.none { it.id == doc.activePaintLayerId }) doc.activePaintLayerId = result.layers.lastOrNull()?.id
    }
    attachTexture(set, result.textures)
    fillDetail.refresh()
    if (doc.state.macroMode == MacroMode.Uv) doc.refreshUvPreview()
}

/** What the fills in [copy] are set to, which holds copies of the layers in [original] in the same order. */
private fun Map<Pair<PaintSet, Int>, FillLayerConfig>.copied(
    set: PaintSet,
    original: Int,
    copy: Int,
    layers: List<MaterialLayerItem>,
): Map<Pair<PaintSet, Int>, FillLayerConfig> = layers.withInside(original).zip(layers.withInside(copy)).mapNotNull { (from, to) ->
    this[set to from.id]?.let { (set to to.id) to it }
}.toMap()

internal fun ScenePaintLayers.editActive(edit: LayerEdit, label: String = "") {
    doc.activePaintSet?.let { editLayer(it, edit, label) }
}

internal fun ScenePaintLayers.setPaintLayerChannel(layerId: Int, channelId: Int, enabled: Boolean) =
    editActive(LayerEdit.ChannelOverride(layerId, channelId, enabled), Ditto3dStrings.paintLayerChannels())

internal fun ScenePaintLayers.addFillLayer() {
    val brush = doc.state.paintBrush
    val config = FillLayerConfig(
        materialPresetName = brush.materialPresetName,
        materialId = brush.materialId,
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

internal fun ScenePaintLayers.renameLayer(layerId: Int, name: String) =
    editActive(LayerEdit.Name(layerId, name, anchor = false), Ditto3dStrings.actionRename())

internal fun ScenePaintLayers.removeLayer(layerId: Int) =
    editActive(LayerEdit.Remove(layerId), stripMnemonic(Ditto3dStrings.actionDelete()))

internal suspend fun ScenePaintLayers.ensureLayers(set: PaintSet) {
    if (hasLayers(set)) return
    readLayers(set)
    sendBrushAlpha(set)
}
