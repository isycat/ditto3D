package com.isycat.ditto3d.viewport

import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.ShadingMode

data class ViewportRenderRequest(
    val width: Int,
    val height: Int,
    val camera: OrbitCamera,
    val meshes: List<RenderMeshInput>,
    val shading: ShadingMode = ShadingMode.StudioPbr,
    val showGrid: Boolean = true,
    val grid: GridStyle = ViewportPalette.grid,
    /** How strong the edges over the shaded model are. At 0 they are not made at all. */
    val wireframe: Float = 0f,
    val editContext: EditContext = EditContext.Scene,
    val inSubEdit: Boolean = false,
    val channelSolo: PbrChannelSolo = PbrChannelSolo.Lit,
    val showMaterialBumps: Boolean = true,
    val bloom: Boolean = true,
    val heightDisplacementScale: Float = 0f,
    val sculptCursor: SculptCursorState? = null,
    val symmetryOverlay: SymmetryPlaneOverlay? = null,
    val constructionOverlays: List<ConstructionOverlayItem> = emptyList(),
    val planeCuts: List<PlaneCut> = emptyList(),
)
