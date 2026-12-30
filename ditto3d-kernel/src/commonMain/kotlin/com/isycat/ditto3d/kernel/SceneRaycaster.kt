package com.isycat.ditto3d.kernel

/** A mesh that a ray meets, and how far along the ray it begins. */
data class MeshOnRay(val meshId: Long, val t: Float)

/** Asks what a ray meets, without changing what is chosen. */
interface SceneRaycaster {
    /** The nearest visible mesh. */
    suspend fun raycastScene(ray: RayQuery): SceneRayHit?

    /** Every visible mesh, front to back, at most [MOST_MESHES_ON_RAY]. */
    suspend fun raycastAll(ray: RayQuery): List<MeshOnRay>
}

const val MOST_MESHES_ON_RAY: Int = 64
