package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.viewport.PbrTextureSet

/** The next part of a stroke: from where it has got to, along the places the pointer passed since. */
internal data class PaintDragStepRequest(val set: PaintSet, val start: PaintPathEnd, val samples: List<PaintSample>)

/** How far a stroke got. [textures] is null where it laid no dab, and [hitPos] is where the pointer is on the mesh, if it is. */
internal data class PaintDragStepOutcome(
    val end: PaintPathEnd,
    val hitNormal: Vec3?,
    val textures: PbrTextureSet?,
    val rendered: Boolean,
) {
    val hitPos: Vec3? get() = end.hit
}

/** Whether [tool] lays a row of dabs as it is dragged, rather than acting once where it has got to. */
internal fun paintsEveryDab(tool: PaintToolKind): Boolean = tool != PaintToolKind.PolygonFill && tool != PaintToolKind.Eyedropper

internal fun ScenePaintLayers.traceStep(request: PaintDragStepRequest, cast: (RayQuery) -> RayHit?): PaintTrace =
    tracePaintPath(request.start, request.samples, paintsEveryDab(doc.state.paintBrush.tool), cast)

internal fun PaintTrace.outcome(textures: PbrTextureSet?, rendered: Boolean) = PaintDragStepOutcome(
    end = end,
    hitNormal = lastHit?.let { Vec3(it.normX, it.normY, it.normZ) },
    textures = textures,
    rendered = rendered && textures != null,
)
