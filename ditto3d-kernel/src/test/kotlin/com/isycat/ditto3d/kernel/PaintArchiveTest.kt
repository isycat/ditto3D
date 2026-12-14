package com.isycat.ditto3d.kernel

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PaintArchiveTest {
    @Test
    fun restoresEditablePaintOnAnotherMesh() {
        DittoScene.open().use { scene ->
            val mesh = scene.primitives.createCube(2f)
            val bytes = scene.studio.createMaterialStackUdim(32, 32, 2, 1).use { stack ->
                stack.addFillLayer(.2f, .4f, .6f)
                stack.addPaintLayer()
                stack.archivePaint()
            }
            scene.restorePaint(mesh, bytes).use { stack ->
                assertEquals(64, stack.width)
                assertEquals(32, stack.height)
                assertContentEquals(bytes, stack.archivePaint())
                stack.addPaintLayer()
                kotlin.test.assertFalse(bytes.contentEquals(stack.archivePaint()))
            }
            assertFailsWith<IllegalArgumentException> { scene.restorePaint(mesh, bytes.copyOf(12)) }
        }
    }
}
