package com.isycat.ditto3d.kernel

import java.lang.foreign.Arena
import java.lang.foreign.ValueLayout

private const val EDGE_INTS = 3L

/** An edge by its two vertices. */
class MeshEdge(val a: Int, val b: Int, val selected: Boolean)

/** The edge that [DittoSceneSurface.pickElementNdc] calls [edgeId], or null if the mesh has none. */
fun DittoSceneEdit.edge(meshId: Long, edgeId: Int): MeshEdge? = Arena.ofConfined().use { arena ->
    val ends = arena.allocate(ValueLayout.JAVA_INT, EDGE_INTS)
    val selected = ends.asSlice(DittoScene.INT_BYTES * 2)
    val found = scene.native.surface.dmMeshEdge.invokeExact(scene.scenePtr, meshId, edgeId, ends, selected) as Int
    if (found == 0) {
        null
    } else {
        MeshEdge(
            a = ends.getAtIndex(ValueLayout.JAVA_INT, 0L),
            b = ends.getAtIndex(ValueLayout.JAVA_INT, 1L),
            selected = selected.get(ValueLayout.JAVA_INT, 0L) != 0,
        )
    }
}
