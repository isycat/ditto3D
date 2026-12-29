@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.viewport

import cnames.structs.DmScene
import com.isycat.ditto3d.kernel.cinterop.DmRenderView
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_face_group_fill
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_sync_render_view
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned

/** The triangles of the face group that is lit, made again only when the group or its mesh has changed. */
internal class LitFaces {
    /** Everything the triangles come from. The count tells a stroke that paints the group, which changes nothing else. */
    private data class Source(val group: LitFaceGroup, val geometry: ULong, val topology: ULong, val attributes: ULong, val triangles: Int)

    private var source: Source? = null

    var vertices = FloatArray(0)
        private set

    /** Another number for every new [vertices]. */
    var generation = 0L
        private set

    fun clear() {
        source = null
        vertices = FloatArray(0)
    }

    fun sync(scene: CPointer<DmScene>, req: NativeViewportRenderRequest) {
        val group = req.sceneOverlays.litFaceGroup
        if (group == null || req.meshes.none { it.id == group.meshId }) {
            clear()
            return
        }
        val now = read(scene, group)
        if (now == null || now == source) return
        source = now
        generation++
        vertices = FloatArray(now.triangles * TRIANGLE_FLOATS)
        if (vertices.isEmpty()) return
        group.rgba().usePinned { rgba ->
            vertices.usePinned {
                dm_mesh_face_group_fill(
                    scene,
                    group.meshId.toULong(),
                    group.groupId,
                    rgba.addressOf(0),
                    it.addressOf(0),
                    now.triangles.toUInt(),
                )
            }
        }
    }

    private fun read(scene: CPointer<DmScene>, group: LitFaceGroup): Source? = memScoped {
        val view = alloc<DmRenderView>()
        val id = group.meshId.toULong()
        if (dm_mesh_sync_render_view(scene, id, view.ptr) == 0) return null
        val triangles = dm_mesh_face_group_fill(scene, id, group.groupId, null, null, 0u).toInt()
        Source(group, view.geometry_generation, view.topology_generation, view.attribute_generation, triangles)
    }

    private companion object {
        /** Three corners, each a position and a color. */
        const val TRIANGLE_FLOATS = 21
    }
}
