package com.isycat.ditto3d.kernel

fun DittoSceneUv.projectBox(meshId: Long, scale: Float = 1f): Boolean =
    (scene.native.creative.dmUvProjectBox.invokeExact(scene.scenePtr, meshId, scale) as Int) != 0

fun DittoSceneUv.projectCylindrical(meshId: Long): Boolean =
    (scene.native.creative.dmUvProjectCylindrical.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneUv.projectSpherical(meshId: Long): Boolean =
    (scene.native.creative.dmUvProjectSpherical.invokeExact(scene.scenePtr, meshId) as Int) != 0

fun DittoSceneUv.resetUvs(meshId: Long): Int = scene.native.creative.dmUvReset.invokeExact(scene.scenePtr, meshId) as Int

fun DittoSceneUv.markSelectedSeams(meshId: Long, seam: Boolean): Int =
    scene.native.creative.dmUvMarkSelectedSeams.invokeExact(scene.scenePtr, meshId, if (seam) 1 else 0) as Int

/** Selects the island at a point of the UV view, as vertices, edges or faces. */
fun DittoSceneUv.selectIslandAt(meshId: Long, domain: SelectionDomain, u: Float, v: Float, additive: Boolean = false): Int =
    scene.native.creative.dmUvSelectIslandElements.invokeExact(scene.scenePtr, meshId, domain.code, u, v, if (additive) 1 else 0) as Int

/** Selects the vertices, edges or faces that a box in the UV view covers. */
fun DittoSceneUv.selectBox(meshId: Long, domain: SelectionDomain, box: UvSelectionBox, op: SelectionOp = SelectionOp.Replace): Int =
    scene.native.creative.dmUvSelectElementsBox.invokeExact(
        scene.scenePtr,
        meshId,
        domain.code,
        box.minU,
        box.minV,
        box.maxU,
        box.maxV,
        op.code,
    ) as Int

fun DittoSceneUv.transformSelected(
    meshId: Long,
    du: Float = 0f,
    dv: Float = 0f,
    rotRad: Float = 0f,
    scaleU: Float = 1f,
    scaleV: Float = 1f,
    recordUndo: Boolean = false,
): Int = scene.native.creative.dmUvTransformSelected.invokeExact(
    scene.scenePtr,
    meshId,
    du,
    dv,
    rotRad,
    scaleU,
    scaleV,
    if (recordUndo) 1 else 0,
) as Int

fun DittoSceneUv.orientSelected(meshId: Long): Int = scene.native.creative.dmUvOrientSelected.invokeExact(scene.scenePtr, meshId) as Int
