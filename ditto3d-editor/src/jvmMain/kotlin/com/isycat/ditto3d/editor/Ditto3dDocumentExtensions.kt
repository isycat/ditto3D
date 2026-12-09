package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.bevelSelectedEdges
import com.isycat.ditto3d.kernel.extrudeSelectedFaces
import com.isycat.ditto3d.kernel.insetSelectedFaces
import com.isycat.ditto3d.kernel.subdivideCatmullClark
import com.isycat.ditto3d.kernel.subdivideSimple
import com.isycat.dittomat.DittoMatBridge
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatLayer
import com.isycat.dittomat.MatLayerKind
import kotlinx.coroutines.launch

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

fun Ditto3dDocumentActions.applyModifier(kind: String) {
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
            "voxel" -> scene.modifiers.voxelRemesh(id)
            "decimate" -> scene.modifiers.decimate(id)
            "solidify" -> scene.modifiers.solidify(id)
            "mirror" -> scene.modifiers.mirror(id)
            "smooth" -> scene.modifiers.smoothVertices(id)
            else -> scene.edit.subdivideSimple(id, 1)
        }
    }
}

fun Ditto3dStudioActions.applyMaterialPreset(material: DittoMatData) {
    val targetId = doc.state.activeObjectId ?: doc.state.order.firstOrNull() ?: return
    doc.state = doc.state.copy(activeMaterialName = material.name)
    doc.context.scope.launch {
        val tex = doc.actor.runOnKernel { DittoMatRegistry.cachedTextures(material) }
        doc.texturesByMesh = doc.texturesByMesh + (targetId to listOf(tex))
        doc.announce(material.name)
        doc.requestRender()
    }
}

fun Ditto3dStudioActions.openActiveMaterialInEditor() {
    val targetId = doc.state.activeObjectId ?: doc.state.order.firstOrNull()
    val current = DittoMatRegistry.findByName(doc.state.activeMaterialName)
    val bridge = DittoMatBridge(doc.context)
    bridge.openMaterialEditor(current) { updated, tex ->
        doc.state = doc.state.copy(activeMaterialName = updated.name)
        if (targetId != null) {
            doc.texturesByMesh = doc.texturesByMesh + (targetId to listOf(tex))
            doc.requestRender()
        }
    }
}

fun Ditto3dStudioActions.exportSmartGroupToMaterialEditor() {
    val targetId = doc.state.activeObjectId ?: doc.state.order.firstOrNull()
    val current = DittoMatRegistry.findByName(doc.state.activeMaterialName)
    val extraLayers = doc.materialLayers.mapIndexed { idx, item ->
        MatLayer(
            id = "paint-$idx-${item.id}",
            name = item.name,
            kind = if (item.kind == "Fill") MatLayerKind.Fill else MatLayerKind.Paint,
            visible = item.visible,
            opacity = item.opacity,
        )
    }
    val bridge = DittoMatBridge(doc.context)
    bridge.exportSmartGroup(
        groupName = "${current.name} Smart Group",
        layers = current.layers + extraLayers,
    ) { updated, tex ->
        doc.state = doc.state.copy(activeMaterialName = updated.name)
        if (targetId != null) {
            doc.texturesByMesh = doc.texturesByMesh + (targetId to listOf(tex))
            doc.requestRender()
        }
    }
    doc.announce(Ditto3dStrings.paintExportSmartGroup())
}

fun Ditto3dStudioActions.bakeMaterialMaps() {
    val id = doc.state.activeObjectId ?: return
    doc.context.scope.launch {
        val ok = doc.actor.runOnKernel { scene ->
            val stack = doc.materialStack ?: scene.studio.createMaterialStack().also { doc.materialStack = it }
            stack.bakeMeshMaps(id)
        }
        doc.announce(if (ok) "Mesh Maps Baked" else "Bake Failed")
    }
}
