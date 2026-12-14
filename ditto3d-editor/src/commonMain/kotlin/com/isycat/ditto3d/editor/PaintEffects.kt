package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.SmartMaterialPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings

internal sealed interface PaintMask {
    data class Curvature(val balance: Float, val contrast: Float) : PaintMask
    data class Occlusion(val balance: Float, val contrast: Float) : PaintMask
    data class Normal(val dx: Float, val dy: Float, val dz: Float, val balance: Float, val contrast: Float) : PaintMask
    data class Position(val axis: Int, val minVal: Float, val maxVal: Float, val invert: Boolean) : PaintMask
    data class Noise(val scale: Float, val balance: Float, val contrast: Float, val seed: Int) : PaintMask
}

internal class SmartFill(val name: String, val config: FillLayerConfig, val masks: MutableList<PaintMask> = mutableListOf())

internal class SmartMatTarget {
    val layers = mutableListOf<SmartFill>()
    var active = 0

    fun addFill(name: String, cfg: FillLayerConfig): Int {
        layers += SmartFill(name, cfg)
        return layers.lastIndex
    }

    fun twoLayer(base: Pair<String, FillLayerConfig>, top: Pair<String, FillLayerConfig>, applyMask: (Int) -> Unit) {
        addFill(base.first, base.second)
        active = addFill(top.first, top.second)
        applyMask(active)
    }

    fun curvature(layer: Int, balance: Float, contrast: Float) {
        layers[layer].masks += PaintMask.Curvature(balance, contrast)
    }
    fun ao(layer: Int, balance: Float, contrast: Float) {
        layers[layer].masks += PaintMask.Occlusion(balance, contrast)
    }
    fun normal(layer: Int, mask: PaintMask.Normal) {
        layers[layer].masks += mask
    }
    fun position(layer: Int, axis: Int, minVal: Float, maxVal: Float, invert: Boolean) {
        layers[layer].masks +=
            PaintMask.Position(axis, minVal, maxVal, invert)
    }
    fun noise(layer: Int, scale: Float, balance: Float, contrast: Float, seed: Int) {
        layers[layer].masks +=
            PaintMask.Noise(scale, balance, contrast, seed)
    }
}

internal fun smartFillLayers(preset: SmartMaterialPreset): SmartMatTarget = SmartMatTarget().also { buildSmartMaterialLayers(it, preset) }

internal inline fun ScenePaintLayers.applySmart(meshId: Long, preset: SmartMaterialPreset, apply: (LayerEdit) -> Int?): Int {
    val target = smartFillLayers(preset)
    apply(LayerEdit.Bake())
    val ids = target.layers.map { layer ->
        val id = checkNotNull(apply(LayerEdit.Fill(layer.config)))
        fillConfigs[meshId to id] = layer.config
        apply(LayerEdit.Name(id, layer.name, anchor = false))
        for (mask in layer.masks) apply(LayerEdit.Effect(id, mask))
        id
    }
    return ids[target.active]
}

private fun buildSmartMaterialLayers(target: SmartMatTarget, preset: SmartMaterialPreset) {
    when (preset) {
        SmartMaterialPreset.PaintedMetalEdgeWear -> buildPaintedMetalEdgeWear(target)
        SmartMaterialPreset.WeatheredRust -> buildWeatheredRust(target)
        SmartMaterialPreset.WornLeather -> target.twoLayer(
            Ditto3dStrings.paintHide() to FillLayerConfig(baseR = 0.28f, baseG = 0.16f, baseB = 0.09f, metallic = 0f, roughness = 0.62f),
            Ditto3dStrings.paintWornEdges() to
                FillLayerConfig(baseR = 0.46f, baseG = 0.31f, baseB = 0.18f, metallic = 0f, roughness = 0.78f),
        ) { target.curvature(it, balance = 0.52f, contrast = 0.68f) }
        SmartMaterialPreset.MossyStone -> target.twoLayer(
            Ditto3dStrings.paintGranite() to FillLayerConfig(baseR = 0.44f, baseG = 0.43f, baseB = 0.42f, metallic = 0f, roughness = 0.85f),
            Ditto3dStrings.paintMoss() to FillLayerConfig(baseR = 0.19f, baseG = 0.34f, baseB = 0.14f, metallic = 0f, roughness = 0.90f),
        ) { target.normal(it, PaintMask.Normal(dx = 0f, dy = 1f, dz = 0f, balance = 0.56f, contrast = 0.70f)) }
        SmartMaterialPreset.MuddySteel -> target.twoLayer(
            Ditto3dStrings.paintHull() to FillLayerConfig(baseR = 0.56f, baseG = 0.58f, baseB = 0.62f, metallic = 0.85f, roughness = 0.36f),
            Ditto3dStrings.paintMud() to FillLayerConfig(baseR = 0.25f, baseG = 0.19f, baseB = 0.13f, metallic = 0f, roughness = 0.92f),
        ) { target.position(it, axis = 1, minVal = 0f, maxVal = 0.48f, invert = true) }
        SmartMaterialPreset.ScratchedChrome -> target.twoLayer(
            Ditto3dStrings.paintChrome() to FillLayerConfig(
                baseR = 0.88f,
                baseG = 0.90f,
                baseB = 0.93f,
                metallic = 1.0f,
                roughness = 0.08f,
            ),
            Ditto3dStrings.paintScuffs() to
                FillLayerConfig(baseR = 0.62f, baseG = 0.63f, baseB = 0.66f, metallic = 0.85f, roughness = 0.52f),
        ) { target.curvature(it, balance = 0.45f, contrast = 0.80f) }
    }
}

private fun buildPaintedMetalEdgeWear(target: SmartMatTarget) {
    target.addFill(
        Ditto3dStrings.paintSteel(),
        FillLayerConfig(baseR = 0.72f, baseG = 0.74f, baseB = 0.78f, metallic = 0.95f, roughness = 0.28f),
    )
    val coat =
        target.addFill(
            Ditto3dStrings.paintEnamel(),
            FillLayerConfig(baseR = 0.14f, baseG = 0.34f, baseB = 0.56f, metallic = 0.08f, roughness = 0.42f),
        )
    target.curvature(coat, balance = 0.48f, contrast = 0.76f)
    val dirt =
        target.addFill(
            Ditto3dStrings.paintGrime(),
            FillLayerConfig(baseR = 0.16f, baseG = 0.14f, baseB = 0.11f, metallic = 0f, roughness = 0.88f),
        )
    target.ao(dirt, balance = 0.52f, contrast = 0.72f)
    target.active = coat
}

private fun buildWeatheredRust(target: SmartMatTarget) {
    target.addFill(
        Ditto3dStrings.paintIron(),
        FillLayerConfig(baseR = 0.36f, baseG = 0.37f, baseB = 0.40f, metallic = 0.90f, roughness = 0.45f),
    )
    val rust =
        target.addFill(
            Ditto3dStrings.paintRust(),
            FillLayerConfig(baseR = 0.48f, baseG = 0.20f, baseB = 0.09f, metallic = 0.05f, roughness = 0.86f),
        )
    target.ao(rust, balance = 0.55f, contrast = 0.65f)
    target.noise(rust, scale = 5.5f, balance = 0.50f, contrast = 0.60f, seed = 19)
    target.active = rust
}
internal fun ScenePaintLayers.addSmartMask(layerId: Int, kind: String) {
    val mask = if (kind == "ao") PaintMask.Occlusion(.5f, .65f) else PaintMask.Curvature(.5f, .7f)
    editActive(
        LayerEdit.Effect(layerId, mask),
        if (kind ==
            "ao"
        ) {
            Ditto3dStrings.paintAddAoMask()
        } else {
            Ditto3dStrings.paintAddCurvatureMask()
        },
    )
}

internal fun ScenePaintLayers.addWorldNormalMask(layerId: Int) = editActive(
    LayerEdit.Effect(layerId, PaintMask.Normal(dx = 0f, dy = 1f, dz = 0f, balance = .55f, contrast = .65f)),
    Ditto3dStrings.paintWorldMask(),
)

internal fun ScenePaintLayers.addPositionMask(layerId: Int) = editActive(
    LayerEdit.Effect(layerId, PaintMask.Position(axis = 1, minVal = 0f, maxVal = .55f, invert = true)),
    Ditto3dStrings.paintPositionMask(),
)

internal fun ScenePaintLayers.tagAnchorPoint(layerId: Int, name: String) =
    editActive(LayerEdit.Name(layerId, name, anchor = true), Ditto3dStrings.paintAnchor(name))

internal fun ScenePaintLayers.applySmartMaterial(preset: SmartMaterialPreset) = editActive(LayerEdit.Smart(preset), preset.label)

private const val FILTER_BLUR_RADIUS = 2.0f
private const val FILTER_SHARPEN_INTENSITY = 1.2f
private const val FILTER_HSL_SAT_BOOST = 0.25f
private const val FILTER_LEVELS_LOW = 0.1f
private const val FILTER_LEVELS_MID = 0.5f
private const val FILTER_LEVELS_HIGH = 0.9f
private const val NOISE_MASK_SCALE = 4.5f
private const val NOISE_MASK_BALANCE = 0.5f
private const val NOISE_MASK_CONTRAST = 0.55f
private const val NOISE_MASK_SEED = 17
private const val FILTER_SHARPEN_ID = 3
private const val FILTER_INVERT_ID = 4

internal fun ScenePaintLayers.addNoiseMask(layerId: Int) = editActive(
    LayerEdit.Effect(layerId, PaintMask.Noise(NOISE_MASK_SCALE, NOISE_MASK_BALANCE, NOISE_MASK_CONTRAST, NOISE_MASK_SEED)),
    Ditto3dStrings.paintMaskNoise(),
)

internal fun ScenePaintLayers.applyLayerFilter(layerId: Int, kind: Int) {
    val edit = when (kind) {
        0 -> LayerEdit.Filter(layerId, kind, FILTER_LEVELS_LOW, FILTER_LEVELS_MID, FILTER_LEVELS_HIGH)
        1 -> LayerEdit.Filter(layerId, kind, b = FILTER_HSL_SAT_BOOST)
        2 -> LayerEdit.Filter(layerId, kind, a = FILTER_BLUR_RADIUS)
        FILTER_SHARPEN_ID -> LayerEdit.Filter(layerId, kind, a = FILTER_SHARPEN_INTENSITY)
        -1 -> LayerEdit.Filter(layerId, kind)
        else -> LayerEdit.Filter(layerId, FILTER_INVERT_ID)
    }
    editActive(edit, Ditto3dStrings.paintLayerFilters())
}
