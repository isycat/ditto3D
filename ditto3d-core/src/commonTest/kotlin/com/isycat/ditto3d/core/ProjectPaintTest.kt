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
}
