package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import toolkit.ui.Icons

/**
 * Clean 16x16 vector icons for ditto3D:
 * - [brandMark]: flat-vector organic sculptural form in the ditto-family visual language
 *   (shared 1:1 across title bar, tabs, Start Page, splash, and desktop icon — zero cube, zero glossy sphere)
 * - [organicMesh]: organic mesh row icon for Scene Hierarchy
 * - Clean 16x16 line icons for the icon-only floating ActionBar (matching dittoCAD's `ToolButton` language)
 */
object Ditto3dActionIcons {
    /**
     * Flat-vector organic 3D sculptural mark (16x16 normalized coordinates shared with `Ditto3dBrand`).
     * A smooth organic sculpted clay silhouette with a flowing interior contour and floating accent lobe,
     * visually cohesive with dittoCAD's organic flat-lavender mark while unmistakably organic 3D.
     */
    val brandMark: ImageVector = ImageVector.Builder(
        name = "Ditto3dBrandMark",
        defaultWidth = 16.dp,
        defaultHeight = 16.dp,
        viewportWidth = 16f,
        viewportHeight = 16f,
    ).apply {
        // Primary sculpted organic form (smooth S-contoured twin-lobe clay silhouette)
        path(fill = SolidColor(Color.White), pathFillType = PathFillType.EvenOdd) {
            moveTo(7.4f, 1.9f)
            curveTo(10.6f, 1.6f, 13.6f, 3.6f, 14.0f, 6.7f)
            curveTo(14.3f, 9.2f, 12.6f, 11.4f, 10.6f, 12.6f)
            curveTo(8.7f, 13.8f, 6.2f, 14.5f, 4.1f, 13.4f)
            curveTo(2.1f, 12.4f, 1.5f, 9.8f, 2.3f, 7.6f)
            curveTo(3.0f, 5.7f, 4.6f, 5.0f, 4.9f, 3.7f)
            curveTo(5.2f, 2.6f, 6.0f, 2.0f, 7.4f, 1.9f)
            close()
            // Sculpted negative-space organic contour ribbon carving through the form (even-odd hole)
            moveTo(4.7f, 9.7f)
            curveTo(6.3f, 11.1f, 9.2f, 10.3f, 10.8f, 8.2f)
            curveTo(11.3f, 7.5f, 10.9f, 6.7f, 10.1f, 7.0f)
            curveTo(8.6f, 7.6f, 6.7f, 8.1f, 5.1f, 8.6f)
            curveTo(4.4f, 8.8f, 4.2f, 9.3f, 4.7f, 9.7f)
            close()
        }
        // Small detached floating ditto accent droplet (echoes dittoCAD's twin-silhouette motif)
        path(fill = SolidColor(Color.White)) {
            moveTo(2.8f, 2.5f)
            curveTo(3.8f, 2.1f, 4.6f, 3.1f, 4.0f, 4.0f)
            curveTo(3.5f, 4.7f, 2.4f, 4.8f, 2.0f, 4.0f)
            curveTo(1.7f, 3.3f, 2.1f, 2.7f, 2.8f, 2.5f)
            close()
        }
    }.build()

    val organicMesh: ImageVector = Icons.line(
        "M8,2.2 C11.2,2.2 13.8,4.8 13.8,8 C13.8,11.2 11.2,13.8 8,13.8 C4.8,13.8 2.2,11.2 2.2,8 C2.2,4.8 4.8,2.2 8,2.2 Z",
        "M8,2.2 C9.9,4.2 9.9,11.8 8,13.8",
        "M2.6,8 C5.0,9.4 11.0,9.4 13.4,8",
    )

    val domainObject: ImageVector = organicMesh

    val domainVertex: ImageVector = Icons.line(
        "M3,3 L13,3 L13,13 L3,13 Z",
        "M3,3 m-1.6,0 a1.6,1.6 0 1,0 3.2,0 a1.6,1.6 0 1,0 -3.2,0",
        "M13,3 m-1.6,0 a1.6,1.6 0 1,0 3.2,0 a1.6,1.6 0 1,0 -3.2,0",
        "M3,13 m-1.6,0 a1.6,1.6 0 1,0 3.2,0 a1.6,1.6 0 1,0 -3.2,0",
        "M13,13 m-1.6,0 a1.6,1.6 0 1,0 3.2,0 a1.6,1.6 0 1,0 -3.2,0",
    )

    val domainEdge: ImageVector = Icons.line(
        "M3,12 L13,4",
        "M3,12 m-1.5,0 a1.5,1.5 0 1,0 3,0 a1.5,1.5 0 1,0 -3,0",
        "M13,4 m-1.5,0 a1.5,1.5 0 1,0 3,0 a1.5,1.5 0 1,0 -3,0",
    )

    val domainFace: ImageVector = Icons.line(
        "M3,4 L13,4 L13,12 L3,12 Z",
        "M3,8 L13,8",
        "M8,4 L8,12",
    )

    val dissolve: ImageVector = Icons.line(
        "M2.5,4 L13.5,4 L13.5,12 L2.5,12 Z",
        "M6,4 L6,6.5",
        "M10,9.5 L10,12",
        "M5,11 L11,5",
    )

    val brushClay: ImageVector = Icons.line(
        "M2,11.5 C4.5,6.5 11.5,6.5 14,11.5",
        "M3.5,13 L12.5,13",
        "M5.5,7.5 L10.5,7.5",
    )

    val brushInflate: ImageVector = Icons.line(
        "M8,8 m-4.5,0 a4.5,4.5 0 1,0 9,0 a4.5,4.5 0 1,0 -9,0",
        "M8,2 L8,4.2",
        "M8,11.8 L8,14",
        "M2,8 L4.2,8",
        "M11.8,8 L14,8",
    )

    val brushGrab: ImageVector = Icons.line(
        "M3,12 C5,7 9,7 11,4",
        "M8.5,3.5 L11.5,3.5 L11.5,6.5",
        "M2.5,12 L6.5,12",
    )

    val brushCrease: ImageVector = Icons.line(
        "M2,5.5 L8,11.5 L14,5.5",
        "M8,2.5 L8,8.5",
    )

    val brushPinch: ImageVector = Icons.line(
        "M2,8 L6,8",
        "M14,8 L10,8",
        "M4.5,6 L6.5,8 L4.5,10",
        "M11.5,6 L9.5,8 L11.5,10",
        "M8,3 L8,13",
    )

    val brushSimplify: ImageVector = Icons.line(
        "M2.5,12.5 L8,3 L13.5,12.5 Z",
        "M5.5,8 L10.5,8",
    )

    val brushMask: ImageVector = Icons.line(
        "M8,8 m-5,0 a5,5 0 1,0 10,0 a5,5 0 1,0 -10,0",
        "M8,3 L8,13",
        "M8,5.5 L12.2,5.5",
        "M8,8 L13,8",
        "M8,10.5 L12.2,10.5",
    )

    val voxelRemesh: ImageVector = Icons.line(
        "M3,3 L13,3 L13,13 L3,13 Z",
        "M6.3,3 L6.3,13",
        "M9.7,3 L9.7,13",
        "M3,6.3 L13,6.3",
        "M3,9.7 L13,9.7",
    )

    val polyFill: ImageVector = Icons.line(
        "M3,4 L12,3 L13,12 L4,13 Z",
        "M4,13 L12,3",
        "M6,7 L10,9",
    )
}
