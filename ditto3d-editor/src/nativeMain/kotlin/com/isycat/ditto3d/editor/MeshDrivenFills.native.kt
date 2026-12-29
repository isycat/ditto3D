@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmScene
import com.isycat.ditto3d.core.MaterialLink
import com.isycat.ditto3d.kernel.MatGraphMeshMap
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_bake_missing_mesh_maps
import com.isycat.ditto3d.kernel.cinterop.dm_mat_stack_baked_map
import com.isycat.dittomat.DittoMatData
import com.isycat.dittomat.DittoMatEvaluator
import com.isycat.dittomat.meshMapKinds
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned

private const val MAP_CHANNELS = 4

/** Bakes the maps that there are none of yet, and keeps the others, which may come from a high-poly mesh. */
internal fun NativeMaterialStackHandle.bakeMissingMaps(sc: CPointer<DmScene>, set: PaintSet) {
    dm_mat_stack_bake_missing_mesh_maps(
        ptr,
        sc,
        set.mesh.toULong(),
        Ditto3dPaintController.BAKE_AO_RAYS,
        Ditto3dPaintController.BAKE_SEAM_DILATION,
    )
}

/** The small maps of a linked fill, made with the baked maps of its mesh when the material reads them. */
internal fun Ditto3dPaintController.fillMaterialMaps(
    sc: CPointer<DmScene>,
    link: MaterialLink,
    set: PaintSet,
    stack: NativeMaterialStackHandle,
): NativeMaterialMaps? {
    val data = materials.find(link) ?: return null
    if (data.meshMapKinds.isEmpty()) return resolveMaterialMaps(link)
    val size = ScenePaintLayers.MAT_MAP_SIZE
    return toMaterialMaps(DittoMatEvaluator.evaluate(data, size, meshMaps = meshMapsFor(sc, data, size, set, stack)))
}

/** The baked maps that a material reads. A mesh with several UV tiles has none that fit a single material. */
internal fun Ditto3dPaintController.meshMapsFor(
    sc: CPointer<DmScene>,
    material: DittoMatData,
    edge: Int,
    set: PaintSet,
    stack: NativeMaterialStackHandle,
): List<MatGraphMeshMap> {
    if (stack.width != stack.height) return emptyList()
    stack.bakeMissingMaps(sc, set)
    return material.meshMapKinds.mapNotNull { kind ->
        val texels = FloatArray(edge * edge * MAP_CHANNELS)
        val read = texels.usePinned {
            dm_mat_stack_baked_map(stack.ptr, kind.toUInt(), edge.toUInt(), edge.toUInt(), it.addressOf(0))
        }
        if (read == 0) null else MatGraphMeshMap(kind, edge, edge, texels).flippedInPlace()
    }
}
