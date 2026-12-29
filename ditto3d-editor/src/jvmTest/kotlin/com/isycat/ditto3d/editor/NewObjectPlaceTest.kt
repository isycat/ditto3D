package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.createPrimitiveInfo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue

class NewObjectPlaceTest {
    /** The view clears selections on meshes that aren't chosen with each frame, and a new mesh isn't chosen until it is ready. */
    @Test
    fun newObjectsStandOnTheGroundWhileTheViewDraws() = runBlocking {
        val actor = JvmSceneActor()
        try {
            val frames = launch(Dispatchers.Default) {
                while (isActive) actor.enforceSelectionInvariant(longArrayOf(), null)
            }
            repeat(40) {
                val bottom = actor.createPrimitiveInfo("cube", "Cube").bounds.min.y
                assertTrue(abs(bottom) < 1e-4f, "cube $it stands at $bottom")
            }
            frames.cancelAndJoin()
        } finally {
            actor.close()
        }
    }
}
