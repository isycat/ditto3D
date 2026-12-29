package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushPreferencesState
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SculptAlphaPreset
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportPressEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** Settings that all meshes share reach the mesh that is sculpted, and what belongs to one mesh stays with it. */
class SculptSettingsTest {
    private fun withDocument(test: suspend Ditto3dDocument.() -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        val doc = emptyDocument(scope)
        try {
            doc.test()
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private suspend fun Ditto3dDocument.addBall(name: String): Long {
        val id = primitives.sphere(1f)
        state = state.withAddedObject(primitives.objectInfo(id, name))
        return id
    }

    /** A press, and a [drag] whose dabs depend a little on how much time passes between them. */
    private suspend fun Ditto3dDocument.stroke(
        id: Long,
        brush: BrushKind = BrushKind.Draw,
        drag: Boolean = true,
        prefs: BrushPreferencesState.() -> BrushPreferencesState = { this },
    ) {
        selectObject(id)
        activeBrush = brush
        updateBrushPrefs { it.copy(dyntopoEnabled = false).prefs() }
        studio.setToolMode(ModelToolMode.Sculpt)
        awaitIdle()
        interaction.onPrimaryPress(ViewportPressEvent(normX = 0.5f, normY = 0.5f))
        awaitIdle()
        if (drag) interaction.onPrimaryDrag(ViewportDragEvent(0.52f, 0.5f, 20f, 0f, shift = false, ctrl = false))
        awaitIdle()
        interaction.onPrimaryRelease(wasDrag = drag)
        awaitIdle()
    }

    private suspend fun Ditto3dDocument.bounds(id: Long): List<Float> =
        primitives.objectInfo(id, "").bounds.run { listOf(min.x, min.y, min.z, max.x, max.y, max.z) }

    @Test
    fun layersOfAnotherMeshAreNeitherShownNorChanged() = withDocument {
        val first = addBall("First")
        addSculptLayer()
        awaitIdle()
        assertEquals(listOf("Sculpt layer 1"), sculptLayers.map { it.name })
        assertEquals(0, activeSculptLayerIndex)
        val second = addBall("Second")
        assertEquals(emptyList(), sculptLayers, "before the panel has read the new mesh")
        assertEquals(-1, activeSculptLayerIndex)
        addSculptLayer()
        awaitIdle()
        setSculptLayerStrength(0, 0.5f)
        awaitIdle()
        Ditto3dZbrushActions.removeSculptLayer(this, 0)
        awaitIdle()
        assertEquals(emptyList(), sculptLayers)
        assertEquals(emptyList(), primitives.meshTools.listSculptLayers(second).layers)
        assertEquals(listOf(1f), primitives.meshTools.listSculptLayers(first).layers.map { it.strength })

        selectObject(first)
        refreshMeshPanels()
        assertEquals(1, sculptLayers.size)
        // A step of the mesh that is not active leaves what the panel shows alone.
        history.undo()
        awaitIdle()
        assertEquals(1, primitives.meshTools.listSculptLayers(second).layers.size)
        assertEquals(listOf(SculptLayerItem(0, "Sculpt layer 1", 1f)), sculptLayers)
    }

    @Test
    fun undoingAReorderShowsTheLayerThatRecords() = withDocument {
        val id = addBall("Ball")
        repeat(3) {
            addSculptLayer()
            awaitIdle()
        }
        suspend fun assertPicked(name: String, order: List<Int>) {
            awaitIdle()
            assertEquals(order.map { "Sculpt layer $it" }, sculptLayers.map { it.name })
            assertEquals(name, sculptLayers[activeSculptLayerIndex].name)
            assertEquals(primitives.meshTools.listSculptLayers(id).active, activeSculptLayerIndex)
        }
        assertPicked("Sculpt layer 3", listOf(1, 2, 3))
        Ditto3dZbrushActions.moveSculptLayer(this, 2, 0)
        assertPicked("Sculpt layer 3", listOf(3, 1, 2))
        history.undo()
        assertPicked("Sculpt layer 3", listOf(1, 2, 3))
        history.redo()
        assertPicked("Sculpt layer 3", listOf(3, 1, 2))
    }

    @Test
    fun frontFacesOnlySparesTheBackOfAThinBody() = withDocument {
        fun changed(before: List<Float>, after: List<Float>) = before.indices.count { before[it] != after[it] }
        val moved = listOf(true, false).map { frontOnly ->
            val id = addBall("Ball")
            val before = bounds(id)
            stroke(id) { copy(radius = 4f, strength = 1f, frontFacesOnly = frontOnly) }
            changed(before, bounds(id)).also {
                state = state.withRemovedObject(id)
                primitives.setVisible(id, false)
            }
        }
        assertTrue(moved[0] in 1 until moved[1], "$moved")
    }

    @Test
    fun theStencilInThePanelIsTheOneThatIsSculptedWith() = withDocument {
        suspend fun ball(preset: SculptAlphaPreset, before: suspend (Long) -> Unit = {}): List<Float> {
            val id = addBall("Ball")
            before(id)
            applyAlphaPreset(preset)
            stroke(id, drag = false) { copy(radius = 1.5f, strength = 1f) }
            return bounds(id).also {
                state = state.withRemovedObject(id)
                primitives.setVisible(id, false)
            }
        }
        val plain = ball(SculptAlphaPreset.None)
        val stamped = ball(SculptAlphaPreset.Rivet)
        assertNotEquals(plain, stamped)
        val again = ball(SculptAlphaPreset.None) { id ->
            applyAlphaPreset(SculptAlphaPreset.Rivet)
            interaction.sculptSetup.beforeStroke(id, BrushKind.Draw)
        }
        assertEquals(plain, again)
    }

    private suspend fun Ditto3dDocument.faceCounts(id: Long): Map<Int, Int> {
        awaitIdle()
        return primitives.listFaceGroups(id).associate { it.groupId to it.faceCount }.also { counts ->
            assertEquals(counts, faceGroups.associate { it.groupId to it.faceCount }, "what the panel shows")
        }
    }

    private fun Ditto3dDocument.pickedGroup(id: Long): Int? = pickedFaceGroup(id, faceGroups)

    @Test
    fun strokesOfTheFaceSetBrushGoIntoThePickedGroup() = withDocument {
        val id = addBall("Ball")
        stroke(id, BrushKind.FaceSet, drag = false) { copy(radius = 0.3f) }
        assertEquals(1, pickedGroup(id))
        val small = faceCounts(id)
        assertEquals(setOf(0, 1), small.keys)
        stroke(id, BrushKind.FaceSet, drag = false) { copy(radius = 0.5f) }
        val grown = faceCounts(id)
        assertEquals(setOf(0, 1), grown.keys)
        assertTrue(grown.getValue(1) > small.getValue(1), "$small to $grown")

        Ditto3dFaceGroupActions.pickForBrush(this, id, null)
        stroke(id, BrushKind.FaceSet, drag = false) { copy(radius = 0.3f) }
        assertEquals(2, pickedGroup(id))
        val two = faceCounts(id)
        assertEquals(setOf(0, 1, 2), two.keys)

        Ditto3dFaceGroupActions.pickForBrush(this, id, 1)
        stroke(id, BrushKind.FaceSet, drag = false) { copy(radius = 0.8f) }
        val back = faceCounts(id)
        assertEquals(setOf(0, 1), back.keys, "the first group has covered the second")
        assertTrue(back.getValue(1) > two.getValue(1) + two.getValue(2), "$two to $back")

        Ditto3dFaceGroupActions.pickForBrush(this, id, 0)
        stroke(id, BrushKind.FaceSet, drag = false) { copy(radius = 0.4f) }
        val cleared = faceCounts(id)
        assertEquals(setOf(0, 1), cleared.keys)
        assertTrue(cleared.getValue(1) < back.getValue(1), "$back to $cleared")
        assertEquals(0, pickedGroup(id))
    }

    @Test
    fun aGroupThatIsGoneIsNoLongerPicked() = withDocument {
        val id = addBall("Ball")
        stroke(id, BrushKind.FaceSet, drag = false) { copy(radius = 0.5f) }
        val made = faceCounts(id)
        history.undo()
        assertEquals(setOf(0), faceCounts(id).keys + 0)
        assertEquals(null, pickedGroup(id))
        stroke(id, BrushKind.FaceSet, drag = false) { copy(radius = 0.5f) }
        assertEquals(made, faceCounts(id))
        assertEquals(1, pickedGroup(id))
    }

    @Test
    fun aCancelledStrokeOfTheFaceSetBrushPicksNothing() = withDocument {
        val id = addBall("Ball")
        selectObject(id)
        activeBrush = BrushKind.FaceSet
        studio.setToolMode(ModelToolMode.Sculpt)
        awaitIdle()
        interaction.onPrimaryPress(ViewportPressEvent(normX = 0.5f, normY = 0.5f))
        awaitIdle()
        assertTrue(interaction.cancelActiveDrag())
        awaitIdle()
        assertEquals(emptyMap(), pickedFaceGroups.toMap())
        // It stands in the same place, so the press has to have only one of them under it.
        state = state.withRemovedObject(id)
        primitives.setVisible(id, false)
        val other = addBall("Other")
        stroke(other, BrushKind.FaceSet, drag = false) { copy(radius = 0.5f) }
        assertEquals(setOf(other), pickedFaceGroups.keys.toSet(), "each mesh has its own")
    }

    @Test
    fun onlyTheGroupUnderThePointerIsLit() = withDocument {
        val id = addBall("Ball")
        stroke(id, BrushKind.FaceSet, drag = false) { copy(radius = 0.5f) }
        interaction.onHoverExit()
        assertEquals(null, faceGroupLight.lit, "a picked group is not lit by being picked")

        suspend fun litAt(normX: Float): Int? {
            interaction.onHover(normX, 0.5f)
            awaitIdle()
            return faceGroupLight.lit?.groupId
        }
        val center = litAt(0.5f)
        assertEquals(1, center)
        interaction.onHoverExit()
        assertEquals(null, faceGroupLight.lit)

        // The rest of the ball is in no group.
        val ballEdge = generateSequence(0.5f) { it + 0.01f }.takeWhile { it < 1f }.first { litAt(it) == null }
        assertTrue(sculptCursor != null, "still on the ball at $ballEdge")

        faceGroupLight.enterRow(id, 0)
        assertEquals(0, faceGroupLight.lit?.groupId, "the row of Default lights its faces")
        faceGroupLight.enterRow(id, 1)
        faceGroupLight.leaveRow(id, 0)
        assertEquals(1, faceGroupLight.lit?.groupId, "the row left last is not the one under the pointer")
        faceGroupLight.leaveRow(id, 1)
        assertEquals(null, faceGroupLight.lit)

        litAt(0.5f)
        activeBrush = BrushKind.Draw
        assertEquals(null, faceGroupLight.lit, "with another brush")
        assertEquals(null, litAt(0.5f))
    }

    @Test
    fun aStrokeLightsTheGroupThatItPaints() = withDocument {
        val id = addBall("Ball")
        selectObject(id)
        activeBrush = BrushKind.FaceSet
        updateBrushPrefs { it.copy(dyntopoEnabled = false, radius = 0.5f) }
        studio.setToolMode(ModelToolMode.Sculpt)
        awaitIdle()
        interaction.onPrimaryPress(ViewportPressEvent(normX = 0.5f, normY = 0.5f))
        awaitIdle()
        assertEquals(1, faceGroupLight.lit?.groupId)
        interaction.onPrimaryRelease(wasDrag = false)
        awaitIdle()
        assertEquals(1, faceGroupLight.lit?.groupId)
    }

    @Test
    fun edgesAreAlignedOnEverySideOfTheSymmetry() {
        val sym = SymmetrySettings(mirrorX = true)
        val request = SculptDragRequest(
            1L,
            SculptDragMotion(RayQuery(0f, 0f, 5f, 0f, 0f, -1f), null, Vec3(0.5f, 0f, 1f), Vec3.UNIT_Z, Vec3.ZERO, 0f),
            SculptDragBrush(
                1L,
                0.2f,
                false,
                BrushPreferencesState(dyntopoEnabled = true, topologyRake = 0.5f),
                sym,
                BrushDabParams(BrushKind.Draw, radius = 0.2f),
            ),
        )
        val (step, _) = buildFusedSculptStep(request, Vec3(0.75f, 0.25f, 1f), Vec3.UNIT_Z)
        assertEquals(
            listOf(listOf(0.75f, 0.25f, 1f, 0.25f, 0.25f, 0f), listOf(-0.75f, 0.25f, 1f, -0.25f, 0.25f, 0f)),
            step.rakes.map { listOf(it.cx, it.cy, it.cz, it.dx, it.dy, it.dz) },
        )
    }

    private suspend fun Ditto3dDocument.pointsAfterStroke(brush: BrushKind, detail: Float?): Pair<Int, Int> {
        val id = addBall("Ball")
        val before = primitives.objectInfo(id, "").vertexCount
        stroke(id, brush) { copy(radius = 0.4f, dyntopoEnabled = detail != null && brush != BrushKind.Remesh, dyntopoDetailSize = detail) }
        val after = primitives.objectInfo(id, "").vertexCount
        state = state.withRemovedObject(id)
        primitives.setVisible(id, false)
        return before to after
    }

    @Test
    fun onlyBrushesWithDynamicDetailChangeThePointsAndOnlyRemeshWhileItIsOff() = withDocument {
        assertFalse(BrushPreferencesState().dyntopoEnabled)
        for (brush in Ditto3dPreferencesPages.SCULPT_BAR_CATALOG) {
            val (before, off) = pointsAfterStroke(brush, detail = null)
            assertEquals(brush == BrushKind.Remesh, off != before, "$brush with dynamic detail off: $before to $off")
            val (_, on) = pointsAfterStroke(brush, detail = FINER_THAN_BALL)
            assertEquals(supportsDynamicDetail(brush), on != before, "$brush with dynamic detail on: $before to $on")
        }
    }

    @Test
    fun remeshRaisesAndLowersTheDetailAndOnlyLowersItWhenSetSo() = withDocument {
        val (before, raised) = pointsAfterStroke(BrushKind.Remesh, FINER_THAN_BALL)
        assertTrue(raised > before, "raised: $before to $raised")
        val (_, lowered) = pointsAfterStroke(BrushKind.Remesh, MAX_DYNTOPO_EDGE_M)
        assertTrue(lowered < before, "lowered: $before to $lowered")
        updateBrushPrefs { it.copy(remeshOnlyLowers = true) }
        assertEquals(before, pointsAfterStroke(BrushKind.Remesh, FINER_THAN_BALL).second, "a finer detail while it only lowers")
        assertTrue(pointsAfterStroke(BrushKind.Remesh, MAX_DYNTOPO_EDGE_M).second < before)
        assertFalse(state.brushPrefs.dyntopoEnabled, "the switch of the other brushes stays as it was")
    }

    @Test
    fun remeshLeavesAMeshWithSculptLayersAsItIs() = withDocument {
        val id = addBall("Ball")
        addSculptLayer()
        awaitIdle()
        val before = primitives.objectInfo(id, "").vertexCount
        stroke(id, BrushKind.Remesh) { copy(radius = 0.4f, dyntopoDetailSize = FINER_THAN_BALL) }
        assertEquals(before, primitives.objectInfo(id, "").vertexCount)
    }

    @Test
    fun theDetailFollowsTheBrushUntilItIsSet() {
        val prefs = BrushPreferencesState(radius = 0.4f)
        assertEquals(0.01f, prefs.detailEdge, 1e-6f)
        assertEquals(0.002f, prefs.copy(radius = 0.08f).detailEdge, 1e-6f)
        assertEquals(0.05f, prefs.copy(radius = 0.08f, dyntopoDetailSize = 0.05f).detailEdge, 1e-6f)
    }
}

private const val FINER_THAN_BALL = 0.05f
