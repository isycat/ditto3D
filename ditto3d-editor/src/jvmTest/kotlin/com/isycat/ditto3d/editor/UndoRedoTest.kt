package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import com.isycat.compose.ditto.Drop
import com.isycat.ditto3d.core.EditContext
import com.isycat.ditto3d.core.GizmoMode
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.MaskEffectKind
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.OrbitCamera
import com.isycat.ditto3d.core.OrganicObjectData
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.UvPreferencesState
import com.isycat.ditto3d.core.UvTransformStep
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.BrushKind
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.bones
import com.isycat.ditto3d.viewport.GizmoHitQuery
import com.isycat.ditto3d.viewport.ViewportDragEvent
import com.isycat.ditto3d.viewport.ViewportHandles
import com.isycat.ditto3d.viewport.ViewportPressEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.lang.foreign.ValueLayout
import kotlin.math.abs
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertTrue

private const val SMALL_TEXTURE = 256
private const val VERTEX_WORDS = 12L
private const val NORMAL_WORD = 3L
private const val COLOUR_WORD = 5L
private const val NORMAL_UNIT = 32767f
private const val NORMAL_NOISE = 0.03f

/** Whether an edge is selected, which is no step of its own. */
private const val UV_EDGE_SELECTED = 1
private const val VIEW_PX = 600
private const val MERGED_WITHIN_MS = 800L
private const val STEP_TIMEOUT_MS = 60_000L

/** Mixes that take steps back by themselves, or need something that a mix does not prepare. */
private val UNFIT_FOR_MIX = setOf("two sculpt strokes, one undone")
private val LAYER_PARTS = setOf("layers", "layers in the panel", "fills", "paint")
private const val MIXES = 6
private const val MIX_LENGTH = 8

/** Every action is taken after an earlier one, then undone and redone down to the start and back. */
class UndoRedoTest {
    private class Case(
        val name: String,
        val prepare: suspend Ditto3dDocument.(Long) -> Unit = {},
        val select: SelectionDomain? = null,
        /** Whether the mesh has neither UVs nor layers at first, as that of a new scene. */
        val bare: Boolean = false,
        val act: suspend Ditto3dDocument.(Long) -> Unit,
    )

    private data class Shown(val parts: Map<String, Any?>) {
        /** What [other] shows wrongly, with the first example of each. */
        fun differences(other: Shown): List<String> = compared(other).filter { parts[it] != other.parts[it] }.map { name ->
            val wanted = parts[name] as? List<*> ?: listOf(parts[name])
            val shown = other.parts[name] as? List<*> ?: listOf(other.parts[name])
            "$name (${(wanted - shown.toSet()).size} of ${wanted.size}, wanted ${(wanted - shown.toSet()).firstOrNull()}, " +
                "shows ${(shown - wanted.toSet()).firstOrNull()})"
        }

        /** The first layers of a mesh are no step, so they stay when what was painted on them is undone. */
        private fun compared(other: Shown): Set<String> =
            (parts.keys + other.parts.keys).filterTo(LinkedHashSet()) { "layers" in parts || it !in LAYER_PARTS }
    }

    private fun topology(op: String, domain: SelectionDomain = SelectionDomain.Face, select: Boolean = true) =
        Case("mesh $op${if (select) "" else " with nothing selected"}", select = domain.takeIf { select }) {
            Ditto3dMeshDispatcher.runTopologyAction(this, op)
        }

    private fun meshCases(): List<Case> {
        val topologyOps = listOf(
            "delete-loose", "make-planar", "merge-dist", "merge-center", "limited-dissolve", "fill-holes", "split",
            "symmetrize", "snap-sym", "convex-hull", "origin-geom", "origin-world", "apply-trs", "triangulate",
            "tris-to-quads", "beautify", "poke", "wireframe-faces", "make-face", "grid-fill", "extrude-indiv",
            "extrude-manifold", "bevel-verts", "edge-split", "unsubdivide", "shrink-fatten", "laplacian-smooth",
        )
        val normals = listOf(
            "outside", "inside", "flip", "reset", "weighted-area", "weighted-angle", "weighted-both", "smooth-n",
            "spherize", "shade-smooth", "shade-flat", "auto-30", "sharp-45",
        )
        val edits = listOf("loop-cut", "edge-slide", "offset-loop", "rip", "bisect", "bevel-smooth", "uv-follow-quads")
        return topologyOps.map { topology(it) } + topologyOps.map { topology(it, select = false) } +
            normals.map { op -> Case("normals $op") { Ditto3dMeshDispatcher.runNormalAction(this, op) } } +
            edits.map { op -> Case("edit $op", select = SelectionDomain.Edge) { Ditto3dRound2Actions.runEditOp(this, op) } } +
            listOf("voxel", "decimate", "solidify", "mirror", "smooth", "subdivide").map { op ->
                Case("apply $op") { actions.applyModifier(op) }
            } + listOf(
                Case("extrude", select = SelectionDomain.Face) { actions.extrudeActive() },
                Case("inset", select = SelectionDomain.Face) { actions.insetActive() },
                Case("bevel", select = SelectionDomain.Edge) { actions.bevelActive() },
                Case("dissolve", select = SelectionDomain.Vertex) { actions.dissolveActive() },
                Case("delete faces", select = SelectionDomain.Face) { actions.deleteInContext() },
                Case("connect", select = SelectionDomain.Vertex) { Ditto3dRound3Actions.connectVertices(this) },
                Case("smooth subdivide") { actions.smoothSubdivideActive() },
                Case("bridge", select = SelectionDomain.Edge) { Ditto3dModelingTool.runBridgeLoops(this) },
                Case("grid fill tool", select = SelectionDomain.Edge) { Ditto3dModelingTool.runGridFill(this) },
                Case("repair") { Ditto3dProductionTools.runRepairManifold(this, it) },
                Case("typed rotation") { rotateActiveTo(0f, 30f, 0f) },
                Case("typed scale") { scaleActiveTo(1f, 2f, 1f) },
                Case("typed move") {
                    // Later than the move before it, or the two would be one step.
                    delay(MERGED_WITHIN_MS)
                    translateActiveTo(3f, 0f, 0f)
                },
                Case("values dragged in a field") { for (step in 1..5) scaleActiveTo(1f, 1f + step / 10f, 1f) },
            )
    }

    private fun sculptCases(): List<Case> = listOf(
        "mask-sharpen", "mask-normal", "mask-slice", "filter-smooth", "filter-inflate", "filter-relax", "filter-sharpen", "filter-sphere",
        "fset-loose", "fset-masked", "reveal-all", "multires-add", "multires-rebuild",
    ).map { op -> Case("sculpt $op") { Ditto3dMeshDispatcher.runSculptMenuAction(this, op) } } +
        listOf("multires-base", "multires-conform-base", "multires-apply-base").map { op ->
            Case("sculpt $op", { Ditto3dMeshDispatcher.runSculptMenuAction(this, "multires-add") }) {
                Ditto3dMeshDispatcher.runSculptMenuAction(this, op)
            }
        } + listOf("invert", "smooth", "grow", "shrink", "cavity").map { op -> Case("mask $op") { actions.sculptMaskOp(op) } } + listOf(
            Case("mask clear", { actions.sculptMaskOp("invert") }) { actions.sculptMaskOp("clear") },
            Case("fair surface") { actions.sculptFairSurface() },
            Case("dyntopo flood fill") { actions.dyntopoFloodFill() },
            Case("cloth") { Ditto3dRound3Actions.clothFilter(this, 1) },
            Case("face groups auto") { Ditto3dFaceGroupActions.initAutoGroups(this) },
            Case("face group from selection", select = SelectionDomain.Face) { Ditto3dFaceGroupActions.assignFromSelection(this) },
            Case("sculpt layer add") { addSculptLayer() },
            Case("sculpt layer strength", { layerWithFilter() }) { setSculptLayerStrength(0, 0.25f) },
            Case("sculpt layer mute", { layerWithFilter() }) { Ditto3dZbrushActions.toggleSculptLayerMute(this, 0) },
            Case("sculpt layer remove", { layerWithFilter() }) { Ditto3dZbrushActions.removeSculptLayer(this, 0) },
            Case("sculpt layer merge", { layerWithFilter() }) { Ditto3dZbrushActions.mergeSculptLayerDown(this, 0) },
            Case("sculpt layer bake", { layerWithFilter() }) { Ditto3dZbrushActions.bakeAllSculptLayers(this) },
        )

    private fun uvCases(): List<Case> = listOf(
        "seams", "mark-seam", "clear-seam", "pelt", "unwrap", "lscm", "smart", "box", "cylinder", "sphere", "reset", "orient", "avg-scale",
        "relax", "pack",
    ).map { op ->
        Case("uv $op", {
            runUvAction("smart")
        }, SelectionDomain.Edge) { runUvAction(op) }
    } + listOf("lightmap", "seams-islands", "randomize").map { op ->
        Case("uv menu $op", { runUvAction("smart") }) { Ditto3dMeshDispatcher.runUvMenuAction(this, op) }
    } + Case("uv drag", {
        runUvAction("smart")
    }, SelectionDomain.Face) {
        transformSelectedUvs(UvTransformStep(0.1f, 0f, 0f, 1f, 1f, true))
        transformSelectedUvs(UvTransformStep(0.1f, 0f, 0f, 1f, 1f, false))
        finishUvTransform()
    } + Case("uv drag that moves nothing") { finishUvTransform() }

    private fun modifierCases(): List<Case> = listOf(
        Case("modifier add") { addObjectModifier(it, ObjectModifierKind.Subdivision) },
        Case("modifier change", { addObjectModifier(it, ObjectModifierKind.Mirror) }) { id ->
            updateObjectModifier(id, modifier(id)) { it.copy(axis = 1) }
        },
        Case("modifier toggle", { addObjectModifier(it, ObjectModifierKind.Subdivision) }) { toggleObjectModifier(it, modifier(it)) },
        Case("modifier remove", { addObjectModifier(it, ObjectModifierKind.Subdivision) }) { removeObjectModifier(it, modifier(it)) },
        Case("modifier reorder", { twoModifiers(it) }) { moveObjectModifierTo(it, 0, 1) },
        Case("modifier apply", { twoModifiers(it) }) { applyObjectModifier(it, objectModifiers.getValue(it).first()) },
        Case("modifier apply all", { twoModifiers(it) }) { applyAllObjectModifiers(it) },
    )

    private fun objectCases(): List<Case> = listOf(
        Case("object add") { addPrimitive("sphere") },
        Case("object duplicate") { duplicateActive() },
        Case("object delete") { deleteActive() },
        Case("object paste", { copyActive() }) { pasteClipboard() },
        Case("object rename") { renameObject(it, "Renamed") },
        Case("object hide") { toggleVisibility(it) },
        Case("object lock") { toggleLock(it) },
        Case("object group") { Ditto3dHierarchyOps.groupSelected(this) },
        Case("object skeleton") { skeleton() },
        Case("object bezier") { Ditto3dOrganicBlocking.addBezierCurve(this) },
        Case("geometry nodes") { evaluateGeoNodesGraph(spawnNew = true) },
        Case("deleted from the middle", {
            addPrimitive("sphere")
            awaitIdle()
            Ditto3dHierarchyOps.groupSelected(this)
            selectObject(it)
        }) { deleteActive() },
    )

    private fun layerCases(): List<Case> = listOf(
        Case("layer fill") { paint.addFillLayer() },
        Case("layer paint") { paint.addPaintLayer() },
        Case("layer remove") { paint.removeLayer(materialLayers.first().id) },
        Case("layer duplicate") { paint.duplicateActiveLayer(materialLayers.first().id) },
        Case("layer reorder") { paint.placeLayers(listOf(materialLayers[0].id), Drop(materialLayers[1].id, Drop.Where.Before)) },
        Case("layer hide") { paint.toggleLayerVisible(materialLayers.first().id) },
        Case("layer channel") { paint.toggleLayerChannel(materialLayers.first().id, 1) },
        Case("layer channel override") { paint.setPaintLayerChannel(materialLayers.first().id, 0, false) },
        Case("layer opacity drag") {
            for (step in 1..4) paint.updateLayerProps(materialLayers.first().id, 1f - step / 8f, 0)
        },
        Case("fill colour drag", { paint.addFillLayer() }) {
            val fill = materialLayers.last().id
            for (step in 1..4) paint.updateFillLayer(fill) { it.copy(baseR = step / 4f) }
        },
        Case("layer mask") { paint.addMaskFill(materialLayers.first().id, white = false) },
        Case("layer mask effect") { paint.addMaskEffect(materialLayers.first().id, MaskEffectKind.Noise.newEffect()) },
        Case("layer group") { paint.groupSelectedLayers() },
        Case("texture size") { paint.reprojectActiveResolution(SMALL_TEXTURE * 2) },
    )

    private fun strokeCases(): List<Case> = BrushKind.entries.map { brush ->
        Case("sculpt with ${brush.name}") {
            activeBrush = brush
            stroke(ModelToolMode.Sculpt)
        }
    } + listOf(
        Case("sculpt with dynamic detail") {
            updateBrushPrefs { it.copy(dyntopoEnabled = true) }
            stroke(ModelToolMode.Sculpt)
        },
        Case("sculpt on a layer", { addSculptLayer() }) { stroke(ModelToolMode.Sculpt) },
        Case("cancelled sculpt stroke") { stroke(ModelToolMode.Sculpt, cancel = true) },
        Case("two sculpt strokes, one undone", { stroke(ModelToolMode.Sculpt) }) {
            stroke(ModelToolMode.Sculpt)
            undo.undo()
            awaitIdle()
            stroke(ModelToolMode.Sculpt, from = 0.55f)
        },
        Case("cancelled paint stroke") { stroke(ModelToolMode.Paint, cancel = true) },
        Case("paint on a mesh without layers", { paint.removeLayer(materialLayers.first().id) }) { stroke(ModelToolMode.Paint) },
    ) + PaintToolKind.entries.map { tool ->
        Case("paint with ${tool.name}", { paint.addPaintLayer() }) {
            paint.updateBrush { it.copy(tool = tool, baseR = 1f, baseG = 0f, baseB = 0f, radius = 0.2f, cloneSource = Vec3(0f, 0.2f, 1f)) }
            stroke(ModelToolMode.Paint)
        }
    } + listOf(GizmoMode.Move, GizmoMode.Rotate, GizmoMode.Scale).flatMap { mode ->
        listOf(
            Case("gizmo ${mode.name}") { gizmo(it, mode) },
            Case("gizmo ${mode.name} of faces", select = SelectionDomain.Face) { gizmo(it, mode) },
            Case("cancelled gizmo ${mode.name}") { gizmo(it, mode, cancel = true) },
        )
    }

    private fun bareCases(): List<Case> = listOf(
        Case("sculpt a mesh without UVs", bare = true) { stroke(ModelToolMode.Sculpt) },
        Case("sculpt, then paint a mesh without UVs", bare = true) {
            stroke(ModelToolMode.Sculpt)
            stroke(ModelToolMode.Paint)
        },
        Case("sculpt, then look at the UVs of a mesh without them", bare = true) {
            stroke(ModelToolMode.Sculpt)
            setSceneMacroMode(MacroMode.Uv)
            awaitIdle()
            setSceneMacroMode(MacroMode.Model)
        },
    )

    private fun interruptedCases(): List<Case> = listOf(ModelToolMode.Sculpt, ModelToolMode.Paint).map { mode ->
        Case("grouped in the middle of a stroke in ${mode.name}") { stroke(mode, halfway = { Ditto3dHierarchyOps.groupSelected(this) }) }
    } + Case("grouped in the middle of a gizmo drag") { id ->
        gizmo(id, GizmoMode.Move, halfway = { Ditto3dHierarchyOps.groupSelected(this) })
    } + listOf(BrushKind.Cloth, BrushKind.FaceSet, BrushKind.VertexPaint, BrushKind.Mask).map { brush ->
        Case("smoothing first, then ${brush.name} in one stroke") {
            activeBrush = brush
            stroke(ModelToolMode.Sculpt, shiftedSteps = 2)
        }
    }

    /**
     * A stroke across the front of the cube, as the pointer makes it. Shift is held down for the press and the first
     * [shiftedSteps] steps.
     */
    private suspend fun Ditto3dDocument.stroke(
        mode: ModelToolMode,
        from: Float = 0.45f,
        cancel: Boolean = false,
        shiftedSteps: Int = 0,
        halfway: (() -> Unit)? = null,
    ) {
        studio.setToolMode(mode)
        awaitIdle()
        interaction.onPrimaryPress(ViewportPressEvent(normX = from, normY = 0.5f, shift = shiftedSteps > 0))
        awaitIdle()
        for (step in 1..4) {
            interaction.onPrimaryDrag(drag(from + step * 0.03f, 0.5f, shift = step <= shiftedSteps))
            awaitIdle()
            if (step == 2) halfway?.invoke()
            awaitIdle()
        }
        if (cancel) interaction.cancelActiveDrag() else interaction.onPrimaryRelease(wasDrag = true)
        awaitIdle()
    }

    private fun drag(x: Float, y: Float, shift: Boolean = false) = ViewportDragEvent(x, y, 0.03f * VIEW_PX, 0f, shift = shift, ctrl = false)

    private suspend fun Ditto3dDocument.gizmo(id: Long, mode: GizmoMode, cancel: Boolean = false, halfway: (() -> Unit)? = null) {
        state = state.copy(gizmoMode = mode)
        val gizmo = Ditto3dGizmoController(this)
        val origin = checkNotNull(activeGizmoOrigin() ?: state.objectById(id)?.bounds?.center)
        val start = (0..180).firstNotNullOf { spot ->
            val at = Vec3(0.2f + (spot % 40) * 0.02f, 0.2f + (spot / 40) * 0.12f, 0f)
            at.takeIf {
                ViewportHandles.hitTest(
                    GizmoHitQuery(mode, origin, camera, VIEW_PX, VIEW_PX, Offset(it.x * VIEW_PX, it.y * VIEW_PX)),
                ) != null
            }
        }
        gizmo.beginDrag(start.x, start.y)
        for (step in 1..3) {
            gizmo.continueDrag(drag(start.x + step * 0.05f, start.y + step * 0.02f))
            if (step != 2 || halfway == null) continue
            awaitIdle()
            halfway()
            awaitIdle()
        }
        gizmo.finishDrag(commit = !cancel, cancelled = cancel)
        awaitIdle()
    }

    private fun otherCases(): List<Case> = listOf(
        Case("curve change", { Ditto3dOrganicBlocking.addBezierCurve(this) }) {
            val curve = organicObjectsById.keys.single()
            val spec = (organicObjectsById.getValue(curve) as OrganicObjectData.Bezier).spec
            Ditto3dOrganicBlocking.updateOrganic(this, curve, OrganicObjectData.Bezier(spec.copy(baseRadius = spec.baseRadius * 2f)))
        },
        Case("curve to mesh", { Ditto3dOrganicBlocking.addBezierCurve(this) }) {
            Ditto3dOrganicBlocking.convertToMesh(this, organicObjectsById.keys.single())
        },
        Case("node added") { addGeoNode(GeoNodeKind.entries.first()) },
        Case("node setting changed", { evaluateGeoNodesGraph(spawnNew = true) }) {
            // Later than the run before it, or the two would be one step.
            delay(MERGED_WITHIN_MS)
            val node = geoGraphState.nodes.first { node -> node.params.any { it != 0f } }
            val setting = node.params.indexOfFirst { it != 0f }
            updateGeoNodeParam(node.id, setting, node.params[setting] * 1.5f)
        },
        Case("node graph run again", { evaluateGeoNodesGraph(spawnNew = true) }) { evaluateGeoNodesGraph() },
        Case("sculpt, then paint, then hide") {
            stroke(ModelToolMode.Sculpt)
            stroke(ModelToolMode.Paint)
            toggleVisibility(it)
            awaitIdle()
            val before = shown()
            repeat(3) { undo.undo() }
            repeat(3) { undo.redo() }
            awaitIdle()
            check(before.differences(shown()).isEmpty()) { before.differences(shown()) }
        },
        Case("undo while an edit still runs") {
            actions.applyModifier("subdivide")
            undo.undo()
            undo.redo()
            actions.applyModifier("smooth")
            undo.undo()
        },
    )

    private fun boneCases(): List<Case> = listOf(
        Case("bone added", { skeleton() }) { Ditto3dRigWeightOps.addChildBone(this) },
        Case("bone renamed", { skeleton() }) { Ditto3dRigBoneOps.renameBone(this, 0, "Other") },
        Case("skin bound", { skeleton() }) { studio.bindSkinWeights() },
        Case("bone posed", {
            skeleton()
            studio.bindSkinWeights()
        }) {
            val skeleton = checkNotNull(Ditto3dHierarchyOps.activeSkeletonId(this))
            beginBonePose(skeleton)
            for (step in 1..3) poseBoneCoalesced(skeleton, 0, Vec3(step * 10f, 0f, 0f), fastRender = false)
            endBonePose()
        },
        Case("cancelled bone pose", {
            skeleton()
            studio.bindSkinWeights()
        }) {
            val skeleton = checkNotNull(Ditto3dHierarchyOps.activeSkeletonId(this))
            beginBonePose(skeleton)
            poseBoneCoalesced(skeleton, 0, Vec3(20f, 0f, 0f), fastRender = false)
            endBonePose(cancelled = true)
        },
        Case("bone deleted", { skeleton() }) { Ditto3dRigBoneOps.deleteBone(this, 0) },
        Case("bone deleted from an arm", { arm() }) { Ditto3dRigBoneOps.deleteBone(this, 1) },
        Case("bone subdivided", { arm() }) { rigMenu("subdiv-bone") },
        Case("bones symmetrized", { arm() }) {
            rigMenu("sym-x")
            check(skeletonBones.map { it.name } == listOf("Bone 1", "Arm.L", "Hand.L", "Arm.R", "Hand.R")) { skeletonBones }
        },
        Case("bones symmetrized after one was deleted", {
            arm()
            Ditto3dRigBoneOps.deleteBone(this, 1)
        }) {
            rigMenu("sym-x")
            check(skeletonBones.map { it.name } == listOf("Bone 1", "Hand.L", "Hand.R")) { skeletonBones }
        },
        Case("bone rolls worked out again", { arm() }) { rigMenu("recalc-roll") },
        Case("envelope weights", { arm() }) { rigMenu("env-weights") },
        Case("posed bone subdivided, then the pose applied", {
            arm()
            studio.bindSkinWeights()
            poseBoneEuler(1, 0f, 0f, 30f)
        }) {
            rigMenu("subdiv-bone")
            Ditto3dRigBoneOps.applyPose(this)
        },
        Case("bone subdivided, undone, then another added", {
            arm()
            rigMenu("subdiv-bone")
            undo.undo()
            awaitIdle()
        }) {
            Ditto3dRigWeightOps.addChildBone(this)
            awaitIdle()
            Ditto3dRigBoneOps.resetPose(this)
        },
    )

    private fun bonePlaceCases(): List<Case> = listOf(
        Case("bone placed", { arm() }) {
            place(1, Vec3(0.2f, 0.7f, 0f), Vec3(0.9f, 1.1f, 0.3f), 25f)
            place(1, Vec3(0.3f, 0.7f, 0f), Vec3(0.9f, 1.1f, 0.3f), 25f)
            place(1, Vec3(0.3f, 0.7f, 0f), Vec3(0.9f, 1.1f, 0.3f), 40f)
            poseBoneEuler(2, 0f, 0f, 20f)
            awaitIdle()
            checkPlace(1, Vec3(0.3f, 0.7f, 0f), Vec3(0.9f, 1.1f, 0.3f), 40f)
        },
        Case("posed bone placed", {
            arm()
            studio.bindSkinWeights()
            awaitIdle()
            poseBoneEuler(0, 10f, 0f, 30f)
            poseBoneEuler(1, 0f, 20f, 30f)
            awaitIdle()
        }) {
            place(1, Vec3(0.2f, 0.7f, 0f), Vec3(0.9f, 1.1f, 0.3f), 25f)
            checkPlace(1, Vec3(0.2f, 0.7f, 0f), Vec3(0.9f, 1.1f, 0.3f), 25f)
            place(1, Vec3(0.2f, 0.7f, 0f), Vec3(0.4f, 1.6f, 0.3f), 25f)
            checkPlace(1, Vec3(0.2f, 0.7f, 0f), Vec3(0.4f, 1.6f, 0.3f), 25f)
        },
    )

    private suspend fun Ditto3dDocument.skeleton() {
        Ditto3dHierarchyOps.addSkeletonObject(this)
        awaitIdle()
        studio.addSkeletonBone()
        awaitIdle()
    }

    private suspend fun Ditto3dDocument.arm() {
        skeleton()
        for ((index, name) in listOf(1 to "Arm.L", 2 to "Hand.L")) {
            Ditto3dRigWeightOps.addChildBone(this)
            awaitIdle()
            Ditto3dRigBoneOps.renameBone(this, index, name)
            awaitIdle()
        }
    }

    private suspend fun Ditto3dDocument.place(bone: Int, head: Vec3, tail: Vec3, roll: Float) {
        Ditto3dRigBoneOps.updateBoneRest(this, bone, head, tail, roll)
        awaitIdle()
    }

    private fun Ditto3dDocument.checkPlace(bone: Int, head: Vec3, tail: Vec3, roll: Float) {
        val shown = skeletonBones[bone]
        val shownRoll = bonePoses.of(Ditto3dHierarchyOps.activeSkeletonId(this), shown.id).restRollDeg
        check((shown.head - head).length() < 1e-3f && (shown.tail - tail).length() < 1e-3f) { "$shown" }
        check(abs(shownRoll - roll) < 1e-2f) { "$shownRoll" }
    }

    private suspend fun Ditto3dDocument.rigMenu(op: String) {
        Ditto3dMeshDispatcher.runRigMenuAction(this, op)
        awaitIdle()
    }

    /** Steps are taken in random order over all kinds of edits, and every state on the way is looked at again. */
    @Test fun mixedEditsAreUndoneAndRedoneInAnyOrder() = runBlocking {
        val cases = (meshCases() + sculptCases() + modifierCases() + layerCases() + strokeCases()).filterNot { it.name in UNFIT_FOR_MIX }
        val failures = (1..MIXES).mapNotNull { seed ->
            val random = Random(seed)
            val picked = List(MIX_LENGTH) { cases[random.nextInt(cases.size)] }
            withDocument { doc, id ->
                val states = mutableListOf(doc.shown())
                val places = mutableListOf(doc.state.toolMode to doc.state.editContext)
                val done = mutableListOf<String>()
                for (case in picked) {
                    val from = doc.undo.history.size
                    try {
                        case.select?.let { doc.selectAll(id, it) }
                        val act = case.act
                        doc.act(id)
                        doc.awaitIdle()
                    } catch (_: NoSuchElementException) {
                        doc.awaitIdle()
                    }
                    if (doc.undo.history.size == from + 1) {
                        states += doc.shown()
                        places += doc.state.toolMode to doc.state.editContext
                        done += case.name
                    } else if (doc.undo.history.size != from) {
                        return@withDocument null
                    }
                }
                repeat(MIX_LENGTH * 3) {
                    val at = random.nextInt(states.size)
                    doc.undo.jumpTo(doc.undo.history.size + doc.undo.future.size - states.lastIndex + at)
                    doc.awaitIdle()
                    doc.workIn(places[at])
                    val wrong = states[at].differences(doc.shown())
                    if (wrong.isNotEmpty()) return@withDocument "Mix $seed at $at of $done: ${wrong.joinToString()}"
                }
                null
            }
        }
        assertTrue(failures.isEmpty(), "${failures.size} of $MIXES:\n" + failures.joinToString("\n"))
    }

    @Test fun strokesAndDragsAreUndoneAndRedone() = check(strokeCases())

    @Test fun unpreparedMeshesAreUndoneAndRedone() = check(bareCases())

    @Test fun interruptedStrokesAreUndoneAndRedone() = check(interruptedCases())

    @Test fun curvesAndNodesAreUndoneAndRedone() = check(otherCases())

    @Test fun bonesAreUndoneAndRedone() = check(boneCases() + bonePlaceCases())

    @Test fun meshEditsAreUndoneAndRedone() = check(meshCases())

    @Test fun sculptingIsUndoneAndRedone() = check(sculptCases())

    @Test fun uvEditsAreUndoneAndRedone() = check(uvCases())

    @Test fun modifiersAreUndoneAndRedone() = check(modifierCases())

    @Test fun objectChangesAreUndoneAndRedone() = check(objectCases())

    @Test fun layerEditsAreUndoneAndRedone() = check(layerCases())

    private fun check(cases: List<Case>) = runBlocking {
        val failures = cases.mapNotNull { case ->
            val problem = try {
                withTimeout(STEP_TIMEOUT_MS) { walk(case) }
            } catch (failure: Exception) {
                "$failure"
            }
            problem?.let { "${case.name}: $it" }
        }
        assertTrue(failures.isEmpty(), "${failures.size} of ${cases.size}:\n" + failures.joinToString("\n"))
    }

    private suspend fun <T> withDocument(bare: Boolean = false, work: suspend (Ditto3dDocument, Long) -> T): T {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val doc = emptyDocument(scope)
        try {
            doc.state = doc.state.copy(
                paintBrush = doc.state.paintBrush.copy(textureResolution = SMALL_TEXTURE),
                sceneSymmetry = SymmetrySettings(mirrorX = true),
                uvPrefs = UvPreferencesState(relaxIterations = 2),
            )
            val id = doc.primitives.cube(2f)
            doc.primitives.subdivide(id, 2)
            doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(id, "Cube"))
            if (!bare) {
                doc.paint.readStack(PaintSet(id))
                doc.paint.syncActiveMeshLayers()
            }
            doc.refreshGeometryAfterEdit(id)
            doc.updateCamera { OrbitCamera(yawRad = 0f, pitchRad = 0f, distance = 6f) }
            doc.onViewportResize(VIEW_PX, VIEW_PX)
            doc.awaitIdle()
            return work(doc, id)
        } finally {
            doc.close()
            scope.cancel()
        }
    }

    private suspend fun walk(case: Case): String? = withDocument(case.bare) { doc, id ->
        val prepare = case.prepare
        doc.prepare(id)
        doc.awaitIdle()
        doc.selectObject(id)
        doc.awaitIdle()
        val start = doc.shown()
        doc.translateActiveTo(0.5f, 0f, 0f)
        doc.awaitIdle()
        case.select?.let { doc.selectAll(id, it) }
        doc.awaitIdle()
        val moved = doc.shown()
        val behind = doc.undo.history.size
        val act = case.act
        doc.act(id)
        doc.awaitIdle()
        val acted = doc.shown()
        val steps = doc.undo.history.size - behind
        if (steps == 0 && acted != moved) return@withDocument "no step for ${moved.differences(acted)}"
        suspend fun go(count: Int, forward: Boolean, expected: Shown): String? {
            repeat(count) { if (forward) doc.undo.redo() else doc.undo.undo() }
            doc.awaitIdle()
            val wrong = expected.differences(doc.shown())
            return "${if (forward) "redoing" else "undoing"} $count left $wrong wrong".takeIf { wrong.isNotEmpty() }
        }
        if (acted == moved) println("UNCHANGED ${case.name}: $steps steps")
        go(steps, forward = false, moved) ?: go(1, forward = false, start) ?: go(1, forward = true, moved)
            ?: go(steps, forward = true, acted)
    }

    /** The tool and what it edits, which decide whether a mesh is shown with its creases. */
    private suspend fun Ditto3dDocument.workIn(place: Pair<ModelToolMode, EditContext>) {
        studio.setToolMode(place.first)
        view.setEditContext(place.second)
        awaitIdle()
    }

    private suspend fun Ditto3dDocument.selectAll(id: Long, domain: SelectionDomain) {
        studio.setToolMode(ModelToolMode.MeshEdit)
        view.setEditContext(
            when (domain) {
                SelectionDomain.Vertex -> EditContext.Vertex
                SelectionDomain.Edge -> EditContext.Edge
                SelectionDomain.Face -> EditContext.Face
            },
        )
        awaitIdle()
        primitives.setMode(id, MeshMode.Edit)
        primitives.selectAll(id, domain)
    }

    private suspend fun Ditto3dDocument.layerWithFilter() {
        addSculptLayer()
        awaitIdle()
        Ditto3dMeshDispatcher.runSculptMenuAction(this, "filter-inflate")
        awaitIdle()
        setSculptLayerStrength(0, 1f)
    }

    private fun Ditto3dDocument.modifier(id: Long): Long = objectModifiers.getValue(id).first().uid

    private suspend fun Ditto3dDocument.twoModifiers(id: Long) {
        addObjectModifier(id, ObjectModifierKind.Subdivision)
        awaitIdle()
        addObjectModifier(id, ObjectModifierKind.Array)
    }

    /** All that a person can see of the scene, without the numbers that vertices and undo steps have. */
    private suspend fun Ditto3dDocument.shown(): Shown {
        val parts = LinkedHashMap<String, Any?>()
        parts["objects"] = state.order.map { id -> state.objectById(id)?.let(::rounded) }
        parts["selected objects"] = state.selectedIds to state.activeObjectId
        parts["modifiers"] = state.order.associateWith { objectModifiers[it].orEmpty() }
        val stack = state.activeObjectId?.takeIf {
            PaintSet(it) in paint.stacks && state.objectById(it)?.isMesh == true
        }?.let { paint.readStack(PaintSet(it)) }
        for (id in state.order.filter { state.objectById(it)?.isMesh == true }) {
            val name = state.objectById(id)?.name
            parts["$name surface"] = surface(id)
            parts["$name face groups"] = primitives.listFaceGroups(id).map { it.groupId to it.faceCount }
            parts["$name multires"] = primitives.multires.info(id)
            parts["$name shape keys"] = primitives.shapeKeys.list(id)
            val uvs = platform.readUvOverlay(id)
            parts["$name uvs"] = List(uvs.edgeCount) { edge ->
                val at = edge * 4
                listOf(uvs.edgePairs.slice(at until at + 4).map(::grid), uvs.edgeFlags[edge].toInt() and UV_EDGE_SELECTED.inv()).toString()
            }.sorted()
        }
        parts["sculpt layers"] = sculptLayers
        parts["curves"] = organicObjectsById.toMap()
        parts["node graph"] = geoGraphState.copy(selectedNodeId = null)
        parts["bones"] = bonesBySkeletonId.toMap()
        parts["poses"] = bonePoses.ofSkeletons(bonesBySkeletonId.keys)
        parts["bones in the kernel"] = rigsByObjectId.mapValues { (_, rig) -> rig.bones() }.filterValues { it.isNotEmpty() }
        stack?.let { (layers, textures) ->
            val id = state.activeObjectId
            parts["layers"] = layers
            parts["layers in the panel"] = materialLayers
            parts["fills"] = paint.fillConfigs.filterKeys { it.first.mesh == id }.toMap()
            parts["paint"] = listOf(textures.baseColor, textures.aorm).map { it?.pixels?.contentHashCode() }
        }
        return Shown(parts)
    }

    private fun rounded(info: SceneObjectInfo): List<Any?> = listOf(
        info.name, info.kind, info.parentId, info.visible, info.locked,
        info.targetGroupId, info.vertexCount, info.triangleCount, info.edgeCount,
    ) + listOf(info.location, info.rotationDeg, info.scale, info.bounds.min, info.bounds.max).map(::place)

    private fun place(at: Vec3): List<Int> = listOf(grid(at.x), grid(at.y), grid(at.z))

    private fun grid(value: Float): Int = Math.round(value * 1000f)

    /** A corner of a triangle. Its normal may differ by the little that working it out again makes. */
    private data class Corner(val position: List<Int>, val colour: Int, val slot: Int, val normal: Vec3) {
        val key = "$position $colour $slot"

        override fun equals(other: Any?) = other is Corner && key == other.key && (normal - other.normal).length() < NORMAL_NOISE

        override fun hashCode() = key.hashCode()
    }

    /** The direction that the two numbers of a packed normal stand for. */
    private fun unfolded(x: Float, y: Float): Vec3 {
        val z = 1f - abs(x) - abs(y)
        val fold = (-z).coerceAtLeast(0f)
        return Vec3(x - fold * (if (x < 0f) -1f else 1f), y - fold * (if (y < 0f) -1f else 1f), z).normalized()
    }

    /** The triangles by their corners, in an order that vertex numbers don't change. */
    private suspend fun Ditto3dDocument.surface(id: Long): List<List<Corner>> = actor.runOnKernel { scene ->
        val view = scene.surface.syncSurfaceRenderView(id)
        val order = compareBy<Corner>({ it.key }, { it.normal.x }, { it.normal.y })
        List(view.triCount) { tri ->
            val slot = view.triMaterialSlots.getAtIndex(ValueLayout.JAVA_INT, tri.toLong())
            List(3) { corner ->
                val vertex = view.triIndices.getAtIndex(ValueLayout.JAVA_INT, tri * 3L + corner) * VERTEX_WORDS
                val normal = view.moonshineVertices.getAtIndex(ValueLayout.JAVA_INT, vertex + NORMAL_WORD)
                Corner(
                    position = List(3) { grid(view.moonshineVertices.getAtIndex(ValueLayout.JAVA_FLOAT, vertex + it)) },
                    colour = view.moonshineVertices.getAtIndex(ValueLayout.JAVA_INT, vertex + COLOUR_WORD),
                    slot = slot,
                    normal = unfolded(normal.toShort() / NORMAL_UNIT, (normal shr 16) / NORMAL_UNIT),
                )
            }.sortedWith(order)
        }.sortedWith(compareBy({ it.joinToString { corner -> corner.key } }, { it[0].normal.x }, { it[0].normal.y }))
    }
}
