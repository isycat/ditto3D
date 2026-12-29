package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import java.lang.foreign.ValueLayout
import kotlin.math.round
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Commands do their work at once, where they once asked for symmetry or an attached skeleton first. */
class NoSetupStepTest {
    @Test fun symmetrizeMirrorsAcrossXWhenNoSymmetryIsOn() = follows("symmetrize", "Symmetrize (X)")

    @Test fun snappingToSymmetryUsesXWhenNoSymmetryIsOn() = follows("snap-sym", "Snap to symmetry (X)")

    @Test fun symmetrizeKeepsToTheSymmetryThatIsOn() = withLopsidedCube { mesh ->
        state = state.copy(sceneSymmetry = SymmetrySettings(mirrorZ = true))
        assertEquals("Symmetrize (Z)", Ditto3dMeshDispatcher.symmetrizeMenuLabel(this))
        val before = shape(mesh)
        Ditto3dMeshDispatcher.runTopologyAction(this, "symmetrize")
        awaitIdle()
        assertTrue(mirrored(before, Vec3(-1f, 1f, 1f)) != before, "X was lopsided")
        val now = shape(mesh)
        assertEquals(now, mirrored(now, Vec3(1f, 1f, -1f)))
        assertNotEquals(now, mirrored(now, Vec3(-1f, 1f, 1f)))
    }

    @Test fun everyRigToolAttachesTheSkeletonToTheOnlyMesh() {
        fun tool(name: String, use: Ditto3dDocument.() -> Unit) = name to use
        val tools = listOf(
            tool("bind") { studio.bindSkinWeights() },
            tool("envelope") { Ditto3dMeshDispatcher.runRigMenuAction(this, "env-weights") },
        ) + listOf("normalize", "smooth", "limit4", "mirror", "clear").map { op ->
            tool(op) { Ditto3dRigWeightOps.runWeightTool(this, op) }
        }
        for ((name, use) in tools) {
            withLooseSkeleton { mesh, skeleton ->
                assertEquals(setOf(skeleton), state.selectedIds)
                assertTrue(bindItem().enabled, name)
                attachesInOneStep(name, skeleton, mesh, use)
            }
        }
    }

    @Test fun aBoundMeshFollowsItsBonesWithNothingButTheSkeletonSelected() = withLooseSkeleton { mesh, _ ->
        studio.bindSkinWeights()
        awaitIdle()
        val rest = shape(mesh)
        poseBoneEuler(0, 0f, 0f, 40f)
        awaitIdle()
        assertNotEquals(rest, shape(mesh))
    }

    @Test fun bindAttachesTheOneSelectedMeshOfSeveral() = withLooseSkeleton { mesh, skeleton ->
        val other = addCube("Other")
        state = state.withSelection(setOf(skeleton, other), skeleton)
        attachesInOneStep("bind", skeleton, other) { studio.bindSkinWeights() }
        state = state.withSelection(setOf(mesh), mesh)
        studio.bindSkinWeights()
        awaitIdle()
        assertEquals(other, state.objectById(skeleton)?.targetGroupId, "an attached skeleton stays where it is")
    }

    @Test fun aSceneOfSeveralMeshesAsksWhichOne() = withLooseSkeleton { _, skeleton ->
        addCube("Other")
        setSceneMacroMode(MacroMode.Rig)
        assertTrue(!bindItem().enabled)
        assertEquals(Ditto3dStrings.offNoMesh(), whyMenusAreOff())
        val steps = undo.history.size
        val uses: List<Ditto3dDocument.() -> Unit> = listOf(
            { studio.bindSkinWeights() },
            { Ditto3dMeshDispatcher.runRigMenuAction(this, "env-weights") },
            { Ditto3dRigWeightOps.runWeightTool(this, "smooth") },
        )
        for (use in uses) {
            announce("Before")
            use()
            awaitIdle()
            assertEquals(Ditto3dStrings.offNoMesh(), announcement?.text)
        }
        assertEquals(steps, undo.history.size)
        assertNull(state.objectById(skeleton)?.targetGroupId)
    }

    @Test fun theWeightBrushAttachesWhereItPaintsAndNotBesideTheMesh() = withLooseSkeleton { mesh, skeleton ->
        onViewportResize(VIEW, VIEW)
        updateCamera { OrbitCamera(yawRad = 0f, pitchRad = 0f, distance = 6f) }
        val steps = undo.history.size
        paint(0.02f)
        assertEquals(steps, undo.history.size)
        assertNull(state.objectById(skeleton)?.targetGroupId)
        attachesInOneStep("brush", skeleton, mesh) { runBlocking { paint(0.5f) } }
    }

    private suspend fun Ditto3dDocument.paint(at: Float) {
        Ditto3dRigWeightOps.paintWeightAtScreen(this, normX = at, normY = at, invert = false)
        awaitIdle()
        Ditto3dRigWeightOps.endWeightStroke(this)
        awaitIdle()
    }

    private suspend fun Ditto3dDocument.attachesInOneStep(name: String, skeleton: Long, mesh: Long, use: Ditto3dDocument.() -> Unit) {
        fun target() = state.objectById(skeleton)?.targetGroupId
        val steps = undo.history.size
        use()
        awaitIdle()
        assertEquals(mesh, target(), name)
        assertEquals(steps + 1, undo.history.size, name)
        undo.undo()
        awaitIdle()
        assertNull(target(), name)
        undo.redo()
        awaitIdle()
        assertEquals(mesh, target(), name)
    }

    private fun follows(op: String, label: String) {
        for (mode in listOf(ModelToolMode.MeshEdit, ModelToolMode.Sculpt)) {
            withLopsidedCube { mesh ->
                state = state.copy(toolMode = mode)
                val shown = if (op == "snap-sym") {
                    Ditto3dMeshDispatcher.snapToSymmetryMenuLabel(this)
                } else {
                    Ditto3dMeshDispatcher.symmetrizeMenuLabel(this)
                }
                assertEquals(label.lowercase(), shown.lowercase())
                val before = shape(mesh)
                assertNotEquals(before, mirrored(before, ACROSS_X))
                val steps = undo.history.size
                Ditto3dMeshDispatcher.runTopologyAction(this, op)
                awaitIdle()
                val after = shape(mesh)
                assertEquals(after, mirrored(after, ACROSS_X))
                assertEquals(steps + 1, undo.history.size)
                assertTrue(!state.sceneSymmetry.anyActive, "symmetry itself stays off")
                undo.undo()
                awaitIdle()
                assertEquals(before, shape(mesh))
            }
        }
    }

    private fun Ditto3dDocument.bindItem() = Ditto3dRigMenus.rigMenus(this).flatMap { it.children.orEmpty() }
        .single { it.label == Ditto3dStrings.meshBindHeatWeights() }

    private suspend fun Ditto3dDocument.addCube(name: String): Long {
        val id = primitives.cube(2f)
        state = state.withAddedObject(primitives.objectInfo(id, name), select = false)
        return id
    }

    /** A cube that reaches a little further on one side of X and of Z. */
    private fun withLopsidedCube(work: suspend Ditto3dDocument.(mesh: Long) -> Unit) = withDocument {
        val mesh = primitives.cube(2f)
        state = state.withAddedObject(primitives.objectInfo(mesh, "Cube"))
        translateActiveTo(LOPSIDED, 0f, LOPSIDED)
        awaitIdle()
        Ditto3dMeshDispatcher.runTopologyAction(this, "apply-trs")
        awaitIdle()
        work(mesh)
    }

    /** A cube and a skeleton of one bone that is attached to nothing. */
    private fun withLooseSkeleton(work: suspend Ditto3dDocument.(mesh: Long, skeleton: Long) -> Unit) = withDocument {
        val mesh = addCube("Cube")
        val skeleton = Ditto3dHierarchyOps.addSkeletonObject(this)
        awaitIdle()
        studio.addSkeletonBone()
        awaitIdle()
        assertNull(state.objectById(skeleton)?.targetGroupId)
        work(mesh, skeleton)
    }

    private fun withDocument(work: suspend Ditto3dDocument.() -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = emptyDocument(scope)
        try {
            doc.work()
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private suspend fun Ditto3dDocument.shape(mesh: Long): Set<Vec3> = actor.runOnKernel { scene ->
        val view = scene.surface.syncSurfaceRenderView(mesh)
        List(view.triCount * 3) { corner ->
            val vertex = view.triIndices.getAtIndex(ValueLayout.JAVA_INT, corner.toLong()) * VERTEX_WORDS
            val (x, y, z) = List(3) { view.moonshineVertices.getAtIndex(ValueLayout.JAVA_FLOAT, vertex + it) }
            rounded(Vec3(x, y, z))
        }.toSet()
    }

    private fun mirrored(shape: Set<Vec3>, by: Vec3) = shape.map { rounded(Vec3(it.x * by.x, it.y * by.y, it.z * by.z)) }.toSet()

    /** Without a negative zero, which counts as another number. */
    private fun rounded(at: Vec3): Vec3 {
        fun part(value: Float) = round(value * PRECISION) / PRECISION + 0f
        return Vec3(part(at.x), part(at.y), part(at.z))
    }

    private companion object {
        val ACROSS_X = Vec3(-1f, 1f, 1f)
        const val LOPSIDED = 0.02f
        const val PRECISION = 1e4f
        const val VERTEX_WORDS = 12L
        const val VIEW = 1000
    }
}
