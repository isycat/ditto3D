package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.bevelSelectedEdges
import com.isycat.ditto3d.kernel.dyntopoFloodFill
import com.isycat.ditto3d.kernel.extrudeSelectedFaces
import com.isycat.ditto3d.kernel.insetSelectedFaces
import com.isycat.ditto3d.kernel.maskByCavity
import com.isycat.ditto3d.kernel.maskClear
import com.isycat.ditto3d.kernel.maskInvert
import com.isycat.ditto3d.kernel.maskSmooth
import com.isycat.ditto3d.kernel.meshFairing
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.kernel.subdivideSimple

/** Shape-preserving linear midpoint subdivision (`dm_edit_subdivide_simple`). */
fun Ditto3dDocumentActions.subdivideActive() {
    runMeshModifier("Subdivide") { scene, id -> scene.edit.subdivideSimple(id, 1) }
}

/** Smoothing Catmull-Clark subdivision (`dm_edit_subdivide_catmull_clark`). */
fun Ditto3dDocumentActions.smoothSubdivideActive() {
    runMeshModifier("Smooth Subdivide") { scene, id -> scene.edit.subdivideCatmullClark(id, 1) }
}

fun Ditto3dDocumentActions.extrudeActive(distance: Float = 0.25f) {
    runMeshModifier("Extrude") { scene, id ->
        scene.setMode(id, MeshMode.Edit)
        scene.edit.extrudeSelectedFaces(id, 0f, 0f, 0f, distance)
    }
}

fun Ditto3dDocumentActions.insetActive(thickness: Float = 0.12f) {
    runMeshModifier("Inset") { scene, id ->
        scene.setMode(id, MeshMode.Edit)
        scene.edit.insetSelectedFaces(id, thickness, 0f)
    }
}

fun Ditto3dDocumentActions.bevelActive(width: Float = 0.08f) {
    runMeshModifier("Bevel") { scene, id ->
        scene.setMode(id, MeshMode.Edit)
        scene.edit.bevelSelectedEdges(id, width)
    }
}

fun Ditto3dDocumentActions.dyntopoFloodFill() {
    val detail = doc.state.brushPrefs.dyntopoDetailSize
    runMeshModifier(Ditto3dStrings.brushFloodFill()) { scene, id ->
        scene.setMode(id, MeshMode.Sculpt)
        scene.sculpt.dyntopoFloodFill(id, detail)
    }
}

fun Ditto3dDocumentActions.sculptFairSurface() {
    runMeshModifier(Ditto3dStrings.brushFairSurface()) { scene, id ->
        scene.setMode(id, MeshMode.Sculpt)
        scene.sculpt.meshFairing(id)
    }
}

fun Ditto3dDocumentActions.sculptMaskOp(kind: String) {
    val label = when (kind) {
        "clear" -> Ditto3dStrings.brushMaskClear()
        "invert" -> Ditto3dStrings.brushMaskInvert()
        "smooth" -> Ditto3dStrings.brushMaskSmooth()
        else -> Ditto3dStrings.brushMaskCavity()
    }
    runMeshModifier(label) { scene, id ->
        scene.setMode(id, MeshMode.Sculpt)
        when (kind) {
            "clear" -> scene.sculpt.maskClear(id)
            "invert" -> scene.sculpt.maskInvert(id)
            "smooth" -> scene.sculpt.maskSmooth(id)
            else -> scene.sculpt.maskByCavity(id)
        }
    }
}

fun Ditto3dDocumentActions.applyModifier(kind: String) {
    val voxelSize = doc.state.brushPrefs.voxelRemeshSize
    val label = when (kind) {
        "voxel" -> Ditto3dStrings.modVoxelRemesh()
        "decimate" -> Ditto3dStrings.modDecimate()
        "solidify" -> Ditto3dStrings.modSolidify()
        "mirror" -> Ditto3dStrings.modMirror()
        "smooth" -> Ditto3dStrings.modSmooth()
        else -> "Subdivide"
    }
    runMeshModifier(label) { scene, id ->
        when (kind) {
            "voxel" -> scene.modifiers.voxelRemesh(id, voxelSize = voxelSize)
            "decimate" -> scene.modifiers.decimate(id)
            "solidify" -> scene.modifiers.solidify(id)
            "mirror" -> scene.modifiers.mirror(id)
            "smooth" -> scene.modifiers.smoothVertices(id)
            else -> scene.edit.subdivideSimple(id, 1)
        }
    }
}
