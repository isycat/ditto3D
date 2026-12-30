package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Kind
import com.isycat.compose.ditto.Measure
import com.isycat.compose.ditto.Option
import com.isycat.compose.ditto.PanelSpec
import com.isycat.compose.ditto.Pick
import com.isycat.compose.ditto.PickField
import com.isycat.compose.ditto.PropertyRow
import com.isycat.compose.ditto.SelectField
import com.isycat.compose.ditto.SubSection
import com.isycat.compose.ditto.Switch
import com.isycat.compose.ditto.Text
import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SculptAlphaPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.FalloffCurve
import toolkit.ui.Icons
import kotlin.math.sqrt

/** The brush and the sculpt layers, with the face groups only under the brush that paints them. */
internal fun sculptPanels(doc: Ditto3dDocument): List<PanelSpec> = listOfNotNull(
    workspacePanel(PanelKey.SculptBrush, sculptBrushLabel(doc.activeBrush), Icons.Raise) { SculptBrushRows(doc) },
    sculptLayersPanel(doc),
    if (doc.activeBrush == BrushKind.FaceSet) faceGroupsPanel(doc, ModelToolMode.Sculpt) else null,
)

private const val EQUILATERAL_DENSITY_NUM = 4.0
private const val SQRT_3 = 1.7320508075688772
internal const val MIN_DYNTOPO_EDGE_M = 0.00001f
internal const val MAX_DYNTOPO_EDGE_M = 0.40f
internal const val LEAST_FLOOD_FILL_EDGE_M = 0.0005f
private const val MOST_EDGES_PER_RADIUS = 700f
private const val FEW_EDGES_PER_RADIUS = 4f
private const val MANY_EDGES_PER_RADIUS = 200f

/** The edge length that dynamic detail cuts to under a brush of [radius]. A wide brush can't ask for the finest one, which no memory holds. */
internal fun dynamicDetailEdge(detailSize: Float, radius: Float): Float =
    detailSize.coerceAtLeast(radius / MOST_EDGES_PER_RADIUS).coerceIn(MIN_DYNTOPO_EDGE_M, MAX_DYNTOPO_EDGE_M)

private fun edgeMetersToDensity(edgeMeters: Float, unit: LengthUnit): Float {
    val eUnit = (edgeMeters / unit.metersPerUnit.toFloat()).coerceAtLeast(1e-9f)
    return (EQUILATERAL_DENSITY_NUM / (SQRT_3 * eUnit * eUnit)).toFloat()
}

private fun densityToEdgeMeters(density: Float, unit: LengthUnit): Float {
    val eUnit = sqrt(EQUILATERAL_DENSITY_NUM / (SQRT_3 * density.toDouble().coerceAtLeast(1e-8)))
    return (eUnit * unit.metersPerUnit).toFloat().coerceIn(MIN_DYNTOPO_EDGE_M, MAX_DYNTOPO_EDGE_M)
}

/** The densities that the field of a brush of [radius] fills for: from four edges along the radius to two hundred. */
private fun usualDensities(radius: Float, unit: LengthUnit): ClosedFloatingPointRange<Double> {
    val densityOf = { edges: Float -> edgeMetersToDensity(radius / edges, unit).toDouble() }
    return densityOf(FEW_EDGES_PER_RADIUS)..densityOf(MANY_EDGES_PER_RADIUS)
}

private fun densityRangeFor(unit: LengthUnit): ClosedFloatingPointRange<Double> =
    edgeMetersToDensity(MAX_DYNTOPO_EDGE_M, unit).toDouble()..edgeMetersToDensity(MIN_DYNTOPO_EDGE_M, unit).toDouble()

/**
 * The settings of the sculpt brush. Dynamic detail is there only for brushes that can refine the mesh, and counts
 * triangles per area of the surface.
 */
@Composable
private fun SculptBrushRows(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    LengthRow(
        name = Ditto3dStrings.brushRadius(),
        tip = Ditto3dStrings.brushRadiusTip(),
        hints = brushRadiusHints(),
        meters = prefs.radius,
        onChange = { v -> doc.updateBrushPrefs { it.copy(radius = v) } },
        range = MIN_BRUSH_RADIUS..maxSculptRadiusFor(doc),
        length = doc.sceneLength(),
    )
    PercentRow(
        name = Ditto3dStrings.brushStrength(),
        tip = Ditto3dStrings.brushStrengthTip(),
        hints = listOf(
            KeyHint(listOf("Shift"), Ditto3dStrings.brushHoldSmooth()),
            KeyHint(listOf("Ctrl"), Ditto3dStrings.brushHoldInvert()),
        ),
        value = prefs.strength,
        onChange = { v -> doc.updateBrushPrefs { it.copy(strength = v) } },
        range = 0.05..1.0,
    )
    FalloffRow(doc)
    PercentRow(
        name = Ditto3dStrings.brushSpacing(),
        tip = "Distance between consecutive brush dabs as a percentage of brush radius. Lower values are smoother.",
        value = prefs.strokeSpacing,
        onChange = { v -> doc.updateBrushPrefs { it.copy(strokeSpacing = v) } },
        range = 0.02..0.60,
    )
    if (canSpareBackFaces(doc.activeBrush)) {
        TippedSwitchRow(
            name = Ditto3dStrings.brushFrontFaces(),
            tip = "Restrict sculpting to faces pointing toward the camera so thin walls do not pull through.",
            on = prefs.frontFacesOnly,
            onChange = { on -> doc.updateBrushPrefs { it.copy(frontFacesOnly = on) } },
        )
    }
    if (supportsDynamicDetail(doc.activeBrush)) DynamicDetailRows(doc)
    AlphaStencilRow(doc)
    PercentRow(
        name = "Lazy mouse",
        tip = "Trails the brush smoothly behind your pointer to eliminate hand jitter on long curves (0% = off).",
        value = prefs.lazyMouseSmoothing,
        onChange = { v -> doc.updateBrushPrefs { it.copy(lazyMouseSmoothing = v) } },
        range = 0.0..0.90,
    )
    SubSection(Ditto3dStrings.paintDynamics(), Ditto3dActionIcons.dynamics) {
        SculptBrushDynamicsRows(doc)
    }
}

@Composable
private fun FalloffRow(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    val name = Ditto3dStrings.brushFalloff()
    PropertyRow(name, tip = "Profile curve and hardness (0% soft taper to 100% hard plateau) from center to edge.") {
        SelectField(
            options = FalloffCurve.entries.map { Option(it, it.name) },
            chosen = FalloffCurve.entries.getOrElse(prefs.falloffOrdinal) { FalloffCurve.Smooth },
            onChoose = { curve -> doc.updateBrushPrefs { it.copy(falloffOrdinal = curve.ordinal) } },
            name = name,
            modifier = Modifier.weight(falloffCurveShare()),
        )
        PercentField(
            name = Ditto3dStrings.brushFalloffHardness(),
            value = prefs.falloffHardness,
            onChange = { h -> doc.updateBrushPrefs { it.copy(falloffHardness = h) } },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun DynamicDetailRows(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    val unit = doc.state.projectSettings.lengthUnitOverride ?: doc.state.viewportPrefs.lengthUnit
    val name = Ditto3dStrings.brushDyntopo()
    val tip = Ditto3dStrings.brushDyntopoTip()
    if (doc.keepsTopology) {
        PropertyRow(name, tip = tip) {
            Text(Ditto3dStrings.brushDyntopoOff(), style = Ditto.type.caption, color = Ditto.colors.onSurfaceVariant, lines = 2)
        }
        return
    }
    val remesh = doc.activeBrush == BrushKind.Remesh
    val on = prefs.hasDynamicDetail(doc.activeBrush)
    PropertyRow(
        name,
        tip = tip,
        changed = prefs.dyntopoDetailSize?.takeIf { on }?.let { "" },
        onBack = { doc.updateBrushPrefs { it.copy(dyntopoDetailSize = null) } },
    ) {
        if (on) {
            ScaledField(
                name = name,
                value = edgeMetersToDensity(prefs.detailEdge, unit).toDouble(),
                onChange = { density ->
                    doc.updateBrushPrefs { it.copy(dyntopoDetailSize = densityToEdgeMeters(density.toFloat(), unit)) }
                },
                range = densityRangeFor(unit),
                unit = Measure("tris/${unit.suffix}²", Kind.Other),
                modifier = Modifier.weight(1f),
                filled = usualDensities(prefs.radius, unit),
            )
        } else {
            Spacer(Modifier.weight(1f))
        }
        Switch(on, { set -> doc.updateBrushPrefs { it.copy(dyntopoEnabled = set) } }, name, enabled = !remesh)
    }
    if (remesh) {
        val onlyLower = Ditto3dStrings.brushRemeshOnlyLower()
        PropertyRow(onlyLower, tip = Ditto3dStrings.brushRemeshOnlyLowerTip()) {
            Spacer(Modifier.weight(1f))
            Switch(prefs.remeshOnlyLowers, { on -> doc.updateBrushPrefs { it.copy(remeshOnlyLowers = on) } }, onlyLower)
        }
    } else if (prefs.dyntopoEnabled) {
        PercentRow(
            name = "Align edges",
            tip = "Aligns newly created dynamic detail edges along the brush stroke direction to reduce jagged ridges.",
            value = prefs.topologyRake,
            onChange = { v -> doc.updateBrushPrefs { it.copy(topologyRake = v) } },
        )
    }
}

/** An alpha to choose: one of the app's, or the image that was loaded. */
private sealed interface StencilChoice {
    data class Preset(val preset: SculptAlphaPreset) : StencilChoice

    data object OwnImage : StencilChoice
}

private val PRESET_ALPHAS: List<Pick<StencilChoice>> by lazy {
    SculptAlphaPreset.entries.map { preset ->
        val stamp = generateAlphaStamp(preset)?.let { alphaPicture(it, ALPHA_TEX_SIZE, ALPHA_TEX_SIZE) }
        Pick(StencilChoice.Preset(preset), preset.name) { AlphaPicture(stamp) }
    }
}

@Composable
private fun AlphaStencilRow(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    val name = Ditto3dStrings.sculptAlphaStencil()
    val ownName = prefs.customAlphaName
    val alphas = remember(ownName, doc.interaction.sculptSetup.ownStencil) {
        if (ownName == null) return@remember PRESET_ALPHAS
        val picture = doc.interaction.sculptSetup.ownStencil?.run { alphaPicture(pixels, width, height) }
        PRESET_ALPHAS + Pick<StencilChoice>(StencilChoice.OwnImage, ownName) { AlphaPicture(picture) }
    }
    PropertyRow(name, tip = "Grayscale stamp mask modulating the brush shape: pick a preset or load any PNG, WebP, or TGA image.") {
        PickField(
            all = alphas,
            chosen = if (ownName != null) StencilChoice.OwnImage else StencilChoice.Preset(prefs.alphaPreset),
            onPick = { choice -> if (choice is StencilChoice.Preset) doc.applyAlphaPreset(choice.preset) },
            name = name,
            search = Ditto3dStrings.searchAlphas(),
            modifier = Modifier.weight(1f),
            onLoadFile = { doc.pickAndLoadSculptAlpha() },
        )
    }
}

@Composable
private fun SculptBrushDynamicsRows(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    PercentRow(Ditto3dStrings.sculptSizeJitter(), Ditto3dStrings.sculptSizeJitterTip(), prefs.sizeJitter, { v ->
        doc.updateBrushPrefs { it.copy(sizeJitter = v) }
    })
    PercentRow(Ditto3dStrings.sculptStrengthJitter(), Ditto3dStrings.sculptStrengthJitterTip(), prefs.strengthJitter, { v ->
        doc.updateBrushPrefs { it.copy(strengthJitter = v) }
    })
    PercentRow(Ditto3dStrings.sculptScatter(), Ditto3dStrings.sculptScatterTip(), prefs.scatter, { v ->
        doc.updateBrushPrefs { it.copy(scatter = v) }
    })
}

/** Whether dynamic detail is on for [brush]. Remesh is made of it, so it needs no switch. */
internal fun BrushPreferencesState.hasDynamicDetail(brush: BrushKind): Boolean = dyntopoEnabled || brush == BrushKind.Remesh

/** The brushes that split and merge triangles while dynamic detail is on: the same ones as in Blender. */
internal fun supportsDynamicDetail(brush: BrushKind): Boolean = brush in setOf(
    BrushKind.Draw,
    BrushKind.Clay,
    BrushKind.ClayStrips,
    BrushKind.Inflate,
    BrushKind.Crease,
    BrushKind.Flatten,
    BrushKind.Scrape,
    BrushKind.Fill,
    BrushKind.Pinch,
    BrushKind.Blob,
    BrushKind.SnakeHook,
    BrushKind.Nudge,
    BrushKind.MultiPlaneScrape,
    BrushKind.SceneProject,
    BrushKind.Remesh,
)
