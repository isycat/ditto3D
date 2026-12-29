package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.UvSculptDabSpec
import com.isycat.ditto3d.kernel.UvSelectionBox
import com.isycat.ditto3d.kernel.averageIslandsScale
import com.isycat.ditto3d.kernel.markSelectedSeams
import com.isycat.ditto3d.kernel.orientSelected
import com.isycat.ditto3d.kernel.projectBox
import com.isycat.ditto3d.kernel.projectCylindrical
import com.isycat.ditto3d.kernel.projectSpherical
import com.isycat.ditto3d.kernel.relaxUvs
import com.isycat.ditto3d.kernel.resetUvs
import com.isycat.ditto3d.kernel.sculptDab
import com.isycat.ditto3d.kernel.selectBox
import com.isycat.ditto3d.kernel.selectIslandAt
import com.isycat.ditto3d.kernel.transformSelected
import com.isycat.ditto3d.kernel.unwrapLscm

internal class JvmSceneUvOperations(private val actor: JvmSceneActor) : SceneUvOperations {
    override suspend fun autoSeams(meshId: Long, angleDeg: Float) {
        actor.runOnKernel { it.uv.autoSeams(meshId, angleDeg) }
    }

    override suspend fun markSelectedSeams(meshId: Long, seam: Boolean) {
        actor.runOnKernel { it.uv.markSelectedSeams(meshId, seam) }
    }

    override suspend fun unwrapSlim(meshId: Long, iterations: Int, margin: Float) {
        actor.runOnKernel { it.uv.unwrapSlim(meshId, iterations, margin) }
    }

    override suspend fun unwrapPelt(meshId: Long, iterations: Int, margin: Float, stretcherTension: Float) {
        actor.runOnKernel { it.uv.unwrapPelt(meshId, iterations, margin, stretcherTension) }
    }

    override suspend fun unwrapLscm(meshId: Long, margin: Float, relaxIters: Int) {
        actor.runOnKernel { it.uv.unwrapLscm(meshId, margin, relaxIters) }
    }

    override suspend fun projectBox(meshId: Long, scale: Float) {
        actor.runOnKernel { it.uv.projectBox(meshId, scale) }
    }

    override suspend fun projectCylindrical(meshId: Long) {
        actor.runOnKernel { it.uv.projectCylindrical(meshId) }
    }

    override suspend fun projectSpherical(meshId: Long) {
        actor.runOnKernel { it.uv.projectSpherical(meshId) }
    }

    override suspend fun resetUvs(meshId: Long) {
        actor.runOnKernel { it.uv.resetUvs(meshId) }
    }

    override suspend fun orientSelected(meshId: Long) {
        actor.runOnKernel { it.uv.orientSelected(meshId) }
    }

    override suspend fun averageIslandsScale(meshId: Long) {
        actor.runOnKernel { it.uv.averageIslandsScale(meshId) }
    }

    override suspend fun relaxUvs(meshId: Long, iterations: Int) {
        actor.runOnKernel { it.uv.relaxUvs(meshId, iterations) }
    }

    override suspend fun packUdim(meshId: Long, tileCount: Int, margin: Float) {
        actor.runOnKernel { it.uv.packUdim(meshId, tileCount, margin) }
    }

    override suspend fun selectIslandAt(meshId: Long, domain: SelectionDomain, u: Float, v: Float, additive: Boolean) {
        actor.runOnKernel { it.uv.selectIslandAt(meshId, domain, u, v, additive) }
    }

    override suspend fun selectBox(meshId: Long, domain: SelectionDomain, box: UvSelectionBox, op: SelectionOp) {
        actor.runOnKernel { it.uv.selectBox(meshId, domain, box, op) }
    }

    override suspend fun transformSelected(meshId: Long, step: UvTransformStep) {
        actor.runOnKernel {
            it.uv.transformSelected(meshId, step.du, step.dv, step.rotRad, step.scaleU, step.scaleV, step.recordUndo)
        }
    }

    override suspend fun sculptDab(meshId: Long, spec: UvSculptDabSpec) {
        actor.runOnKernel { it.uv.sculptDab(meshId, spec) }
    }
}
