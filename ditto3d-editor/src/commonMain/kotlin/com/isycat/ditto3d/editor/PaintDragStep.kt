package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.viewport.PbrTextureSet

internal data class PaintDragStepRequest(
    val meshId: Long,
    val ray: RayQuery,
    val prevDab: Vec3,
    val minDist: Float,
    val pressure: Float,
    val isStylus: Boolean,
    val isEraser: Boolean,
)

internal data class PaintDragStepOutcome(val hitPos: Vec3, val hitNormal: Vec3, val textures: PbrTextureSet, val rendered: Boolean)

internal suspend fun ScenePaintLayers.defaultStepPaintDragAndRender(
    request: PaintDragStepRequest,
    buildPoints: (Vec3, Vec3, Float) -> List<Vec3>,
): PaintDragStepOutcome? {
    val hit = doc.input.raycastMesh(request.meshId, request.ray) ?: return null
    val hitPos = Vec3(hit.posX, hit.posY, hit.posZ)
    val dist = (hitPos - request.prevDab).length()
    if (dist < request.minDist) return null
    val pts = buildPoints(request.prevDab, hitPos, dist)
    val tex = paintRibbon(
        meshId = request.meshId,
        points = pts,
        triIndex = hit.triIndex,
        recordUndo = false,
        pressure = request.pressure,
        isStylus = request.isStylus,
        isEraser = request.isEraser,
    )
    return PaintDragStepOutcome(
        hitPos = hitPos,
        hitNormal = Vec3(hit.normX, hit.normY, hit.normZ),
        textures = tex,
        rendered = false,
    )
}
