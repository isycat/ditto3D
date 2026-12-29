package com.isycat.ditto3d.editor

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.unit.Density
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.withBones
import com.isycat.ditto3d.kernel.WeightPaintDabArgs
import com.isycat.ditto3d.viewport.Ditto3dTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.lang.foreign.ValueLayout
import kotlin.math.abs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val PICKS = 40
private const val PICTURE = 300
private const val ALPHA_SHIFT = 24

/** What the bones of a scene do to its meshes, and that one skeleton has nothing to do with another. */
class BonesTest {
    @Test fun anAppliedPoseKeepsTheShapeTheBonesAndThePaintedWeights() = withArm { mesh ->
        studio.bindSkinWeights()
        awaitIdle()
        // All of the cube follows the middle bone.
        val everywhere =
            WeightPaintDabArgs(0f, 0f, 0f, 0f, 1f, 0f, 1, WeightBrushOp.Set.brushKindCode, WeightBrushOp.Set.blendModeCode, 1f, 100f, 1f)
        repeat(4) { platform.skeletons.weightDab(mesh, everywhere) }
        pose(1, 35f)
        val shape = shape(mesh)
        val bones = skeletonBones

        Ditto3dRigBoneOps.applyPose(this)
        awaitIdle()
        assertClose(shape, shape(mesh))
        for ((posed, applied) in bones zip skeletonBones) {
            assertTrue((posed.head - applied.head).length() < NEAR && (posed.tail - applied.tail).length() < NEAR, "$posed, $applied")
        }

        pose(2, 40f)
        assertClose(shape, shape(mesh))
        pose(1, 20f)
        assertNotEquals(shape, shape(mesh))
        pose(1, 0f)
        pose(2, 0f)
        assertClose(shape, shape(mesh))
    }

    @Test fun nothingFollowsADeletedBone() = withArm { mesh ->
        Ditto3dRigBoneOps.deleteBone(this, 0)
        awaitIdle()
        assertEquals(listOf(1, 2), skeletonBones.map { it.id })
        assertEquals(-1, skeletonBones.first().parentId)
        studio.bindSkinWeights()
        awaitIdle()
        val before = shape(mesh)
        pose(1, 50f)
        val still = (before zip shape(mesh)).count { (a, b) -> (a - b).length() < NEAR }
        // The bone turns about its head, and nothing of the cube is there.
        assertEquals(0, still, "of ${before.size}")
    }

    @Test fun whatADeletedBoneMovedFollowsItsParent() = withArm { mesh ->
        studio.bindSkinWeights()
        awaitIdle()
        val rest = shape(mesh)
        pose(1, 50f)
        Ditto3dRigBoneOps.deleteBone(this, 1)
        awaitIdle()
        assertClose(rest, shape(mesh))
        assertEquals(0, skeletonBones.last().parentId)
    }

    @Test fun aNewSkeletonHasNoBonesOfADeletedOne() = withArm { mesh ->
        pose(0, 30f)
        val old = checkNotNull(Ditto3dHierarchyOps.activeSkeletonId(this))
        state = state.copy(activeObjectId = old, selectedIds = setOf(old))
        deleteActive()
        awaitIdle()
        state = state.copy(activeObjectId = mesh, selectedIds = setOf(mesh))
        val new = Ditto3dHierarchyOps.addSkeletonObject(this)
        awaitIdle()
        assertNotEquals(old, new)
        assertEquals(emptyList(), skeletonBones)
        studio.addSkeletonBone()
        awaitIdle()
        assertEquals(1, platform.skeletons.worldBones(new).size)
        assertEquals(0f, bonePoses.of(new, 0).rollDeg)
    }

    @Test fun scenesDoNotShareThePosesOfTheirBones() = withArm {
        pose(0, 40f)
        val skeleton = Ditto3dHierarchyOps.activeSkeletonId(this)
        withArm {
            assertEquals(skeleton, Ditto3dHierarchyOps.activeSkeletonId(this))
            assertEquals(0f, bonePoses.of(skeleton, 0).rollDeg)
            pose(0, 5f)
            undo.undo()
            awaitIdle()
            assertEquals(0f, bonePoses.of(skeleton, 0).rollDeg)
        }
        assertEquals(40f, bonePoses.of(skeleton, 0).rollDeg)
    }

    @Test fun aBoneAwayFromTheEndOfItsParentIsLinkedToIt() = withArm {
        assertEquals(listOf<Vec3?>(null, null, null), Ditto3dHierarchyOps.bonesOnView(this).map { it.linkFrom })
        val (first, second) = skeletonBones
        val aside = Vec3(1f, 0f, 0f)
        Ditto3dRigBoneOps.updateBoneRest(this, 1, second.head + aside, second.tail + aside, 0f)
        awaitIdle()
        assertEquals(first.head, Ditto3dHierarchyOps.bonesOnView(this)[1].linkFrom)
    }

    @Test fun bonesAtNoStrengthAreNeitherDrawnNorPicked() = withArm {
        val kept = Ditto3dPreferencesPages.viewportPrefs
        fun strength(share: Float) {
            Ditto3dPreferencesPages.viewportPrefs = kept.withBones(state.macroMode, state.toolMode, share)
        }
        fun picked() = (0..PICKS * PICKS).any {
            Ditto3dRigWeightOps.findBoneAtRay(this, it / PICKS / PICKS.toFloat(), it % PICKS / PICKS.toFloat()) >= 0
        }
        try {
            assertTrue(picked())
            val full = inkOfWork(this)
            strength(0.5f)
            assertTrue(picked())
            assertTrue(inkOfWork(this) in 1 until full, "Half as strong is less ink")
            strength(0f)
            assertFalse(picked())
            assertEquals(0L, inkOfWork(this))
        } finally {
            Ditto3dPreferencesPages.viewportPrefs = kept
        }
    }

    /** How much is drawn over the model, as the sum of all that covers it. */
    private fun inkOfWork(doc: Ditto3dDocument): Long {
        val scene = ImageComposeScene(PICTURE, PICTURE, Density(1f)) {
            Ditto3dTheme { WorkOnModel(doc, Modifier.fillMaxSize()) }
        }
        try {
            val pixels = scene.render(0L).toComposeImageBitmap().toPixelMap()
            return pixels.buffer.sumOf { (it ushr ALPHA_SHIFT).toLong() }
        } finally {
            scene.close()
        }
    }

    @Test fun mirroredWeightDabPaintsPairedBoneInOneCall() = withArm { mesh ->
        Ditto3dRigWeightOps.addChildBone(this, explicitParentIndex = 0)
        awaitIdle()
        val leftBone = 1
        val rightBone = 3
        studio.bindSkinWeights()
        awaitIdle()
        val resetToRoot = WeightPaintDabArgs(
            0f, 0f, 0f, 0f, 1f, 0f, 0, WeightBrushOp.Set.brushKindCode, WeightBrushOp.Set.blendModeCode, 1f, 100f, 1f,
        )
        repeat(4) { platform.skeletons.weightDab(mesh, resetToRoot) }
        val rest = shape(mesh)

        val mirroredDab = WeightPaintDabArgs(
            cx = 1f,
            cy = 0f,
            cz = 0f,
            nx = 1f,
            ny = 0f,
            nz = 0f,
            group = leftBone.toShort(),
            brushKind = WeightBrushOp.Set.brushKindCode,
            blendMode = WeightBrushOp.Set.blendModeCode,
            targetWeight = 1f,
            radius = 0.65f,
            strength = 1f,
            autoNormalize = true,
            xMirror = true,
            mirrorGroup = rightBone,
        )
        repeat(4) { platform.skeletons.weightDab(mesh, mirroredDab) }

        pose(rightBone, 40f)
        val afterRightPose = shape(mesh)
        val leftMovedByRight = rest.zip(afterRightPose).count { (a, b) -> a.x < -0.5f && (a - b).length() > NEAR }
        val rightMovedByRight = rest.zip(afterRightPose).count { (a, b) -> a.x > 0.5f && (a - b).length() > NEAR }
        assertTrue(leftMovedByRight > 0, "mirrorGroup=$rightBone must receive mirrored weights on -X")
        assertEquals(0, rightMovedByRight, "mirrorGroup=$rightBone must not move +X vertices")

        pose(rightBone, 0f)
        pose(leftBone, 40f)
        val afterLeftPose = shape(mesh)
        val rightMovedByLeft = rest.zip(afterLeftPose).count { (a, b) -> a.x > 0.5f && (a - b).length() > NEAR }
        val leftMovedByLeft = rest.zip(afterLeftPose).count { (a, b) -> a.x < -0.5f && (a - b).length() > NEAR }
        assertTrue(rightMovedByLeft > 0, "group=$leftBone must receive weights on +X")
        assertEquals(0, leftMovedByLeft, "group=$leftBone must not move -X vertices")
    }

    @Test fun scenesDoNotShareRigGestureState() = withArm {
        rigGesture.weightDabInFlight = true
        assertTrue(isStrokeActive)
        withArm {
            assertEquals(false, isStrokeActive, "a second document must not inherit active stroke state from the first")
            val skel = checkNotNull(Ditto3dHierarchyOps.activeSkeletonId(this))
            beginBonePose(skel)
            poseBoneCoalesced(skel, 0, Vec3(0f, 0f, 25f), fastRender = false)
            endBonePose()
            awaitIdle()
            assertEquals(25f, bonePoses.of(skel, 0).rollDeg)
        }
        assertTrue(isStrokeActive, "ending a gesture on another document must not clear this document's gesture state")
        rigGesture.weightDabInFlight = false
    }

    @Test fun clearBoneWeightsLeavesZeroInfluenceForClearedBone() = withArm { mesh ->
        studio.bindSkinWeights()
        awaitIdle()
        val paintAll = WeightPaintDabArgs(
            0f, 0f, 0f, 0f, 1f, 0f, 1, WeightBrushOp.Set.brushKindCode, WeightBrushOp.Set.blendModeCode, 1f, 100f, 1f,
        )
        repeat(4) { platform.skeletons.weightDab(mesh, paintAll) }
        val rest = shape(mesh)

        selectedBoneIndex = 1
        state = state.copy(activeObjectId = mesh, selectedIds = setOf(mesh))
        Ditto3dRigWeightOps.runWeightTool(this, "clear")
        awaitIdle()

        pose(1, 50f)
        assertClose(rest, shape(mesh))
    }

    @Test fun weightDabHitsSingleBoundMeshBehindUnrelatedBlocker() = withArm { mesh ->
        studio.bindSkinWeights()
        awaitIdle()
        val blocker = primitives.cube(4f)
        state = state.withAddedObject(primitives.objectInfo(blocker, "Blocker"), select = false)
        onViewportResize(1000, 1000)
        updateCamera { OrbitCamera(yawRad = 0f, pitchRad = 0f, distance = 6f) }
        selectedBoneIndex = 1
        state = state.copy(activeObjectId = mesh, selectedIds = setOf(mesh))
        sculptCursor = null

        Ditto3dRigWeightOps.paintWeightAtScreen(this, normX = 0.5f, normY = 0.5f, invert = false)
        awaitIdle()
        Ditto3dRigWeightOps.endWeightStroke(this)
        awaitIdle()

        val cursor = assertNotNull(sculptCursor, "Single-bound weight dab must raycast bound mesh directly past unrelated blocker")
        assertTrue(cursor.center.z < 1.5f, "Hit must land on bound mesh at origin, got z=${cursor.center.z}")
    }

    /** A cube with an arm of three bones, one above the other. */
    private fun withArm(work: suspend Ditto3dDocument.(mesh: Long) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = emptyDocument(scope)
        try {
            val mesh = doc.primitives.cube(2f)
            doc.primitives.subdivide(mesh, 2)
            doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(mesh, "Cube"))
            Ditto3dHierarchyOps.addSkeletonObject(doc)
            doc.awaitIdle()
            doc.studio.addSkeletonBone()
            doc.awaitIdle()
            repeat(2) {
                Ditto3dRigWeightOps.addChildBone(doc)
                doc.awaitIdle()
            }
            doc.work(mesh)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private suspend fun Ditto3dDocument.pose(bone: Int, roll: Float) {
        poseBoneEuler(bone, 0f, 0f, roll)
        awaitIdle()
    }

    private suspend fun Ditto3dDocument.shape(mesh: Long): List<Vec3> = actor.runOnKernel { scene ->
        val view = scene.surface.syncSurfaceRenderView(mesh)
        List(view.triCount * 3) { corner ->
            val vertex = view.triIndices.getAtIndex(ValueLayout.JAVA_INT, corner.toLong()) * VERTEX_WORDS
            val (x, y, z) = List(3) { view.moonshineVertices.getAtIndex(ValueLayout.JAVA_FLOAT, vertex + it) }
            Vec3(x, y, z)
        }
    }

    private fun assertClose(expected: List<Vec3>, actual: List<Vec3>) {
        assertEquals(expected.size, actual.size)
        val far = (expected zip actual).maxOf { (a, b) -> abs((a - b).length()) }
        assertTrue(far < NEAR, "A corner is $far away")
    }

    private companion object {
        const val NEAR = 1e-3f
        const val VERTEX_WORDS = 12L
    }
}
