package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MultiresFilterShapeKeysTest {
    @Test
    fun multiresLevelsAndAllSevenSculptMeshFiltersWorkEndToEnd() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val cube = actor.cube(2f)
            val initial = actor.multires.info(cube)
            assertEquals(0, initial.levelCount)
            assertEquals(0, initial.maxLevel)

            assertEquals(1, actor.multires.addLevel(cube))
            val lvl1 = actor.multires.info(cube)
            assertEquals(2, lvl1.levelCount)
            assertEquals(1, lvl1.activeLevel)
            val lvl1Tris = actor.objectInfo(cube, "Cube").triangleCount
            assertTrue(lvl1Tris > 12, "Level 1 must subdivide cube ($lvl1Tris tris)")

            assertEquals(2, actor.multires.addLevel(cube))
            val lvl2 = actor.multires.info(cube)
            assertEquals(3, lvl2.levelCount)
            assertEquals(2, lvl2.activeLevel)

            assertTrue(actor.multires.switchLevel(cube, 0))
            assertEquals(0, actor.multires.info(cube).activeLevel)
            assertEquals(12, actor.objectInfo(cube, "Cube").triangleCount)

            assertTrue(actor.multires.switchLevel(cube, 2))
            assertEquals(2, actor.multires.info(cube).activeLevel)
            assertTrue(actor.multires.conformBase(cube))
            assertTrue(actor.multires.applyBase(cube))

            // Exercise all 7 whole-mesh sculpt filters cleanly.
            val filterMesh = actor.icosphere(1.2f, 2)
            for (kind in SculptMeshFilterKind.entries) {
                val moved = actor.multires.applyMeshFilter(filterMesh, kind.code, 0.15f, 2)
                assertTrue(moved >= 0, "Filter $kind must succeed")
            }
            assertTrue(actor.objectInfo(filterMesh, "Sphere").triangleCount > 0)
        } finally {
            actor.close()
        }
    }

    @Test
    fun shapeKeysCaptureBlendMuteBakeMixAndRemoveCleanly() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val mesh = actor.cube(2f)
            assertTrue(actor.shapeKeys.captureBasis(mesh))
            val baseMaxY = actor.objectInfo(mesh, "Cube").bounds.max.y

            // Deform mesh upward and capture a shape key.
            actor.setMode(mesh, MeshMode.Edit)
            actor.selectAll(mesh, SelectionDomain.Vertex)
            actor.translateSelected(mesh, 0f, 2f, 0f)
            actor.clearSelection(mesh, SelectionDomain.Vertex)
            actor.setMode(mesh, MeshMode.Object)

            val k0 = actor.shapeKeys.addFromCurrent(mesh, "Lift")
            assertEquals(0, k0)
            val keys = actor.shapeKeys.list(mesh)
            assertEquals(1, keys.size)
            assertEquals("Lift", keys[0].name)
            assertFalse(keys[0].muted)

            assertTrue(actor.shapeKeys.setWeight(mesh, 0, 0.5f))
            val halfMaxY = actor.objectInfo(mesh, "Cube").bounds.max.y
            assertEquals(baseMaxY + 1f, halfMaxY, 1e-3f)

            assertEquals(1, actor.shapeKeys.bakeMix(mesh, "HalfLift"))
            assertEquals(2, actor.shapeKeys.list(mesh).size)

            assertTrue(actor.shapeKeys.setMuted(mesh, 0, true))
            val mutedMaxY = actor.objectInfo(mesh, "Cube").bounds.max.y
            assertEquals(baseMaxY, mutedMaxY, 1e-3f)

            assertTrue(actor.shapeKeys.remove(mesh, 1))
            assertTrue(actor.shapeKeys.remove(mesh, 0))
            assertTrue(actor.shapeKeys.list(mesh).isEmpty())
            assertTrue(actor.shapeKeys.resetToBasis(mesh))
        } finally {
            actor.close()
        }
    }
}
