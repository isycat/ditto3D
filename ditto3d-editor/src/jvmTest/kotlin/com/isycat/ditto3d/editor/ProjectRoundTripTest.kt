package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ByteArraySource
import com.isycat.ditto3d.core.ConstructionData
import com.isycat.ditto3d.core.OrganicObjectData
import com.isycat.ditto3d.core.ProjectPaint
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.bones
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

/** What is in a scene is there again after it was saved and opened. */
class ProjectRoundTripTest {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Unconfined)
    private val documents = ArrayList<Ditto3dDocument>()

    private fun document() = emptyDocument(scope).also(documents::add)

    private suspend fun reopened(from: Ditto3dDocument): Ditto3dDocument {
        settle()
        val bytes = from.projectBytes()
        return document().also { assertTrue(it.loadProjectBytes(bytes)) }
    }

    private suspend fun settle() {
        do {
            val running = job.children.filter { it.isActive }.toList()
            running.forEach { it.join() }
            yield()
        } while (running.isNotEmpty())
    }

    private fun scenes(test: suspend () -> Unit) = runBlocking {
        try {
            test()
        } finally {
            documents.forEach { it.close() }
            scope.cancel()
        }
    }

    private suspend fun Ditto3dDocument.addCube(name: String): Long {
        val id = primitives.cube(2f)
        state = state.withAddedObject(primitives.objectInfo(id, name))
        return id
    }

    private fun Ditto3dDocument.named(name: String): SceneObjectInfo = state.objectsById.values.single { it.name == name }

    /** The outliner, with names in place of ids. */
    private fun Ditto3dDocument.outliner() = state.order.map { state.objectsById.getValue(it) }.map { info ->
        fun nameOf(id: Long?) = id?.let { state.objectById(it)?.name }
        listOf(info.name, info.kind, nameOf(info.parentId), nameOf(info.targetGroupId), info.visible, info.locked, info.collapsed) +
            listOf(info.construction, info.vertexCount, info.bounds)
    }

    private fun Ditto3dDocument.skeletonParts(name: String): List<Any?> {
        val id = named(name).id
        val poses = bonesBySkeletonId.getValue(id).map { bonePoses.of(id, it.id) }
        val deleted = rigsByObjectId.getValue(id).bones().indices.filter { bonePoses.isDeleted(id, it) }
        return listOf(bonesBySkeletonId[id], poses, rigsByObjectId.getValue(id).bones(), deleted)
    }

    @Test
    fun skeletonsStayThroughTwoSaves() = scenes {
        val doc = document()
        val cube = doc.addCube("Cube")
        val rig = Ditto3dHierarchyOps.addSkeletonObject(doc, cube)
        repeat(3) {
            Ditto3dRigWeightOps.addChildBone(doc)
            settle()
        }
        Ditto3dRigBoneOps.renameBone(doc, 1, "Ellbogen ü")
        settle()
        doc.skeletons.bindSkin(rig, cube)
        doc.skeletons.pose(rig, cube, 1, Vec3(0.4f, 0f, 0f))
        doc.bonePoses.record(rig, 1, Vec3(23f, 0f, 0f))
        Ditto3dRigBoneOps.deleteBone(doc, 2)
        settle()
        doc.refreshGeometryAfterEdit(cube)
        val second = Ditto3dHierarchyOps.addSkeletonObject(doc)
        doc.state = doc.state.withSelection(setOf(second))
        Ditto3dRigWeightOps.addChildBone(doc)
        settle()
        val names = listOf(rig, second).map { doc.state.objectsById.getValue(it).name }

        val once = reopened(doc)
        val twice = reopened(once)
        for (copy in listOf(once, twice)) {
            assertEquals(doc.outliner(), copy.outliner())
            for (name in names) assertEquals(doc.skeletonParts(name), copy.skeletonParts(name))
        }
        // The rig still moves the mesh.
        val mesh = twice.named("Cube")
        twice.skeletons.pose(twice.named(names[0]).id, mesh.id, 1, Vec3(1f, 0f, 0.5f))
        assertNotEquals(mesh.bounds, twice.primitives.objectInfo(mesh.id, "").bounds)
    }

    @Test
    fun sculptLayersShapeKeysAndFaceGroupNamesStay() = scenes {
        val doc = document()
        val other = doc.addCube("Plain")
        val cube = doc.addCube("Cube")
        doc.primitives.multires.addLevel(cube)
        doc.addSculptLayer()
        settle()
        doc.setSculptLayerStrength(0, 0.4f)
        settle()
        doc.primitives.shapeKeys.captureBasis(cube)
        doc.primitives.shapeKeys.addFromCurrent(cube, "Smile")
        doc.faceGroupNames[cube to 0] = "Body"
        settle()

        val copy = reopened(doc)
        copy.selectObject(copy.named("Cube").id)
        copy.refreshMeshPanels()
        assertEquals(listOf(SculptLayerItem(0, "Sculpt layer 1", 0.4f)), copy.sculptLayers)
        assertEquals(0, copy.activeSculptLayerIndex)
        assertEquals(doc.primitives.multires.info(cube), copy.activeMultiresInfo)
        assertTrue(copy.activeMultiresInfo.levelCount > 1)
        assertEquals(doc.primitives.shapeKeys.list(cube), copy.activeShapeKeys)
        assertTrue(copy.activeShapeKeys.any { it.name == "Smile" })
        assertEquals(mapOf((copy.named("Cube").id to 0) to "Body"), copy.faceGroupNames.toMap())
        // Another mesh does not show the layers of this one.
        copy.selectObject(copy.named("Plain").id)
        copy.refreshMeshPanels()
        assertEquals(emptyList(), copy.sculptLayers)
        assertEquals(emptyList(), doc.primitives.meshTools.listSculptLayers(other).layers)
    }

    @Test
    fun theOutlinerStaysAndDeletedObjectsDoNotReturn() = scenes {
        val doc = document()
        val first = doc.addCube("First")
        val deleted = doc.addCube("Deleted")
        val hidden = doc.addCube("Hidden")
        doc.addCube("Last")
        doc.state = doc.state.withSelection(setOf(first, hidden))
        Ditto3dHierarchyOps.groupSelected(doc)
        settle()
        val group = doc.state.activeObjectId!!
        doc.toggleVisibility(hidden)
        doc.toggleLock(first)
        Ditto3dHierarchyOps.toggleCollapsed(doc, group)
        doc.state = doc.state.withSelection(setOf(first))
        val plane = ConstructionData.Plane(Vec3(0f, 1f, 0f), Vec3.UNIT_X)
        Ditto3dConstructionOps.add(doc, ConstructionKind.Plane, plane)
        settle()
        doc.state = doc.state.withSelection(setOf(deleted))
        doc.deleteActive()
        settle()

        val copy = reopened(doc)
        assertEquals(doc.outliner(), copy.outliner())
        assertEquals(3, copy.sceneFiles.meshIds().size)
        assertTrue(copy.state.objectsById.values.any { it.kind == SceneObjectKind.ConstructionPlane })
        assertFalse(copy.dirty)
    }

    @Test
    fun curvesCanStillBeEdited() = scenes {
        val doc = document()
        Ditto3dOrganicBlocking.addBezierCurve(doc)
        settle()
        val curve = doc.state.activeObjectId!!
        val copy = reopened(doc)
        val restored = copy.state.objectsById.keys.single()
        assertTrue(doc.organicObjectsById.getValue(curve) is OrganicObjectData.Bezier)
        assertEquals(doc.organicObjectsById.getValue(curve), copy.organicObjectsById[restored])
    }

    private suspend fun shrinkwrapped(doc: Ditto3dDocument): Pair<Long, Long> {
        val target = doc.primitives.sphere(1.5f, 16, 8)
        doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(target, "Target"))
        val cube = doc.addCube("Wrapped")
        val item = ObjectModifierItem(uid = 1L, kind = ObjectModifierKind.Shrinkwrap, shrinkwrapTargetId = target)
        doc.objectModifiers[cube] = listOf(item)
        doc.primitives.setModifierSlot(cube, -1, item.kind.code, true, item.toKernelParams())
        return target to cube
    }

    @Test
    fun shrinkwrapFindsItsTargetInAnotherScene() = scenes {
        val doc = document()
        val (_, wrapped) = shrinkwrapped(doc)
        val bounds = doc.primitives.objectInfo(wrapped, "").bounds
        val bytes = doc.projectBytes()
        val scene = document()
        repeat(2) { scene.addCube("Other $it") }
        assertTrue(scene.loadProjectBytes(bytes))
        val copy = scene.named("Wrapped")
        assertEquals(scene.named("Target").id, scene.objectModifiers.getValue(copy.id).single().shrinkwrapTargetId)
        assertEquals(bounds, copy.bounds)
    }

    @Test
    fun aDeletedShrinkwrapTargetIsKeptButNotShown() = scenes {
        val doc = document()
        val (target, _) = shrinkwrapped(doc)
        doc.state = doc.state.withSelection(setOf(target))
        doc.deleteActive()
        val copy = reopened(reopened(doc))
        assertEquals(listOf("Wrapped"), copy.state.objectsById.values.map { it.name })
        val targetId = copy.objectModifiers.values.single().single().shrinkwrapTargetId
        assertEquals(copy.sceneFiles.meshIds().toSet() - copy.state.order.toSet(), setOf(targetId))
    }

    @Test
    fun importingKeepsTheNodesOfTheScene() = scenes {
        val doc = document()
        doc.addCube("Cube")
        doc.geoGraphState = GeoNodesGraphState.preset("boolean")
        doc.geoGraphDirty = true
        val bytes = doc.projectBytes()
        val scene = document()
        val own = GeoNodesGraphState.preset("noise").copy(outputX = 77f)
        scene.geoGraphState = own
        scene.geoGraphDirty = true
        assertFalse(scene.loadProjectBytes(bytes), "The person is told")
        assertEquals(own, scene.geoGraphState)
        assertEquals("Cube", scene.state.activeObject()?.name)
    }

    @Test
    fun importingASkeletonCanBeUndoneAndRedone() = scenes {
        val doc = document()
        val rig = Ditto3dHierarchyOps.addSkeletonObject(doc, doc.addCube("Cube"))
        Ditto3dRigWeightOps.addChildBone(doc)
        settle()
        val name = doc.state.objectsById.getValue(rig).name
        val parts = doc.skeletonParts(name)
        val bytes = doc.projectBytes()

        val scene = document()
        scene.addCube("Other")
        scene.history.run("Import", EditScope()) { scene.loadProjectBytes(bytes) }
        assertEquals(parts, scene.skeletonParts(name))
        scene.history.undo()
        settle()
        assertEquals(listOf("Other"), scene.state.objectsById.values.map { it.name })
        assertEquals(1, reopened(scene).state.order.size)
        scene.history.redo()
        settle()
        assertEquals(parts, scene.skeletonParts(name))
    }

    @Test
    fun projectsWithManyMeshesOpenInFull() = scenes {
        val doc = document()
        val ids = List(1100) { doc.primitives.cube(0.1f) }
        doc.state = ids.fold(doc.state) { state, id -> state.withAddedObject(SceneObjectInfo(id, "Cube $id"), select = false) }
        val copy = reopened(doc)
        assertEquals(1100, copy.state.objectsById.size)
        assertEquals("Cube ${ids.last()}", copy.state.objectsById.getValue(copy.state.order.last()).name)
    }

    @Test
    fun aFileThatDoesNotOpenSaysWhy() = scenes {
        val doc = document()
        doc.addCube("Cube")
        val bytes = doc.projectBytes()
        // The text ends with the format and a brace, before the last 12 bytes.
        assertEquals("\"format\":1}", bytes.copyOf(bytes.size - 12).decodeToString().takeLast(11))
        val newer = bytes.copyOf().also { it[it.size - 14] = '9'.code.toByte() }
        assertEquals(Ditto3dStrings.openProjectNewer(), assertFails { document().loadProjectBytes(newer) }.message)
        val damaged = bytes.copyOf().also { it[it.size - 13] = '!'.code.toByte() }
        assertEquals(Ditto3dStrings.openProjectDamaged(), assertFails { document().loadProjectBytes(damaged) }.message)
    }

    /** When this fails because the kernel writes paint of a later version, raise the format of projects with it. */
    @Test
    fun theFormatGoesUpWithThePaintOfTheKernel() = scenes {
        val doc = document()
        val cube = doc.addCube("Cube")
        doc.state = doc.state.withSelection(setOf(cube), activeId = cube)
        doc.addFill()
        val bytes = doc.projectBytes()
        val painted = checkNotNull(ProjectPaint.read(ByteArraySource(bytes)))
        val paint = bytes.decodeToString(painted.stacksOffset.toInt(), painted.stacksOffset.toInt() + 8)
        assertEquals("DMPAINT4" to 1, paint to ProjectPaint.FORMAT)
    }

    /** The file was saved by the version of 24 December 2026, before projects had an outliner. */
    @Test
    fun oldProjectsOpen() = scenes {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/project-before-december-2026.ditto3d")).readBytes()
        val doc = document()
        doc.addCube("Already here")
        assertTrue(doc.loadProjectBytes(bytes))
        val cube = doc.named("Cube")
        val ball = doc.named("Ball")
        assertEquals(cube.id, doc.objectModifiers.getValue(ball.id).single().shrinkwrapTargetId)
        assertEquals(listOf(0.8f, 0.1f, 0.2f), doc.paint.fillConfigs.getValue(PaintSet(cube.id) to 3).run { listOf(baseR, baseG, baseB) })
        assertEquals(3, doc.paint.readLayers(PaintSet(cube.id)).size)
        val skeleton = doc.state.objectsById.values.single { it.kind == SceneObjectKind.Skeleton }
        assertEquals(listOf("Bone 1" to -1, "Tip" to 0), doc.bonesBySkeletonId.getValue(skeleton.id).map { it.name to it.parentId })
        assertEquals(Vec3(0f, 0.9f, 0f), doc.bonesBySkeletonId.getValue(skeleton.id)[1].tail)

        val copy = reopened(doc)
        assertEquals(doc.outliner(), copy.outliner())
        assertEquals(doc.skeletonParts(skeleton.name), copy.skeletonParts(skeleton.name))
    }
}
