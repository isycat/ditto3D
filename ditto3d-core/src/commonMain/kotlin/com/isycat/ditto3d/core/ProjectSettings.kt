package com.isycat.ditto3d.core

import kotlinx.serialization.Serializable

enum class ChannelDataFormat(val label: String, val isColor: Boolean) {
    L8("L8 (8-bit gray)", false),
    L16("L16 (16-bit gray)", false),
    L16F("L16F (16-bit float)", false),
    L32F("L32F (32-bit float)", false),
    Srgb8("sRGB8 (8-bit color)", true),
    Rgb8("RGB8 (8-bit linear)", true),
    Rgb16("RGB16 (16-bit color)", true),
    Rgb16F("RGB16F (16-bit HDR)", true),
    Rgb32F("RGB32F (32-bit HDR)", true),
    Rgba8("RGBA8 (8-bit alpha)", true),
    Rgba16F("RGBA16F (16-bit HDR)", true),
}

enum class ChannelColorSpace(val label: String) {
    Srgb("sRGB"),
    Linear("Linear"),
}

enum class NormalMapFormat(val label: String) {
    OpenGl("OpenGL (+Y)"),
    DirectX("DirectX (-Y)"),
}

enum class NormalMixingMode(val label: String) {
    Combine("Combine"),
    Replace("Replace"),
}

@Serializable
data class ChannelSettings(
    val id: String,
    val name: String,
    val builtIn: Boolean,
    val format: ChannelDataFormat,
    val colorSpace: ChannelColorSpace,
    val defaultValue: Float,
)

private const val DEFAULT_BASE_VALUE = 0.5f
private const val DEFAULT_ROUGHNESS_VALUE = 0.45f
private const val DEFAULT_HEIGHT_VALUE = 0.5f

const val CHANNEL_ID_BASE_COLOR = "base_color"
const val CHANNEL_ID_ROUGHNESS = "roughness"
const val CHANNEL_ID_METALLIC = "metallic"
const val CHANNEL_ID_HEIGHT = "height"
const val CHANNEL_ID_EMISSIVE = "emissive"
const val CHANNEL_ID_OPACITY = "opacity"

fun defaultProjectChannels(): List<ChannelSettings> = listOf(
    ChannelSettings(
        id = CHANNEL_ID_BASE_COLOR,
        name = "Base color",
        builtIn = true,
        format = ChannelDataFormat.Srgb8,
        colorSpace = ChannelColorSpace.Srgb,
        defaultValue = DEFAULT_BASE_VALUE,
    ),
    ChannelSettings(
        id = CHANNEL_ID_ROUGHNESS,
        name = "Roughness",
        builtIn = true,
        format = ChannelDataFormat.L8,
        colorSpace = ChannelColorSpace.Linear,
        defaultValue = DEFAULT_ROUGHNESS_VALUE,
    ),
    ChannelSettings(
        id = CHANNEL_ID_METALLIC,
        name = "Metallic",
        builtIn = true,
        format = ChannelDataFormat.L8,
        colorSpace = ChannelColorSpace.Linear,
        defaultValue = 0f,
    ),
    ChannelSettings(
        id = CHANNEL_ID_HEIGHT,
        name = "Height",
        builtIn = true,
        format = ChannelDataFormat.L16F,
        colorSpace = ChannelColorSpace.Linear,
        defaultValue = DEFAULT_HEIGHT_VALUE,
    ),
    ChannelSettings(
        id = CHANNEL_ID_EMISSIVE,
        name = "Emissive",
        builtIn = true,
        format = ChannelDataFormat.Rgb16F,
        colorSpace = ChannelColorSpace.Linear,
        defaultValue = 0f,
    ),
    ChannelSettings(
        id = CHANNEL_ID_OPACITY,
        name = "Opacity",
        builtIn = true,
        format = ChannelDataFormat.L8,
        colorSpace = ChannelColorSpace.Linear,
        defaultValue = 1f,
    ),
)

@Serializable
data class ProjectSettingsState(
    val channels: List<ChannelSettings> = defaultProjectChannels(),
    val normalMapFormat: NormalMapFormat = NormalMapFormat.OpenGl,
    val normalMixing: NormalMixingMode = NormalMixingMode.Combine,
    val lengthUnitOverride: LengthUnit? = null,
    /** Whether the painted height moves the surface in the view. Without it, it only makes bumps. */
    val heightMovesSurface: Boolean = true,
    /** How far it moves the surface then. */
    val heightDepth: Float = 0.04f,
) {
    /** How far the painted height moves the surface now. */
    val shownHeightDepth: Float get() = if (heightMovesSurface) heightDepth else 0f

    fun customChannels(): List<ChannelSettings> = channels.filterNot { it.builtIn }

    fun channelById(id: String): ChannelSettings? = channels.firstOrNull { it.id == id }

    fun withAddedCustomChannel(
        name: String,
        format: ChannelDataFormat = ChannelDataFormat.L16F,
        defaultValue: Float = 0f,
    ): ProjectSettingsState {
        val clean = name.trim()
        if (clean.isEmpty() || channels.any { it.name.equals(clean, ignoreCase = true) }) return this
        val colorSpace = if (format == ChannelDataFormat.Srgb8) ChannelColorSpace.Srgb else ChannelColorSpace.Linear
        val spec = ChannelSettings(
            id = "custom:${clean.lowercase()}",
            name = clean,
            builtIn = false,
            format = format,
            colorSpace = colorSpace,
            defaultValue = defaultValue,
        )
        return copy(channels = channels + spec)
    }

    fun withUpdatedChannel(id: String, update: (ChannelSettings) -> ChannelSettings): ProjectSettingsState =
        copy(channels = channels.map { if (it.id == id) update(it) else it })

    fun withRemovedCustomChannel(name: String): ProjectSettingsState =
        copy(channels = channels.filterNot { !it.builtIn && it.name.equals(name, ignoreCase = true) })
}

enum class BrushEmissionMode(val label: String) {
    Standard("Standard"),
    Particle("Particle"),
}

data class BrushStrokePresetParams(
    val radius: Float = 0.30f,
    val strength: Float = 0.85f,
    val flow: Float = 1.0f,
    val spacing: Float = 0.08f,
    val angleDeg: Float = 0f,
    val falloffOrdinal: Int = 0,
    val alphaPreset: PaintAlphaPreset = PaintAlphaPreset.None,
    val alignmentMode: BrushAlignmentMode = BrushAlignmentMode.MaterialDefault,
    val lazySmoothing: Float = 0f,
    val sizeJitter: Float = 0f,
    val flowJitter: Float = 0f,
    val angleJitter: Float = 0f,
    val followsPath: Boolean = false,
    val scatter: Float = 0f,
    val customAlphaName: String? = null,
    val frontFacesOnly: Boolean = true,
    /** How often the material repeats, or null to leave it as it is on the brush. */
    val materialTiling: Float? = null,
)

data class BrushChannelPresetParams(
    val paintBaseColor: Boolean = true,
    val paintMetallic: Boolean = true,
    val paintRoughness: Boolean = true,
    val paintHeight: Boolean = true,
    val paintEmissive: Boolean = false,
    val paintOpacity: Boolean = false,
    val baseR: Float = 0.74f,
    val baseG: Float = 0.69f,
    val baseB: Float = 0.94f,
    val metallic: Float = 0f,
    val roughness: Float = 0.42f,
    val height: Float = 0f,
    val opacity: Float = 1f,
    val emissiveR: Float = 1f,
    val emissiveG: Float = 0.45f,
    val emissiveB: Float = 0.12f,
    val emissiveStrength: Float = 1f,
)

data class BrushPreset(
    val name: String,
    val builtIn: Boolean = false,
    val emissionMode: BrushEmissionMode = BrushEmissionMode.Standard,
    val particleKind: ParticleBrushKind = ParticleBrushKind.RainDrips,
    val materialRef: String? = null,
    val materialId: String? = null,
    val stroke: BrushStrokePresetParams = BrushStrokePresetParams(),
    val channels: BrushChannelPresetParams? = null,
) {
    fun applyTo(current: PaintBrushState): PaintBrushState {
        val base = current.copy(
            tool = PaintToolKind.Brush,
            emissionMode = emissionMode,
            particleKind = particleKind,
            materialPresetName = materialRef,
            materialId = materialId,
            radius = stroke.radius,
            strength = stroke.strength,
            flow = stroke.flow,
            spacing = stroke.spacing,
            angleDeg = stroke.angleDeg,
            falloffOrdinal = stroke.falloffOrdinal,
            alphaPreset = stroke.alphaPreset,
            alignmentMode = stroke.alignmentMode,
            lazySmoothing = stroke.lazySmoothing,
            sizeJitter = stroke.sizeJitter,
            flowJitter = stroke.flowJitter,
            angleJitter = stroke.angleJitter,
            followsPath = stroke.followsPath,
            scatter = stroke.scatter,
            customAlphaName = stroke.customAlphaName,
            frontFacesOnly = stroke.frontFacesOnly,
            materialTiling = stroke.materialTiling ?: current.materialTiling,
        )
        val ch = channels ?: return base
        return base.copy(
            paintBaseColor = ch.paintBaseColor,
            paintMetallic = ch.paintMetallic,
            paintRoughness = ch.paintRoughness,
            paintHeight = ch.paintHeight,
            paintEmissive = ch.paintEmissive,
            paintOpacity = ch.paintOpacity,
            baseR = ch.baseR,
            baseG = ch.baseG,
            baseB = ch.baseB,
            metallic = ch.metallic,
            roughness = ch.roughness,
            height = ch.height,
            opacity = ch.opacity,
            emissiveR = ch.emissiveR,
            emissiveG = ch.emissiveG,
            emissiveB = ch.emissiveB,
            emissiveStrength = ch.emissiveStrength,
        )
    }

    companion object {
        fun fromBrushState(name: String, state: PaintBrushState, includeChannels: Boolean = true): BrushPreset = BrushPreset(
            name = name.trim(),
            builtIn = false,
            emissionMode = state.emissionMode,
            particleKind = state.particleKind,
            materialRef = state.materialPresetName,
            materialId = state.materialId,
            stroke = BrushStrokePresetParams(
                radius = state.radius,
                strength = state.strength,
                flow = state.flow,
                spacing = state.spacing,
                angleDeg = state.angleDeg,
                falloffOrdinal = state.falloffOrdinal,
                alphaPreset = state.alphaPreset,
                alignmentMode = state.alignmentMode,
                lazySmoothing = state.lazySmoothing,
                sizeJitter = state.sizeJitter,
                flowJitter = state.flowJitter,
                angleJitter = state.angleJitter,
                followsPath = state.followsPath,
                scatter = state.scatter,
                customAlphaName = state.customAlphaName,
                frontFacesOnly = state.frontFacesOnly,
                materialTiling = state.materialTiling.takeIf { state.materialPresetName != null },
            ),
            channels = if (includeChannels) {
                BrushChannelPresetParams(
                    paintBaseColor = state.paintBaseColor,
                    paintMetallic = state.paintMetallic,
                    paintRoughness = state.paintRoughness,
                    paintHeight = state.paintHeight,
                    paintEmissive = state.paintEmissive,
                    paintOpacity = state.paintOpacity,
                    baseR = state.baseR,
                    baseG = state.baseG,
                    baseB = state.baseB,
                    metallic = state.metallic,
                    roughness = state.roughness,
                    height = state.height,
                    opacity = state.opacity,
                    emissiveR = state.emissiveR,
                    emissiveG = state.emissiveG,
                    emissiveB = state.emissiveB,
                    emissiveStrength = state.emissiveStrength,
                )
            } else {
                null
            },
        )
    }
}

private const val HARD_ROUND_RADIUS = 0.24f
private const val HARD_ROUND_SPACING = 0.05f
private const val AIRBRUSH_RADIUS = 0.45f
private const val AIRBRUSH_STRENGTH = 0.35f
private const val AIRBRUSH_FLOW = 0.45f
private const val GRUNGE_SPACING = 0.16f
private const val GRUNGE_ANGLE_JITTER = 180f
private const val GRUNGE_SIZE_JITTER = 0.25f
private const val PARTICLE_RADIUS = 0.32f
private const val PARTICLE_STRENGTH = 0.75f

/** Brushes for grime and dirt. The materials that they and [barkBrushPresets] paint are in the library of every scene. */
private fun dirtBrushPresets(): List<BrushPreset> = listOf(
    BrushPreset(
        name = "Grunge Smears",
        builtIn = true,
        stroke = BrushStrokePresetParams(
            spacing = 0.3f,
            alphaPreset = PaintAlphaPreset.Smears,
            sizeJitter = 0.25f,
            flowJitter = 0.3f,
            angleJitter = 12f,
            scatter = 0.2f,
        ),
    ),
    BrushPreset(
        name = "Dirt",
        builtIn = true,
        materialRef = "Loose Dirt",
        materialId = "preset-loose-dirt",
        stroke = BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.45f,
            alphaPreset = PaintAlphaPreset.Dirt,
            sizeJitter = 0.4f,
            angleJitter = 180f,
            scatter = 0.25f,
            materialTiling = 3f,
        ),
    ),
    BrushPreset(
        name = "Fine Dirt",
        builtIn = true,
        materialRef = "Loose Dirt",
        materialId = "preset-loose-dirt",
        stroke = BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.4f,
            alphaPreset = PaintAlphaPreset.Specks,
            sizeJitter = 0.3f,
            angleJitter = 180f,
            scatter = 0.3f,
            materialTiling = 3f,
        ),
    ),
)

/** Brushes that build up from many weak dabs close together. */
private fun smearBrushPresets(): List<BrushPreset> = listOf(
    BrushPreset(
        name = "Dirt Smear",
        builtIn = true,
        stroke = BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.1f,
            alphaPreset = PaintAlphaPreset.Blot,
            sizeJitter = 1f,
            flowJitter = 1f,
            angleJitter = 180f,
            scatter = 0.14f,
        ),
    ),
    BrushPreset(
        name = "Fur Lines",
        builtIn = true,
        stroke = BrushStrokePresetParams(
            strength = 1f,
            flow = 0.11f,
            spacing = 0.04f,
            alphaPreset = PaintAlphaPreset.FineLines,
            followsPath = true,
        ),
    ),
    BrushPreset(
        name = "Sponge Blots",
        builtIn = true,
        stroke = BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.23f,
            alphaPreset = PaintAlphaPreset.SpongeBlots,
            sizeJitter = 0.5f,
            angleJitter = 180f,
            scatter = 0.3f,
        ),
    ),
    BrushPreset(
        name = "Drops",
        builtIn = true,
        stroke = BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.4f,
            alphaPreset = PaintAlphaPreset.Drops,
            sizeJitter = 0.2f,
            angleJitter = 90f,
            scatter = 0.62f,
        ),
    ),
)

private fun barkBrushPresets(): List<BrushPreset> = listOf(
    BrushPreset(
        name = "Bark",
        builtIn = true,
        materialRef = "Tree Bark",
        materialId = "preset-tree-bark",
        stroke = BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.2f,
            alphaPreset = PaintAlphaPreset.Grunge,
            angleJitter = 180f,
            materialTiling = 2f,
        ),
    ),
    BrushPreset(
        name = "Bark Cracks",
        builtIn = true,
        stroke = BrushStrokePresetParams(
            strength = 1f,
            spacing = 0.6f,
            alphaPreset = PaintAlphaPreset.BarkCracks,
            sizeJitter = 0.35f,
            angleJitter = 15f,
            scatter = 0.3f,
        ),
        channels = BrushChannelPresetParams(baseR = 0.13f, baseG = 0.09f, baseB = 0.065f, roughness = 0.95f, height = -0.02f),
    ),
)

fun defaultBrushPresets(): List<BrushPreset> = listOf(
    BrushPreset(
        name = "Soft Round",
        builtIn = true,
        stroke = BrushStrokePresetParams(alphaPreset = PaintAlphaPreset.None),
    ),
    BrushPreset(
        name = "Hard Round",
        builtIn = true,
        stroke = BrushStrokePresetParams(
            radius = HARD_ROUND_RADIUS,
            strength = 1f,
            spacing = HARD_ROUND_SPACING,
            alphaPreset = PaintAlphaPreset.HardRound,
        ),
    ),
    BrushPreset(
        name = "Soft Airbrush",
        builtIn = true,
        stroke = BrushStrokePresetParams(
            radius = AIRBRUSH_RADIUS,
            strength = AIRBRUSH_STRENGTH,
            flow = AIRBRUSH_FLOW,
            alphaPreset = PaintAlphaPreset.None,
        ),
    ),
    BrushPreset(
        name = "Grunge Dab",
        builtIn = true,
        stroke = BrushStrokePresetParams(
            spacing = GRUNGE_SPACING,
            alphaPreset = PaintAlphaPreset.Grunge,
            sizeJitter = GRUNGE_SIZE_JITTER,
            angleJitter = GRUNGE_ANGLE_JITTER,
        ),
    ),
    BrushPreset(
        name = "Rain Drips",
        builtIn = true,
        emissionMode = BrushEmissionMode.Particle,
        particleKind = ParticleBrushKind.RainDrips,
        stroke = BrushStrokePresetParams(radius = PARTICLE_RADIUS, strength = PARTICLE_STRENGTH),
    ),
    BrushPreset(
        name = "Leaks & Weathering",
        builtIn = true,
        emissionMode = BrushEmissionMode.Particle,
        particleKind = ParticleBrushKind.Leaks,
        stroke = BrushStrokePresetParams(radius = PARTICLE_RADIUS, strength = PARTICLE_STRENGTH),
    ),
    BrushPreset(
        name = "Surface Fracture",
        builtIn = true,
        emissionMode = BrushEmissionMode.Particle,
        particleKind = ParticleBrushKind.Fracture,
        stroke = BrushStrokePresetParams(radius = PARTICLE_RADIUS, strength = PARTICLE_STRENGTH),
    ),
) + dirtBrushPresets() + smearBrushPresets() + barkBrushPresets() +
    paintedBrushPresets() + drawnBrushPresets()

enum class BasicQuickAction {
    ResetView,
    Delete,
    Dissolve,
}

@Serializable
data class QuickActionSurfaceConfig(
    val items: List<BasicQuickAction> = BasicQuickAction.entries,
    val enabled: Set<BasicQuickAction> = emptySet(),
) {
    fun isEnabled(action: BasicQuickAction): Boolean = action in items && action in enabled

    fun withToggled(action: BasicQuickAction, on: Boolean): QuickActionSurfaceConfig = copy(
        items = if (action in items) items else items + action,
        enabled = if (on) enabled + action else enabled - action,
    )

    fun withAdded(action: BasicQuickAction): QuickActionSurfaceConfig =
        if (action in items) this else copy(items = items + action, enabled = enabled + action)

    fun withRemoved(action: BasicQuickAction): QuickActionSurfaceConfig =
        copy(items = items.filterNot { it == action }, enabled = enabled - action)
}

@Serializable
data class AccessibilityPreferencesState(
    val actionBar: QuickActionSurfaceConfig = QuickActionSurfaceConfig(),
    val contextMenu: QuickActionSurfaceConfig = QuickActionSurfaceConfig(),
)
