package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.LengthUnit
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SculptAlphaPreset
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.viewport.DittoDropdown
import com.isycat.ditto3d.viewport.FlatSegmentItem
import com.isycat.ditto3d.viewport.FlatSegmentedRail
import com.isycat.ditto3d.viewport.TippedFieldRow
import toolkit.ui.Checkbox
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.Metrics
import kotlin.math.sqrt

/**
 * Mode-gated Inspector with proper left/right inner padding, zero top gap, wide non-truncating
 * labels (`112.dp`), and NO bloated Readouts section (mesh telemetry hovers subtly over viewport).
 */
@Composable
internal fun InspectorContent(doc: Ditto3dDocument, modifier: Modifier = Modifier) {
    InspectorScrollArea(modifier) {
        val actionTool = doc.activeActionTool
        if (actionTool != null) {
            ActionToolInspectorPane(doc, actionTool)
        } else {
            when (doc.state.macroMode) {
                MacroMode.Uv -> UvInspectorSections(doc)
                MacroMode.Rig -> RigInspectorSections(doc)
                else -> when (doc.state.toolMode) {
                    ModelToolMode.MeshEdit -> MeshEditInspectorSections(doc)
                    ModelToolMode.Sculpt -> SculptBrushSection(doc)
                    ModelToolMode.Paint -> PaintStudioSections(doc)
                }
            }
        }
    }
}

private const val EQUILATERAL_DENSITY_NUM = 4.0
private const val SQRT_3 = 1.7320508075688772
private const val MIN_DYNTOPO_EDGE_M = 0.0005f
private const val MAX_DYNTOPO_EDGE_M = 0.40f

private fun edgeMetersToDensity(edgeMeters: Float, unit: LengthUnit): Float {
    val eUnit = (edgeMeters / unit.metersPerUnit.toFloat()).coerceAtLeast(1e-5f)
    return (EQUILATERAL_DENSITY_NUM / (SQRT_3 * eUnit * eUnit)).toFloat()
}

private fun densityToEdgeMeters(density: Float, unit: LengthUnit): Float {
    val eUnit = sqrt(EQUILATERAL_DENSITY_NUM / (SQRT_3 * density.toDouble().coerceAtLeast(1e-8)))
    return (eUnit * unit.metersPerUnit).toFloat().coerceIn(MIN_DYNTOPO_EDGE_M, MAX_DYNTOPO_EDGE_M)
}

private fun densityRangeFor(unit: LengthUnit): ClosedFloatingPointRange<Double> =
    edgeMetersToDensity(MAX_DYNTOPO_EDGE_M, unit).toDouble()..edgeMetersToDensity(MIN_DYNTOPO_EDGE_M, unit).toDouble()

/**
 * Sculpt brush settings ONLY (brush selection lives in the ActionBar; mesh operations live in the
 * top-bar Sculpt menu). Dynamic Detail appears only on brushes that support topology refinement and
 * uses absolute world-space surface density (`tris/mm²`, `tris/cm²`, `tris/m²`, `tris/in²`).
 */
@Composable
private fun SculptBrushSection(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    val unit = doc.state.projectSettings.lengthUnitOverride ?: doc.state.viewportPrefs.lengthUnit
    val canDyntopo = supportsDynamicDetail(doc.activeBrush)
    val maxRadius = maxSculptRadiusFor(doc).toDouble()
    InspectorSection(title = brushDisplayName(doc.activeBrush), icon = Icons.Raise) {
        if (doc.activeBrush == BrushKind.Mask) {
            TippedFieldRow(Ditto3dStrings.sculptMaskMode(), Ditto3dStrings.sculptMaskModeTip()) {
                FlatSegmentedRail(Modifier.weight(1f)) {
                    FlatSegmentItem(Ditto3dStrings.sculptMaskPaint(), !prefs.maskErase) {
                        doc.updateBrushPrefs { it.copy(maskErase = false) }
                    }
                    FlatSegmentItem(Ditto3dStrings.sculptMaskErase(), prefs.maskErase) {
                        doc.updateBrushPrefs { it.copy(maskErase = true) }
                    }
                }
            }
        }
        TippedFieldRow(Ditto3dStrings.brushRadius(), "World-space influence radius of the sculpt brush ([ / ] or Ctrl+Alt drag).") {
            DpiMatchedSlider(
                value = prefs.radius,
                range = MIN_SCULPT_RADIUS.toDouble()..maxRadius,
                onChange = { v -> doc.updateBrushPrefs { it.copy(radius = v) } },
                modifier = Modifier.weight(1f),
                decimals = 3,
                logScale = true,
            )
        }
        TippedFieldRow(Ditto3dStrings.brushStrength(), "Intensity of each brush dab; hold Shift to smooth or Ctrl to invert.") {
            DpiPercentSlider(prefs.strength, { v -> doc.updateBrushPrefs { it.copy(strength = v) } }, Modifier.weight(1f), 0.05..1.0)
        }
        TippedFieldRow(
            Ditto3dStrings.brushFalloff(),
            "Profile curve and hardness (0% soft taper to 100% hard plateau) from center to edge.",
        ) {
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                DittoDropdown(
                    selected = FalloffCurve.entries.getOrElse(prefs.falloffOrdinal) { FalloffCurve.Smooth },
                    options = FalloffCurve.entries,
                    label = { it.name },
                    onSelect = { curve -> doc.updateBrushPrefs { it.copy(falloffOrdinal = curve.ordinal) } },
                    modifier = Modifier.weight(1f),
                )
                DpiPercentSlider(
                    value = prefs.falloffHardness,
                    onChange = { h -> doc.updateBrushPrefs { it.copy(falloffHardness = h) } },
                    modifier = Modifier.weight(0.75f),
                )
            }
        }
        TippedFieldRow(
            Ditto3dStrings.brushSpacing(),
            "Distance between consecutive brush dabs as a percentage of brush radius. Lower values are smoother.",
        ) {
            DpiPercentSlider(prefs.strokeSpacing, { v ->
                doc.updateBrushPrefs { it.copy(strokeSpacing = v) }
            }, Modifier.weight(1f), 0.02..0.60)
        }
        TippedFieldRow(
            Ditto3dStrings.brushFrontFaces(),
            "Restrict sculpting to faces pointing toward the camera so thin walls do not pull through.",
        ) {
            Checkbox(prefs.frontFacesOnly, onChange = { on -> doc.updateBrushPrefs { it.copy(frontFacesOnly = on) } })
        }
        if (canDyntopo) {
            TippedFieldRow(
                Ditto3dStrings.brushDyntopo(),
                "Automatically subdivides or collapses triangles under the brush to maintain a fixed world-space polygon density (tris/${unit.suffix}²).",
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(prefs.dyntopoEnabled, onChange = { on -> doc.updateBrushPrefs { it.copy(dyntopoEnabled = on) } })
                    if (prefs.dyntopoEnabled) {
                        val density = edgeMetersToDensity(prefs.dyntopoDetailSize, unit)
                        DpiMatchedSlider(
                            value = density,
                            range = densityRangeFor(unit),
                            onChange = { nextDensity ->
                                doc.updateBrushPrefs { it.copy(dyntopoDetailSize = densityToEdgeMeters(nextDensity, unit)) }
                            },
                            modifier = Modifier.weight(1f),
                            suffix = " tris/${unit.suffix}²",
                            logScale = true,
                        )
                    }
                }
            }
            if (prefs.dyntopoEnabled) {
                TippedFieldRow(
                    "Align Edges",
                    "Aligns newly created Dynamic Detail edges along the brush stroke direction to reduce jagged ridges.",
                ) {
                    DpiPercentSlider(
                        value = prefs.topologyRake,
                        onChange = { v -> doc.updateBrushPrefs { it.copy(topologyRake = v) } },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
        TippedFieldRow(
            Ditto3dStrings.sculptAlphaStencil(),
            "Grayscale stamp mask modulating the brush shape: pick a preset or load any PNG, WebP, or TGA image.",
        ) {
            val customAlpha = prefs.customAlphaName
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (customAlpha != null) {
                    Label(
                        text = customAlpha,
                        style = LocalType.current.small,
                        color = LocalColors.current.text,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(Icons.Close, Ditto3dStrings.clearSculptAlpha(), size = 20.dp, iconSize = 10.dp) {
                        doc.applyAlphaPreset(SculptAlphaPreset.None)
                    }
                } else {
                    DittoDropdown(
                        selected = prefs.alphaPreset,
                        options = SculptAlphaPreset.entries,
                        label = { it.name },
                        onSelect = { preset -> doc.applyAlphaPreset(preset) },
                        modifier = Modifier.weight(1f),
                    )
                }
                IconButton(Icons.Directory, Ditto3dStrings.pickAlphaImage(), size = Metrics.fieldHeight, iconSize = 12.dp) {
                    doc.pickAndLoadSculptAlpha()
                }
            }
        }
        TippedFieldRow(
            "Lazy Mouse",
            "Trails the brush smoothly behind your pointer to eliminate hand jitter on long curves (0% = off).",
        ) {
            DpiPercentSlider(
                value = prefs.lazyMouseSmoothing,
                onChange = { v -> doc.updateBrushPrefs { it.copy(lazyMouseSmoothing = v) } },
                modifier = Modifier.weight(1f),
                range = 0.0..0.90,
            )
        }
        InspectorSubsection(title = Ditto3dStrings.paintDynamics()) {
            SculptBrushDynamicsRows(doc)
        }
    }
    SculptAutoMaskSection(doc)
    FaceGroupsSection(doc, ModelToolMode.Sculpt)
    ZbrushSculptLayersSection(doc)
}

@Composable
private fun SculptBrushDynamicsRows(doc: Ditto3dDocument) {
    val prefs = doc.state.brushPrefs
    TippedFieldRow(Ditto3dStrings.sculptSizeJitter(), Ditto3dStrings.sculptSizeJitterTip()) {
        DpiPercentSlider(prefs.sizeJitter, { v -> doc.updateBrushPrefs { it.copy(sizeJitter = v) } }, Modifier.weight(1f))
    }
    TippedFieldRow(Ditto3dStrings.sculptStrengthJitter(), Ditto3dStrings.sculptStrengthJitterTip()) {
        DpiPercentSlider(prefs.strengthJitter, { v -> doc.updateBrushPrefs { it.copy(strengthJitter = v) } }, Modifier.weight(1f))
    }
    TippedFieldRow(Ditto3dStrings.sculptScatter(), Ditto3dStrings.sculptScatterTip()) {
        DpiPercentSlider(prefs.scatter, { v -> doc.updateBrushPrefs { it.copy(scatter = v) } }, Modifier.weight(1f))
    }
}

@Composable
internal fun MeshEditToolSections(doc: Ditto3dDocument) {
    InspectorSection(title = "Selection", icon = Ditto3dActionIcons.selectTool) {
        TippedFieldRow(
            "Select Through",
            "Include back-facing and occluded vertices, edges, and faces inside Box, Circle, and Lasso selections.",
        ) {
            Checkbox(doc.state.viewportPrefs.xraySelection, onChange = { on ->
                doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(xraySelection = on))
                doc.requestRender()
            })
        }
        if (doc.state.selectTool == SelectToolKind.Circle) {
            TippedFieldRow(Ditto3dStrings.selectBrushRadius(), "Screen-space radius of the Circle Select brush ([ / ]).") {
                DpiMatchedSlider(
                    value = doc.state.viewportPrefs.brushSelectRadiusPx,
                    range = 8.0..200.0,
                    onChange = { v ->
                        doc.state = doc.state.copy(viewportPrefs = doc.state.viewportPrefs.copy(brushSelectRadiusPx = v))
                    },
                    modifier = Modifier.weight(1f),
                    decimals = 0,
                    suffix = " px",
                )
            }
        }
    }
    FaceGroupsSection(doc, ModelToolMode.MeshEdit)
    val prop = doc.state.proportionalEdit
    InspectorSection(title = Ditto3dStrings.editSectionProportional(), icon = Icons.Smooth) {
        TippedFieldRow(
            Ditto3dStrings.editPropEnabled(),
            "Smoothly pull neighboring unselected geometry when transforming in Edit mode (O).",
        ) {
            Checkbox(prop.enabled, onChange = { on ->
                doc.state = doc.state.copy(proportionalEdit = prop.copy(enabled = on))
            })
        }
        if (prop.enabled) {
            TippedFieldRow(Ditto3dStrings.editPropRadius(), "World-space falloff radius for proportional editing.") {
                DpiMatchedSlider(prop.radius, 0.1..4.0, { v ->
                    doc.state = doc.state.copy(proportionalEdit = prop.copy(radius = v))
                }, Modifier.weight(1f))
            }
            TippedFieldRow(Ditto3dStrings.brushFalloff(), "Falloff curve shaping how strongly neighbors follow the selection.") {
                DittoDropdown(
                    selected = FalloffCurve.entries.getOrElse(prop.falloffOrdinal) { FalloffCurve.Smooth },
                    options = FalloffCurve.entries,
                    label = { it.name },
                    onSelect = { c -> doc.state = doc.state.copy(proportionalEdit = prop.copy(falloffOrdinal = c.ordinal)) },
                    modifier = Modifier.weight(1f),
                )
            }
            TippedFieldRow(
                Ditto3dStrings.editPropConnected(),
                "Restrict proportional falloff to topologically connected mesh islands only.",
            ) {
                Checkbox(prop.connectedOnly, onChange = { on ->
                    doc.state = doc.state.copy(proportionalEdit = prop.copy(connectedOnly = on))
                })
            }
        }
    }
}

internal fun brushDisplayName(kind: BrushKind): String = when (kind) {
    BrushKind.Draw -> Ditto3dStrings.brushDraw()
    BrushKind.Clay -> Ditto3dStrings.brushClay()
    BrushKind.ClayStrips -> Ditto3dStrings.brushClayStrips()
    BrushKind.Inflate -> Ditto3dStrings.brushInflate()
    BrushKind.Smooth -> Ditto3dStrings.brushSmooth()
    BrushKind.Grab -> Ditto3dStrings.brushGrab()
    BrushKind.Pinch -> Ditto3dStrings.brushPinch()
    BrushKind.Crease -> Ditto3dStrings.brushCrease()
    BrushKind.Flatten -> Ditto3dStrings.brushFlatten()
    BrushKind.Scrape -> Ditto3dStrings.brushScrape()
    BrushKind.Fill -> Ditto3dStrings.brushFill()
    BrushKind.Mask -> Ditto3dStrings.brushMask()
    BrushKind.Elastic -> Ditto3dStrings.brushElastic()
    BrushKind.SnakeHook -> Ditto3dStrings.brushSnakeHook()
    BrushKind.Twist -> Ditto3dStrings.brushTwist()
    BrushKind.SlideRelax -> Ditto3dStrings.brushSlideRelax()
    BrushKind.DrawSharp -> Ditto3dStrings.brushDrawSharp()
    BrushKind.Layer -> Ditto3dStrings.brushLayer()
    BrushKind.Thumb -> Ditto3dStrings.brushThumb()
    BrushKind.Nudge -> Ditto3dStrings.brushNudge()
    BrushKind.Blob -> Ditto3dStrings.brushBlob()
    BrushKind.Pose -> Ditto3dStrings.brushPose()
    BrushKind.Cloth -> Ditto3dStrings.brushCloth()
    BrushKind.Simplify -> Ditto3dStrings.brushSimplify()
    else -> kind.name
}

internal fun supportsDynamicDetail(brush: BrushKind): Boolean = brush in setOf(
    BrushKind.Draw,
    BrushKind.DrawSharp,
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
    BrushKind.Simplify,
)
