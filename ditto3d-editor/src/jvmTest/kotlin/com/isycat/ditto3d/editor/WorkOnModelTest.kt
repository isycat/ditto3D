package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.isycat.ditto3d.core.Vec3
import kotlin.test.Test
import kotlin.test.assertEquals

class WorkOnModelTest {
    @Test
    fun aBoneIsThickestNearItsHead() {
        val corners = BoneOnView(Vec3.ZERO, Vec3(0f, 2f, 0f)).corners()
        assertEquals(6, corners.size)
        val shoulders = corners.drop(2)
        for (corner in shoulders) {
            assertEquals(0.36f, corner.y, 1e-5f)
            assertEquals(0.2f, Vec3(corner.x, 0f, corner.z).length(), 1e-5f)
        }
        assertEquals(emptyList(), BoneOnView(Vec3.ZERO, Vec3.ZERO).corners())
    }

    @Test
    fun theOutlineLeavesOutWhatIsInside() {
        val square = listOf(Offset(0f, 0f), Offset(4f, 0f), Offset(4f, 4f), Offset(0f, 4f))
        assertEquals(square.toSet(), outlineOf(square + Offset(2f, 2f) + Offset(2f, 0f)).toSet())
        assertEquals(4, outlineOf(square + square).size)
    }

    @Test
    fun aLengthStandsClearOfItsLine() {
        val label = Size(60f, 20f)
        assertEquals(Offset(12f, 40f), besideLine(Offset(0f, 0f), Offset(0f, 100f), label, 12f))
        assertEquals(Offset(12f, 40f), besideLine(Offset(0f, 100f), Offset(0f, 0f), label, 12f))
        val flat = besideLine(Offset(0f, 0f), Offset(100f, 0f), label, 12f)
        assertEquals(20f, flat.x)
        assertEquals(12f, if (flat.y > 0f) flat.y else -flat.y - label.height)
    }
}
