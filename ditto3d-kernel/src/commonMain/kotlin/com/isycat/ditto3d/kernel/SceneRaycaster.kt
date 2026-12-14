package com.isycat.ditto3d.kernel

/** Queries the nearest visible mesh without changing selection. */
interface SceneRaycaster {
    suspend fun raycastScene(ray: RayQuery): SceneRayHit?
}
