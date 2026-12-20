package com.isycat.ditto3d.core

import toolkit.appshell.keys.KeyChord
import toolkit.appshell.keys.KeyCodes
import toolkit.appshell.keys.KeyContext
import toolkit.appshell.keys.KeyDeclaration

/**
 * Standard rebindable key declarations for ditto3D registered with the host's Keymap store.
 */
object Ditto3dKeys {
    val viewportContext: KeyContext = KeyContext("ditto3d.viewport", "3D Viewport")
    val editContext: KeyContext = KeyContext("ditto3d.edit", "Mesh Edit")
    val sculptContext: KeyContext = KeyContext("ditto3d.sculpt", "Sculpt")
    val paintContext: KeyContext = KeyContext("ditto3d.paint", "Paint")

    val toggleEditSculpt: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.mode.toggle_edit_sculpt",
        title = "Toggle Mesh Edit / Sculpt",
        explains = "Switch between Mesh Edit and Sculpt tool modes",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.TAB)),
    )

    val toolMove: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.tool.move",
        title = "Move",
        explains = "Move selected objects or mesh elements",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.G)),
    )

    val toolRotate: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.tool.rotate",
        title = "Rotate",
        explains = "Rotate selected objects or mesh elements",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.R)),
    )

    val toolScale: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.tool.scale",
        title = "Scale",
        explains = "Scale selected objects or mesh elements",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.S)),
    )

    val toggleWireframe: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.view.wireframe",
        title = "Toggle wireframe",
        explains = "Switch wireframe shading overlay",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.Z, shift = true)),
    )

    val toggleXRay: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.view.xray",
        title = "Toggle X-Ray",
        explains = "Toggle see-through selection and shading",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.Z, alt = true)),
    )

    val frameSelection: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.view.frame",
        title = "Frame selection",
        explains = "Center camera on the active selection or scene",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.F)),
    )

    val viewFront: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.view.front",
        title = "Front view",
        explains = "Align camera to the front view",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.NUMPAD_1)),
    )

    val viewRight: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.view.right",
        title = "Right view",
        explains = "Align camera to the right view",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.NUMPAD_3)),
    )

    val viewTop: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.view.top",
        title = "Top view",
        explains = "Align camera to the top view",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.NUMPAD_7)),
    )

    val toggleProjection: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.view.projection",
        title = "Toggle perspective / orthographic",
        explains = "Switch viewport camera projection",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.NUMPAD_5)),
    )

    val extrude: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.extrude",
        title = "Extrude",
        explains = "Extrude selected faces",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.E)),
    )

    val inset: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.inset",
        title = "Inset",
        explains = "Inset selected faces",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.I)),
    )

    val bevel: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.bevel",
        title = "Bevel",
        explains = "Bevel selected edges",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.B, control = true)),
    )

    val dissolve: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.dissolve",
        title = "Dissolve",
        explains = "Dissolve selected vertices, edges, or faces",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.X, control = true)),
    )

    val selectInvert: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.select_invert",
        title = "Invert selection",
        explains = "Invert selected mesh elements",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.I, control = true)),
    )

    val domainObject: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.domain_object",
        title = "Object mode",
        explains = "Select whole objects",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_1)),
    )

    val domainVertex: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.domain_vertex",
        title = "Vertex mode",
        explains = "Select and edit vertices",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_2)),
    )

    val domainEdge: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.domain_edge",
        title = "Edge mode",
        explains = "Select and edit edges",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_3)),
    )

    val domainFace: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.domain_face",
        title = "Face mode",
        explains = "Select and edit faces",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_4)),
    )

    val subdivide: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.subdivide",
        title = "Subdivide",
        explains = "Subdivide the active mesh while preserving shape",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_2, control = true)),
    )

    val smoothSubdivide: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.smooth_subdivide",
        title = "Smooth subdivide",
        explains = "Subdivide and smooth the active mesh",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_2, control = true, shift = true)),
    )

    val openAddMenu: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.open_add_menu",
        title = "Add menu",
        explains = "Open the Add menu at the pointer",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.A)),
    )

    val openNormalsMenu: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.open_normals_menu",
        title = "Normals menu",
        explains = "Open the Normals menu at the cursor",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.N)),
    )

    val sculptToggle: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.sculpt.toggle",
        title = "Sculpt brush",
        explains = "Activate sculpting brush on the active mesh",
        context = sculptContext,
        defaults = listOf(KeyChord(KeyCodes.D), KeyChord(KeyCodes.B)),
    )

    val paintToggle: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.paint.toggle",
        title = "Paint brush",
        explains = "Activate material and texture painting mode",
        context = paintContext,
        defaults = listOf(KeyChord(KeyCodes.P)),
    )

    private val SLOT_DIGITS: List<Int> = listOf(
        KeyCodes.DIGIT_1,
        KeyCodes.DIGIT_2,
        KeyCodes.DIGIT_3,
        KeyCodes.DIGIT_4,
        KeyCodes.DIGIT_5,
        KeyCodes.DIGIT_6,
        KeyCodes.DIGIT_7,
        KeyCodes.DIGIT_8,
        KeyCodes.DIGIT_9,
        KeyCodes.DIGIT_0,
    )

    val sculptBrushSlots: List<KeyDeclaration> = SLOT_DIGITS.mapIndexed { idx, code ->
        val slot = idx + 1
        KeyDeclaration(
            id = "ditto3d.sculpt.brush_slot_$slot",
            title = "Brush slot $slot",
            explains = "Select sculpt brush in action bar slot $slot",
            context = sculptContext,
            defaults = listOf(KeyChord(code)),
        )
    }

    val paintToolBrush: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.paint.tool_brush",
        title = "Paint Brush",
        explains = "Select the Paint Brush tool",
        context = paintContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_1)),
    )

    val paintToolEraser: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.paint.tool_eraser",
        title = "Eraser",
        explains = "Select the Eraser tool",
        context = paintContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_2)),
    )

    val paintToolSmudge: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.paint.tool_smudge",
        title = "Smudge",
        explains = "Select the Smudge tool",
        context = paintContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_3)),
    )

    val paintToolClone: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.paint.tool_clone",
        title = "Clone",
        explains = "Select the Clone stamp tool",
        context = paintContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_4)),
    )

    val paintToolStencil: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.paint.tool_stencil",
        title = "Stencil",
        explains = "Select the Stencil tool",
        context = paintContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_5)),
    )

    val paintToolPolyFill: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.paint.tool_poly_fill",
        title = "Polygon Fill",
        explains = "Select the Polygon Fill tool",
        context = paintContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_6)),
    )

    val paintToolMask: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.paint.tool_mask",
        title = "Paint Mask",
        explains = "Select the Paint Mask tool (press again to toggle reveal/hide)",
        context = paintContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_7)),
    )

    val paintToolKeys: List<KeyDeclaration> = listOf(
        paintToolBrush,
        paintToolEraser,
        paintToolSmudge,
        paintToolClone,
        paintToolStencil,
        paintToolPolyFill,
        paintToolMask,
    )

    val selectionBack: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.selection.back",
        title = "Selection back",
        explains = "Restore previous selection",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.LEFT, control = true, alt = true)),
    )

    val selectionForward: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.selection.forward",
        title = "Selection forward",
        explains = "Advance to next selection",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.RIGHT, control = true, alt = true)),
    )

    val declarations: List<KeyDeclaration> = listOf(
        toggleEditSculpt,
        toolMove,
        toolRotate,
        toolScale,
        toggleWireframe,
        toggleXRay,
        frameSelection,
        viewFront,
        viewRight,
        viewTop,
        toggleProjection,
        extrude,
        inset,
        bevel,
        dissolve,
        selectInvert,
        domainObject,
        domainVertex,
        domainEdge,
        domainFace,
        subdivide,
        smoothSubdivide,
        openAddMenu,
        openNormalsMenu,
        sculptToggle,
        paintToggle,
        selectionBack,
        selectionForward,
    ) + sculptBrushSlots + paintToolKeys

    /** Formats the primary chord of [declaration] so tooltips never drift from key declarations. */
    fun formatShortcut(declaration: KeyDeclaration): String? = declaration.defaults.firstOrNull()?.text(mac = false)
}
