@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package com.isycat.ditto3d.core

import com.isycat.ditto3d.kernel.cinterop.DmMeshStats
import com.isycat.ditto3d.kernel.cinterop.dm_cad_provenance_of_face
import com.isycat.ditto3d.kernel.cinterop.dm_cad_select_by_face
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_audit_stats
import com.isycat.ditto3d.kernel.cinterop.dm_mesh_repair_manifold
import com.isycat.ditto3d.kernel.cinterop.dm_weight_limit_total
import com.isycat.ditto3d.kernel.cinterop.dm_weight_mirror_group
import com.isycat.ditto3d.kernel.cinterop.dm_weight_normalize_all
import com.isycat.ditto3d.kernel.cinterop.dm_weight_transfer
import kotlinx.cinterop.alloc
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.useContents

internal class NativeProductionOperations(private val actor: NativeSceneActor) : SceneProductionOperations {
    override suspend fun auditMesh(meshId: Long): MeshAuditReport? = actor.runOnKernel { sc ->
        memScoped {
            val stats = alloc<DmMeshStats>()
            val ok = dm_mesh_audit_stats(sc, meshId.toULong(), stats.ptr)
            if (ok == 0) return@memScoped null
            MeshAuditReport(
                vertexCount = stats.vertex_count.toInt(),
                edgeCount = stats.edge_count.toInt(),
                faceCount = stats.face_count.toInt(),
                triCount = stats.tri_count.toInt(),
                boundaryEdges = stats.boundary_edges.toInt(),
                nonManifoldEdges = stats.non_manifold_edges.toInt(),
                degenerateTris = stats.degenerate_tris.toInt(),
                isWatertight = stats.is_watertight != 0u,
                surfaceArea = stats.surface_area,
                signedVolume = stats.signed_volume,
            )
        }
    }

    override suspend fun repairManifold(meshId: Long, weldEps: Float): Boolean = actor.runOnKernel { sc ->
        dm_mesh_repair_manifold(sc, meshId.toULong(), weldEps) != 0
    }

    override suspend fun cadProvenanceOfFace(meshId: Long, meshFace: Int): CadFaceProvenance? = actor.runOnKernel { sc ->
        dm_cad_provenance_of_face(sc, meshId.toULong(), meshFace.toUInt()).useContents {
            if (body_id == 0UL) null else CadFaceProvenance(body_id.toLong(), face_id.toInt())
        }
    }

    override suspend fun cadSelectByFace(meshId: Long, bodyId: Long, cadFaceId: Int): Int = actor.runOnKernel { sc ->
        dm_cad_select_by_face(sc, meshId.toULong(), bodyId.toULong(), cadFaceId.toUInt()).toInt()
    }

    override suspend fun weightMirrorGroup(meshId: Long, srcGroup: Int, dstGroup: Int, autoNormalize: Boolean): Int =
        actor.runOnKernel { sc ->
            dm_weight_mirror_group(
                sc,
                meshId.toULong(),
                srcGroup.toUShort(),
                dstGroup.toUShort(),
                if (autoNormalize) 1u else 0u,
            ).toInt()
        }

    override suspend fun weightTransfer(srcMeshId: Long, dstMeshId: Long): Int = actor.runOnKernel { sc ->
        dm_weight_transfer(sc, srcMeshId.toULong(), dstMeshId.toULong()).toInt()
    }

    override suspend fun weightNormalizeAll(meshId: Long, lockActiveGroup: Int): Int = actor.runOnKernel { sc ->
        dm_weight_normalize_all(sc, meshId.toULong(), lockActiveGroup).toInt()
    }

    override suspend fun weightLimitTotal(meshId: Long, maxInfluences: Int): Int = actor.runOnKernel { sc ->
        dm_weight_limit_total(sc, meshId.toULong(), maxInfluences.toUInt()).toInt()
    }
}
