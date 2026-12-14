package com.isycat.ditto3d.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.BrushAlignmentMode
import com.isycat.ditto3d.core.BrushChannelPresetParams
import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.BrushPreset
import com.isycat.ditto3d.core.BrushStrokePresetParams
import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.core.ParticleBrushKind
import com.isycat.ditto3d.core.defaultBrushPresets
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.viewport.ActionBarPopupMenu
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.TippedFieldRow
import com.isycat.dittomat.DittoMatRegistry
import toolkit.ui.Icon
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem
import toolkit.ui.Metrics
import toolkit.ui.rememberHover
import java.io.File
import java.util.Properties

private const val MAX_JITTER_ANGLE = 180.0
private const val PRESET_CHIP_CORNER = 4
private val PRESET_FILE = File(File(System.getProperty("user.home", "."), ".ditto3d"), "brushes.properties")

private enum class PhysicsSimOption(val label: String, val kind: ParticleBrushKind?) {
    Off("Off", null),
    RainDrips("Rain Drips", ParticleBrushKind.RainDrips),
    Leaks("Leaks", ParticleBrushKind.Leaks),
    Dust("Dust", ParticleBrushKind.Dust),
    Fracture("Fracture", ParticleBrushKind.Fracture),
}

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

@Composable
internal fun BrushPresetShelfFieldRow(doc: Ditto3dDocument) {
    val colors = LocalColors.current
    val type = LocalType.current
    val activePresetName = doc.activeBrushPresetName
    val activePreset = doc.brushPresets.presets.firstOrNull { it.name == activePresetName }
    var menuOpen by remember { mutableStateOf(false) }
    val hover = rememberHover()
    val shape = RoundedCornerShape(PRESET_CHIP_CORNER.dp)

    TippedFieldRow(
        "Brush Preset",
        "Select a saved brush preset (with alpha, dynamics, and optional linked material) or save the current brush.",
    ) {
        Row(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                val dotColor = when {
                    activePreset?.emissionMode == BrushEmissionMode.Particle -> colors.warning
                    activePreset?.materialRef != null -> colors.axisZ
                    else -> colors.accent
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(Metrics.fieldHeight)
                        .clip(shape)
                        .background(if (hover.hovered || menuOpen) colors.hover else colors.field)
                        .border(1.dp, if (menuOpen) colors.accent else colors.border, shape)
                        .hoverable(hover.source)
                        .clickable(hover.source, indication = null) { menuOpen = true }
                        .pointerHoverIcon(PointerIcon.Hand)
                        .padding(horizontal = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Box(Modifier.size(6.dp).clip(CircleShape).background(dotColor))
                    Label(
                        text = activePresetName ?: "Custom Brush",
                        style = type.small,
                        color = if (activePresetName != null) colors.text else colors.textSecondary,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(Icons.ChevronDown, size = 10.dp, tint = colors.textMuted)
                }
                if (menuOpen) {
                    val items = buildList {
                        for (preset in doc.brushPresets.presets) {
                            add(
                                MenuItem(
                                    label = preset.name,
                                    checked = activePresetName == preset.name,
                                ) { applyBrushPreset(doc, preset) },
                            )
                        }
                        if (activePreset != null && !activePreset.builtIn) {
                            add(MenuItem.SEPARATOR)
                            add(
                                MenuItem(label = "Delete \"${activePreset.name}\"", icon = Icons.Trash) {
                                    doc.brushPresets.deletePreset(activePreset.name)
                                    doc.activeBrushPresetName = null
                                },
                            )
                        }
                    }
                    ActionBarPopupMenu(
                        onDismiss = { menuOpen = false },
                        preferAbove = false,
                        items = items,
                    )
                }
            }
            IconButton(
                icon = Icons.Plus,
                tooltip = "Save current brush as preset",
                size = Metrics.fieldHeight,
                iconSize = 12.dp,
            ) { doc.saveBrushDialogOpen = true }
        }
    }
}

@Composable
internal fun PaintBrushDynamicsRows(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    TippedFieldRow("Size Jitter", "Randomizes brush radius per stamp for organic variation.") {
        DpiPercentSlider(brush.sizeJitter, { v -> doc.paint.updateBrush { it.copy(sizeJitter = v) } }, Modifier.weight(1f))
    }
    TippedFieldRow("Flow Jitter", "Randomizes paint flow per stamp for textured build-up.") {
        DpiPercentSlider(brush.flowJitter, { v -> doc.paint.updateBrush { it.copy(flowJitter = v) } }, Modifier.weight(1f))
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
    TippedFieldRow("Scatter", "Scatters stamps randomly around the stroke path proportional to brush radius.") {
        DpiPercentSlider(brush.scatter, { v -> doc.paint.updateBrush { it.copy(scatter = v) } }, Modifier.weight(1f))
    }
    val curPhysics = if (brush.emissionMode == BrushEmissionMode.Particle) {
        PhysicsSimOption.entries.firstOrNull { it.kind == brush.particleKind } ?: PhysicsSimOption.RainDrips
    } else {
        PhysicsSimOption.Off
    }
    TippedFieldRow(
        "Physics Sim",
        "Optional surface physics simulation (Rain Drips, Leaks, Dust, Fracture) driven by gravity and surface normals.",
    ) {
        DittoDropdown(
            selected = curPhysics,
            options = PhysicsSimOption.entries,
            label = { it.label },
            onSelect = { opt ->
                if (opt.kind == null) {
                    doc.paint.updateBrush { it.copy(emissionMode = BrushEmissionMode.Standard) }
                } else {
                    doc.paint.updateBrush { it.copy(emissionMode = BrushEmissionMode.Particle, particleKind = opt.kind) }
                }
            },
            modifier = Modifier.weight(1f),
        )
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
