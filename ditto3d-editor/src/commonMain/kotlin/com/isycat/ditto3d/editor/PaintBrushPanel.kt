package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.RowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Choice
import com.isycat.compose.ditto.DittoIcons
import com.isycat.compose.ditto.FieldButton
import com.isycat.compose.ditto.IconButton
import com.isycat.compose.ditto.IconSize
import com.isycat.compose.ditto.MenuItem
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.Pick
import com.isycat.compose.ditto.PickField
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.ReadValue
import com.isycat.compose.ditto.Section
import com.isycat.compose.ditto.SegmentedChoice
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SubSection
import com.isycat.ditto3d.core.BrushAlignmentMode
import com.isycat.ditto3d.core.BrushEmissionMode
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.core.NumberFormatter
import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.core.PaintBrushState
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.ParticleBrushKind
import com.isycat.ditto3d.core.PolygonFillModeKind
import com.isycat.ditto3d.core.brushes.drawTip
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.dittomat.SubstanceMaps
import toolkit.ui.Icons

private const val STENCIL_SCALE_MIN = 0.05
private const val STENCIL_SCALE_MAX = 4.0
private const val MAX_JITTER_ANGLE = 180.0
internal const val MAX_GLOW = 4.0
internal const val MAX_TILING = 16.0
internal const val MIN_TILING = 0.25

/** The brush, with the material on it as a part of its own to fold away. */
internal fun paintBrushPanel(doc: Ditto3dDocument): PanelSpec = workspacePanel(PanelKey.PaintBrush, Ditto3dStrings.paintSectionBrush()) {
    Section(Ditto3dStrings.paintBrush(), Icons.Paint, actions = {
        IconButton(
            Ditto3dActionIcons.save,
            Ditto3dStrings.paintBrushSaveTip(),
            { doc.saveBrushDialogOpen = true },
            size = IconSize.Small,
        )
    }) { BrushRows(doc) }
    Section(
        Ditto3dStrings.paintMaterial(),
        Icons.Layers,
        actions = { MaterialActions(doc, doc.state.paintBrush.materialLink, IconSize.Small) },
    ) {
        BrushMaterialRows(doc)
    }
}

@Composable
private fun BrushRows(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    fun change(edit: PaintBrushState.() -> PaintBrushState) = doc.paint.updateBrush { it.edit() }
    BrushPresetRow(doc)
    BrushToolRow(doc, brush)
    LengthRow(
        Ditto3dStrings.brushRadius(),
        Ditto3dStrings.paintRadiusTip(),
        brush.radius,
        { radius -> change { copy(radius = radius) } },
        MIN_BRUSH_RADIUS..MAX_PAINT_RADIUS,
        doc.sceneLength(),
        hints = brushRadiusHints(),
    )
    ShareRow(Ditto3dStrings.brushStrength(), Ditto3dStrings.paintStrengthTip(), brush.strength, 0.05..1.0) {
        change { copy(strength = it) }
    }
    ShareRow(Ditto3dStrings.brushFlow(), Ditto3dStrings.paintFlowTip(), brush.flow, 0.05..1.0) { change { copy(flow = it) } }
    val falloff = Ditto3dStrings.brushFalloff()
    val curveShare = falloffCurveShare()
    PropertyRow(falloff, tip = Ditto3dStrings.paintFalloffTip()) {
        SelectField(
            FALLOFF_OPTIONS,
            FalloffCurve.entries.getOrElse(brush.falloffOrdinal) { FalloffCurve.Smooth },
            { curve -> change { copy(falloffOrdinal = curve.ordinal) } },
            falloff,
            Modifier.weight(curveShare),
        )
        AmountField(Ditto3dStrings.paintHardness(), brush.falloffHardness, 0.0..1.0, Shown.Percent, {
            change { copy(falloffHardness = it) }
        })
    }
    ShareRow(Ditto3dStrings.brushSpacing(), Ditto3dStrings.paintSpacingTip(), brush.spacing, 0.03..2.0) { change { copy(spacing = it) } }
    AlphaRows(doc, brush)
    ShareRow(Ditto3dStrings.paintLazyMouse(), Ditto3dStrings.paintLazyTip(), brush.lazySmoothing, 0.0..0.90) {
        change { copy(lazySmoothing = it) }
    }
    TippedSwitchRow(Ditto3dStrings.brushFrontFaces(), Ditto3dStrings.paintFrontTip(), brush.frontFacesOnly) {
        change { copy(frontFacesOnly = it) }
    }
    SubSection(Ditto3dStrings.paintDynamics(), Ditto3dActionIcons.dynamics) { DynamicsRows(brush, { change(it) }) }
}

/** How wide the name of a falloff curve is beside the number for its hardness: it needs the larger part in a narrow column. */
internal fun falloffCurveShare() = if (sceneColumns.narrow) CURVE_SHARE_NARROW else 1f

private const val CURVE_SHARE_NARROW = 1.8f

private val FALLOFF_OPTIONS = FalloffCurve.entries.map { Option(it, it.name) }

@Composable
private fun BrushPresetRow(doc: Ditto3dDocument) {
    val chosen = doc.activeBrushPresetName
    val active = doc.brushPresets.presets.firstOrNull { it.name == chosen }
    val name = Ditto3dStrings.paintBrushPreset()
    PropertyRow(name, tip = Ditto3dStrings.paintBrushPresetTip()) {
        SelectField(
            options = doc.brushPresets.presets.map { Option(it, it.name) },
            chosen = active,
            onChoose = { applyBrushPreset(doc, it) },
            name = name,
            modifier = Modifier.weight(1f),
            placeholder = chosen ?: Ditto3dStrings.paintBrushCustom(),
            actions = if (active == null || active.builtIn) {
                emptyList()
            } else {
                listOf(
                    MenuItem(Ditto3dStrings.paintBrushDelete(active.name), Icons.Trash, deletes = true) {
                        doc.brushPresets.deletePreset(active.name)
                        doc.activeBrushPresetName = null
                    },
                )
            },
        )
    }
}

/** What the tool in hand has of its own. */
@Composable
private fun BrushToolRow(doc: Ditto3dDocument, brush: PaintBrushState) {
    when (brush.tool) {
        PaintToolKind.Clone -> PropertyRow(Ditto3dStrings.paintCloneSource(), tip = Ditto3dStrings.paintCloneSourceTip()) {
            val source = brush.cloneSource
            val place = source?.let { listOf(it.x, it.y, it.z).joinToString { part -> NumberFormatter.decimal(part.toDouble(), 2) } }
            ReadValue(place ?: Ditto3dStrings.paintCloneNotSet(), Modifier.weight(1f))
            if (source != null) {
                FieldButton(DittoIcons.Close, Ditto3dStrings.paintCloneClear()) { doc.paint.updateBrush { it.copy(cloneSource = null) } }
            }
        }
        PaintToolKind.PolygonFill -> SelectRow(
            Ditto3dStrings.paintFillScope(),
            PolygonFillModeKind.entries.map { Option(it, it.label) },
            brush.polygonFillMode,
            { scope -> doc.paint.updateBrush { it.copy(polygonFillMode = scope) } },
            Ditto3dStrings.paintFillScopeTip(),
        )
        PaintToolKind.MaskPaint -> HintedRow(
            Ditto3dStrings.paintToolMask(),
            Ditto3dStrings.paintMaskTip(),
            listOf(KeyHint(listOf("X"), Ditto3dStrings.paintMaskSwitch())),
        ) {
            SegmentedChoice(
                listOf(
                    Choice(true, Ditto3dStrings.paintMaskReveal(), tip = Ditto3dStrings.paintMaskPaintWhite()),
                    Choice(false, Ditto3dStrings.paintMaskHide(), tip = Ditto3dStrings.paintMaskPaintBlack()),
                ),
                brush.maskPaintWhite,
                { white -> doc.paint.updateBrush { it.copy(maskPaintWhite = white) } },
                Modifier.weight(1f),
                fill = true,
            )
        }
        else -> Unit
    }
}

/** A tip to choose: one of the app's, or a picture that was loaded. */
private sealed interface TipChoice {
    data class BuiltIn(val preset: PaintAlphaPreset) : TipChoice

    data class Loaded(val name: String) : TipChoice
}

private val NO_TIP = TipChoice.BuiltIn(PaintAlphaPreset.None)

private const val TIP_PICTURE = 96

private val BUILT_IN_TIPS: List<Pick<TipChoice>> by lazy {
    (PaintAlphaPreset.entries - PaintAlphaPreset.None).map { preset ->
        val fromBottom = checkNotNull(drawTip(preset, TIP_PICTURE))
        val fromTop = FloatArray(fromBottom.size) { fromBottom[(TIP_PICTURE - 1 - it / TIP_PICTURE) * TIP_PICTURE + it % TIP_PICTURE] }
        val picture = alphaPicture(fromTop, TIP_PICTURE, TIP_PICTURE)
        Pick(TipChoice.BuiltIn(preset), preset.label) { AlphaPicture(picture) }
    }
}

/** The picture in the brush, or the one that the stencil lays over the view, with its turn and size. */
@Composable
private fun AlphaRows(doc: Ditto3dDocument, brush: PaintBrushState) {
    val isStencil = brush.tool == PaintToolKind.Stencil
    val name = if (isStencil) Ditto3dStrings.paintStencil() else Ditto3dStrings.paintAlpha()
    val loaded = doc.paint.loadedAlphas
    val ownName = brush.customAlphaName
    val pictures = remember(loaded.toList()) {
        loaded.map { alpha ->
            val picture = alphaPicture(alpha.pixels, alpha.width, alpha.height)
            Pick<TipChoice>(TipChoice.Loaded(alpha.fileName), alpha.fileName) { AlphaPicture(picture) }
        }
    }
    PropertyRow(name, tip = if (isStencil) Ditto3dStrings.paintStencilTip() else Ditto3dStrings.paintAlphaTip()) {
        PickField(
            all = buildList {
                add(Pick<TipChoice>(NO_TIP, Ditto3dStrings.paintAlphaNone()) { AlphaPicture(null) })
                if (!isStencil) addAll(BUILT_IN_TIPS)
                addAll(pictures)
                if (ownName != null && loaded.none { it.fileName == ownName }) {
                    add(Pick<TipChoice>(TipChoice.Loaded(ownName), ownName) { AlphaPicture(null) })
                }
            },
            chosen = when {
                ownName != null -> TipChoice.Loaded(ownName)
                isStencil -> NO_TIP
                else -> TipChoice.BuiltIn(brush.alphaPreset)
            },
            onPick = { pick ->
                when (pick) {
                    is TipChoice.BuiltIn -> doc.paint.applyPaintAlpha(pick.preset)
                    is TipChoice.Loaded -> loaded.firstOrNull { it.fileName == pick.name }?.let { doc.paint.selectLoadedPaintAlpha(it) }
                }
            },
            name = name,
            search = Ditto3dStrings.paintAlphaSearch(),
            modifier = Modifier.weight(1f),
            onLoadFile = { doc.paint.pickAndLoadPaintAlpha() },
        )
    }
    loaded.firstOrNull { it.fileName == ownName }?.let { tip ->
        tip.substance?.let { SubstanceRows(doc, SubstancePlace.Tip(tip.fileName), it) }
    }
    if (ownName != null || isStencil || brush.alphaPreset != PaintAlphaPreset.None) {
        AmountRow(
            Ditto3dStrings.paintAngle(),
            Ditto3dStrings.paintAngleTip(),
            brush.angleDeg,
            0.0..360.0,
            Shown.Degrees,
            onChange = doc.paint::turnPaintAlpha,
        )
    }
    if (!isStencil && (ownName != null || brush.alphaPreset != PaintAlphaPreset.None)) {
        TippedSwitchRow(Ditto3dStrings.paintFollowPath(), Ditto3dStrings.paintFollowPathTip(), brush.followsPath) { follows ->
            doc.paint.updateBrush { it.copy(followsPath = follows) }
        }
    }
    if (isStencil) {
        AmountRow(
            Ditto3dStrings.paintStencilScale(),
            Ditto3dStrings.paintStencilScaleTip(),
            brush.stencilScale,
            STENCIL_SCALE_MIN..STENCIL_SCALE_MAX,
            Shown.plain(),
        ) { scale -> doc.paint.updateBrush { it.copy(stencilScale = scale) } }
    }
}

@Composable
private fun DynamicsRows(brush: PaintBrushState, change: (PaintBrushState.() -> PaintBrushState) -> Unit) {
    ShareRow(Ditto3dStrings.paintSizeJitter(), Ditto3dStrings.paintSizeJitterTip(), brush.sizeJitter) { change { copy(sizeJitter = it) } }
    ShareRow(Ditto3dStrings.paintFlowJitter(), Ditto3dStrings.paintFlowJitterTip(), brush.flowJitter) { change { copy(flowJitter = it) } }
    AmountRow(
        Ditto3dStrings.paintAngleJitter(),
        Ditto3dStrings.paintAngleJitterTip(),
        brush.angleJitter,
        0.0..MAX_JITTER_ANGLE,
        Shown.Degrees,
    ) { change { copy(angleJitter = it) } }
    ShareRow(Ditto3dStrings.paintScatter(), Ditto3dStrings.paintScatterTip(), brush.scatter) { change { copy(scatter = it) } }
    SelectRow(
        Ditto3dStrings.paintPhysics(),
        listOf(Option<ParticleBrushKind?>(null, Ditto3dStrings.paintPhysicsOff())) +
            ParticleBrushKind.entries.map { Option(it, it.label()) },
        brush.particleKind.takeIf { brush.emissionMode == BrushEmissionMode.Particle },
        { kind ->
            change {
                if (kind == null) {
                    copy(emissionMode = BrushEmissionMode.Standard)
                } else {
                    copy(emissionMode = BrushEmissionMode.Particle, particleKind = kind)
                }
            }
        },
        Ditto3dStrings.paintPhysicsTip(),
    )
}

private fun ParticleBrushKind.label(): String = when (this) {
    ParticleBrushKind.RainDrips -> Ditto3dStrings.paintPhysicsRain()
    ParticleBrushKind.Leaks -> Ditto3dStrings.paintPhysicsLeaks()
    ParticleBrushKind.Dust -> Ditto3dStrings.paintPhysicsDust()
    ParticleBrushKind.Fracture -> Ditto3dStrings.paintPhysicsFracture()
}

/** Saves the material, or opens the one that [link] names in the material editor. */
@Composable
internal fun RowScope.MaterialActions(doc: Ditto3dDocument, link: MaterialLink?, size: IconSize = IconSize.Normal) {
    IconButton(Ditto3dActionIcons.save, Ditto3dStrings.paintMaterialSaveTip(), { doc.saveMaterialDialogOpen = true }, size = size)
    // The settings of a .sbsar material are beside this, and it has nothing else to edit.
    if (link?.let(doc.paint.materials::find)?.substance != null) return
    IconButton(
        Icons.Layers,
        Ditto3dStrings.paintEditMaterial(),
        {
            link?.let { doc.state = doc.state.copy(activeMaterial = it) }
            doc.paint.openActiveMaterialInEditor()
        },
        size = size,
    )
}

@Composable
private fun BrushMaterialRows(doc: Ditto3dDocument) {
    val brush = doc.state.paintBrush
    fun change(edit: PaintBrushState.() -> PaintBrushState) = doc.paint.updateBrush { it.edit() }
    MaterialRow(doc, brush.materialLink, shownColor(brush.baseR, brush.baseG, brush.baseB)) { chosen ->
        if (chosen == null) change { copy(materialPresetName = null, materialId = null) } else doc.paint.loadPresetIntoBrush(chosen)
    }
    val material = brush.materialLink?.let(doc.paint.materials::find)
    LaunchedEffect(material) { material?.let { SubstanceMaps.prepare(it, ScenePaintLayers.MAT_MAP_SIZE) } }
    material?.substance?.let { SubstanceRows(doc, SubstancePlace.Brush, it) }
    if (brush.materialPresetName != null) {
        AmountRow(
            Ditto3dStrings.paintTiling(),
            Ditto3dStrings.paintBrushTilingTip(),
            brush.materialTiling,
            MIN_TILING..MAX_TILING,
            Shown.plain(),
        ) { change { copy(materialTiling = it) } }
        SelectRow(
            Ditto3dStrings.paintAlignment(),
            BrushAlignmentMode.entries.map { Option(it, it.label()) },
            brush.alignmentMode,
            { change { copy(alignmentMode = it) } },
            Ditto3dStrings.paintAlignmentTip(),
        )
    }
    ColorRow(Ditto3dStrings.channelBaseColor(), Ditto3dStrings.paintBrushBaseTip(), brush.baseR, brush.baseG, brush.baseB) { r, g, b ->
        change { copy(materialPresetName = null, materialId = null, baseR = r, baseG = g, baseB = b) }
    }
    ShareRow(Ditto3dStrings.channelRoughness(), Ditto3dStrings.paintBrushRoughnessTip(), brush.roughness, 0.02..1.0) {
        change { copy(roughness = it) }
    }
    ShareRow(Ditto3dStrings.channelMetallic(), Ditto3dStrings.paintBrushMetallicTip(), brush.metallic) { change { copy(metallic = it) } }
    ShareRow(Ditto3dStrings.channelHeight(), Ditto3dStrings.paintBrushHeightTip(), brush.height, -1.0..1.0) {
        change { copy(height = it) }
    }
    HeightDisplacementRows(doc)
    if (brush.paintOpacity) {
        ShareRow(Ditto3dStrings.paintOpacity(), Ditto3dStrings.paintBrushOpacityTip(), brush.opacity) { change { copy(opacity = it) } }
    }
    if (brush.paintEmissive) {
        ColorRow(
            Ditto3dStrings.channelEmissive(),
            Ditto3dStrings.paintBrushEmissionTip(),
            brush.emissiveR,
            brush.emissiveG,
            brush.emissiveB,
        ) { r, g, b -> change { copy(emissiveR = r, emissiveG = g, emissiveB = b) } }
        AmountRow(Ditto3dStrings.paintGlow(), Ditto3dStrings.paintBrushGlowTip(), brush.emissiveStrength, 0.0..MAX_GLOW, Shown.plain()) {
            change { copy(emissiveStrength = it) }
        }
    }
    for (channel in doc.state.projectSettings.customChannels()) {
        if (doc.paint.customBrushEnabled[channel.name] != true && doc.customChannelSolo != channel.name) continue
        ShareRow(channel.name, Ditto3dStrings.paintFillCustomTip(), doc.paint.customBrushValues[channel.name] ?: channel.defaultValue) {
            doc.paint.customBrushEnabled[channel.name] = true
            doc.paint.customBrushValues[channel.name] = it
        }
    }
    BrushChannels(doc, brush)
}

private fun BrushAlignmentMode.label(): String = when (this) {
    BrushAlignmentMode.MaterialDefault -> Ditto3dStrings.paintAlignDefault()
    BrushAlignmentMode.BrushAligned -> Ditto3dStrings.paintAlignBrush()
    BrushAlignmentMode.ModelAligned -> Ditto3dStrings.paintAlignModel()
    BrushAlignmentMode.WorldAligned -> Ditto3dStrings.paintAlignWorld()
    BrushAlignmentMode.Uv -> Ditto3dStrings.paintAlignUv()
}

/** Whether the painted height moves the surface in the view, and how far. */
@Composable
internal fun HeightDisplacementRows(doc: Ditto3dDocument) {
    val settings = doc.state.projectSettings
    TippedSwitchRow(
        Ditto3dStrings.paintHeightDisplacement(),
        Ditto3dStrings.paintHeightDisplacementTip(),
        settings.heightMovesSurface,
        onChange = doc::setHeightMovesSurface,
    )
    if (settings.heightMovesSurface) {
        AmountRow(
            Ditto3dStrings.paintDisplacementDepth(),
            Ditto3dStrings.paintDisplacementDepthTip(),
            settings.heightDepth,
            0.0..0.25,
            doc.lengths(),
            onChange = doc::setHeightDepth,
        )
    }
}
