package com.isycat.ditto3d.core

enum class ChannelDataFormat(val label: String, val isColor: Boolean) {
    L8("L8 (8-bit Gray)", false),
    L16("L16 (16-bit Gray)", false),
    L16F("L16F (16-bit Float)", false),
    L32F("L32F (32-bit Float)", false),
    Srgb8("sRGB8 (8-bit Color)", true),
    Rgb8("RGB8 (8-bit Linear)", true),
    Rgb16("RGB16 (16-bit Color)", true),
    Rgb16F("RGB16F (16-bit HDR)", true),
    Rgb32F("RGB32F (32-bit HDR)", true),
    Rgba8("RGBA8 (8-bit Alpha)", true),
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
        name = "Base Color",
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

data class ProjectSettingsState(
    val channels: List<ChannelSettings> = defaultProjectChannels(),
    val normalMapFormat: NormalMapFormat = NormalMapFormat.OpenGl,
    val normalMixing: NormalMixingMode = NormalMixingMode.Combine,
    val lengthUnitOverride: LengthUnit? = null,
) {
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
    val scatter: Float = 0f,
    val customAlphaName: String? = null,
    val frontFacesOnly: Boolean = true,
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
    val stroke: BrushStrokePresetParams = BrushStrokePresetParams(),
    val channels: BrushChannelPresetParams? = null,
) {
    fun applyTo(current: PaintBrushState): PaintBrushState {
        val base = current.copy(
            tool = PaintToolKind.Brush,
            emissionMode = emissionMode,
            particleKind = particleKind,
            materialPresetName = materialRef,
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
            scatter = stroke.scatter,
            customAlphaName = stroke.customAlphaName,
            frontFacesOnly = stroke.frontFacesOnly,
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
                scatter = state.scatter,
                customAlphaName = state.customAlphaName,
                frontFacesOnly = state.frontFacesOnly,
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
)

enum class BasicQuickAction(val label: String, val description: String) {
    ResetView("Reset View", "Frame the selection or scene in the viewport (F)"),
    Delete("Delete", "Delete selected objects or mesh elements (Del)"),
    Dissolve("Dissolve", "Dissolve selected vertices, edges, or faces (Ctrl+X)"),
}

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

data class AccessibilityPreferencesState(
    val actionBar: QuickActionSurfaceConfig = QuickActionSurfaceConfig(),
    val contextMenu: QuickActionSurfaceConfig = QuickActionSurfaceConfig(),
)
