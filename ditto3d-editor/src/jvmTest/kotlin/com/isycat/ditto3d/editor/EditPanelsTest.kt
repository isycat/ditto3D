package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.Drop
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.MeshTransferFlags
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BrushKind
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import toolkit.ui.MenuItem
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** What the panels of the Edit mode do, and which of them are open. */
class EditPanelsTest {
    @Test fun aModifierThatIsAddedAndSetIsOneStep() = withCube { cube ->
        addAndEditModifier(cube, ObjectModifierKind.Array)
        awaitIdle()
        val uid = modifiers(cube).single().uid
        assertEquals(uid, assertIs<ModifierEdit>(shownEditTool()?.first).uid)
        for (count in 3..5) updateObjectModifier(cube, uid) { it.copy(arrayCount = count) }
        awaitIdle()
        delay(LATER_MS)
        updateObjectModifier(cube, uid) { it.copy(arrayCount = 4) }
        awaitIdle()
        confirmEditTool()
        assertNull(editTool)
        assertEquals(4, modifiers(cube).single().arrayCount)
        assertEquals(4 * CUBE_TRIANGLES, state.objectById(cube)!!.triangleCount)

        undo.undo()
        awaitIdle()
        assertTrue(modifiers(cube).isEmpty())
        assertEquals(CUBE_TRIANGLES, state.objectById(cube)!!.triangleCount)
    }

    @Test fun cancelLeavesAnAddedModifierOut() = withCube { cube ->
        addAndEditModifier(cube, ObjectModifierKind.Subdivision)
        awaitIdle()
        updateObjectModifier(cube, modifiers(cube).single().uid) { it.copy(subdivLevels = 2) }
        awaitIdle()
        cancelEditTool()
        awaitIdle()
        assertNull(editTool)
        assertTrue(modifiers(cube).isEmpty())
        assertEquals(CUBE_TRIANGLES, state.objectById(cube)!!.triangleCount)
        assertFalse(undo.canRedo)
    }

    @Test fun cancelPutsAModifierBackAsItWas() = withCube { cube ->
        addObjectModifier(cube, ObjectModifierKind.Array)
        awaitIdle()
        val before = modifiers(cube).single()
        editModifier(cube, before.uid)
        cancelEditTool()
        awaitIdle()
        assertEquals(listOf(before), modifiers(cube), "Nothing was set")

        editModifier(cube, before.uid)
        updateObjectModifier(cube, before.uid) { it.copy(arrayCount = 6) }
        awaitIdle()
        translateActiveTo(1f, 0f, 0f)
        awaitIdle()
        cancelEditTool()
        awaitIdle()
        assertEquals(listOf(before), modifiers(cube), "Set before something else was done")
    }

    @Test fun aRemovedModifierClosesItsPanel() = withCube { cube ->
        addAndEditModifier(cube, ObjectModifierKind.Mirror)
        awaitIdle()
        removeObjectModifier(cube, modifiers(cube).single().uid)
        awaitIdle()
        assertNull(editTool)
    }

    @Test fun modifiersGoWhereTheyAreLetGo() = withCube { cube ->
        for (kind in listOf(ObjectModifierKind.Mirror, ObjectModifierKind.Weld, ObjectModifierKind.Smooth)) {
            addObjectModifier(cube, kind)
            awaitIdle()
        }
        val (mirror, weld, smooth) = modifiers(cube).map { it.uid }
        suspend fun drop(uid: Long, at: Long, where: Drop.Where): List<Long> {
            moveObjectModifier(cube, uid, Drop(at, where))
            awaitIdle()
            return modifiers(cube).map { it.uid }
        }
        assertEquals(listOf(weld, smooth, mirror), drop(mirror, smooth, Drop.Where.After))
        assertEquals(listOf(mirror, weld, smooth), drop(mirror, weld, Drop.Where.Before))
        assertEquals(listOf(mirror, smooth, weld), drop(smooth, mirror, Drop.Where.After))
    }

    @Test fun aSlowDragInTheTransformPanelIsOneStep() = withCube { cube ->
        val steps = LiveSteps()
        translateActiveTo(1f, 0f, 0f, steps.live())
        awaitIdle()
        delay(LATER_MS)
        translateActiveTo(2f, 0f, 0f, steps.live())
        translateActiveTo(3f, 0f, 0f, steps.kept())
        awaitIdle()
        translateActiveTo(4f, 0f, 0f, steps.kept())
        awaitIdle()
        val places = mutableListOf(state.objectById(cube)!!.location.x)
        repeat(2) {
            undo.undo()
            awaitIdle()
            places += state.objectById(cube)!!.location.x
        }
        assertEquals(listOf(4f, 3f, 0f), places)
    }

    @Test fun oneToolIsOpenAtATime() = withCube { cube ->
        setSceneToolMode(ModelToolMode.MeshEdit)
        openEditTool(DataTransfer(cube))
        Ditto3dRetopoTool.start(this, cube, targetId = 0L)
        assertNull(editTool)
        assertTrue(retopoSession.isActive)
        Ditto3dModelingTool.activate(this, InteractiveModelingTool.LoopCut)
        assertNull(editTool)
        assertFalse(retopoSession.isActive)

        openPrintAudit(cube)
        awaitIdle()
        assertFalse(modelingSession.isActive)
        assertTrue(productionState.lastAudit!!.isWatertight)

        openActionTool(ActionToolKind.Decimate)
        assertNull(editTool)
        openEditTool(DataTransfer(cube))
        assertNull(activeActionTool)

        val sphere = primitives.sphere()
        state = state.withAddedObject(primitives.objectInfo(sphere, "Sphere"))
        selectObject(sphere)
        assertNull(editTool, "It was open for the other mesh")
    }

    @Test fun retopologyIsOpenUntilDoneOrAnotherTool() = withCube { cube ->
        val panels = listOf(PanelKey.Transform, PanelKey.Modifiers, PanelKey.FaceGroups)
        assertEquals(panels.map { it.name }, meshEditPanels(this).map { it.key })
        val closers = listOf<Ditto3dDocument.() -> Unit>(
            { openActionTool(ActionToolKind.Decimate) },
            { Ditto3dModelingTool.activate(this, InteractiveModelingTool.LoopCut) },
            { openEditTool(DataTransfer(cube)) },
            { setSceneToolMode(ModelToolMode.Sculpt) },
            { Ditto3dRetopoTool.end(this) },
        )
        for (leaves in closers) {
            choose(Ditto3dMeshMenus.remeshSubmenu(this), Ditto3dStrings.meshRetopologyTool())
            assertEquals(cube, retopoSession.meshId)
            assertNotNull(oneOffPanel())
            leaves()
            assertFalse(retopoSession.isActive)
        }
        assertNull(oneOffPanel())
    }

    @Test fun aNewRetopoMeshLiesOverTheActiveMesh() = withCube { cube ->
        val other = primitives.sphere()
        state = state.withAddedObject(primitives.objectInfo(other, "Sphere"), select = false)
        choose(Ditto3dMeshMenus.remeshSubmenu(this), Ditto3dStrings.retopoNewMesh())
        awaitIdle()
        val first = retopoSession.meshId
        assertEquals(first, state.activeObjectId)
        assertEquals(cube, retopoSession.targetMeshId)
        assertEquals(cube, modifiers(first).single().shrinkwrapTargetId)

        retopoSession = retopoSession.copy(targetMeshId = other)
        choose(Ditto3dMeshMenus.remeshSubmenu(this), Ditto3dStrings.retopoNewMesh())
        awaitIdle()
        assertNotEquals(first, retopoSession.meshId)
        assertEquals(other, retopoSession.targetMeshId, "The same surface as the mesh drawn on before")
    }

    @Test fun aShrinkwrapAddedWhileDrawingFollowsTheReferenceSurface() = withCube { cube ->
        val meshes = List(2) { primitives.sphere() }
        for (mesh in meshes) state = state.withAddedObject(primitives.objectInfo(mesh, "Sphere"), select = false)
        Ditto3dRetopoTool.start(this, cube, targetId = meshes.last())
        addAndEditModifier(cube, ObjectModifierKind.Shrinkwrap)
        awaitIdle()
        assertEquals(meshes.last(), modifiers(cube).single().shrinkwrapTargetId)
    }

    @Test fun shapesAreMadeFromTheMenuAndMixedInRig() = withCube { cube ->
        val menu = shapeKeysSubmenu(this)
        choose(menu, Ditto3dStrings.shapekeysCaptureBasis())
        choose(menu, Ditto3dStrings.shapekeysAddKey())
        choose(menu, Ditto3dStrings.shapekeysAddKey())
        awaitIdle()
        assertEquals(listOf("Key 1", "Key 2"), activeShapeKeys.map { it.name })
        assertTrue(Ditto3dSculptMenus.sculptMeshMenuItems(this).any { it.label == menu.label })

        setSceneMacroMode(MacroMode.Rig)
        assertEquals(PanelKey.RigShapeKeys.name, rigPanels(this).last().key)
        assertEquals(cube, shapeKeyMesh())
        Ditto3dHierarchyOps.addSkeletonObject(this)
        awaitIdle()
        assertNotEquals(cube, state.activeObjectId)
        refreshMeshPanels()
        assertEquals(cube, shapeKeyMesh(), "The skeleton moves it")
        assertEquals(2, activeShapeKeys.size)
    }

    @Test fun sculptShowsFaceGroupsOnlyUnderTheirBrush() = withCube {
        setSceneToolMode(ModelToolMode.Sculpt)
        val always = listOf(PanelKey.SculptBrush.name, PanelKey.SculptLayers.name)
        for (brush in listOf(BrushKind.Clay, BrushKind.Mask)) {
            activeBrush = brush
            assertEquals(always, sculptPanels(this).map { it.key })
        }
        activeBrush = BrushKind.FaceSet
        assertEquals(always + PanelKey.SculptFaceGroups.name, sculptPanels(this).map { it.key })
    }

    @Test fun theMaskMenuSetsTheMaskBrushAndAutoMasking() = withCube {
        fun menu() = Ditto3dSculptMenus.sculptMaskMenu(this)
        fun item(name: String) = menu().children!!.single { it.label == name }
        assertEquals(true to null, item(Ditto3dStrings.sculptMaskPaint()).run { checked to shortcut })
        assertEquals(false to "X", item(Ditto3dStrings.sculptMaskErase()).run { checked to shortcut })
        choose(menu(), Ditto3dStrings.sculptMaskErase())
        assertTrue(state.brushPrefs.maskErase)
        assertEquals(false to "X", item(Ditto3dStrings.sculptMaskPaint()).run { checked to shortcut })

        val flags = item(Ditto3dStrings.automaskSection()).children!!
        assertEquals(5, flags.size)
        flags.forEach { it.action() }
        assertTrue(item(Ditto3dStrings.automaskSection()).children!!.all { it.checked == true })
        item(Ditto3dStrings.automaskSection()).children!!.first().action()
        assertEquals(1, item(Ditto3dStrings.automaskSection()).children!!.count { it.checked != true })
    }

    @Test fun theAuditMendsFirstAndClosesOnceNothingIsWrong() = withCube { cube ->
        openPrintAudit(cube)
        awaitIdle()
        confirmEditTool()
        assertNull(editTool, "Nothing was wrong")

        val open = primitives.cylinder(capEnds = false)
        state = state.withAddedObject(primitives.objectInfo(open, "Pipe"))
        openPrintAudit(open)
        awaitIdle()
        assertFalse(auditOf(open)!!.isWatertight)
        confirmEditTool()
        awaitIdle()
        assertTrue(auditOf(open)!!.isWatertight)
        assertIs<PrintAudit>(editTool)
        confirmEditTool()
        assertNull(editTool)
    }

    @Test fun dataComesFromThePickedMesh() = withCube { cube ->
        val tool = DataTransfer(cube)
        openEditTool(tool)
        confirmEditTool()
        assertEquals(tool, editTool, "There is no mesh to take it from")

        val sphere = primitives.sphere()
        state = state.withAddedObject(primitives.objectInfo(sphere, "Sphere"), select = false)
        tool.flags = MeshTransferFlags.NORMALS
        confirmEditTool()
        awaitIdle()
        assertNull(editTool)
        assertTrue(undo.canUndo)
    }

    @Test fun aPickedPlaneWaitsForItsPoints() = withCube { cube ->
        Ditto3dModelingTool.activate(this, InteractiveModelingTool.Bisect)
        assertTrue(modelingSession.isReady)
        modelingSession = modelingSession.copy(bisectPicked = true, bisectPoints = listOf(Vec3.ZERO))
        Ditto3dModelingTool.commitActive(this)
        awaitIdle()
        assertTrue(modelingSession.isActive)
        assertEquals(CUBE_TRIANGLES, state.objectById(cube)!!.triangleCount)

        modelingSession = modelingSession.copy(bisectPicked = false)
        Ditto3dModelingTool.commitActive(this)
        awaitIdle()
        assertFalse(modelingSession.isActive)
        assertNotEquals(CUBE_TRIANGLES, state.objectById(cube)!!.triangleCount)
    }

    @Test fun bridgeWaitsForApply() = withCube {
        Ditto3dModelingTool.activate(this, InteractiveModelingTool.Bridge)
        assertFalse(Ditto3dModelingTool.handleViewportClick(this, 0.5f, 0.5f), "A click still selects")
        assertTrue(modelingSession.isActive)
        Ditto3dModelingTool.commitActive(this)
        awaitIdle()
        assertFalse(modelingSession.isActive)
    }

    @Test fun severalRowsAreChosenAndHiddenTogether() = withCube { cube ->
        val other = primitives.cube(2f)
        state = state.withAddedObject(primitives.objectInfo(other, "Other"), select = false)
        selectInHierarchy(setOf(cube, other))
        assertEquals(setOf(cube, other), state.selectedIds)
        assertEquals(other, state.activeObjectId)
        setHidden(state.selectedIds, hidden = true)
        awaitIdle()
        assertTrue(listOf(cube, other).none { state.objectById(it)!!.visible })
        undo.undo()
        awaitIdle()
        assertTrue(listOf(cube, other).all { state.objectById(it)!!.visible })

        selectInHierarchy(setOf(cube))
        assertEquals(cube, state.activeObjectId)
        assertEquals(setOf(cube), state.selectedIds)
    }

    private fun choose(menu: MenuItem, name: String) = menu.children!!.single { it.label == name }.action()

    private fun Ditto3dDocument.modifiers(mesh: Long): List<ObjectModifierItem> = objectModifiers[mesh].orEmpty()

    private fun withCube(work: suspend Ditto3dDocument.(Long) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = documentWithCube(scope)
        try {
            doc.awaitIdle()
            doc.work(checkNotNull(doc.state.activeObjectId))
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private companion object {
        const val CUBE_TRIANGLES = 12

        /** Past the time in which edits alike become one step by themselves. */
        const val LATER_MS = 800L
    }
}
