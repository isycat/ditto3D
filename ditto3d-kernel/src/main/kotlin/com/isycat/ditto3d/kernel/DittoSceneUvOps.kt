package com.isycat.ditto3d.kernel

private const val DEFAULT_UV_MARGIN = 0.02f
private const val DEFAULT_UV_RELAX_ITERS = 6
private const val RAND_SHIFT_U = 0.1f
private const val RAND_SHIFT_V = 0.1f
private const val RAND_ROT = 0.5f
private const val RAND_SCALE_MIN = 0.9f
private const val RAND_SCALE_MAX = 1.1f
private const val DEFAULT_RAND_SEED = 42

fun DittoSceneUv.unwrapLscm(meshId: Long, margin: Float = DEFAULT_UV_MARGIN, relaxIters: Int = DEFAULT_UV_RELAX_ITERS): Int =
    scene.native.menus.dmUvUnwrapLscm.invokeExact(scene.scenePtr, meshId, margin, relaxIters) as Int

fun DittoSceneUv.lightmapPack(meshId: Long, margin: Float = DEFAULT_UV_MARGIN): Int =
    scene.native.menus.dmUvLightmapPack.invokeExact(scene.scenePtr, meshId, margin) as Int

fun DittoSceneUv.seamsFromIslands(meshId: Long): Int = scene.native.menus.dmUvSeamsFromIslands.invokeExact(scene.scenePtr, meshId) as Int

fun DittoSceneUv.averageIslandsScale(meshId: Long): Int =
    scene.native.menus.dmUvAverageIslandsScale.invokeExact(scene.scenePtr, meshId) as Int

fun DittoSceneUv.relaxUvs(meshId: Long, iterations: Int = DEFAULT_UV_RELAX_ITERS): Int =
    scene.native.menus.dmUvRelax.invokeExact(scene.scenePtr, meshId, iterations) as Int

fun DittoSceneUv.randomizeIslands(meshId: Long, seed: Int = DEFAULT_RAND_SEED): Int = scene.native.menus.dmUvRandomizeIslands.invokeExact(
    scene.scenePtr,
    meshId,
    RAND_SHIFT_U,
    RAND_SHIFT_V,
    RAND_ROT,
    RAND_SCALE_MIN,
    RAND_SCALE_MAX,
    seed,
) as Int
