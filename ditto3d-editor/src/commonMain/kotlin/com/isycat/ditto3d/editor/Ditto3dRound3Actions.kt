package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings

/**
 * Round 3 parity actions: Edit Connect Vertices & CSG Booleans, Sculpt Cloth Filters,
 * UV Mirror, Substance Layer Filters & Grunge Noise Smart Masks, and Interactive Rig Bone Posing.
 */
internal object Ditto3dRound3Actions {
    private const val CLOTH_STRENGTH = 0.14f
    private const val CLOTH_SUBSTEPS = 2

    fun connectVertices(doc: Ditto3dDocument) {
        doc.actions.runMeshCleanOp(Ditto3dStrings.editConnectVerts()) { scene, id ->
            scene.connectVertexPairs(id)
        }
    }

    fun booleanWithOther(doc: Ditto3dDocument, op: Int) {
        val state = doc.state
        val idA = state.activeObjectId?.takeIf { state.objectById(it)?.isMesh == true } ?: return
        val idB = state.selectedIds.firstOrNull { it != idA && state.objectById(it)?.isMesh == true }
            ?: state.order.firstOrNull { id ->
                id != idA && state.objectById(id)?.let { it.isMesh && it.visible } == true
            }
            ?: return
        val label = when (op) {
            0 -> Ditto3dStrings.editBooleanUnion()
            2 -> Ditto3dStrings.editBooleanIntersect()
            else -> Ditto3dStrings.editBooleanCut()
        }
        doc.actions.runMeshCleanOp(label) { scene, id ->
            scene.meshBoolean(id, idB, op)
        }
    }

    fun clothFilter(doc: Ditto3dDocument, forceKind: Int) {
        val label = if (forceKind == 1) Ditto3dStrings.sculptClothInflate() else Ditto3dStrings.sculptClothGravity()
        doc.actions.runExtendedSculptOp(label) { scene, id ->
            scene.clothFilter(id, forceKind, CLOTH_STRENGTH, CLOTH_SUBSTEPS)
        }
    }

    fun mirrorSelectedUvs(doc: Ditto3dDocument, axis: Int) {
        val label = if (axis == 1) Ditto3dStrings.uvMirrorV() else Ditto3dStrings.uvMirrorU()
        doc.studio.runExtendedUvOp(label) { scene, id ->
            scene.mirrorSelected(id, axis)
        }
    }

    fun poseBoneEuler(doc: Ditto3dDocument, boneIndex: Int, pitchDeg: Float, yawDeg: Float, rollDeg: Float) {
        doc.poseBoneEuler(boneIndex, pitchDeg, yawDeg, rollDeg)
    }
}
