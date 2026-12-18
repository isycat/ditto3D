package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ColorFilterParam
import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.MeshTransferFlags
import com.isycat.ditto3d.core.SculptAutoMaskFlags
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SculptAutoMaskAndDataTransferTest {
    @Test
    fun sculptAutoMaskClothAndColorFiltersWorkEndToEndOnJvm() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val mesh = actor.grid(width = 2f, depth = 2f, columns = 4, rows = 4)
            assertEquals(0, actor.filters.autoMaskFlags(mesh))

            val maskBits = SculptAutoMaskFlags.TOPOLOGY or
                SculptAutoMaskFlags.FACE_GROUPS or
                SculptAutoMaskFlags.BOUNDARY_EDGES or
                SculptAutoMaskFlags.CAVITY
            assertTrue(actor.filters.setAutoMaskFlags(mesh, maskBits))
            assertEquals(maskBits, actor.filters.autoMaskFlags(mesh))

            for (force in SculptClothForceKind.entries) {
                val moved = actor.filters.applyClothFilter(mesh, force.code, strength = 0.2f, substeps = 2)
                assertTrue(moved > 0, "Cloth filter $force should move unmasked vertices")
            }

            assertTrue(
                actor.filters.applyColorFilter(
                    mesh,
                    SculptColorFilterKind.Fill.code,
                    ColorFilterParam(0.3f, 0.6f, 0.9f, 1f),
                    strength = 1f,
                ) > 0,
            )
            for (kind in SculptColorFilterKind.entries.filter { it != SculptColorFilterKind.Fill }) {
                val affected = actor.filters.applyColorFilter(mesh, kind.code, ColorFilterParam(0.15f), strength = 0.5f)
                assertTrue(affected > 0, "Color filter $kind should update mesh vertices")
            }

            actor.stepHistory(mesh, forward = false)
            assertTrue(actor.objectInfo(mesh, "Grid").vertexCount > 0)
        } finally {
            actor.close()
        }
    }

    @Test
    fun crossTopologyDataTransferCopiesAttributesAcrossDifferingGrids() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val source = actor.grid(width = 2f, depth = 2f, columns = 4, rows = 4)
            val target = actor.grid(width = 2f, depth = 2f, columns = 6, rows = 6)

            assertTrue(
                actor.filters.applyColorFilter(
                    source,
                    SculptColorFilterKind.Fill.code,
                    ColorFilterParam(0.8f, 0.2f, 0.4f, 1f),
                    strength = 1f,
                ) > 0,
            )

            val targetVerts = actor.objectInfo(target, "Target").vertexCount
            val matched = actor.filters.transferMeshData(source, target, MeshTransferFlags.ALL, maxDistance = 0f)
            assertEquals(targetVerts, matched, "All target vertices should project onto coinciding source mesh")

            actor.stepHistory(target, forward = false)
            assertEquals(targetVerts, actor.objectInfo(target, "Target").vertexCount)
        } finally {
            actor.close()
        }
    }
}
