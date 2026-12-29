package com.isycat.ditto3d.editor

import com.isycat.compose.ditto.Drop
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.childrenOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What is done to several objects at once: numbers set for all of them, and rows that are dragged. */
class SeveralObjectsTest {
    @Test fun aNumberSetsAllThatAreSelectedInOneStep() = withThree { (a, b, c) ->
        translateTo(listOf(b), null) { Vec3(3f, 0f, 1f) }
        awaitIdle()
        selectInHierarchy(setOf(a, b))
        assertEquals(setOf(a, b), transformed.map { it.id }.toSet())
        val steps = undo.history.size
        val step = Any()
        for (x in listOf(4f, 5f, 6f)) translateTo(transformed.map { it.id }, step) { it.copy(x = x) }
        awaitIdle()
        assertPlace(Vec3(6f, 0f, 0f), a)
        assertPlace(Vec3(6f, 0f, 1f), b)
        assertPlace(Vec3.ZERO, c)
        assertEquals(steps + 1, undo.history.size)
        undo.undo()
        awaitIdle()
        assertPlace(Vec3.ZERO, a)
        assertPlace(Vec3(3f, 0f, 1f), b)

        scaleTo(listOf(a, b), Any()) { it.copy(y = 2f) }
        rotateTo(listOf(a, b), Any()) { it.copy(z = 30f) }
        awaitIdle()
        assertTrue(listOf(a, b).all { state.objectById(it)!!.run { scale == Vec3(1f, 2f, 1f) && rotationDeg == Vec3(0f, 0f, 30f) } })
    }

    @Test fun aLockedOneAmongThemStays() = withThree { (a, b, _) ->
        toggleLock(a)
        awaitIdle()
        for (active in listOf(a, b)) {
            selectInHierarchy(setOf(a, b) - active + active)
            assertEquals(listOf(b), transformed.map { it.id })
        }
        selectInHierarchy(setOf(a))
        assertEquals(listOf(a), transformed.map { it.id }, "Its numbers still show")
    }

    @Test fun draggedRowsGoWhereTheyAreLetGo() = withThree { (a, b, c) ->
        dropRows(this, listOf(c), Drop(a, Drop.Where.Before))
        assertEquals(listOf(c, a, b), state.order)
        dropRows(this, listOf(c, a), Drop(b, Drop.Where.After))
        assertEquals(listOf(b, c, a), state.order)
        undo.undo()
        awaitIdle()
        assertEquals(listOf(c, a, b), state.order)
        val steps = undo.history.size
        dropRows(this, listOf(a), Drop(c, Drop.Where.After))
        assertEquals(steps, undo.history.size, "It was there already")
    }

    @Test fun rowsGoIntoAGroupAndOutAgain() = withThree { (a, b, c) ->
        Ditto3dHierarchyOps.addEmptyGroup(this)
        val group = checkNotNull(state.activeObjectId)
        dropRows(this, listOf(a, b), Drop(group, Drop.Where.Into))
        assertEquals(listOf(a, b), state.childrenOf(group))
        // Just under the row of an open group is the first place in it.
        dropRows(this, listOf(c), Drop(group, Drop.Where.After))
        assertEquals(listOf(c, a, b), state.childrenOf(group))
        dropRows(this, listOf(group), Drop(a, Drop.Where.Before))
        assertEquals(null, state.objectById(group)!!.parentId, "Not into itself")
        dropRows(this, listOf(a), Drop(group, Drop.Where.Before))
        assertEquals(null, state.objectById(a)!!.parentId)
        assertEquals(listOf(c, b), state.childrenOf(group))
        assertFalse(state.order.indexOf(a) > state.order.indexOf(group))
    }

    private fun Ditto3dDocument.assertPlace(at: Vec3, id: Long) {
        val away = state.objectById(id)!!.location - at
        assertTrue(maxOf(abs(away.x), abs(away.y), abs(away.z)) < NEAR, "$id is $away away from $at")
    }

    private fun withThree(work: suspend Ditto3dDocument.(List<Long>) -> Unit) = runBlocking {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = documentWithCube(scope)
        try {
            doc.awaitIdle()
            val more = List(2) { i ->
                doc.primitives.cube(1f).also {
                    doc.state =
                        doc.state.withAddedObject(doc.primitives.objectInfo(it, "Cube $i"), select = false)
                }
            }
            val all = listOf(checkNotNull(doc.state.activeObjectId)) + more
            doc.translateTo(all, null) { Vec3.ZERO }
            doc.awaitIdle()
            doc.work(all)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private companion object {
        const val NEAR = 1e-3f
    }
}
