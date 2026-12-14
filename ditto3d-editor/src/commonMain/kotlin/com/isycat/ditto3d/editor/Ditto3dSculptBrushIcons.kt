package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.ditto3d.kernel.BrushKind
import toolkit.ui.Icons

/**
 * Complete 24-brush sculpt icon set + overflow ellipsis, all built strictly with `Icons.line(...)`
 * on the 24x24 grid (`3.5..20.5`) so every single stroke width matches `toolkit.ui.Icons` identically.
 */
object Ditto3dSculptBrushIcons {
    /** Horizontal ellipsis (`•••`) for overflow brush menu — never a `+` sign. */
    val moreEllipsis: ImageVector = Icons.line(
        "M6.0,12.0 m-1.1,0 a1.1,1.1 0 1,0 2.2,0 a1.1,1.1 0 1,0 -2.2,0",
        "M12.0,12.0 m-1.1,0 a1.1,1.1 0 1,0 2.2,0 a1.1,1.1 0 1,0 -2.2,0",
        "M18.0,12.0 m-1.1,0 a1.1,1.1 0 1,0 2.2,0 a1.1,1.1 0 1,0 -2.2,0",
    )

    /** Smooth dome rising from surface under an angled sculpting stylus (Blender Draw / ZBrush Standard). */
    val draw: ImageVector = Icons.line(
        "M3.5,18.8 C7.0,18.8 8.4,11.0 12.0,11.0 C15.6,11.0 17.0,18.8 20.5,18.8",
        "M12.2,10.2 L14.4,5.8 L19.2,3.8 L16.8,8.4 Z",
    )

    /** Sharp triangular ridge rising from baseline (Blender Draw Sharp). */
    val drawSharp: ImageVector = Icons.line(
        "M3.5,19.0 L7.8,19.0 L12.0,8.2 L16.2,19.0 L20.5,19.0",
        "M12.0,8.2 L12.0,16.5",
        "M12.0,3.8 L12.0,6.0",
    )

    /** Flat-topped bevelled clay plateau laid over a surface (ZBrush Clay / Blender Clay). */
    val clay: ImageVector = Icons.line(
        "M3.5,19.0 L20.5,19.0",
        "M5.2,19.0 L7.6,10.2 L16.4,10.2 L18.8,19.0",
        "M8.6,14.5 L15.4,14.5",
    )

    /** Stacked offset rectangular clay ribbons (ZBrush ClayBuildup / Blender Clay Strips). */
    val clayStrips: ImageVector = Icons.line(
        "M4.2,7.4 L15.8,5.0 L19.8,7.6 L8.2,10.0 Z",
        "M4.2,12.6 L15.8,10.2 L19.8,12.8 L8.2,15.2 Z",
        "M4.2,17.8 L15.8,15.4 L19.8,18.0 L8.2,20.2 Z",
    )

    /** Central sphere expanding outward in all 4 diagonal directions (Blender/ZBrush Inflate). */
    val inflate: ImageVector = Icons.line(
        "M12.0,12.0 m-4.0,0 a4.0,4.0 0 1,0 8.0,0 a4.0,4.0 0 1,0 -8.0,0",
        "M8.6,8.6 L4.4,4.4",
        "M4.4,7.8 L4.4,4.4 L7.8,4.4",
        "M15.4,8.6 L19.6,4.4",
        "M16.2,4.4 L19.6,4.4 L19.6,7.8",
        "M8.6,15.4 L4.4,19.6",
        "M4.4,16.2 L4.4,19.6 L7.8,19.6",
        "M15.4,15.4 L19.6,19.6",
        "M16.2,19.6 L19.6,19.6 L19.6,16.2",
    )

    /** Silky parallel wave smoothing surface ripples (Toolkit Smooth). */
    val smooth: ImageVector = Icons.Smooth

    /** Curved surface lobe pulled outward by a bold grab arrow (Blender Grab / ZBrush Move). */
    val grab: ImageVector = Icons.line(
        "M3.8,18.6 C7.4,18.2 9.2,11.6 13.6,9.2 C15.2,8.4 16.0,10.4 14.8,12.2 C13.2,14.6 16.0,18.2 20.2,18.6",
        "M14.6,9.4 L19.6,4.4",
        "M15.8,4.4 L19.6,4.4 L19.6,8.2",
    )

    /** Deep V-groove carved downward into a surface by a vertical chisel (Blender Crease / DamStandard). */
    val crease: ImageVector = Icons.line(
        "M3.5,10.2 L8.2,10.2 L12.0,19.2 L15.8,10.2 L20.5,10.2",
        "M12.0,3.8 L12.0,13.0",
        "M9.6,10.6 L12.0,13.0 L14.4,10.6",
    )

    /** Horizontal spatula plane pressing a domed surface flat (Blender Flatten / TrimDynamic). */
    val flatten: ImageVector = Icons.line(
        "M4.2,19.2 C5.2,15.0 6.8,12.8 8.6,12.8 L15.4,12.8 C17.2,12.8 18.8,15.0 19.8,19.2",
        "M3.5,10.2 L20.5,10.2",
        "M12.0,3.8 L12.0,8.2",
        "M9.8,6.0 L12.0,8.2 L14.2,6.0",
    )

    /** Opposing horizontal arrows squeezing a central ridge razor-sharp (Blender/ZBrush Pinch). */
    val pinch: ImageVector = Icons.line(
        "M7.4,19.4 C10.4,17.2 11.4,12.0 12.0,5.2 C12.6,12.0 13.6,17.2 16.6,19.4",
        "M3.5,12.0 L8.8,12.0",
        "M6.6,9.8 L8.8,12.0 L6.6,14.2",
        "M20.5,12.0 L15.2,12.0",
        "M17.4,9.8 L15.2,12.0 L17.4,14.2",
    )

    /** Dense subdivided left triangles simplifying into an open coarse right triangle (Simplify). */
    val simplify: ImageVector = Icons.line(
        "M4.0,19.0 L12.0,4.5 L20.0,19.0 Z",
        "M12.0,4.5 L12.0,19.0",
        "M8.0,11.8 L12.0,11.8",
        "M6.0,15.4 L12.0,15.4",
        "M8.0,11.8 L12.0,15.4",
    )

    /** Half-hatched circle mask (matches Paint Mask for cross-mode recall). */
    val mask: ImageVector = Ditto3dActionIcons.brushMask

    /** Stretched rubber-band elastic volume with inner spring curve (Blender Elastic Deform). */
    val elastic: ImageVector = Icons.line(
        "M5.2,16.4 C3.4,12.8 6.8,6.8 11.6,5.2 C16.4,3.6 20.6,6.8 18.8,10.8 C17.0,14.8 13.4,19.6 8.6,18.6 C6.8,18.2 5.8,17.4 5.2,16.4 Z",
        "M8.2,14.6 C10.2,11.4 13.8,12.4 15.8,9.2",
    )

    /** Curling S-shaped tentacle/horn rising from a surface base (Blender/ZBrush Snake Hook). */
    val snakeHook: ImageVector = Icons.line(
        "M3.8,19.4 L15.4,19.4",
        "M5.6,19.4 C5.8,14.0 10.6,13.6 13.0,11.0 C15.2,8.6 14.6,4.8 17.8,4.6 C19.8,4.4 20.2,6.4 18.8,7.6 C17.0,9.0 17.2,12.6 14.2,15.2 C12.0,17.2 11.8,18.2 11.8,19.4",
    )

    /** Angled putty blade shaving a chamfer across a corner (Blender Scrape). */
    val scrape: ImageVector = Icons.line(
        "M4.4,19.4 L4.4,6.8 L12.4,6.8 L18.6,13.0 L18.6,19.4 Z",
        "M10.8,4.4 L20.4,14.0",
    )

    /** Concave valley filled level to the rim with downward drop arrow (Blender Fill). */
    val fill: ImageVector = Icons.line(
        "M3.8,10.0 L6.4,10.0 C7.2,17.2 16.8,17.2 17.6,10.0 L20.2,10.0",
        "M6.8,11.4 L17.2,11.4",
        "M12.0,4.0 L12.0,8.6",
        "M10.0,6.6 L12.0,8.6 L14.0,6.6",
    )

    /** Uniform-height stepped terrace layer over a base plane (ZBrush/Blender Layer). */
    val layer: ImageVector = Icons.line(
        "M3.5,18.8 L20.5,18.8",
        "M4.2,14.8 L8.5,14.8 L8.5,8.4 L15.5,8.4 L15.5,14.8 L19.8,14.8",
        "M12.0,8.4 L12.0,14.8",
    )

    /** Plump overhanging organic blob bulging above a baseline (Blender Blob). */
    val blob: ImageVector = Icons.line(
        "M3.8,19.2 L20.2,19.2",
        "M8.4,19.2 C5.2,16.4 4.8,10.0 8.2,7.0 C10.8,4.8 13.2,4.8 15.8,7.0 C19.2,10.0 18.8,16.4 15.6,19.2",
    )

    /** Spiral vortex swirl with directional arrowhead (Blender Rotate/Twist). */
    val twist: ImageVector = Icons.line(
        "M12.0,12.0 C12.0,10.4 13.8,10.0 14.8,11.2 C16.0,12.6 15.0,15.2 12.6,15.6 C9.4,16.2 7.2,13.4 7.6,10.0 C8.2,6.0 12.6,4.0 16.6,5.8 C18.2,6.5 19.2,7.8 19.8,9.2",
        "M17.2,8.8 L19.8,9.2 L20.0,6.5",
    )

    /** Rounded thumb sweeping sideways across clay (Blender Thumb). */
    val thumb: ImageVector = Icons.line(
        "M3.8,19.0 L20.2,19.0",
        "M5.8,13.6 C5.8,9.2 9.0,6.2 12.8,6.2 C16.0,6.2 18.4,8.6 18.4,11.8 C18.4,14.8 16.0,16.2 12.4,16.2 L7.6,16.2 C6.4,16.2 5.8,15.0 5.8,13.6 Z",
        "M13.2,8.8 C15.2,9.0 16.2,10.6 16.0,12.4",
    )

    /** Horizontal arrow nudging a surface ripple laterally along the plane (Blender Nudge). */
    val nudge: ImageVector = Icons.line(
        "M3.5,17.2 C7.5,17.2 9.2,11.4 12.2,11.4 C14.4,11.4 14.0,17.2 20.5,17.2",
        "M4.2,7.2 L16.2,7.2",
        "M13.5,4.8 L16.2,7.2 L13.5,9.6",
    )

    /** Curved topology patch with relaxed sliding ribs (Blender Slide Relax). */
    val slideRelax: ImageVector = Icons.line(
        "M4.8,7.2 C9.5,5.2 14.5,5.2 19.2,7.2 L19.2,17.2 C14.5,15.2 9.5,15.2 4.8,17.2 Z",
        "M9.6,6.0 L9.6,16.0",
        "M14.4,6.0 L14.4,16.0",
        "M12.0,11.2 m-1.4,0 a1.4,1.4 0 1,0 2.8,0 a1.4,1.4 0 1,0 -2.8,0",
    )

    /** Draped wavy fabric folds (Blender Cloth). */
    val cloth: ImageVector = Icons.line(
        "M4.2,6.2 C6.8,4.6 9.2,7.8 12.0,6.2 C14.8,4.6 17.2,7.8 19.8,6.2",
        "M4.2,18.2 C6.8,16.6 9.2,19.8 12.0,18.2 C14.8,16.6 17.2,19.8 19.8,18.2",
        "M4.2,6.2 L4.2,18.2",
        "M9.4,7.0 L9.4,18.8",
        "M14.6,5.6 L14.6,17.4",
        "M19.8,6.2 L19.8,18.2",
    )

    /** Articulated 2-segment skeletal limb hinge bending along an arc (Blender Pose). */
    val pose: ImageVector = Icons.line(
        "M6.2,19.5 L10.2,13.2",
        "M11.2,11.5 m-2.1,0 a2.1,2.1 0 1,0 4.2,0 a2.1,2.1 0 1,0 -4.2,0",
        "M13.2,10.4 L19.5,6.8",
        "M8.0,5.2 C10.8,3.8 14.0,4.2 16.0,5.8",
        "M14.2,6.2 L16.2,5.8 L15.6,3.8",
    )

    /** Open mesh rim edge with outward fold arrows (Blender Boundary). */
    val boundary: ImageVector = Icons.line(
        "M4.5,18.5 L4.5,7.0 L13.5,7.0",
        "M4.5,12.5 L11.5,12.5",
        "M13.5,7.0 C17.2,7.0 19.5,9.6 19.5,13.2 C19.5,16.4 17.4,18.5 14.2,18.5",
        "M16.2,15.8 L14.0,18.5 L16.8,20.0",
    )

    /** Dual angled chisel planes meeting along a sharp bevel edge (Blender Multi-plane Scrape). */
    val multiPlaneScrape: ImageVector = Icons.line(
        "M3.8,14.8 L12.0,6.6 L20.2,14.8",
        "M5.8,19.2 L12.0,13.0 L18.2,19.2",
        "M12.0,6.6 L12.0,13.0",
    )

    /** Patchwork face-set regions divided across a sculpted quad (Blender Face Set). */
    val faceSet: ImageVector = Icons.line(
        "M4.5,4.5 L19.5,4.5 L19.5,19.5 L4.5,19.5 Z",
        "M4.5,12.0 L13.5,12.0 L13.5,4.5",
        "M11.5,12.0 L11.5,19.5",
        "M13.5,14.5 L19.5,14.5",
    )

    /** Directional rays projecting a surface profile onto an underlying contour (Scene Project). */
    val sceneProject: ImageVector = Icons.line(
        "M4.2,6.2 L19.8,6.2",
        "M4.2,18.6 C8.4,15.2 15.6,15.2 19.8,18.6",
        "M7.5,8.2 L7.5,14.2",
        "M12.0,8.2 L12.0,13.4",
        "M16.5,8.2 L16.5,14.2",
    )

    /** Bone weight gradient disc with heat contour rings (Weight Paint). */
    val weightPaint: ImageVector = Icons.line(
        "M12.0,12.0 m-7.8,0 a7.8,7.8 0 1,0 15.6,0 a7.8,7.8 0 1,0 -15.6,0",
        "M12.0,12.0 m-4.4,0 a4.4,4.4 0 1,0 8.8,0 a4.4,4.4 0 1,0 -8.8,0",
        "M12.0,12.0 m-1.4,0 a1.4,1.4 0 1,0 2.8,0 a1.4,1.4 0 1,0 -2.8,0",
    )

    /** Color brush tip painting a polygon vertex corner (Vertex Paint). */
    val vertexPaint: ImageVector = Icons.line(
        "M4.8,18.8 L11.6,5.2 L19.2,18.8 Z",
        "M11.6,5.2 m-2.0,0 a2.0,2.0 0 1,0 4.0,0 a2.0,2.0 0 1,0 -4.0,0",
        "M9.4,15.2 L13.8,15.2",
    )

    /** Blended smudging stroke dragging color sideways (Paint Smear). */
    val paintSmear: ImageVector = Icons.line(
        "M4.2,16.8 C6.8,10.2 10.6,10.2 12.6,13.6 C14.6,17.0 17.6,15.8 19.8,10.4",
        "M5.2,9.0 L15.4,9.0",
        "M13.0,6.6 L15.4,9.0 L13.0,11.4",
    )

    fun forBrush(kind: BrushKind): ImageVector = when (kind) {
        BrushKind.Draw -> draw
        BrushKind.DrawSharp -> drawSharp
        BrushKind.Clay -> clay
        BrushKind.ClayStrips -> clayStrips
        BrushKind.Layer -> layer
        BrushKind.Inflate -> inflate
        BrushKind.Blob -> blob
        BrushKind.Smooth -> smooth
        BrushKind.Flatten -> flatten
        BrushKind.Scrape -> scrape
        BrushKind.Fill -> fill
        BrushKind.Pinch -> pinch
        BrushKind.Crease -> crease
        BrushKind.Grab -> grab
        BrushKind.Elastic -> elastic
        BrushKind.SnakeHook -> snakeHook
        BrushKind.Thumb -> thumb
        BrushKind.Nudge -> nudge
        BrushKind.Twist -> twist
        BrushKind.Pose -> pose
        BrushKind.Cloth -> cloth
        BrushKind.SlideRelax -> slideRelax
        BrushKind.Simplify -> simplify
        BrushKind.Mask -> mask
        BrushKind.Boundary -> boundary
        BrushKind.MultiPlaneScrape -> multiPlaneScrape
        BrushKind.FaceSet -> faceSet
        BrushKind.SceneProject -> sceneProject
        BrushKind.WeightPaint -> weightPaint
        BrushKind.VertexPaint -> vertexPaint
        BrushKind.PaintSmear -> paintSmear
    }
}
