package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.SelectionOp
import com.isycat.ditto3d.kernel.UvSculptDabSpec
import com.isycat.ditto3d.kernel.UvSelectionBox

internal class WasmSceneUvOperations(private val actor: WasmSceneActor) : SceneUvOperations {
    override suspend fun autoSeams(meshId: Long, angleDeg: Float) = actor.meshOperation("autoSeams", meshId, angleDeg.toDouble())

    override suspend fun markSelectedSeams(meshId: Long, seam: Boolean) =
        actor.meshOperation("markSelectedSeams", meshId, if (seam) 1.0 else 0.0)

    override suspend fun unwrapSlim(meshId: Long, iterations: Int, margin: Float) =
        actor.meshOperation("unwrapSlim", meshId, iterations.toDouble(), margin.toDouble())

    override suspend fun unwrapPelt(meshId: Long, iterations: Int, margin: Float, stretcherTension: Float) =
        actor.meshOperation("unwrapPelt", meshId, iterations.toDouble(), margin.toDouble(), stretcherTension.toDouble())

    override suspend fun unwrapLscm(meshId: Long, margin: Float, relaxIters: Int) =
        actor.meshOperation("unwrapLscm", meshId, margin.toDouble(), relaxIters.toDouble())

    override suspend fun projectBox(meshId: Long, scale: Float) = actor.meshOperation("projectBox", meshId, scale.toDouble())

    override suspend fun projectCylindrical(meshId: Long) = actor.meshOperation("projectCylindrical", meshId)

    override suspend fun projectSpherical(meshId: Long) = actor.meshOperation("projectSpherical", meshId)

    override suspend fun resetUvs(meshId: Long) = actor.meshOperation("resetUvs", meshId)

    override suspend fun orientSelected(meshId: Long) = actor.meshOperation("orientSelected", meshId)

    override suspend fun averageIslandsScale(meshId: Long) = actor.meshOperation("averageIslandsScale", meshId)

    override suspend fun relaxUvs(meshId: Long, iterations: Int) = actor.meshOperation("relaxUvs", meshId, iterations.toDouble())

    override suspend fun packUdim(meshId: Long, tileCount: Int, margin: Float) =
        actor.meshOperation("packUdim", meshId, tileCount.toDouble(), margin.toDouble())

    override suspend fun selectIslandAt(meshId: Long, domain: SelectionDomain, u: Float, v: Float, additive: Boolean) =
        actor.meshOperation("selectIslandAt", meshId, domain.code.toDouble(), u.toDouble(), v.toDouble(), if (additive) 1.0 else 0.0)

    override suspend fun selectBox(meshId: Long, domain: SelectionDomain, box: UvSelectionBox, op: SelectionOp) = actor.meshOperation(
        "selectBox",
        meshId,
        domain.code.toDouble(),
        box.minU.toDouble(),
        box.minV.toDouble(),
        box.maxU.toDouble(),
        box.maxV.toDouble(),
        op.code.toDouble(),
    )

    override suspend fun transformSelected(meshId: Long, step: UvTransformStep) = actor.meshOperation(
        "transformSelected",
        meshId,
        step.du.toDouble(),
        step.dv.toDouble(),
        step.rotRad.toDouble(),
        step.scaleU.toDouble(),
        step.scaleV.toDouble(),
        if (step.recordUndo) 1.0 else 0.0,
    )

    override suspend fun sculptDab(meshId: Long, spec: UvSculptDabSpec) = actor.meshOperation(
        "sculptDab",
        meshId,
        spec.brushKind.toDouble(),
        spec.cu.toDouble(),
        spec.cv.toDouble(),
        spec.du.toDouble(),
        spec.dv.toDouble(),
        spec.radius.toDouble(),
        spec.strength.toDouble(),
        spec.falloff.code.toDouble(),
        if (spec.lockBorders) 1.0 else 0.0,
    )
}
