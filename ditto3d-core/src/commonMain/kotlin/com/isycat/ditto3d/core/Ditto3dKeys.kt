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

    val toolMove: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.tool.move",
        title = "Move",
        explains = "Move selected objects or mesh elements",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.G)),
    )

    val toolRotate: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.tool.rotate",
        title = "Rotate",
        explains = "Rotate selected objects or mesh elements",
        context = viewportContext,
        defaults = listOf(KeyChord(KeyCodes.R)),
    )

    val toolScale: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.tool.scale",
        title = "Scale",
        explains = "Scale selected objects or mesh elements",
        context = viewportContext,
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

    val subdivide: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.edit.subdivide",
        title = "Subdivide",
        explains = "Subdivide the active mesh smoothly",
        context = editContext,
        defaults = listOf(KeyChord(KeyCodes.DIGIT_2, control = true)),
    )

    val sculptToggle: KeyDeclaration = KeyDeclaration(
        id = "ditto3d.sculpt.toggle",
        title = "Sculpt brush",
        explains = "Activate sculpting brush on the active mesh",
        context = sculptContext,
        defaults = listOf(KeyChord(KeyCodes.B)),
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
        subdivide,
        sculptToggle,
        selectionBack,
        selectionForward,
    )
}
