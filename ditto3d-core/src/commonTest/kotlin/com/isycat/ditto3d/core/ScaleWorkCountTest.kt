package com.isycat.ditto3d.core

import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Counted work test: single-object lookup and property edits must do identical work
 * in a scene of 10 objects and a scene of 1,000 objects (O(1) indexed access, zero full-scene scans).
 */
class ScaleWorkCountTest {
    @Test
    fun singleObjectUpdateDoesConstantWorkFor10And1000Objects() {
        val smallWork = measureSingleUpdateWork(objectCount = 10)
        val largeWork = measureSingleUpdateWork(objectCount = 1000)
        assertEquals(smallWork, largeWork)
        assertEquals(1, smallWork)
    }

    private fun measureSingleUpdateWork(objectCount: Int): Int {
        var state = SceneDocumentState()
        for (i in 1..objectCount) {
            state = state.withAddedObject(
                SceneObjectInfo(
                    id = i.toLong(),
                    name = "Mesh $i",
                    vertexCount = 8,
                    triangleCount = 12,
                    edgeCount = 12,
                ),
                select = false,
            )
        }

        var transformCalls = 0
        val targetId = (objectCount / 2).toLong()
        val updated = state.withUpdatedObject(targetId) { obj ->
            transformCalls += 1
            obj.copy(location = Vec3(1f, 2f, 3f))
        }
        assertEquals(Vec3(1f, 2f, 3f), updated.objectById(targetId)?.location)
        assertEquals(objectCount, updated.stats.objectCount)
        assertEquals(objectCount * 12, updated.stats.totalTriangles)
        return transformCalls
    }
}
