package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import toolkit.ui.Icons

/**
 * Vector icons for ditto3D:
 * - [brandMark]: flat-vector organic sculptural form in the ditto-family visual language (16x16)
 * - All line icons via `Icons.line(...)` use the exact 24x24 grid centered on `(12, 12)` (`3.5..20.5`),
 *   matching `Icons.Move`, `Icons.Rotate`, and `Icons.Scale` in size, weight, and optical balance.
 */
object Ditto3dActionIcons {
    /**
     * Flat-vector organic 3D sculptural mark (16x16 normalized coordinates shared with `Ditto3dBrand`).
     */
    val brandMark: ImageVector = ImageVector.Builder(
        name = "Ditto3dBrandMark",
        defaultWidth = 16.dp,
        defaultHeight = 16.dp,
        viewportWidth = 16f,
        viewportHeight = 16f,
    ).apply {
        path(fill = SolidColor(Color.White), pathFillType = PathFillType.EvenOdd) {
            moveTo(7.4f, 1.9f)
            curveTo(10.6f, 1.6f, 13.6f, 3.6f, 14.0f, 6.7f)
            curveTo(14.3f, 9.2f, 12.6f, 11.4f, 10.6f, 12.6f)
            curveTo(8.7f, 13.8f, 6.2f, 14.5f, 4.1f, 13.4f)
            curveTo(2.1f, 12.4f, 1.5f, 9.8f, 2.3f, 7.6f)
            curveTo(3.0f, 5.7f, 4.6f, 5.0f, 4.9f, 3.7f)
            curveTo(5.2f, 2.6f, 6.0f, 2.0f, 7.4f, 1.9f)
            close()
            moveTo(4.7f, 9.7f)
            curveTo(6.3f, 11.1f, 9.2f, 10.3f, 10.8f, 8.2f)
            curveTo(11.3f, 7.5f, 10.9f, 6.7f, 10.1f, 7.0f)
            curveTo(8.6f, 7.6f, 6.7f, 8.1f, 5.1f, 8.6f)
            curveTo(4.4f, 8.8f, 4.2f, 9.3f, 4.7f, 9.7f)
            close()
        }
        path(fill = SolidColor(Color.White)) {
            moveTo(2.8f, 2.5f)
            curveTo(3.8f, 2.1f, 4.6f, 3.1f, 4.0f, 4.0f)
            curveTo(3.5f, 4.7f, 2.4f, 4.8f, 2.0f, 4.0f)
            curveTo(1.7f, 3.3f, 2.1f, 2.7f, 2.8f, 2.5f)
            close()
        }
    }.build()

    // Optically centered 24x24 select arrow (`x = 6.2..18.5`, `y = 4.5..19.5`, center `(12, 12)`).
    val selectTool: ImageVector = Icons.line(
        "M6.4,4.5 L18.6,11.6 L13.1,13.3 L10.5,19.4 Z",
    )

    val organicMesh: ImageVector = Icons.line(
        "M12,3.5 A8.5,8.5 0 1,0 12,20.5 A8.5,8.5 0 1,0 12,3.5 Z",
        "M12,3.5 C15.2,6.5 15.2,17.5 12,20.5",
        "M3.8,12 C7.2,14.2 16.8,14.2 20.2,12",
    )

    val domainObject: ImageVector = organicMesh

    val domainVertex: ImageVector = Icons.line(
        "M5.5,5.5 L18.5,5.5 L18.5,18.5 L5.5,18.5 Z",
        "M5.5,5.5 m-1.9,0 a1.9,1.9 0 1,0 3.8,0 a1.9,1.9 0 1,0 -3.8,0",
        "M18.5,5.5 m-1.9,0 a1.9,1.9 0 1,0 3.8,0 a1.9,1.9 0 1,0 -3.8,0",
        "M5.5,18.5 m-1.9,0 a1.9,1.9 0 1,0 3.8,0 a1.9,1.9 0 1,0 -3.8,0",
        "M18.5,18.5 m-1.9,0 a1.9,1.9 0 1,0 3.8,0 a1.9,1.9 0 1,0 -3.8,0",
    )

    val domainEdge: ImageVector = Icons.line(
        "M6.8,17.2 L17.2,6.8",
        "M5.4,18.6 m-2.0,0 a2.0,2.0 0 1,0 4.0,0 a2.0,2.0 0 1,0 -4.0,0",
        "M18.6,5.4 m-2.0,0 a2.0,2.0 0 1,0 4.0,0 a2.0,2.0 0 1,0 -4.0,0",
    )

    val domainFace: ImageVector = Icons.line(
        "M4.8,4.8 L19.2,4.8 L19.2,19.2 L4.8,19.2 Z",
    )

    val subdivide: ImageVector = Icons.line(
        "M4.2,4.2 L19.8,4.2 L19.8,19.8 L4.2,19.8 Z",
        "M4.2,12 L19.8,12",
        "M12,4.2 L12,19.8",
    )

    val dissolve: ImageVector = Icons.line(
        "M4.2,4.2 L19.8,4.2 L19.8,19.8 L4.2,19.8 Z",
        "M12,4.2 L12,7.2",
        "M12,10.5 L12,13.5",
        "M12,16.8 L12,19.8",
    )

    val brushClay: ImageVector = Icons.line(
        "M3.2,17.0 C6.8,9.8 17.2,9.8 20.8,17.0",
        "M5.2,19.5 L18.8,19.5",
        "M8.2,11.2 L15.8,11.2",
    )

    val brushInflate: ImageVector = Icons.line(
        "M12,12 m-6.5,0 a6.5,6.5 0 1,0 13,0 a6.5,6.5 0 1,0 -13,0",
        "M12,3.0 L12,6.2",
        "M12,17.8 L12,21.0",
        "M3.0,12 L6.2,12",
        "M17.8,12 L21.0,12",
    )

    val brushGrab: ImageVector = Icons.line(
        "M4.5,18.0 C7.5,10.5 13.5,10.5 16.5,6.0",
        "M12.8,5.2 L17.4,5.2 L17.4,9.8",
        "M3.8,18.0 L9.8,18.0",
    )

    val brushCrease: ImageVector = Icons.line(
        "M3.2,8.2 L12,17.2 L20.8,8.2",
        "M12,3.8 L12,12.8",
    )

    val brushPinch: ImageVector = Icons.line(
        "M3.0,12 L9.2,12",
        "M21.0,12 L14.8,12",
        "M6.8,9.0 L9.8,12 L6.8,15.0",
        "M17.2,9.0 L14.2,12 L17.2,15.0",
        "M12,4.5 L12,19.5",
    )

    val brushSimplify: ImageVector = Icons.line(
        "M3.8,18.8 L12,4.5 L20.2,18.8 Z",
        "M8.2,12.0 L15.8,12.0",
    )

    val brushMask: ImageVector = Icons.line(
        "M12,12 m-7.5,0 a7.5,7.5 0 1,0 15,0 a7.5,7.5 0 1,0 -15,0",
        "M12,4.5 L12,19.5",
        "M12,8.2 L18.3,8.2",
        "M12,12.0 L19.5,12.0",
        "M12,15.8 L18.3,15.8",
    )

    val maskReveal: ImageVector = Icons.line(
        "M12,12 m-7.5,0 a7.5,7.5 0 1,0 15,0 a7.5,7.5 0 1,0 -15,0",
    )

    val maskHide: ImageVector = Icons.line(
        "M12,12 m-7.5,0 a7.5,7.5 0 1,0 15,0 a7.5,7.5 0 1,0 -15,0",
        "M5.7,8.2 L18.3,8.2",
        "M4.5,12.0 L19.5,12.0",
        "M5.7,15.8 L18.3,15.8",
    )

    val voxelRemesh: ImageVector = Icons.line(
        "M4.2,4.2 L19.8,4.2 L19.8,19.8 L4.2,19.8 Z",
        "M9.4,4.2 L9.4,19.8",
        "M14.6,4.2 L14.6,19.8",
        "M4.2,9.4 L19.8,9.4",
        "M4.2,14.6 L19.8,14.6",
    )

    val polyFill: ImageVector = Icons.line(
        "M4.5,6.0 L18.0,4.5 L19.5,18.0 L6.0,19.5 Z",
        "M6.0,19.5 L18.0,4.5",
        "M9.0,10.5 L15.0,13.5",
    )

    val measure: ImageVector = Icons.line(
        "M4.2,16.2 L16.2,4.2 L19.8,7.8 L7.8,19.8 Z",
        "M8.2,12.2 L10.0,14.0",
        "M11.0,9.4 L12.8,11.2",
        "M13.8,6.6 L15.6,8.4",
    )

    // Dotted center axis between two mirrored right-triangles (matching Icons.line stroke weight).
    val symmetry: ImageVector = Icons.line(
        "M12,3.6 L12,5.6",
        "M12,8.4 L12,10.4",
        "M12,13.2 L12,15.2",
        "M12,18.0 L12,20.0",
        "M9.2,6.0 L3.8,18.0 L9.2,18.0 Z",
        "M14.8,6.0 L20.2,18.0 L14.8,18.0 Z",
    )
}
