package com.isycat.ditto3d.editor

import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.snapshots.SnapshotStateList
import com.isycat.ditto3d.core.BrushAlignmentMode
import com.isycat.ditto3d.core.BrushChannelPresetParams
import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.BrushPreset
import com.isycat.ditto3d.core.BrushStrokePresetParams
import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.core.ParticleBrushKind
import com.isycat.ditto3d.core.defaultBrushPresets
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Persistent Substance-style Brush Preset store (built-in + user-saved presets with optional material links).
 */
internal object Ditto3dBrushPresetStore {
    val presets: SnapshotStateList<BrushPreset> = mutableStateListOf<BrushPreset>().apply { addAll(defaultBrushPresets()) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val changes = Mutex()
    private val loaded = scope.launch {
        val props = runCatching { readSavedSettings(SettingsFile.Brushes) }.getOrDefault(emptyMap())
        val count = props["count"]?.toIntOrNull() ?: 0
        val extra = (0 until count).mapNotNull { readPresetProps(props, "p$it.") }
        if (extra.isNotEmpty()) {
            Snapshot.withMutableSnapshot { presets.addAll(extra) }
        }
    }

    fun savePreset(preset: BrushPreset) {
        if (preset.name.isBlank()) return
        change {
            val existing = presets.indexOfFirst { !it.builtIn && it.name.equals(preset.name, ignoreCase = true) }
            val saved = preset.copy(builtIn = false)
            if (existing < 0) presets.add(saved) else presets[existing] = saved
            true
        }
    }

    fun deletePreset(name: String) {
        change { presets.removeAll { !it.builtIn && it.name.equals(name, ignoreCase = true) } }
    }

    private fun change(update: () -> Boolean) {
        scope.launch {
            loaded.join()
            changes.withLock {
                val changed = Snapshot.withMutableSnapshot { update() }
                if (changed) {
                    val custom = Snapshot.withMutableSnapshot { presets.filterNot { it.builtIn } }
                    val props = mutableMapOf("count" to custom.size.toString())
                    custom.forEachIndexed { index, preset -> writePresetProps(props, "p$index.", preset) }
                    runCatching { writeSavedSettings(SettingsFile.Brushes, props) }
                }
            }
        }
    }
}

/** A file of settings that the user saved, kept beside the preferences. */
internal enum class SettingsFile(val fileName: String) { Brushes("brushes"), Smart("smart") }

internal expect suspend fun readSavedSettings(file: SettingsFile): Map<String, String>
internal expect suspend fun writeSavedSettings(file: SettingsFile, properties: Map<String, String>)

private fun writePresetProps(props: MutableMap<String, String>, prefix: String, p: BrushPreset) {
    props["${prefix}name"] = p.name
    props["${prefix}emission"] = p.emissionMode.name
    props["${prefix}particle"] = p.particleKind.name
    p.materialRef?.let { props["${prefix}matRef"] = it }
    p.materialId?.let { props["${prefix}matId"] = it }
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
    props["${prefix}followPath"] = s.followsPath.toString()
    props["${prefix}scatter"] = s.scatter.toString()
    s.materialTiling?.let { props["${prefix}tiling"] = it.toString() }
    s.customAlphaName?.let { props["${prefix}customAlpha"] = it }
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

private fun readPresetProps(props: Map<String, String>, prefix: String): BrushPreset? {
    val name = props["${prefix}name"]?.takeIf { it.isNotBlank() } ?: return null
    val emission = enumOrDefault(props["${prefix}emission"], BrushEmissionMode.Standard)
    val particle = enumOrDefault(props["${prefix}particle"], ParticleBrushKind.RainDrips)
    val stroke = readStrokeParams(props, prefix)
    val channels = if (props["${prefix}hasCh"] == "true") readChannelParams(props, prefix) else null
    return BrushPreset(
        name = name,
        builtIn = false,
        emissionMode = emission,
        particleKind = particle,
        materialRef = props["${prefix}matRef"]?.takeIf { it.isNotBlank() },
        materialId = props["${prefix}matId"]?.takeIf { it.isNotBlank() },
        stroke = stroke,
        channels = channels,
    )
}

private fun readStrokeParams(props: Map<String, String>, prefix: String): BrushStrokePresetParams {
    val d = BrushStrokePresetParams()
    fun f(key: String, def: Float): Float = props["$prefix$key"]?.toFloatOrNull() ?: def
    return BrushStrokePresetParams(
        radius = f("radius", d.radius),
        strength = f("strength", d.strength),
        flow = f("flow", d.flow),
        spacing = f("spacing", d.spacing),
        angleDeg = f("angle", d.angleDeg),
        falloffOrdinal = props["${prefix}falloff"]?.toIntOrNull() ?: d.falloffOrdinal,
        alphaPreset = enumOrDefault(props["${prefix}alpha"], d.alphaPreset),
        alignmentMode = enumOrDefault(props["${prefix}align"], d.alignmentMode),
        lazySmoothing = f("lazy", d.lazySmoothing),
        sizeJitter = f("sizeJit", d.sizeJitter),
        flowJitter = f("flowJit", d.flowJitter),
        angleJitter = f("angleJit", d.angleJitter),
        followsPath = props["${prefix}followPath"]?.toBooleanStrictOrNull() ?: d.followsPath,
        scatter = f("scatter", d.scatter),
        customAlphaName = props["${prefix}customAlpha"]?.takeIf { it.isNotBlank() },
        frontFacesOnly = props["${prefix}frontOnly"]?.toBooleanStrictOrNull() ?: d.frontFacesOnly,
        materialTiling = props["${prefix}tiling"]?.toFloatOrNull(),
    )
}

private fun readChannelParams(props: Map<String, String>, prefix: String): BrushChannelPresetParams {
    val d = BrushChannelPresetParams()
    val mask = props["${prefix}chMask"]?.split(",")?.map { it == "true" } ?: emptyList()
    val vals = props["${prefix}chVals"]?.split(",")?.mapNotNull { it.toFloatOrNull() } ?: emptyList()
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
