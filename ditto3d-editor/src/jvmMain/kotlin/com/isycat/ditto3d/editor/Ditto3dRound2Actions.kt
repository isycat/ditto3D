package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SculptAlphaPreset
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.BisectPlaneSpec
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.UvSculptDabSpec
import com.isycat.ditto3d.kernel.addSculptLayer
import com.isycat.ditto3d.kernel.bevelEdgesProfile
import com.isycat.ditto3d.kernel.bisectPlane
import com.isycat.ditto3d.kernel.edgeSlide
import com.isycat.ditto3d.kernel.evaluateSculptLayers
import com.isycat.ditto3d.kernel.exportExr
import com.isycat.ditto3d.kernel.followActiveQuads
import com.isycat.ditto3d.kernel.loopCutMulti
import com.isycat.ditto3d.kernel.maskExtract
import com.isycat.ditto3d.kernel.offsetEdgeLoopSlide
import com.isycat.ditto3d.kernel.recordActiveSculptLayer
import com.isycat.ditto3d.kernel.ripSelectedVertices
import com.isycat.ditto3d.kernel.sculptDab
import com.isycat.ditto3d.kernel.selectCoplanarFaces
import com.isycat.ditto3d.kernel.selectEdgeRing
import com.isycat.ditto3d.kernel.selectFacesBySides
import com.isycat.ditto3d.kernel.setAlphaStencil
import com.isycat.ditto3d.kernel.setChannelOverride
import com.isycat.ditto3d.kernel.setSculptLayerStrength
import com.isycat.ditto3d.viewport.toSnapshot
import kotlinx.coroutines.launch
import toolkit.ui.model.Edit
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

private const val ALPHA_TEX_SIZE = 64
private const val STAR_POINTS = 5f
private const val BRICK_ROWS = 4
private const val BRICK_COLS = 3
private const val SCALE_FREQ = 5f
private const val DEFAULT_QUAD_SIDES = 4
private const val NGON_MIN_SIDES = 5
private const val NGON_MAX_SIDES = 64
private const val TRI_SIDES = 3
private const val RIVET_RADIUS = 0.72f
private const val CRACK_FREQ_X = 3f
private const val CRACK_FREQ_Y = 6f
private const val CRACK_AMP = 0.6f
private const val CRACK_SHARPNESS = 8f
private const val SCALE_FALLOFF = 1.6f
private const val BRICK_MORTAR_U = 0.08f
private const val BRICK_MORTAR_V = 0.12f
private const val BRICK_GROOVE = 0.1f
private const val BRICK_FACE = 0.9f
private const val HALF_F = 0.5f
private const val PORES_FREQ = 9.0f
private const val WEAVE_FREQ = 5.0f
private const val SLASH_SHARPNESS = 7.0f
private const val HARD_STAMP_INNER = 0.85f
private const val HARD_STAMP_FEATHER = 0.15f

data class SculptLayerItem(val index: Int, val name: String, val strength: Float = 1f, val muted: Boolean = false)

internal object Ditto3dRound2Actions {
    fun runEditOp(doc: Ditto3dDocument, op: String) {
        when (op) {
            "loop-cut" -> doc.actions.runMeshCleanOp("Loop Cut") { s, id -> s.edit.loopCutMulti(id, startEdge = -1, cuts = 1) }
            "edge-slide" -> doc.actions.runMeshCleanOp("Edge Slide") { s, id -> s.edit.edgeSlide(id, factor = 0.25f) }
            "offset-loop" -> doc.actions.runMeshCleanOp("Offset Edge Loop") { s, id -> s.edit.offsetEdgeLoopSlide(id, factor = 0.2f) }
            "rip" -> doc.actions.runMeshCleanOp("Rip Vertices") { s, id -> s.edit.ripSelectedVertices(id) }
            "bisect" -> {
                val c = doc.state.activeObject()?.bounds?.center
                doc.actions.runMeshCleanOp("Bisect") { s, id ->
                    s.edit.bisectPlane(id, BisectPlaneSpec(c?.x ?: 0f, c?.y ?: 0f, c?.z ?: 0f, 1f, 0f, 0f))
                }
            }
            "bevel-smooth" -> doc.actions.runMeshCleanOp("Bevel Smooth (3)") { s, id ->
                s.edit.bevelEdgesProfile(id, width = 0.08f, segments = 3, profile = 0.5f)
            }
            "sel-ring" -> doc.actions.runExtendedSelectOp("Select Edge Ring") { s, id, _ -> s.edit.selectEdgeRing(id, startEdge = -1) }
            "sel-coplanar" -> doc.actions.runExtendedSelectOp("Select Coplanar") { s, id, _ ->
                s.edit.selectCoplanarFaces(id, seedFace = -1)
            }
            "sel-tris" -> doc.actions.runExtendedSelectOp("Select Triangles") { s, id, _ ->
                s.edit.selectFacesBySides(id, TRI_SIDES, TRI_SIDES)
            }
            "sel-quads" -> doc.actions.runExtendedSelectOp("Select Quads") { s, id, _ ->
                s.edit.selectFacesBySides(id, DEFAULT_QUAD_SIDES, DEFAULT_QUAD_SIDES)
            }
            "sel-ngons" -> doc.actions.runExtendedSelectOp("Select N-gons") { s, id, _ ->
                s.edit.selectFacesBySides(id, NGON_MIN_SIDES, NGON_MAX_SIDES)
            }
            "uv-follow-quads" -> doc.studio.runExtendedUvOp(Ditto3dStrings.uvFollowQuads()) { s, id ->
                s.uv.followActiveQuads(id)
            }
        }
    }

    fun extractMaskToMesh(doc: Ditto3dDocument) {
        val srcId = doc.state.activeObjectId ?: return
        val srcName = doc.state.activeObject()?.name ?: "Mesh"
        doc.context.scope.launch {
            val extracted = doc.actor.runOnKernel { scene ->
                val newId = scene.sculpt.maskExtract(srcId)
                if (newId <= 0L) return@runOnKernel null
                val summary = doc.actor.summarizeSync(scene, newId)
                SceneObjectInfo(
                    id = newId,
                    name = "$srcName Mask",
                    location = summary.bounds.center,
                    vertexCount = summary.vertexCount,
                    triangleCount = summary.triangleCount,
                    edgeCount = summary.edgeCount,
                    bounds = summary.bounds,
                )
            } ?: return@launch
            doc.undo.perform(
                object : Edit {
                    override val name: String = Ditto3dStrings.sculptMaskExtract()
                    override fun apply() {
                        doc.state = doc.state.withAddedObject(extracted, select = true)
                        doc.requestRender()
                    }

                    override fun revert() {
                        doc.state = doc.state.withRemovedObject(extracted.id)
                        doc.requestRender()
                    }
                },
            )
            doc.announce(Ditto3dStrings.sculptMaskExtract())
        }
    }

    fun applyAlphaPreset(doc: Ditto3dDocument, preset: SculptAlphaPreset) {
        doc.updateBrushPrefs { it.copy(alphaPreset = preset) }
        val id = doc.state.activeObjectId ?: return
        val data = generateAlphaStamp(preset)
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                scene.setMode(id, MeshMode.Sculpt)
                scene.sculpt.setAlphaStencil(id, ALPHA_TEX_SIZE, ALPHA_TEX_SIZE, data)
            }
        }
    }

    fun addSculptLayer(doc: Ditto3dDocument) {
        val id = doc.state.activeObjectId ?: return
        val nextName = "Sculpt Layer ${doc.sculptLayers.size + 1}"
        doc.context.scope.launch {
            val idx = doc.actor.runOnKernel { scene ->
                scene.setMode(id, MeshMode.Sculpt)
                scene.sculpt.recordActiveSculptLayer(id)
                scene.sculpt.addSculptLayer(id, nextName)
            }
            if (idx >= 0) {
                doc.sculptLayers = doc.sculptLayers + SculptLayerItem(idx, nextName, 1f)
            }
        }
    }

    fun setSculptLayerStrength(doc: Ditto3dDocument, layerIdx: Int, strength: Float) {
        val id = doc.state.activeObjectId ?: return
        doc.sculptLayers = doc.sculptLayers.map { if (it.index == layerIdx) it.copy(strength = strength) else it }
        doc.context.scope.launch {
            val summary = doc.actor.runOnKernel { scene ->
                scene.sculpt.recordActiveSculptLayer(id)
                scene.sculpt.setSculptLayerStrength(id, layerIdx, strength)
                scene.sculpt.evaluateSculptLayers(id)
                doc.actor.summarizeSync(scene, id)
            }
            doc.actions.applySummary(id, "", summary, announceOp = false)
        }
    }

    fun runUvSculptDab(doc: Ditto3dDocument, spec: UvSculptDabSpec) {
        val id = doc.state.activeObjectId ?: return
        doc.context.scope.launch {
            val snap = doc.actor.runOnKernel { scene ->
                scene.uv.sculptDab(id, spec)
                scene.surface.syncUvOverlay(id).toSnapshot()
            }
            doc.uvOverlaySnapshot = snap
            doc.requestFastRender()
        }
    }

    fun setPaintLayerChannel(doc: Ditto3dDocument, layerId: Int, channelId: Int, enabled: Boolean) {
        doc.paint.mutateActiveStack("") { stack ->
            stack.setChannelOverride(layerId, channelId, enabled)
        }
    }

    fun exportPbrExr(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val baseName = (doc.state.activeObject()?.name ?: "mesh").replace(Regex("[^A-Za-z0-9_-]"), "_")
        val exportDir = Path.of(System.getProperty("user.home"), "ditto3D-exports", baseName)
        doc.context.scope.launch {
            val ok = doc.actor.runOnKernel { scene ->
                val stack = doc.paint.ensureStackSync(scene, meshId)
                stack.evaluateDirty()
                val bytes = stack.exportExr(halfFloat = true)
                if (bytes.isEmpty()) return@runOnKernel false
                Files.createDirectories(exportDir)
                Files.write(exportDir.resolve("${baseName}_PBR.exr"), bytes)
                true
            }
            if (ok) doc.announce(Ditto3dStrings.paintExportedExr())
        }
    }
}

internal fun generateAlphaStamp(preset: SculptAlphaPreset): FloatArray? {
    if (preset == SculptAlphaPreset.None) return null
    val out = FloatArray(ALPHA_TEX_SIZE * ALPHA_TEX_SIZE)
    val inv = 1f / (ALPHA_TEX_SIZE - 1).toFloat()
    for (y in 0 until ALPHA_TEX_SIZE) {
        val ny = y * inv * 2f - 1f
        for (x in 0 until ALPHA_TEX_SIZE) {
            val nx = x * inv * 2f - 1f
            val r = hypot(nx, ny)
            val edgeMask = ((1f - r) / 0.15f).coerceIn(0f, 1f)
            val raw = evalStampPattern(preset, nx, ny, r)
            out[y * ALPHA_TEX_SIZE + x] = (raw * edgeMask).coerceIn(0f, 1f)
        }
    }
    return out
}

private fun evalStampPattern(preset: SculptAlphaPreset, nx: Float, ny: Float, r: Float): Float = when (preset) {
    SculptAlphaPreset.None -> 0f
    SculptAlphaPreset.Soft -> (1f - r * r).coerceIn(0f, 1f)
    SculptAlphaPreset.Hard -> if (r < HARD_STAMP_INNER) 1f else ((1f - r) / HARD_STAMP_FEATHER).coerceIn(0f, 1f)
    SculptAlphaPreset.Slash -> (1f - (abs(ny) * SLASH_SHARPNESS).coerceIn(0f, 1f)) * (1f - nx * nx).coerceIn(0f, 1f)
    SculptAlphaPreset.Star,
    SculptAlphaPreset.Rivet,
    SculptAlphaPreset.Bricks,
    -> evalGeometricStamp(preset, nx, ny, r)
    SculptAlphaPreset.Scales,
    SculptAlphaPreset.Cracks,
    SculptAlphaPreset.SkinPores,
    SculptAlphaPreset.Weave,
    -> evalOrganicStamp(preset, nx, ny, r)
}

private fun evalGeometricStamp(preset: SculptAlphaPreset, nx: Float, ny: Float, r: Float): Float = when (preset) {
    SculptAlphaPreset.Star -> {
        val ang = atan2(ny, nx)
        val starR = 0.55f + 0.30f * cos(ang * STAR_POINTS)
        if (r < starR) (1f - r / starR).coerceIn(0f, 1f) else 0f
    }
    SculptAlphaPreset.Rivet -> {
        val dome = (1f - (r / RIVET_RADIUS) * (r / RIVET_RADIUS)).coerceIn(0f, 1f)
        val slot = if (abs(ny) < 0.08f && abs(nx) < 0.52f) 0.25f else 1f
        dome * slot
    }
    else -> {
        val u = ((nx + 1f) * HALF_F * BRICK_COLS)
        val v = ((ny + 1f) * HALF_F * BRICK_ROWS)
        val row = v.toInt()
        val fu = (u + if (row % 2 == 0) 0f else HALF_F) % 1f
        val fv = v % 1f
        if (fu < BRICK_MORTAR_U || fv < BRICK_MORTAR_V) BRICK_GROOVE else BRICK_FACE
    }
}

private fun evalOrganicStamp(preset: SculptAlphaPreset, nx: Float, ny: Float, r: Float): Float = when (preset) {
    SculptAlphaPreset.Scales -> {
        val u = (nx + 1f) * SCALE_FREQ
        val v = (ny + 1f) * SCALE_FREQ
        val row = v.toInt()
        val fu = ((u + if (row % 2 == 0) 0f else HALF_F) % 1f) - HALF_F
        val fv = (v % 1f) - HALF_F
        (1f - hypot(fu, fv) * SCALE_FALLOFF).coerceIn(0f, 1f)
    }
    SculptAlphaPreset.Cracks -> {
        val wave = sin(nx * PI.toFloat() * CRACK_FREQ_X + sin(ny * CRACK_FREQ_Y)) * HALF_F + HALF_F
        1f - (abs(ny - (wave - HALF_F) * CRACK_AMP) * CRACK_SHARPNESS).coerceIn(0f, 1f)
    }
    SculptAlphaPreset.SkinPores -> {
        val p = sin(nx * PI.toFloat() * PORES_FREQ) * sin(ny * PI.toFloat() * PORES_FREQ)
        ((1f - abs(p)) * (1f - r).coerceIn(0f, 1f)).coerceIn(0f, 1f)
    }
    else -> {
        val u = sin(nx * PI.toFloat() * WEAVE_FREQ)
        val v = sin(ny * PI.toFloat() * WEAVE_FREQ)
        (HALF_F + HALF_F * u * v).coerceIn(0f, 1f)
    }
}
