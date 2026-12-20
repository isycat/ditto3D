package com.isycat.ditto3d.viewport

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.isycat.ditto3d.core.OrbitAbout
import com.isycat.ditto3d.core.ProjectionMode
import com.isycat.ditto3d.core.ShadingMode
import toolkit.ui.IconButton
import toolkit.ui.Icons
import toolkit.ui.Label
import toolkit.ui.LocalColors
import toolkit.ui.LocalType
import toolkit.ui.MenuItem

data class ViewMenuLabels(
    val viewTooltip: String = "View",
    val orthographic: String = "Orthographic",
    val perspective: String = "Perspective",
    val perspWithOrthoFaces: String = "Perspective with Ortho Faces",
    val orthoWhenFaceOn: String = "Ortho when orbited face-on",
    val orbitSelection: String = "Orbit: Selection",
    val orbitCursor: String = "Orbit: Cursor",
    val orbitView: String = "Orbit: View",
    val shadingStudio: String = "Studio PBR",
    val shadingSculptClay: String = "Sculpt Clay",
    val shadingSolidSimple: String = "Simple Solid",
    val shadingMatCap: String = "MatCap",
    val shadingWireframe: String = "Wireframe",
    val shadingXRay: String = "X-Ray",
    val grid: String = "Grid",
    val wireframeOverlay: String = "Wireframe Overlay",
    val bloom: String = "Bloom",
    val heightDisplacement: String = "Height Displacement",
    val heightDisplacementDepth: String = "Depth",
    val texture2dView: String = "2D Texture View",
    val channelTitle: String = "Channel",
    val channelLabels: Map<PbrChannelSolo, String> = emptyMap(),
    val resetLayout: String = "Reset Panel Layout",
    val resetView: String = "Reset View",
    val resetShortcut: String? = "F",
)

data class ViewMenuActions(
    val projection: ProjectionMode,
    val orthoWhenFaceOn: Boolean,
    val orbitAbout: OrbitAbout,
    val shading: ShadingMode,
    val channelSolo: PbrChannelSolo = PbrChannelSolo.Lit,
    val customChannelSolo: String? = null,
    val customChannels: List<String> = emptyList(),
    val showGrid: Boolean,
    val showWireframeOverlay: Boolean,
    val bloom: Boolean = true,
    val heightDisplacement: Boolean = true,
    val heightDisplacementScale: Float = 0.04f,
    val show2dTextureView: Boolean? = null,
    val labels: ViewMenuLabels = ViewMenuLabels(),
    val onSetProjection: (ProjectionMode) -> Unit,
    val onToggleOrthoWhenFaceOn: () -> Unit,
    val onSetOrbitAbout: (OrbitAbout) -> Unit,
    val onSetShading: (ShadingMode) -> Unit,
    val onSetChannelSolo: ((PbrChannelSolo) -> Unit)? = null,
    val onSetCustomChannelSolo: ((String?) -> Unit)? = null,
    val onToggleGrid: () -> Unit,
    val onToggleWireframeOverlay: () -> Unit,
    val onToggleBloom: () -> Unit = {},
    val onToggleHeightDisplacement: () -> Unit = {},
    val onSetHeightDisplacementScale: ((Float) -> Unit)? = null,
    val onToggle2dTextureView: (() -> Unit)? = null,
    val onResetLayout: (() -> Unit)? = null,
    val onResetView: () -> Unit,
)

object ViewMenuDefaults {
    val BUTTON_SIZE = 34.dp
    val ICON_SIZE = 20.dp
}

/**
 * Bottom-right View Menu matching dittoCAD's `ViewMenu` (`Viewing.kt`):
 * eye button over the viewport opening Projection (including Perspective with Ortho Faces +
 * Ortho when orbited face-on), Orbit around (Selection / Cursor / View), Shading, Grid,
 * Wireframe Overlay, and Reset View.
 */
@Composable
fun ViewportViewMenu(actions: ViewMenuActions, modifier: Modifier = Modifier) {
    var open by remember { mutableStateOf(false) }
    val l = actions.labels

    Box(modifier) {
        IconButton(
            icon = Icons.Eye,
            tooltip = l.viewTooltip,
            selected = open,
            size = ViewMenuDefaults.BUTTON_SIZE,
            iconSize = ViewMenuDefaults.ICON_SIZE,
            onClick = { open = !open },
        )
        if (open) {
            val items = buildList {
                add(
                    MenuItem(l.orthographic, checked = actions.projection == ProjectionMode.Orthographic) {
                        actions.onSetProjection(ProjectionMode.Orthographic)
                    },
                )
                add(
                    MenuItem(l.perspective, checked = actions.projection == ProjectionMode.Perspective) {
                        actions.onSetProjection(ProjectionMode.Perspective)
                    },
                )
                add(
                    MenuItem(
                        l.perspWithOrthoFaces,
                        checked = actions.projection == ProjectionMode.PerspectiveWithOrthoFaces,
                    ) { actions.onSetProjection(ProjectionMode.PerspectiveWithOrthoFaces) },
                )
                if (actions.projection == ProjectionMode.PerspectiveWithOrthoFaces) {
                    add(
                        MenuItem(l.orthoWhenFaceOn, checked = actions.orthoWhenFaceOn) {
                            actions.onToggleOrthoWhenFaceOn()
                        },
                    )
                }
                add(MenuItem.SEPARATOR)
                add(
                    MenuItem(l.orbitSelection, checked = actions.orbitAbout == OrbitAbout.Selection) {
                        actions.onSetOrbitAbout(OrbitAbout.Selection)
                    },
                )
                add(
                    MenuItem(l.orbitCursor, checked = actions.orbitAbout == OrbitAbout.Cursor) {
                        actions.onSetOrbitAbout(OrbitAbout.Cursor)
                    },
                )
                add(
                    MenuItem(l.orbitView, checked = actions.orbitAbout == OrbitAbout.View) {
                        actions.onSetOrbitAbout(OrbitAbout.View)
                    },
                )
                add(MenuItem.SEPARATOR)
                add(
                    MenuItem(l.shadingStudio, checked = actions.shading == ShadingMode.StudioPbr) {
                        actions.onSetShading(ShadingMode.StudioPbr)
                    },
                )
                add(
                    MenuItem(l.shadingSculptClay, checked = actions.shading == ShadingMode.SculptClay) {
                        actions.onSetShading(ShadingMode.SculptClay)
                    },
                )
                add(
                    MenuItem(l.shadingSolidSimple, checked = actions.shading == ShadingMode.SolidSimple) {
                        actions.onSetShading(ShadingMode.SolidSimple)
                    },
                )
                add(
                    MenuItem(l.shadingMatCap, checked = actions.shading == ShadingMode.MatCap) {
                        actions.onSetShading(ShadingMode.MatCap)
                    },
                )
                add(
                    MenuItem(l.shadingWireframe, checked = actions.shading == ShadingMode.Wireframe) {
                        actions.onSetShading(ShadingMode.Wireframe)
                    },
                )
                add(
                    MenuItem(l.shadingXRay, checked = actions.shading == ShadingMode.XRay) {
                        actions.onSetShading(ShadingMode.XRay)
                    },
                )
                val setChannel = actions.onSetChannelSolo
                if (setChannel != null) {
                    val customSetter = actions.onSetCustomChannelSolo
                    val channelItems = buildList {
                        for (ch in PbrChannelSolo.entries) {
                            add(
                                MenuItem(
                                    label = l.channelLabels[ch] ?: ch.name,
                                    checked = actions.customChannelSolo == null && actions.channelSolo == ch,
                                ) { setChannel(ch) },
                            )
                        }
                        if (actions.customChannels.isNotEmpty() && customSetter != null) {
                            add(MenuItem.SEPARATOR)
                            for (name in actions.customChannels) {
                                add(
                                    MenuItem(
                                        label = name,
                                        checked = actions.customChannelSolo == name,
                                    ) { customSetter(name) },
                                )
                            }
                        }
                    }
                    add(MenuItem(label = l.channelTitle, children = channelItems))
                }
                add(MenuItem.SEPARATOR)
                add(MenuItem(l.grid, checked = actions.showGrid) { actions.onToggleGrid() })
                add(MenuItem(l.wireframeOverlay, checked = actions.showWireframeOverlay) { actions.onToggleWireframeOverlay() })
                add(MenuItem(l.bloom, checked = actions.bloom) { actions.onToggleBloom() })
                add(MenuItem(l.heightDisplacement, checked = actions.heightDisplacement) { actions.onToggleHeightDisplacement() })
                val toggle2d = actions.onToggle2dTextureView
                if (toggle2d != null) {
                    add(MenuItem(l.texture2dView, checked = actions.show2dTextureView == true) { toggle2d() })
                }
                add(MenuItem.SEPARATOR)
                actions.onResetLayout?.let { reset ->
                    add(MenuItem(l.resetLayout) { reset() })
                }
                add(MenuItem(l.resetView, shortcut = l.resetShortcut) { actions.onResetView() })
            }
            val setDispScale = actions.onSetHeightDisplacementScale
            val dispFooter: (@Composable () -> Unit)? = if (actions.heightDisplacement && setDispScale != null) {
                {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Label(l.heightDisplacementDepth, style = LocalType.current.small, color = LocalColors.current.textSecondary)
                        DittoSliderField(
                            value = actions.heightDisplacementScale,
                            range = 0f..0.25f,
                            onChange = setDispScale,
                            decimals = 3,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            } else {
                null
            }
            ActionBarPopupMenu(onDismiss = { open = false }, items = items, alignEnd = true, footer = dispFooter)
        }
    }
}
