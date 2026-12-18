package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ColorFilterParam
import com.isycat.ditto3d.core.MeshTransferFlags
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.SculptAutoMaskFlags
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NativeSculptAutoMaskAndDataTransferTest {
    @Test
    fun autoMaskClothColorFiltersAndDataTransferWorkOnNative() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val source = actor.grid(width = 2f, depth = 2f, columns = 4, rows = 4)
            val target = actor.grid(width = 2f, depth = 2f, columns = 6, rows = 6)

            val bits = SculptAutoMaskFlags.BOUNDARY_EDGES or SculptAutoMaskFlags.CAVITY
            assertTrue(actor.filters.setAutoMaskFlags(source, bits))
            assertEquals(bits, actor.filters.autoMaskFlags(source))

            assertTrue(actor.filters.applyClothFilter(source, SculptClothForceKind.Inflate.code, 0.2f, 2) > 0)
            assertTrue(
                actor.filters.applyColorFilter(
                    source,
                    SculptColorFilterKind.Fill.code,
                    ColorFilterParam(0.25f, 0.75f, 0.5f, 1f),
                    1f,
                ) > 0,
            )

            val targetVerts = actor.objectInfo(target, "Target").vertexCount
            val matched = actor.filters.transferMeshData(source, target, MeshTransferFlags.ALL, 0f)
            assertEquals(targetVerts, matched)
        } finally {
            actor.close()
        }
    }
}
