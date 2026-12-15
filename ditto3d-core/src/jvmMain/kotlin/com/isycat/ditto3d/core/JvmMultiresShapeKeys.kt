package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.addShapeKeyFromCurrent
import com.isycat.ditto3d.kernel.bakeShapeKeyMix
import com.isycat.ditto3d.kernel.captureShapeKeyBasis
import com.isycat.ditto3d.kernel.listShapeKeys
import com.isycat.ditto3d.kernel.meshFilter
import com.isycat.ditto3d.kernel.multiresActiveLevel
import com.isycat.ditto3d.kernel.multiresAddLevel
import com.isycat.ditto3d.kernel.multiresApplyBase
import com.isycat.ditto3d.kernel.multiresConformBase
import com.isycat.ditto3d.kernel.multiresLevelCount
import com.isycat.ditto3d.kernel.multiresRebuildSubdivisions
import com.isycat.ditto3d.kernel.multiresSwitchLevel
import com.isycat.ditto3d.kernel.removeShapeKey
import com.isycat.ditto3d.kernel.resetToShapeKeyBasis
import com.isycat.ditto3d.kernel.setShapeKeyMuted
import com.isycat.ditto3d.kernel.setShapeKeyWeight

internal class JvmMultiresOperations(private val actor: JvmSceneActor) : SceneMultiresOperations {
    override suspend fun info(meshId: Long): MultiresInfo = actor.runOnKernel { scene ->
        MultiresInfo(
            levelCount = scene.sculpt.multiresLevelCount(meshId),
            activeLevel = scene.sculpt.multiresActiveLevel(meshId),
        )
    }

    override suspend fun addLevel(meshId: Long): Int = actor.runOnKernel { it.sculpt.multiresAddLevel(meshId) }

    override suspend fun switchLevel(meshId: Long, targetLevel: Int): Boolean =
        actor.runOnKernel { it.sculpt.multiresSwitchLevel(meshId, targetLevel) }

    override suspend fun conformBase(meshId: Long): Boolean = actor.runOnKernel { it.sculpt.multiresConformBase(meshId) }

    override suspend fun applyBase(meshId: Long): Boolean = actor.runOnKernel { it.sculpt.multiresApplyBase(meshId) }

    override suspend fun rebuildSubdivisions(meshId: Long, maxLevels: Int): Int =
        actor.runOnKernel { it.sculpt.multiresRebuildSubdivisions(meshId, maxLevels) }

    override suspend fun applyMeshFilter(meshId: Long, filterKind: Int, strength: Float, iterations: Int): Int =
        actor.runOnKernel { it.sculpt.meshFilter(meshId, filterKind, strength, iterations) }
}

internal class JvmShapeKeyOperations(private val actor: JvmSceneActor) : SceneShapeKeyOperations {
    override suspend fun list(meshId: Long): List<ShapeKeyInfo> = actor.runOnKernel { scene ->
        scene.listShapeKeys(meshId).map { ShapeKeyInfo(it.index, it.name, it.weight, it.muted) }
    }

    override suspend fun captureBasis(meshId: Long): Boolean = actor.runOnKernel { it.captureShapeKeyBasis(meshId) }

    override suspend fun resetToBasis(meshId: Long): Boolean = actor.runOnKernel { it.resetToShapeKeyBasis(meshId) }

    override suspend fun addFromCurrent(meshId: Long, name: String): Int = actor.runOnKernel { it.addShapeKeyFromCurrent(meshId, name) }

    override suspend fun setWeight(meshId: Long, keyIndex: Int, weight: Float): Boolean =
        actor.runOnKernel { it.setShapeKeyWeight(meshId, keyIndex, weight) }

    override suspend fun setMuted(meshId: Long, keyIndex: Int, muted: Boolean): Boolean =
        actor.runOnKernel { it.setShapeKeyMuted(meshId, keyIndex, muted) }

    override suspend fun remove(meshId: Long, keyIndex: Int): Boolean = actor.runOnKernel { it.removeShapeKey(meshId, keyIndex) }

    override suspend fun bakeMix(meshId: Long, name: String): Int = actor.runOnKernel { it.bakeShapeKeyMix(meshId, name) }
}
