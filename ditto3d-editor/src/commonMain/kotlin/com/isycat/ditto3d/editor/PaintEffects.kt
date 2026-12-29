package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.MaskEffect
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.core.PaintBlendMode
import com.isycat.ditto3d.core.SmartLayer
import com.isycat.ditto3d.core.SmartMaterialPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings

/** Adds the layers of a smart material from the bottom up, inside [group] when there is one. Returns the layer to select. */
internal inline fun ScenePaintLayers.applySmart(set: PaintSet, edit: LayerEdit.Smart, apply: (LayerEdit) -> Int?): Int {
    apply(LayerEdit.Bake(force = false))
    val group = edit.group?.let { apply(LayerEdit.AddGroup(it)) }
    val ids = edit.layers.map { layer ->
        val id = checkNotNull(apply(LayerEdit.Fill(layer.fill)))
        fills.change { it + ((set to id) to layer.fill) }
        apply(LayerEdit.ConfigureFill(id, layer.fill, changeMaps = false))
        apply(LayerEdit.Name(id, layer.name, anchor = false))
        layer.anchor?.let { apply(LayerEdit.Name(id, it, anchor = true)) }
        if (layer.effects.isNotEmpty()) apply(LayerEdit.MaskEffects(id, layer.effects))
        if (layer.filters.isNotEmpty()) apply(LayerEdit.Filters(id, layer.filters))
        val item = MaterialLayerItem(id, layer.name, kind = "Fill", opacity = layer.opacity, blendMode = layer.blend.code)
        apply(LayerEdit.Props(item.copy(channelMask = layer.channels ?: item.channelMask)))
        if (group != null) apply(LayerEdit.MoveToGroup(id, group))
        id
    }
    return group ?: ids[edit.active]
}

internal fun ScenePaintLayers.applySmartMaterial(preset: SmartMaterialPreset) = editActive(smartMaterialLayers(preset), preset.label)

internal fun smartMaterialLayers(preset: SmartMaterialPreset): LayerEdit.Smart = when (preset) {
    SmartMaterialPreset.PaintedMetalEdgeWear -> LayerEdit.Smart(paintedMetal(), active = 1)
    SmartMaterialPreset.WeatheredRust -> weatheredRust()
    SmartMaterialPreset.WornLeather -> smart(
        SmartLayer(Ditto3dStrings.paintHide(), rough(red = 0.28f, green = 0.16f, blue = 0.09f, roughness = 0.62f)),
        SmartLayer(
            Ditto3dStrings.paintWornEdges(),
            rough(red = 0.46f, green = 0.31f, blue = 0.18f, roughness = 0.78f),
            listOf(curvature(balance = 0.52f, contrast = 0.68f)),
        ),
    )
    SmartMaterialPreset.MossyStone -> smart(
        SmartLayer(Ditto3dStrings.paintGranite(), rough(red = 0.44f, green = 0.43f, blue = 0.42f, roughness = 0.85f)),
        SmartLayer(
            Ditto3dStrings.paintMoss(),
            rough(red = 0.19f, green = 0.34f, blue = 0.14f, roughness = 0.90f),
            listOf(facingUp(balance = 0.56f, contrast = 0.70f)),
        ),
    )
    SmartMaterialPreset.MuddySteel -> smart(
        SmartLayer(Ditto3dStrings.paintHull(), metal(red = 0.56f, green = 0.58f, blue = 0.62f, roughness = 0.36f)),
        SmartLayer(
            Ditto3dStrings.paintMud(),
            rough(red = 0.25f, green = 0.19f, blue = 0.13f, roughness = 0.92f),
            listOf(fromTheGround(height = 0.48f)),
        ),
    )
    SmartMaterialPreset.ScratchedChrome -> smart(
        SmartLayer(Ditto3dStrings.paintChrome(), metal(red = 0.88f, green = 0.90f, blue = 0.93f, roughness = 0.08f)),
        SmartLayer(
            Ditto3dStrings.paintScuffs(),
            metal(red = 0.62f, green = 0.63f, blue = 0.66f, roughness = 0.52f),
            listOf(curvature(balance = 0.45f, contrast = 0.80f)),
        ),
    )
    SmartMaterialPreset.StreakedConcrete -> smart(
        SmartLayer(Ditto3dStrings.paintConcrete(), rough(red = 0.52f, green = 0.51f, blue = 0.48f, roughness = 0.88f)),
        SmartLayer(
            Ditto3dStrings.paintStreaks(),
            rough(red = 0.20f, green = 0.18f, blue = 0.15f, roughness = 0.74f),
            smartMaskEffects(SmartMaskPreset.RainStreaks),
        ),
    )
    SmartMaterialPreset.DustyPlastic -> smart(
        SmartLayer(Ditto3dStrings.paintPlastic(), rough(red = 0.10f, green = 0.12f, blue = 0.14f, roughness = 0.38f)),
        SmartLayer(
            Ditto3dStrings.paintDust(),
            rough(red = 0.55f, green = 0.51f, blue = 0.44f, roughness = 0.95f),
            smartMaskEffects(SmartMaskPreset.SettledDust),
        ),
    )
}

private fun smart(bottom: SmartLayer, top: SmartLayer) = LayerEdit.Smart(listOf(bottom, top), active = 1)

private fun weatheredRust() = smart(
    SmartLayer(Ditto3dStrings.paintIron(), metal(red = 0.36f, green = 0.37f, blue = 0.40f, roughness = 0.45f)),
    SmartLayer(
        Ditto3dStrings.paintRust(),
        rough(red = 0.48f, green = 0.20f, blue = 0.09f, roughness = 0.86f),
        listOf(
            occlusion(balance = 0.55f, contrast = 0.65f),
            noise(scale = 5.5f, balance = 0.50f, contrast = 0.60f, seed = 19),
        ),
    ),
)

private fun paintedMetal(): List<SmartLayer> = listOf(
    SmartLayer(Ditto3dStrings.paintSteel(), metal(red = 0.72f, green = 0.74f, blue = 0.78f, roughness = 0.28f)),
    SmartLayer(
        Ditto3dStrings.paintEnamel(),
        FillLayerConfig(baseR = 0.14f, baseG = 0.34f, baseB = 0.56f, metallic = 0.08f, roughness = 0.42f),
        listOf(curvature(balance = 0.48f, contrast = 0.76f)),
    ),
    SmartLayer(
        Ditto3dStrings.paintGrime(),
        rough(red = 0.16f, green = 0.14f, blue = 0.11f, roughness = 0.88f),
        listOf(occlusion(balance = 0.52f, contrast = 0.72f)),
    ),
)

private fun metal(red: Float, green: Float, blue: Float, roughness: Float) =
    FillLayerConfig(baseR = red, baseG = green, baseB = blue, metallic = 0.92f, roughness = roughness)

private fun rough(red: Float, green: Float, blue: Float, roughness: Float) =
    FillLayerConfig(baseR = red, baseG = green, baseB = blue, metallic = 0f, roughness = roughness)

internal enum class SmartMaskPreset { WornEdges, CreviceDirt, RainStreaks, SettledDust, GroundDirt, ThinParts, UvEdges }

internal val SmartMaskPreset.label: String
    get() = when (this) {
        SmartMaskPreset.WornEdges -> Ditto3dStrings.paintWornEdges()
        SmartMaskPreset.CreviceDirt -> Ditto3dStrings.maskPresetCrevices()
        SmartMaskPreset.RainStreaks -> Ditto3dStrings.maskPresetStreaks()
        SmartMaskPreset.SettledDust -> Ditto3dStrings.maskPresetDust()
        SmartMaskPreset.GroundDirt -> Ditto3dStrings.maskPresetGround()
        SmartMaskPreset.ThinParts -> Ditto3dStrings.maskPresetThin()
        SmartMaskPreset.UvEdges -> Ditto3dStrings.maskUvEdges()
    }

internal fun smartMaskEffects(preset: SmartMaskPreset): List<MaskEffect> = when (preset) {
    SmartMaskPreset.WornEdges -> listOf(
        curvature(balance = 0.42f, contrast = 0.8f),
        noise(scale = 9f, balance = 0.72f, contrast = 0.6f, seed = 5).onTop(),
    )
    SmartMaskPreset.CreviceDirt -> listOf(
        occlusion(balance = 0.6f, contrast = 0.55f),
        noise(scale = 7f, balance = 0.75f, contrast = 0.4f, seed = 11).onTop(),
    )
    SmartMaskPreset.RainStreaks -> listOf(
        runoff(balance = 0.52f, contrast = 0.7f, scale = 14f, length = 0.85f, crevices = 0.25f),
        MaskEffect(MaskEffectKind.Blur, listOf(1f)),
    )
    SmartMaskPreset.SettledDust -> listOf(
        facingUp(balance = 0.4f, contrast = 0.6f),
        noise(scale = 6f, balance = 0.8f, contrast = 0.35f, seed = 23).onTop(),
    )
    SmartMaskPreset.GroundDirt -> listOf(
        upwards(end = 0.45f).copy(invert = true),
        noise(scale = 8f, balance = 0.7f, contrast = 0.5f, seed = 31).onTop(),
        scan(position = 0.35f, contrast = 0.5f),
    )
    SmartMaskPreset.ThinParts -> listOf(MaskEffectKind.Thickness.newEffect())
    SmartMaskPreset.UvEdges -> listOf(MaskEffectKind.UvEdges.newEffect())
}

private const val EDGE_BREAKUP = 0.25f
private const val CREVICE_BREAKUP = 0.2f
private const val BREAKUP_SCALE = 4f
private const val NOISE_DETAIL = 4f

private fun runoff(balance: Float, contrast: Float, scale: Float, length: Float, crevices: Float) =
    MaskEffect(MaskEffectKind.Runoff, listOf(balance, contrast, scale, length, crevices), seed = 1)

private fun upwards(end: Float) = MaskEffect(MaskEffectKind.Gradient, listOf(0f, end, 0f, 1f, 0f))

private fun scan(position: Float, contrast: Float) = MaskEffect(MaskEffectKind.HistogramScan, listOf(position, contrast))

private fun MaskEffect.onTop() = copy(blend = PaintBlendMode.Multiply)

private fun curvature(balance: Float, contrast: Float) =
    MaskEffect(MaskEffectKind.Curvature, listOf(balance, contrast, EDGE_BREAKUP, BREAKUP_SCALE), seed = 1)

private fun occlusion(balance: Float, contrast: Float) =
    MaskEffect(MaskEffectKind.Occlusion, listOf(balance, contrast, CREVICE_BREAKUP, BREAKUP_SCALE), seed = 2)

private fun noise(scale: Float, balance: Float, contrast: Float, seed: Int) =
    MaskEffect(MaskEffectKind.Noise, listOf(balance, contrast, scale, NOISE_DETAIL), seed = seed)

private fun facingUp(balance: Float, contrast: Float) = MaskEffect(MaskEffectKind.Facing, listOf(balance, contrast, 0f, 1f, 0f))

private fun fromTheGround(height: Float) = MaskEffect(MaskEffectKind.Range, listOf(1f, 0f, height), invert = true)

internal fun ScenePaintLayers.tagAnchorPoint(layerId: Int, name: String) =
    editActive(LayerEdit.Name(layerId, name, anchor = true), Ditto3dStrings.paintAnchor(name))
