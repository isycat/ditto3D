package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BrushAlignmentMode
import com.isycat.ditto3d.core.BrushChannelPresetParams
import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.BrushPreset
import com.isycat.ditto3d.core.BrushStrokePresetParams
import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.ParticleBrushKind
import com.isycat.ditto3d.core.defaultBrushPresets
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.FlatSegmentItem
import com.isycat.ditto3d.viewport.FlatSegmentedRail
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.dittomat.DittoMatRegistry
import toolkit.ui.Icon
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.rememberHover
import java.io.File
import java.util.Properties

private const val MAX_JITTER_ANGLE = 180.0
private const val PRESET_CHIP_CORNER = 5
private val PRESET_FILE = File(File(System.getProperty("user.home", "."), ".ditto3d"), "brushes.properties")

/**
 * Persistent Substance-style Brush Preset store (built-in + user-saved presets with optional material links).
 */
internal class Ditto3dBrushPresetStore {
    val presets: SnapshotStateList<BrushPreset> = mutableStateListOf<BrushPreset>().apply {
        addAll(defaultBrushPresets())
        addAll(loadSavedPresets())
    }

    fun savePreset(preset: BrushPreset) {
        if (preset.name.isBlank()) return
        val existingIdx = presets.indexOfFirst { !it.builtIn && it.name.equals(preset.name, ignoreCase = true) }
        if (existingIdx >= 0) {
            presets[existingIdx] = preset.copy(builtIn = false)
        } else {
            presets.add(preset.copy(builtIn = false))
        }
        persistCustomPresets()
    }

    fun deletePreset(name: String) {
        if (presets.removeAll { !it.builtIn && it.name.equals(name, ignoreCase = true) }) {
            persistCustomPresets()
        }
    }

    private fun persistCustomPresets() {
        runCatching {
            val props = Properties()
            val custom = presets.filterNot { it.builtIn }
            props["count"] = custom.size.toString()
            custom.forEachIndexed { idx, p -> writePresetProps(props, "p$idx.", p) }
            PRESET_FILE.parentFile?.mkdirs()
            PRESET_FILE.outputStream().use { props.store(it, "ditto3D saved brush presets") }
        }
    }

    private fun loadSavedPresets(): List<BrushPreset> = runCatching {
        if (!PRESET_FILE.isFile) return emptyList()
        val props = Properties().apply { PRESET_FILE.inputStream().use(::load) }
        val count = props.getProperty("count")?.toIntOrNull() ?: 0
        (0 until count).mapNotNull { idx -> readPresetProps(props, "p$idx.") }
    }.getOrDefault(emptyList())
}

private fun writePresetProps(props: Properties, prefix: String, p: BrushPreset) {
    props["${prefix}name"] = p.name
    props["${prefix}emission"] = p.emissionMode.name
    props["${prefix}particle"] = p.particleKind.name
    p.materialRef?.let { props["${prefix}matRef"] = it }
    val s = p.stroke
    props["${prefix}radius"] = s.radius.toString()
    props["${prefix}strength"] = s.strength.toString()
    props["${prefix}flow"] = s.flow.toString()
    props["${prefix}spacing"] = s.spacing.toString()
    props["${prefix}angle"] = s.angleDeg.toString()
    props["${prefix}falloff"] = s.falloffOrdinal.toString()
    props["${prefix}alpha"] = s.alphaPreset.name
    props["${prefix}align"] = s.alignmentMode.name
    props["${prefix}lazy"] = s.lazySmoothing.toString()
    props["${prefix}sizeJit"] = s.sizeJitter.toString()
    props["${prefix}flowJit"] = s.flowJitter.toString()
    props["${prefix}angleJit"] = s.angleJitter.toString()
    props["${prefix}frontOnly"] = s.frontFacesOnly.toString()
    val ch = p.channels ?: return
    props["${prefix}hasCh"] = "true"
    props["${prefix}chMask"] = listOf(ch.paintBaseColor, ch.paintMetallic, ch.paintRoughness, ch.paintHeight, ch.paintEmissive)
        .joinToString(",")
    props["${prefix}chVals"] = listOf(
        ch.baseR, ch.baseG, ch.baseB, ch.metallic, ch.roughness, ch.height,
        ch.emissiveR, ch.emissiveG, ch.emissiveB, ch.emissiveStrength,
    ).joinToString(",")
}

private fun readPresetProps(props: Properties, prefix: String): BrushPreset? {
    val name = props.getProperty("${prefix}name")?.takeIf { it.isNotBlank() } ?: return null
    val emission = enumOrDefault(props.getProperty("${prefix}emission"), BrushEmissionMode.Standard)
    val particle = enumOrDefault(props.getProperty("${prefix}particle"), ParticleBrushKind.RainDrips)
    val stroke = BrushStrokePresetParams(
        radius = props.getProperty("${prefix}radius")?.toFloatOrNull() ?: 0.30f,
        strength = props.getProperty("${prefix}strength")?.toFloatOrNull() ?: 0.85f,
        flow = props.getProperty("${prefix}flow")?.toFloatOrNull() ?: 1.0f,
        spacing = props.getProperty("${prefix}spacing")?.toFloatOrNull() ?: 0.08f,
        angleDeg = props.getProperty("${prefix}angle")?.toFloatOrNull() ?: 0f,
        falloffOrdinal = props.getProperty("${prefix}falloff")?.toIntOrNull() ?: 0,
        alphaPreset = enumOrDefault(props.getProperty("${prefix}alpha"), PaintAlphaPreset.None),
        alignmentMode = enumOrDefault(props.getProperty("${prefix}align"), BrushAlignmentMode.MaterialDefault),
        lazySmoothing = props.getProperty("${prefix}lazy")?.toFloatOrNull() ?: 0f,
        sizeJitter = props.getProperty("${prefix}sizeJit")?.toFloatOrNull() ?: 0f,
        flowJitter = props.getProperty("${prefix}flowJit")?.toFloatOrNull() ?: 0f,
        angleJitter = props.getProperty("${prefix}angleJit")?.toFloatOrNull() ?: 0f,
        frontFacesOnly = props.getProperty("${prefix}frontOnly")?.toBooleanStrictOrNull() ?: true,
    )
    val channels = if (props.getProperty("${prefix}hasCh") == "true") readChannelParams(props, prefix) else null
    return BrushPreset(
        name = name,
        builtIn = false,
        emissionMode = emission,
        particleKind = particle,
        materialRef = props.getProperty("${prefix}matRef")?.takeIf { it.isNotBlank() },
        stroke = stroke,
        channels = channels,
    )
}

private fun readChannelParams(props: Properties, prefix: String): BrushChannelPresetParams {
    val d = BrushChannelPresetParams()
    val mask = props.getProperty("${prefix}chMask")?.split(",")?.map { it == "true" } ?: emptyList()
    val vals = props.getProperty("${prefix}chVals")?.split(",")?.mapNotNull { it.toFloatOrNull() } ?: emptyList()
    var mi = 0
    var vi = 0
    fun nextMask(fallback: Boolean) = mask.getOrElse(mi++) { fallback }
    fun nextVal(fallback: Float) = vals.getOrElse(vi++) { fallback }
    return BrushChannelPresetParams(
        paintBaseColor = nextMask(d.paintBaseColor),
        paintMetallic = nextMask(d.paintMetallic),
        paintRoughness = nextMask(d.paintRoughness),
        paintHeight = nextMask(d.paintHeight),
        paintEmissive = nextMask(d.paintEmissive),
        baseR = nextVal(d.baseR),
        baseG = nextVal(d.baseG),
        baseB = nextVal(d.baseB),
        metallic = nextVal(d.metallic),
        roughness = nextVal(d.roughness),
        height = nextVal(d.height),
        emissiveR = nextVal(d.emissiveR),
        emissiveG = nextVal(d.emissiveG),
        emissiveB = nextVal(d.emissiveB),
        emissiveStrength = nextVal(d.emissiveStrength),
    )
}

private inline fun <reified E : Enum<E>> enumOrDefault(raw: String?, fallback: E): E =
    raw?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: fallback

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaintBrushPresetsSection(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    val brush = doc.state.paintBrush
    val activePresetName = doc.activeBrushPresetName
    val chipShape = RoundedCornerShape(PRESET_CHIP_CORNER.dp)

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            for (preset in doc.brushPresets.presets) {
                BrushPresetChip(
                    preset = preset,
                    selected = activePresetName == preset.name,
                    shape = chipShape,
                    onSelect = { applyBrushPreset(doc, preset) },
                    onDelete = if (!preset.builtIn) {
                        {
                            doc.brushPresets.deletePreset(preset.name)
                            if (doc.activeBrushPresetName == preset.name) doc.activeBrushPresetName = null
                        }
                    } else {
                        null
                    },
                )
            }
            val addHover = rememberHover()
            Row(
                modifier = Modifier
                    .height(22.dp)
                    .clip(chipShape)
                    .background(if (addHover.hovered) colors.hover else colors.field)
                    .border(1.dp, if (addHover.hovered) colors.accent else colors.border, chipShape)
                    .hoverable(addHover.source)
                    .clickable(addHover.source, indication = null) { doc.saveBrushDialogOpen = true }
                    .pointerHoverIcon(PointerIcon.Hand)
                    .padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(Icons.Plus, size = 10.dp, tint = colors.accent)
                Label("Save", style = type.small, color = colors.text)
            }
        }
        if (brush.tool == PaintToolKind.Brush) {
            TippedFieldRow("Brush Mode", "Switch between standard surface dab painting and physics-driven particle trails.") {
                FlatSegmentedRail(Modifier.weight(1f)) {
                    for (mode in BrushEmissionMode.entries) {
                        FlatSegmentItem(mode.label, brush.emissionMode == mode) {
                            doc.paint.updateBrush { it.copy(emissionMode = mode) }
                        }
                    }
                }
            }
            if (brush.emissionMode == BrushEmissionMode.Particle) {
                TippedFieldRow(
                    "Particle Type",
                    "Physics emitter behavior along surface normals and gravity (Rain Drips, Leaks, Dust, Fracture).",
                ) {
                    DittoDropdown(
                        selected = brush.particleKind,
                        options = ParticleBrushKind.entries,
                        label = ::particleKindLabel,
                        onSelect = { kind -> doc.paint.updateBrush { it.copy(particleKind = kind) } },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
internal fun PaintBrushJitterRows(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    TippedFieldRow("Size Jitter", "Randomizes brush radius per stamp for organic variation.") {
        DpiMatchedSlider(brush.sizeJitter, 0.0..1.0, { v -> doc.paint.updateBrush { it.copy(sizeJitter = v) } }, Modifier.weight(1f))
    }
    TippedFieldRow("Flow Jitter", "Randomizes paint flow per stamp for textured build-up.") {
        DpiMatchedSlider(brush.flowJitter, 0.0..1.0, { v -> doc.paint.updateBrush { it.copy(flowJitter = v) } }, Modifier.weight(1f))
    }
    TippedFieldRow("Angle Jitter", "Randomizes brush alpha rotation per stamp in degrees.") {
        DpiMatchedSlider(
            value = brush.angleJitter,
            range = 0.0..MAX_JITTER_ANGLE,
            onChange = { v -> doc.paint.updateBrush { it.copy(angleJitter = v) } },
            modifier = Modifier.weight(1f),
            decimals = 0,
            suffix = "°",
        )
    }
}

@Composable
private fun BrushPresetChip(
    preset: BrushPreset,
    selected: Boolean,
    shape: RoundedCornerShape,
    onSelect: () -> Unit,
    onDelete: (() -> Unit)?,
) {
    val colors = LocalColors.current
    val type = LocalType.current
    val hover = rememberHover()
    val bg = when {
        selected -> colors.selection
        hover.hovered -> colors.hover
        else -> colors.field
    }
    val dotColor = when {
        preset.emissionMode == BrushEmissionMode.Particle -> colors.warning
        preset.materialRef != null -> colors.axisZ
        else -> colors.accent
    }
    Row(
        modifier = Modifier
            .height(22.dp)
            .clip(shape)
            .background(bg)
            .border(1.dp, if (selected) colors.accent else colors.border, shape)
            .hoverable(hover.source)
            .clickable(hover.source, indication = null, onClick = onSelect)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(start = 7.dp, end = if (onDelete != null) 4.dp else 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(Modifier.size(5.dp).clip(CircleShape).background(dotColor))
        Label(preset.name, style = type.small, color = if (selected) colors.text else colors.textSecondary)
        if (onDelete != null) {
            val delHover = rememberHover()
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(if (delHover.hovered) colors.error.copy(alpha = 0.25f) else Color.Transparent)
                    .hoverable(delHover.source)
                    .clickable(delHover.source, indication = null, onClick = onDelete)
                    .pointerHoverIcon(PointerIcon.Hand),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Close, size = 9.dp, tint = if (delHover.hovered) colors.error else colors.textMuted)
            }
        }
    }
}

internal fun applyBrushPreset(doc: Ditto3dDocument, preset: BrushPreset) {
    doc.activeBrushPresetName = preset.name
    doc.paint.updateBrush { preset.applyTo(it) }
    Ditto3dSubstanceParity.applyPaintAlpha(doc, preset.stroke.alphaPreset, preset.stroke.angleDeg)
    preset.materialRef?.let { matName ->
        doc.paint.loadPresetIntoBrush(DittoMatRegistry.findByName(matName))
    }
    doc.announce("Brush: ${preset.name}")
}

private fun particleKindLabel(kind: ParticleBrushKind): String = when (kind) {
    ParticleBrushKind.RainDrips -> Ditto3dStrings.particleRain()
    ParticleBrushKind.Leaks -> Ditto3dStrings.particleLeaks()
    ParticleBrushKind.Dust -> Ditto3dStrings.particleDust()
    ParticleBrushKind.Fracture -> Ditto3dStrings.particleFracture()
}
