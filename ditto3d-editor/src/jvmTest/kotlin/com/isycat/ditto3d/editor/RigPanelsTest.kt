package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.Vec3
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import toolkit.ui.MenuItem
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The panels and menus of Rig: which ones show, the rows of the bones, and copying weights from another mesh. */
class RigPanelsTest {
    @Test fun everyBoneStandsUnderItsParentAndAFoldedOneHidesAllBelow() {
        val bones = listOf(bone(0, -1), bone(1, 0), bone(3, -1), bone(2, 1), bone(4, 0))
        assertEquals(listOf(0 to 0, 1 to 1, 2 to 2, 4 to 1, 3 to 0), rows(bones))
        assertEquals(listOf(0 to 0, 1 to 1, 4 to 1, 3 to 0), rows(bones, folded = setOf(1)))
        assertEquals(listOf(0 to 0, 3 to 0), rows(bones, folded = setOf(0)))
        assertEquals(listOf(true, false, null, null), boneTreeItems(bones, setOf(1), onRemove = {}).map { it.open })
    }

    @Test fun aBoneWithoutItsParentOrInARingStillHasOneRow() {
        assertEquals(listOf(5 to 0), rows(listOf(bone(5, 9))))
        assertEquals(listOf(1 to 0, 2 to 1), rows(listOf(bone(1, 2), bone(2, 1))))
        assertEquals(listOf(1 to 0), rows(listOf(bone(1, 1))))
    }

    @Test fun theCrossOfARowRemovesTheBoneOfThatRow() {
        val removed = mutableListOf<Int>()
        val rows = boneTreeItems(listOf(bone(0, -1), bone(4, 0), bone(2, 0)), folded = emptySet(), onRemove = { removed += it })
        for (row in rows) checkNotNull(row.onRemove).invoke()
        assertEquals(listOf(0, 4, 2), removed)
    }

    @Test fun thePanelsFollowWhatTheRigIsUsedFor() = withCube {
        setSceneMacroMode(MacroMode.Rig)
        assertEquals(listOf(PanelKey.Bones, PanelKey.Skeleton, PanelKey.RigShapeKeys), shownPanels())
        studio.addSkeletonBone()
        awaitIdle()
        assertEquals(listOf(PanelKey.Bones, PanelKey.Skeleton, PanelKey.Bone, PanelKey.Pose, PanelKey.RigShapeKeys), shownPanels())
        Ditto3dRigWeightOps.setSubMode(this, RigSubMode.WeightPaint)
        awaitIdle()
        assertEquals(listOf(PanelKey.Bones, PanelKey.Skeleton, PanelKey.WeightBrush, PanelKey.RigShapeKeys), shownPanels())
    }

    @Test fun theWeightBrushIsNamedAfterTheBonesItPaints() = withCube {
        studio.addSkeletonBone()
        awaitIdle()
        Ditto3dRigWeightOps.addChildBone(this)
        awaitIdle()
        Ditto3dRigBoneOps.renameBone(this, 0, "Ear.L")
        awaitIdle()
        Ditto3dRigBoneOps.renameBone(this, 1, "Ear.R")
        awaitIdle()
        weightBrush = weightBrush.copy(xMirror = false)
        assertEquals("Ear.L", weightBrushPanel(this, skeletonBones[0], 0).title)
        weightBrush = weightBrush.copy(xMirror = true)
        assertEquals("Ear.L \u27F7 Ear.R", weightBrushPanel(this, skeletonBones[0], 0).title)
    }

    @Test fun weightsAreTransferredFromTheWeightsMenuInAPanelOfTheirOwn() = withCube {
        setSceneMacroMode(MacroMode.Rig)
        val first = checkNotNull(state.activeObjectId)
        assertTrue(!transferItem().enabled)
        studio.addSkeletonBone()
        awaitIdle()
        studio.bindSkinWeights()
        awaitIdle()
        val second = primitives.cube(1f)
        state = state.withAddedObject(primitives.objectInfo(second, "Second"))
        assertEquals(second, state.activeObjectId)

        transferItem().also { assertTrue(it.enabled) }.action()
        val transfer = assertNotNull(weightTransfer)
        assertEquals(WeightTransfer(target = second, source = first), transfer)
        assertNotNull(oneOffPanel())

        Ditto3dWeightTransfer.apply(this, transfer)
        awaitIdle()
        assertNull(weightTransfer)
        assertNull(oneOffPanel())
        assertEquals("Undo transfer weights", undo.undoLabel)
    }

    @Test fun theTransferPanelClosesWithItsModeAndItsMesh() = withCube {
        val second = primitives.cube(1f)
        state = state.withAddedObject(primitives.objectInfo(second, "Second"))
        Ditto3dWeightTransfer.open(this)
        assertNotNull(oneOffPanel())
        weightTransfer = weightTransfer?.copy(target = MISSING)
        assertNull(oneOffPanel())
        Ditto3dWeightTransfer.open(this)
        setSceneMacroMode(MacroMode.Uv)
        assertNull(weightTransfer)
    }

    private fun bone(id: Int, parent: Int) = SkeletonBoneItem(id, "Bone $id", parent, Vec3.ZERO, Vec3.UNIT_Y)

    private fun rows(bones: List<SkeletonBoneItem>, folded: Set<Int> = emptySet()) =
        boneTreeItems(bones, folded, onRemove = {}).map { it.key to it.level }

    private fun Ditto3dDocument.shownPanels() = rigPanels(this).map { PanelKey.valueOf(it.key) }

    private fun Ditto3dDocument.transferItem(): MenuItem =
        Ditto3dRigMenus.rigMenus(this).flatMap { it.children.orEmpty() }.single { it.label == "Transfer weights…" }

    private fun withCube(test: suspend Ditto3dDocument.() -> Unit) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val doc = runBlocking { documentWithCube(scope) }
        try {
            runBlocking { doc.test() }
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private companion object {
        const val MISSING = 4_242L
    }
}
