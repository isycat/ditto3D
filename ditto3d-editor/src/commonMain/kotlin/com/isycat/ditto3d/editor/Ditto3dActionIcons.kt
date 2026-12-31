package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp
import toolkit.ui.Icons

private const val GROUP_FILL = 0.45f
private const val LINE_WIDTH = 1.8f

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

    val bone: ImageVector = Icons.line(
        "M7,12 L17,12",
        "M3.6,10 a1.9,1.9 0 1,0 3.8,0 a1.9,1.9 0 1,0 -3.8,0",
        "M3.6,14 a1.9,1.9 0 1,0 3.8,0 a1.9,1.9 0 1,0 -3.8,0",
        "M16.6,10 a1.9,1.9 0 1,0 3.8,0 a1.9,1.9 0 1,0 -3.8,0",
        "M16.6,14 a1.9,1.9 0 1,0 3.8,0 a1.9,1.9 0 1,0 -3.8,0",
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

    val brushClay: ImageVector get() = Ditto3dSculptBrushIcons.clay

    val brushInflate: ImageVector get() = Ditto3dSculptBrushIcons.inflate

    val brushGrab: ImageVector get() = Ditto3dSculptBrushIcons.grab

    val brushCrease: ImageVector get() = Ditto3dSculptBrushIcons.crease

    val brushPinch: ImageVector get() = Ditto3dSculptBrushIcons.pinch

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

    // A square cut into four, with the right half as a group of its own.
    val faceGroups: ImageVector = ImageVector.Builder("FaceGroups", 24.dp, 24.dp, 24f, 24f).apply {
        val ink = SolidColor(Color.White)
        addPath(addPathNodes("M12,4 h8 v16 h-8 z"), fill = ink, fillAlpha = GROUP_FILL)
        for (line in listOf("M4,4 h16 v16 H4 z", "M4,12 h16", "M12,4 v16")) {
            addPath(
                addPathNodes(line),
                stroke = ink,
                strokeLineWidth = LINE_WIDTH,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

    // A curved surface under a clean grid of quads.
    val retopology: ImageVector = Icons.line(
        "M4,7 q8,-5 16,0 v10 q-8,5 -16,0 z",
        "M12,4.6 v14.8",
        "M4,12 q8,4 16,0",
    )

    // One shape on its way to another.
    val shapeKeys: ImageVector = Icons.line(
        "M4,9 h9 v11 H4 z",
        "M15,4 a5.5,5.5 0 1 1 -1,10.4",
        "M9.6,6.8 A5.5,5.5 0 0 1 15,4",
    )

    // Three loose dabs: how much a brush varies from one dab to the next.
    val dynamics: ImageVector = Icons.line(
        "M17.3,14.2 a3.1,3.1 0 1 0 0.01 0",
        "M6.7,10.9 a3.1,3.1 0 1 0 0.01 0",
        "M10.9,2.6 a3.1,3.1 0 1 0 0.01 0",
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

    // Horseshoe magnet for Grid / Vertex / Edge / Face geometry snapping.
    val snapMagnet: ImageVector = Icons.line(
        "M6.5,4.5 L6.5,12.5 C6.5,16.2 9.0,19.0 12.0,19.0 C15.0,19.0 17.5,16.2 17.5,12.5 L17.5,4.5",
        "M4.8,8.5 L8.2,8.5",
        "M15.8,8.5 L19.2,8.5",
    )

    // Scissors icon for cutting UV seams on 3D edges.
    val cutSeam: ImageVector = Icons.line(
        "M6.5,7.2 m-2.3,0 a2.3,2.3 0 1,0 4.6,0 a2.3,2.3 0 1,0 -4.6,0",
        "M6.5,16.8 m-2.3,0 a2.3,2.3 0 1,0 4.6,0 a2.3,2.3 0 1,0 -4.6,0",
        "M8.4,8.6 L19.5,16.8",
        "M8.4,15.4 L19.5,7.2",
    )

    // Stitch/zipper icon for welding UV seams shut.
    val weldSeam: ImageVector = Icons.line(
        "M6.5,4.2 L6.5,19.8",
        "M17.5,4.2 L17.5,19.8",
        "M6.5,7.5 L17.5,7.5",
        "M6.5,12.0 L17.5,12.0",
        "M6.5,16.5 L17.5,16.5",
    )

    // Floppy-disk save icon for saving brush & material presets.
    val save: ImageVector = Icons.line(
        "M5.0,4.5 L16.2,4.5 L19.5,7.8 L19.5,19.5 L5.0,19.5 Z",
        "M8.2,4.5 L8.2,9.2 L15.2,9.2 L15.2,4.5",
        "M8.0,19.5 L8.0,13.8 L16.0,13.8 L16.0,19.5",
    )

    // Tipped paint bucket pouring a drop, with a plus: new Fill layer.
    val addFill: ImageVector = Icons.line(
        "M3.5,13.0 L9.5,7.0 L15.5,13.0 L9.5,19.0 Z",
        "M6.2,10.3 C4.6,8.6 5.2,6.0 7.6,5.6",
        "M15.5,13.0 C17.4,14.4 18.4,16.2 18.0,18.2",
        "M18.0,20.2 m-1.0,0 a1.0,1.0 0 1,0 2.0,0 a1.0,1.0 0 1,0 -2.0,0",
        "M18.0,2.5 L18.0,8.5",
        "M15.0,5.5 L21.0,5.5",
    )

    // Paintbrush with a plus: new Paint layer.
    val addPaint: ImageVector = Icons.line(
        "M13.6,10.4 L20.0,4.0",
        "M13.6,10.4 C11.2,9.4 8.6,11.0 8.6,13.6 C8.6,15.6 7.0,16.9 4.5,17.6 C7.6,19.6 12.2,19.0 13.6,15.6 C14.4,13.8 14.6,12.0 13.6,10.4 Z",
        "M5.5,2.5 L5.5,8.5",
        "M2.5,5.5 L8.5,5.5",
    )

    // Framed picture of a hill under a sun.
    val image: ImageVector = Icons.line(
        "M4.0,5.0 L20.0,5.0 L20.0,19.0 L4.0,19.0 Z",
        "M4.0,16.5 L9.5,11.0 L14.0,15.5 L16.5,13.0 L20.0,16.5",
        "M15.5,8.7 m-1.3,0 a1.3,1.3 0 1,0 2.6,0 a1.3,1.3 0 1,0 -2.6,0",
    )

    // Horizontal ellipsis: overflow menu.
    val more: ImageVector = Icons.line(
        "M6.0,12.0 m-1.3,0 a1.3,1.3 0 1,0 2.6,0 a1.3,1.3 0 1,0 -2.6,0",
        "M12.0,12.0 m-1.3,0 a1.3,1.3 0 1,0 2.6,0 a1.3,1.3 0 1,0 -2.6,0",
        "M18.0,12.0 m-1.3,0 a1.3,1.3 0 1,0 2.6,0 a1.3,1.3 0 1,0 -2.6,0",
    )

    // Overlapping two-circle Venn diagram for Boolean operations.
    val booleanVenn: ImageVector = Icons.line(
        "M9.2,12.0 m-5.4,0 a5.4,5.4 0 1,0 10.8,0 a5.4,5.4 0 1,0 -10.8,0",
        "M14.8,12.0 m-5.4,0 a5.4,5.4 0 1,0 10.8,0 a5.4,5.4 0 1,0 -10.8,0",
    )

    // Isometric 3D cube wireframe for Mesh operations.
    val meshCube: ImageVector = Icons.line(
        "M12.0,3.8 L19.2,7.9 L19.2,16.1 L12.0,20.2 L4.8,16.1 L4.8,7.9 Z",
        "M12.0,12.0 L12.0,20.2",
        "M12.0,12.0 L4.8,7.9",
        "M12.0,12.0 L19.2,7.9",
    )
}
