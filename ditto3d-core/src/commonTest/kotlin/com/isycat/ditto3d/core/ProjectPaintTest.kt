package com.isycat.ditto3d.core

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertSame

class ProjectPaintTest {
    @Test
    fun preservesLegacyScenesAndBindsStacksByOrdinal() {
        val scene = ByteArray(48)
        assertSame(scene, ProjectPaint(emptyList(), emptyList()).append(scene, emptyList()))
        assertNull(ProjectPaint.read(scene))
        val first = ProjectLayerInfo(0, 3, mapOf(2 to FillLayerConfig(metallic = .7f)))
        val second = ProjectLayerInfo(2, 1, emptyMap())
        val index = ProjectPaint(listOf(first, second), listOf("Patina"))
        val bytes = index.append(scene, listOf(byteArrayOf(1, 2, 3), byteArrayOf(4)))
        val restored = checkNotNull(ProjectPaint.read(bytes))
        assertEquals(index, restored.index)
        assertEquals(scene.size, restored.offset)
        assertContentEquals(scene, bytes.copyOf(restored.offset))
        assertContentEquals(byteArrayOf(1, 2, 3, 4), bytes.copyOfRange(restored.offset, restored.offset + 4))
        bytes[bytes.size - 9] = -1
        assertFailsWith<IllegalArgumentException> { ProjectPaint.read(bytes) }
    }

    @Test
    fun roundTripsModifiersAndGeoGraphWithoutPaintStacks() {
        val scene = ByteArray(48) { it.toByte() }
        val mods = mapOf(
            0 to listOf(
                SavedModifierSlot(kind = 0, enabled = true, collapsed = false, params = listOf(2f)),
                SavedModifierSlot(kind = 2, enabled = false, collapsed = true, params = listOf(0.08f, -0.5f)),
            ),
        )
        val graph = SavedGeoNodesGraph(
            nodes = listOf(
                SavedGeoNode(id = 1, kind = 0, x = 24f, y = 40f, params = listOf(1.5f)),
                SavedGeoNode(id = 2, kind = 15, x = 260f, y = 40f, in0 = 1, params = listOf(2f)),
            ),
            outputNodeId = 2,
            selectedNodeId = 2,
            targetMeshOrdinal = 0,
            nextNodeId = 3,
            outputX = 500f,
            outputY = 40f,
            autoEvaluate = false,
        )
        val index = ProjectPaint(emptyList(), emptyList(), modifiers = mods, geoGraph = graph)
        val bytes = index.append(scene, emptyList())
        val restored = checkNotNull(ProjectPaint.read(bytes))
        assertEquals(index, restored.index)
        assertEquals(scene.size, restored.offset)
        assertContentEquals(scene, bytes.copyOf(restored.offset))
    }
}
