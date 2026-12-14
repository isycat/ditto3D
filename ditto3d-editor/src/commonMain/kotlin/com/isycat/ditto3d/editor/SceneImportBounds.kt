package com.isycat.ditto3d.editor

private const val IMPORT_BRUSH_RADIUS_RATIO = 0.16f
private const val IMPORT_BRUSH_TRIGGER_RATIO = 0.45f
private const val IMPORT_MIN_BRUSH_RADIUS = 0.004f
private const val IMPORT_MAX_ADAPTED_RADIUS = 0.35f

internal fun unionImportedBounds(boundsList: List<com.isycat.ditto3d.core.BoundingBox>): com.isycat.ditto3d.core.BoundingBox? {
    val first = boundsList.firstOrNull() ?: return null
    var minX = first.min.x
    var minY = first.min.y
    var minZ = first.min.z
    var maxX = first.max.x
    var maxY = first.max.y
    var maxZ = first.max.z
    for (i in 1 until boundsList.size) {
        val b = boundsList[i]
        minX = minOf(minX, b.min.x)
        minY = minOf(minY, b.min.y)
        minZ = minOf(minZ, b.min.z)
        maxX = maxOf(maxX, b.max.x)
        maxY = maxOf(maxY, b.max.y)
        maxZ = maxOf(maxZ, b.max.z)
    }
    return com.isycat.ditto3d.core.BoundingBox(
        min = com.isycat.ditto3d.core.Vec3(minX, minY, minZ),
        max = com.isycat.ditto3d.core.Vec3(maxX, maxY, maxZ),
    )
}

internal fun adaptImportBrushScale(
    state: com.isycat.ditto3d.core.SceneDocumentState,
    bounds: com.isycat.ditto3d.core.BoundingBox,
): com.isycat.ditto3d.core.SceneDocumentState {
    val r = bounds.radius
    if (!r.isFinite() || r <= 0f) return state
    val target = (r * IMPORT_BRUSH_RADIUS_RATIO).coerceIn(IMPORT_MIN_BRUSH_RADIUS, IMPORT_MAX_ADAPTED_RADIUS)
    val nextSculpt = if (state.brushPrefs.radius > r * IMPORT_BRUSH_TRIGGER_RATIO) {
        state.brushPrefs.copy(radius = target)
    } else {
        state.brushPrefs
    }
    val nextPaint = if (state.paintBrush.radius > r * IMPORT_BRUSH_TRIGGER_RATIO) {
        state.paintBrush.copy(radius = target)
    } else {
        state.paintBrush
    }
    return state.copy(brushPrefs = nextSculpt, paintBrush = nextPaint)
}
