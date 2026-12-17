package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BrushDabParams
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.DabPoint
import com.isycat.ditto3d.kernel.DittoScene
import com.isycat.ditto3d.kernel.FalloffCurve
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.RayQuery
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.translateSelected
import com.isycat.ditto3d.viewport.SculptCursorState
import kotlinx.coroutines.runBlocking

private const val DEMO_SPHERE_RADIUS = 1.0f
private const val DEMO_SPHERE_SUBDIV = 5
private const val DEMO_CENTER_Y = 1.25f
private const val DEMO_SYM_X = 1
private const val DEMO_SPACING = 0.12f
private const val DEMO_PORTRAIT_YAW = 0.34f
private const val DEMO_PORTRAIT_PITCH = 0.12f
private const val DEMO_FRAME_ZOOM = 1.08f
private const val DEMO_RAY_ORIGIN_Z = 4.0f
private const val DEMO_RAY_X_SCALE = 1.9f
private const val DEMO_RAY_FALLBACK_DIST = 3.5f
private const val DEMO_PAINT_STEPS = 24
private const val DEMO_UV_ANGLE = 0.95f
private const val DEMO_UV_MARGIN = 0.02f
private const val DEMO_PAINT_HARDNESS = 0.50f
private const val DEMO_SCULPT_CURSOR_RADIUS = 0.24f

private val DEMO_SCULPT_CURSOR_POS = Vec3(0.44f, 1.58f, 0.78f)
private val DEMO_SCULPT_CURSOR_NORMAL = Vec3(0.45f, 0.28f, 0.85f).normalized()
private val DEMO_PAINT_FALLBACK_POS = Vec3(0.42f, 1.12f, 0.88f)
private val DEMO_PAINT_FALLBACK_NORMAL = Vec3(0.4f, 0.1f, 0.9f).normalized()

private data class SculptStrokeSpec(
    val kind: BrushKind,
    val start: Vec3,
    val end: Vec3,
    val radius: Float,
    val strength: Float,
    val invert: Boolean = false,
    val symmetryMask: Int = DEMO_SYM_X,
    val falloff: FalloffCurve = FalloffCurve.Smooth,
)

private data class PaintStrokeSpec(
    val points: List<Vec3>,
    val radius: Float,
    val strength: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val metallic: Float,
    val roughness: Float,
    val height: Float,
    val emissive: Boolean = false,
    val emissiveStrength: Float = 0f,
    val symX: Boolean = true,
)

private val SHOWCASE_SCULPT_STROKES: List<SculptStrokeSpec> = listOf(
    SculptStrokeSpec(BrushKind.Grab, Vec3(0.46f, 1.96f, 0.04f), Vec3(0.68f, 2.48f, -0.04f), 0.46f, 0.92f),
    SculptStrokeSpec(BrushKind.Grab, Vec3(0.64f, 2.38f, -0.02f), Vec3(0.80f, 2.74f, -0.10f), 0.30f, 0.85f),
    SculptStrokeSpec(BrushKind.Grab, Vec3(0f, 0.96f, 0.88f), Vec3(0f, 0.88f, 1.24f), 0.46f, 0.84f, symmetryMask = 0),
    SculptStrokeSpec(BrushKind.Grab, Vec3(0f, 0.36f, -0.04f), Vec3(0f, 0.08f, -0.10f), 0.58f, 0.82f, symmetryMask = 0),
    SculptStrokeSpec(BrushKind.Grab, Vec3(0.76f, 1.06f, 0.38f), Vec3(1.04f, 1.00f, 0.44f), 0.40f, 0.78f),
    SculptStrokeSpec(BrushKind.Clay, Vec3(0.10f, 1.56f, 0.92f), Vec3(0.56f, 1.62f, 0.66f), 0.24f, 0.60f),
    SculptStrokeSpec(BrushKind.Draw, Vec3(0.28f, 1.36f, 0.90f), Vec3(0.48f, 1.34f, 0.74f), 0.19f, 0.54f, invert = true),
    SculptStrokeSpec(BrushKind.Inflate, Vec3(0.32f, 1.14f, 0.92f), Vec3(0.68f, 1.10f, 0.68f), 0.22f, 0.46f),
    SculptStrokeSpec(BrushKind.Clay, Vec3(0f, 1.48f, 0.96f), Vec3(0f, 1.04f, 1.22f), 0.16f, 0.52f, symmetryMask = 0),
    SculptStrokeSpec(BrushKind.Draw, Vec3(0.54f, 2.08f, 0.14f), Vec3(0.72f, 2.46f, 0.02f), 0.18f, 0.55f, invert = true),
    SculptStrokeSpec(BrushKind.Crease, Vec3(0f, 1.86f, 0.80f), Vec3(0.15f, 1.68f, 0.90f), 0.11f, 0.56f),
    SculptStrokeSpec(BrushKind.Crease, Vec3(0.15f, 1.68f, 0.90f), Vec3(0f, 1.52f, 0.95f), 0.11f, 0.56f),
    SculptStrokeSpec(BrushKind.Crease, Vec3(0.34f, 1.02f, 0.94f), Vec3(0.82f, 0.98f, 0.54f), 0.11f, 0.34f),
    SculptStrokeSpec(BrushKind.Smooth, Vec3(0.16f, 1.48f, 0.90f), Vec3(0.56f, 1.42f, 0.68f), 0.24f, 0.28f),
    SculptStrokeSpec(BrushKind.Smooth, Vec3(0.28f, 1.08f, 0.94f), Vec3(0.76f, 1.02f, 0.56f), 0.22f, 0.28f),
)

private val SHOWCASE_PAINT_STROKES: List<PaintStrokeSpec> = listOf(
    PaintStrokeSpec(
        points = listOf(Vec3(0.10f, 1.56f, 0.92f), Vec3(0.46f, 1.64f, 0.74f), Vec3(0.64f, 2.18f, 0.12f), Vec3(0.76f, 2.64f, -0.06f)),
        radius = 0.20f,
        strength = 0.95f,
        r = 0.88f,
        g = 0.64f,
        b = 0.26f,
        metallic = 0.92f,
        roughness = 0.22f,
        height = 0.82f,
    ),
    PaintStrokeSpec(
        points = listOf(Vec3(0.54f, 2.08f, 0.14f), Vec3(0.70f, 2.44f, 0.02f)),
        radius = 0.12f,
        strength = 0.88f,
        r = 0.62f,
        g = 0.28f,
        b = 0.42f,
        metallic = 0.10f,
        roughness = 0.45f,
        height = 0.40f,
    ),
    PaintStrokeSpec(
        points = listOf(Vec3(0.28f, 1.36f, 0.90f), Vec3(0.48f, 1.34f, 0.76f)),
        radius = 0.14f,
        strength = 0.92f,
        r = 0.08f,
        g = 0.52f,
        b = 0.58f,
        metallic = 0.35f,
        roughness = 0.22f,
        height = 0.32f,
    ),
    PaintStrokeSpec(
        points = listOf(Vec3(0f, 0.98f, 1.24f), Vec3(0f, 0.92f, 1.26f)),
        radius = 0.10f,
        strength = 0.96f,
        r = 0.14f,
        g = 0.13f,
        b = 0.18f,
        metallic = 0.25f,
        roughness = 0.16f,
        height = 0.75f,
        symX = false,
    ),
    PaintStrokeSpec(
        points = listOf(Vec3(0f, 1.86f, 0.80f), Vec3(0.14f, 1.68f, 0.90f), Vec3(0f, 1.52f, 0.95f)),
        radius = 0.055f,
        strength = 0.95f,
        r = 0.24f,
        g = 0.86f,
        b = 0.98f,
        metallic = 0.10f,
        roughness = 0.18f,
        height = 0.86f,
        emissive = true,
        emissiveStrength = 0.75f,
    ),
    PaintStrokeSpec(
        points = listOf(Vec3(0.22f, 1.14f, 1.02f), Vec3(0.56f, 1.10f, 0.80f), Vec3(0.92f, 1.00f, 0.48f)),
        radius = 0.15f,
        strength = 0.94f,
        r = 0.38f,
        g = 0.26f,
        b = 0.86f,
        metallic = 0.16f,
        roughness = 0.28f,
        height = 0.74f,
    ),
)

/**
 * Sculpts a symmetrical stylized spirit-cat bust from a high-resolution icosphere using Grab, Clay,
 * Inflate, Crease, and Smooth, leaving the viewport in Sculpt mode with the 3D brush ring visible.
 */
fun Ditto3dDocument.runSculptDemoSync() {
    runBlocking {
        val summary = actor.runOnKernel { scene ->
            val id = scene.primitives.createIcosphere(DEMO_SPHERE_RADIUS, DEMO_SPHERE_SUBDIV)
            scene.setMode(id, MeshMode.Edit)
            scene.edit.selectAll(id, SelectionDomain.Vertex)
            scene.edit.translateSelected(id, 0f, DEMO_CENTER_Y, 0f)
            scene.edit.clearSelection(id, SelectionDomain.Vertex)
            scene.setMode(id, MeshMode.Sculpt)
            for (spec in SHOWCASE_SCULPT_STROKES) {
                applyShowcaseSculptStroke(scene, id, spec)
            }
            scene.uv.smartProject(id, angleLimitRad = DEMO_UV_ANGLE, margin = DEMO_UV_MARGIN)
            id to actor.summarizeSync(scene, id)
        }
        val (id, info) = summary
        val obj = SceneObjectInfo(
            id = id,
            name = "Spirit Bust",
            location = info.bounds.center,
            vertexCount = info.vertexCount,
            triangleCount = info.triangleCount,
            edgeCount = info.edgeCount,
            bounds = info.bounds,
        )
        val framed = camera.frameBounds(info.bounds).let { cam ->
            cam.copy(
                yawRad = DEMO_PORTRAIT_YAW,
                pitchRad = DEMO_PORTRAIT_PITCH,
                distance = cam.distance * DEMO_FRAME_ZOOM,
            )
        }
        camera = framed
        state = state.withAddedObject(obj, select = true).copy(
            camera = framed,
            sceneSymmetry = state.sceneSymmetry.copy(mirrorX = true, showPlane = false),
            viewportPrefs = state.viewportPrefs.copy(showFps = false),
        )
        studio.setToolMode(ModelToolMode.Sculpt)
        sculptCursor = SculptCursorState(
            center = DEMO_SCULPT_CURSOR_POS,
            normal = DEMO_SCULPT_CURSOR_NORMAL,
            radius = DEMO_SCULPT_CURSOR_RADIUS,
            stroking = false,
        )
        requestRender()
    }
}

/**
 * Switches to Paint mode and paints multi-channel PBR strokes (burnished metallic gold ear/brow
 * trim, deep indigo cheek markings, teal eye shading, glossy obsidian nose accent, and crisp
 * glowing cyan forehead rune) directly onto the sculpted bust surface.
 */
fun Ditto3dDocument.runPaintDemoStroke() {
    studio.setToolMode(ModelToolMode.Paint)
    val id = state.activeObjectId ?: return
    runBlocking {
        var lastPos = DEMO_PAINT_FALLBACK_POS
        var lastNorm = DEMO_PAINT_FALLBACK_NORMAL
        var finalTex = actor.runOnKernel { scene ->
            val stack = paint.ensureStackSync(scene, id)
            paint.packStackTextures(id, stack)
        }
        for (stroke in SHOWCASE_PAINT_STROKES) {
            val result = applyShowcasePaintStroke(id, stroke) ?: continue
            lastPos = result.first
            lastNorm = result.second
            finalTex = result.third
        }
        finalTex.baseColor?.bumpRevision()
        finalTex.aorm?.bumpRevision()
        finalTex.normal?.bumpRevision()
        finalTex.emissive?.bumpRevision()
        paint.recordPaintEdit(id, "Paint Showcase")
        sculptCursor = SculptCursorState(
            center = lastPos,
            normal = lastNorm,
            radius = state.paintBrush.radius,
            stroking = false,
        )
        attachMeshTexture(id, finalTex)
        requestRender()
    }
}

private suspend fun Ditto3dDocument.applyShowcasePaintStroke(
    id: Long,
    stroke: PaintStrokeSpec,
): Triple<Vec3, Vec3, com.isycat.ditto3d.viewport.PbrTextureSet>? {
    state = state.copy(
        sceneSymmetry = state.sceneSymmetry.copy(mirrorX = stroke.symX, showPlane = false),
        viewportPrefs = state.viewportPrefs.copy(showFps = false),
    )
    paint.updateBrush { brush ->
        brush.copy(
            materialPresetName = null,
            radius = stroke.radius,
            strength = stroke.strength,
            flow = 1f,
            falloffHardness = DEMO_PAINT_HARDNESS,
            frontFacesOnly = false,
            baseR = stroke.r,
            baseG = stroke.g,
            baseB = stroke.b,
            metallic = stroke.metallic,
            roughness = stroke.roughness,
            height = stroke.height,
            paintEmissive = stroke.emissive,
            emissiveR = stroke.r,
            emissiveG = stroke.g,
            emissiveB = stroke.b,
            emissiveStrength = stroke.emissiveStrength,
        )
    }
    return actor.runOnKernel { scene ->
        val hits = projectStrokeOntoMesh(scene, stroke.points)
        if (hits.isEmpty()) return@runOnKernel null
        paint.beginPaintStrokeSync(scene, id)
        val packed = paint.paintRibbonSync(
            scene = scene,
            meshId = id,
            points = hits.map { it.first },
            triIndex = hits.first().third,
            recordUndo = true,
            pressure = 1f,
        )
        paint.endPaintStrokeSync(id)
        Triple(hits.last().first, hits.last().second, packed)
    }
}

private fun applyShowcaseSculptStroke(scene: DittoScene, id: Long, spec: SculptStrokeSpec) {
    if (spec.kind == BrushKind.Grab && (spec.symmetryMask and DEMO_SYM_X) != 0) {
        applySingleSculptStroke(scene, id, spec.copy(symmetryMask = 0))
        applySingleSculptStroke(
            scene,
            id,
            spec.copy(
                start = Vec3(-spec.start.x, spec.start.y, spec.start.z),
                end = Vec3(-spec.end.x, spec.end.y, spec.end.z),
                symmetryMask = 0,
            ),
        )
    } else {
        applySingleSculptStroke(scene, id, spec)
    }
}

private fun applySingleSculptStroke(scene: DittoScene, id: Long, spec: SculptStrokeSpec) {
    val startN = (spec.start - Vec3(0f, DEMO_CENTER_Y, 0f)).normalized()
    val endN = (spec.end - Vec3(0f, DEMO_CENTER_Y, 0f)).normalized()
    val p0 = DabPoint(spec.start.x, spec.start.y, spec.start.z, startN.x, startN.y, startN.z)
    val p1 = DabPoint(spec.end.x, spec.end.y, spec.end.z, endN.x, endN.y, endN.z)
    scene.sculpt.beginStroke(id, spec.kind, p0.cx, p0.cy, p0.cz)
    val params = BrushDabParams(
        kind = spec.kind,
        falloff = spec.falloff,
        radius = spec.radius,
        strength = spec.strength,
        invert = spec.invert,
        symmetryMask = spec.symmetryMask,
    )
    if (spec.kind == BrushKind.Grab) {
        scene.sculpt.dab(id, p1, params)
    } else {
        scene.sculpt.dab(id, p0, params)
        scene.sculpt.strokeTo(id, p1, params, spacingRatio = DEMO_SPACING)
    }
    scene.sculpt.endStroke(id)
}

private fun projectStrokeOntoMesh(scene: DittoScene, anchors: List<Vec3>): List<Triple<Vec3, Vec3, Int>> {
    if (anchors.size < 2) return emptyList()
    val hits = ArrayList<Triple<Vec3, Vec3, Int>>(DEMO_PAINT_STEPS + 1)
    val aim = Vec3(0f, DEMO_CENTER_Y, 0f)
    for (i in 0..DEMO_PAINT_STEPS) {
        val t = i.toFloat() / DEMO_PAINT_STEPS.toFloat()
        val p = samplePolyline(anchors, t)
        val origin = Vec3(p.x * DEMO_RAY_X_SCALE, p.y, DEMO_RAY_ORIGIN_Z)
        val dir = (p - origin).normalized()
        val hit = scene.views.raycastScene(RayQuery(origin.x, origin.y, origin.z, dir.x, dir.y, dir.z))
            ?: run {
                val radial = (p - aim).normalized()
                val ro = aim + radial * DEMO_RAY_FALLBACK_DIST
                val rd = (aim - ro).normalized()
                scene.views.raycastScene(RayQuery(ro.x, ro.y, ro.z, rd.x, rd.y, rd.z))
            }
        if (hit != null) {
            hits += Triple(
                Vec3(hit.hit.posX, hit.hit.posY, hit.hit.posZ),
                Vec3(hit.hit.normX, hit.hit.normY, hit.hit.normZ).normalized(),
                hit.hit.triIndex,
            )
        }
    }
    return hits
}

private fun samplePolyline(anchors: List<Vec3>, t: Float): Vec3 {
    val segs = anchors.size - 1
    val scaled = (t * segs).coerceIn(0f, segs.toFloat())
    val idx = scaled.toInt().coerceAtMost(segs - 1)
    val frac = scaled - idx
    val a = anchors[idx]
    val b = anchors[idx + 1]
    return Vec3(
        a.x + (b.x - a.x) * frac,
        a.y + (b.y - a.y) * frac,
        a.z + (b.z - a.z) * frac,
    )
}
