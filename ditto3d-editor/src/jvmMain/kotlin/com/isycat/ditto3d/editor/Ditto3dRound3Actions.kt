package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.addLayerFilter
import com.isycat.ditto3d.kernel.addNoiseMask
import com.isycat.ditto3d.kernel.clearLayerFilters
import com.isycat.ditto3d.kernel.clothFilter
import com.isycat.ditto3d.kernel.connectVertexPairs
import com.isycat.ditto3d.kernel.meshBoolean
import com.isycat.ditto3d.kernel.mirrorSelected
import com.isycat.ditto3d.kernel.poseBoneEulerAndSkin
import kotlinx.coroutines.launch

/**
 * Round 3 parity actions: Edit Connect Vertices & CSG Booleans, Sculpt Cloth Filters,
 * UV Mirror, Substance Layer Filters & Grunge Noise Smart Masks, and Interactive Rig Bone Posing.
 */
internal object Ditto3dRound3Actions {
    private const val FILTER_BLUR_RADIUS = 2.0f
    private const val FILTER_SHARPEN_INTENSITY = 1.2f
    private const val FILTER_HSL_SAT_BOOST = 0.25f
    private const val FILTER_LEVELS_LOW = 0.1f
    private const val FILTER_LEVELS_MID = 0.5f
    private const val FILTER_LEVELS_HIGH = 0.9f
    private const val NOISE_MASK_SCALE = 4.5f
    private const val NOISE_MASK_BALANCE = 0.5f
    private const val NOISE_MASK_CONTRAST = 0.55f
    private const val NOISE_MASK_SEED = 17
    private const val FILTER_SHARPEN_ID = 3
    private const val FILTER_INVERT_ID = 4
    private const val CLOTH_STRENGTH = 0.14f
    private const val CLOTH_SUBSTEPS = 2

    fun connectVertices(doc: Ditto3dDocument) {
        doc.actions.runMeshCleanOp(Ditto3dStrings.editConnectVerts()) { scene, id ->
            scene.edit.connectVertexPairs(id)
        }
    }

    fun booleanWithOther(doc: Ditto3dDocument, op: Int) {
        val idA = doc.state.activeObjectId ?: return
        val idB = doc.state.order.firstOrNull { it != idA } ?: return
        val label = when (op) {
            0 -> Ditto3dStrings.editBooleanUnion()
            2 -> Ditto3dStrings.editBooleanIntersect()
            else -> Ditto3dStrings.editBooleanCut()
        }
        doc.actions.runMeshCleanOp(label) { scene, id ->
            scene.edit.meshBoolean(id, idB, op)
        }
    }

    fun clothFilter(doc: Ditto3dDocument, forceKind: Int) {
        val label = if (forceKind == 1) Ditto3dStrings.sculptClothInflate() else Ditto3dStrings.sculptClothGravity()
        doc.actions.runExtendedSculptOp(label) { scene, id ->
            scene.sculpt.clothFilter(id, forceKind, CLOTH_STRENGTH, CLOTH_SUBSTEPS)
        }
    }

    fun mirrorSelectedUvs(doc: Ditto3dDocument, axis: Int) {
        val label = if (axis == 1) Ditto3dStrings.uvMirrorV() else Ditto3dStrings.uvMirrorU()
        doc.studio.runExtendedUvOp(label) { scene, id ->
            scene.uv.mirrorSelected(id, axis)
        }
    }

    fun addNoiseMask(doc: Ditto3dDocument, layerId: Int) {
        doc.paint.mutateActiveStack(Ditto3dStrings.paintMaskNoise()) { stack ->
            stack.addNoiseMask(layerId, NOISE_MASK_SCALE, NOISE_MASK_BALANCE, NOISE_MASK_CONTRAST, NOISE_MASK_SEED)
        }
    }

    fun applyLayerFilter(doc: Ditto3dDocument, layerId: Int, filterKind: Int) {
        doc.paint.mutateActiveStack(Ditto3dStrings.paintLayerFilters()) { stack ->
            when (filterKind) {
                -1 -> stack.clearLayerFilters(layerId)
                0 -> stack.addLayerFilter(layerId, 0, FILTER_LEVELS_LOW, FILTER_LEVELS_MID, FILTER_LEVELS_HIGH)
                1 -> stack.addLayerFilter(layerId, 1, 0f, FILTER_HSL_SAT_BOOST, 0f)
                2 -> stack.addLayerFilter(layerId, 2, FILTER_BLUR_RADIUS, 0f, 0f)
                FILTER_SHARPEN_ID -> stack.addLayerFilter(layerId, FILTER_SHARPEN_ID, FILTER_SHARPEN_INTENSITY, 0f, 0f)
                else -> stack.addLayerFilter(layerId, FILTER_INVERT_ID, 0f, 0f, 0f)
            }
        }
    }

    fun poseBoneEuler(doc: Ditto3dDocument, boneIndex: Int, pitchDeg: Float, yawDeg: Float, rollDeg: Float) {
        val skelId = Ditto3dHierarchyOps.activeSkeletonId(doc)
        val meshIds = Ditto3dHierarchyOps.boundMeshIds(doc, skelId)
        val rig = doc.rig ?: return
        if (meshIds.isEmpty() || boneIndex < 0) return
        doc.context.scope.launch {
            val skinned = doc.actor.runOnKernel {
                meshIds.sumOf { mid ->
                    rig.poseBoneEulerAndSkin(mid, boneIndex.toShort(), pitchDeg, yawDeg, rollDeg)
                }
            }
            if (skelId != null) {
                Ditto3dRigWeightOps.refreshWorldBones(doc, skelId)
            }
            if (skinned > 0) {
                doc.requestRender()
            }
        }
    }
}
