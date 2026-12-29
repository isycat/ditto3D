package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.activeSculptLayer
import com.isycat.ditto3d.kernel.addSculptLayer
import com.isycat.ditto3d.kernel.assignFaceGroupFromSelection
import com.isycat.ditto3d.kernel.bakeAllSculptLayers
import com.isycat.ditto3d.kernel.deleteLoose
import com.isycat.ditto3d.kernel.evaluateSculptLayers
import com.isycat.ditto3d.kernel.faceGroupAtTri
import com.isycat.ditto3d.kernel.faceSetFromMasked
import com.isycat.ditto3d.kernel.faceSetInitLoose
import com.isycat.ditto3d.kernel.fillHoles
import com.isycat.ditto3d.kernel.limitedDissolve
import com.isycat.ditto3d.kernel.maskByFaceSet
import com.isycat.ditto3d.kernel.mergeByDistance
import com.isycat.ditto3d.kernel.mergeSculptLayerDown
import com.isycat.ditto3d.kernel.moveSculptLayer
import com.isycat.ditto3d.kernel.recalculateNormalsOutside
import com.isycat.ditto3d.kernel.recordActiveSculptLayer
import com.isycat.ditto3d.kernel.removeSculptLayer
import com.isycat.ditto3d.kernel.sculptLayers
import com.isycat.ditto3d.kernel.selectFaceGroup
import com.isycat.ditto3d.kernel.setActiveSculptLayer
import com.isycat.ditto3d.kernel.setAlphaStencil
import com.isycat.ditto3d.kernel.setSculptLayerMuted
import com.isycat.ditto3d.kernel.setSculptLayerStrength

internal class JvmSceneMeshTools(private val actor: JvmSceneActor) : SceneMeshTools {
    override suspend fun fitConstruction(meshId: Long, context: EditContext, kind: SceneObjectKind) = actor.runOnKernel { scene ->
        val render = scene.views.syncRenderView(meshId)
        val edit = scene.views.syncEditOverlay(meshId)
        val faces = scene.surface.triToFace(meshId)
        val mesh = ConstructionMesh(
            JvmBinaryBufferView(render.moonshineVertices),
            JvmBinaryBufferView(render.triIndices),
            JvmBinaryBufferView(faces.triToFace),
        )
        ConstructionSelection(
            JvmBinaryBufferView(edit.edges.edgePairs),
            JvmBinaryBufferView(edit.edges.edgeFlags),
            JvmBinaryBufferView(edit.selection.vertSelectWords),
            JvmBinaryBufferView(edit.selection.faceSelectWords),
        ).fit(mesh, context, kind)
    }

    override suspend fun cleanMesh(meshId: Long, options: MeshCleanup) {
        actor.runOnKernel { scene ->
            scene.setMode(meshId, MeshMode.Edit)
            options.mergeDistance?.let { scene.edit.mergeByDistance(meshId, it) }
            if (options.deleteLoose) scene.edit.deleteLoose(meshId)
            if (options.fillHoles) scene.edit.fillHoles(meshId)
            options.dissolveAngle?.let { scene.edit.limitedDissolve(meshId, it) }
            if (options.recalculateNormals) scene.edit.recalculateNormalsOutside(meshId)
        }
    }

    override suspend fun assignFaceGroup(meshId: Long, groupId: Int) = actor.runOnKernel {
        it.assignFaceGroupFromSelection(meshId, groupId)
    }
    override suspend fun faceSetFromMask(meshId: Long, groupId: Int) = actor.runOnKernel { it.sculpt.faceSetFromMasked(meshId, groupId) }
    override suspend fun initFaceSets(meshId: Long) {
        actor.runOnKernel { it.sculpt.faceSetInitLoose(meshId) }
    }

    override suspend fun selectFaceGroup(meshId: Long, groupId: Int, additive: Boolean) = actor.runOnKernel {
        it.setMode(meshId, MeshMode.Edit)
        it.selectFaceGroup(meshId, groupId, additive)
    }

    override suspend fun faceGroupAt(meshId: Long, triangle: Int) = actor.runOnKernel { it.faceGroupAtTri(meshId, triangle) }

    override suspend fun maskFaceGroup(meshId: Long, groupId: Int) {
        actor.runOnKernel {
            it.setMode(meshId, MeshMode.Sculpt)
            it.sculpt.maskByFaceSet(meshId, groupId, 1f)
        }
    }

    override suspend fun setAlphaStencil(meshId: Long, width: Int, height: Int, alpha: FloatArray?) {
        actor.runOnKernel {
            it.setMode(meshId, MeshMode.Sculpt)
            it.sculpt.setAlphaStencil(meshId, width, height, alpha)
        }
    }

    override suspend fun listSculptLayers(meshId: Long) = actor.runOnKernel { scene ->
        val layers = scene.sculpt.sculptLayers(meshId).map { SculptLayerInfo(it.name, it.strength, it.muted) }
        SculptLayerStack(layers, scene.sculpt.activeSculptLayer(meshId))
    }

    override suspend fun addSculptLayer(meshId: Long, name: String) = actor.runOnKernel {
        it.setMode(meshId, MeshMode.Sculpt)
        it.sculpt.recordActiveSculptLayer(meshId)
        it.sculpt.addSculptLayer(meshId, name)
    }

    override suspend fun setSculptLayerStrength(meshId: Long, index: Int, strength: Float) {
        actor.runOnKernel {
            it.sculpt.recordActiveSculptLayer(meshId)
            it.sculpt.setSculptLayerStrength(meshId, index, strength)
            it.sculpt.evaluateSculptLayers(meshId)
        }
    }

    override suspend fun setSculptLayerMuted(meshId: Long, index: Int, muted: Boolean) {
        actor.runOnKernel {
            it.sculpt.setSculptLayerMuted(meshId, index, muted)
            it.sculpt.evaluateSculptLayers(meshId)
        }
    }

    override suspend fun mergeSculptLayer(meshId: Long, index: Int) = actor.runOnKernel { it.sculpt.mergeSculptLayerDown(meshId, index) }
    override suspend fun bakeSculptLayers(meshId: Long) = actor.runOnKernel { it.sculpt.bakeAllSculptLayers(meshId) }
    override suspend fun removeSculptLayer(meshId: Long, index: Int) = actor.runOnKernel { it.sculpt.removeSculptLayer(meshId, index) }
    override suspend fun moveSculptLayer(meshId: Long, fromIndex: Int, toIndex: Int) =
        actor.runOnKernel { it.sculpt.moveSculptLayer(meshId, fromIndex, toIndex) }
    override suspend fun setActiveSculptLayer(meshId: Long, index: Int) =
        actor.runOnKernel { it.sculpt.setActiveSculptLayer(meshId, index) }
}
