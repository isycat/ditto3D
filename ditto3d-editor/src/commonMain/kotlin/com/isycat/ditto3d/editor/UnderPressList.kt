package com.isycat.ditto3d.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.HeldPress
import com.isycat.compose.ditto.UnderPress
import com.isycat.ditto3d.core.MacroMode
import com.isycat.ditto3d.core.ModelToolMode
import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.SelectToolKind
import com.isycat.ditto3d.core.isEffectivelyVisible
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.ElementsUnderQuery
import com.isycat.ditto3d.kernel.MeshMode
import com.isycat.ditto3d.kernel.SelectionDomain
import com.isycat.ditto3d.kernel.ViewPlace
import kotlinx.coroutines.launch

/** How far from a press a vertex or an edge still lies under it, in dp. */
private const val REACH_DP = 8f

/** As many rows as fit a window. Of a dense mesh, far more vertices lie under a press. */
private const val MOST_ELEMENTS = 24

/** The list that a press held still opens: all that lies under it and that a click could take, to choose one through the others. */
internal class UnderPressList(private val controller: Ditto3dInteractionController) {
    private val doc get() = controller.doc
    val list = HeldPress()

    /** Counts presses, so that what the kernel finds for one that is over opens nothing. */
    private var press = 0
    private var isDown = false

    fun beginPress() {
        press++
        list.close()
    }

    /** The press is held still at [at], in pixels of the view. */
    fun hold(at: Offset) {
        if (!listsHere()) return
        val asked = ++press
        isDown = true
        doc.context.scope.launch {
            val things = thingsAt(at.x / doc.viewportWidthPx(), at.y / doc.viewportHeightPx())
            if (asked == press) list.open(at, things, pressed = isDown)
        }
    }

    /** The held press ends: with its list open, or without where it [goesOn] as a drag. */
    fun endHold(goesOn: Boolean) {
        isDown = false
        if (goesOn) beginPress() else list.letGo()
    }

    /** Closes the list, or gives up the one that is on its way. False without one. */
    fun cancel(): Boolean {
        if (list.at == null && !isDown) return false
        isDown = false
        beginPress()
        return true
    }

    /** Whether a click chooses things here: not over a handle, with a brush, or while a tool or an operation takes the clicks. */
    private fun listsHere(): Boolean {
        val toolIsOpen = doc.measureSession.active || doc.hasOperation || doc.constructionTool != null ||
            doc.modelingSession.isActive || doc.retopoSession.isActive
        if (toolIsOpen || controller.gizmo.isActive) return false
        return when (doc.state.macroMode) {
            MacroMode.Model -> doc.state.toolMode == ModelToolMode.MeshEdit && doc.state.selectTool != SelectToolKind.Circle
            MacroMode.Rig -> doc.rigSubMode != RigSubMode.WeightPaint
            else -> false
        }
    }

    private suspend fun thingsAt(normX: Float, normY: Float): List<UnderPress> {
        if (doc.state.macroMode == MacroMode.Rig) return bonesAt(normX, normY)
        val meshId = primarySelectedMeshId(doc)
        val domain = doc.state.activeFeatureDomain
        return if (meshId != null && domain != null) elementsAt(meshId, domain, normX, normY) else objectsAt(normX, normY)
    }

    private suspend fun objectsAt(normX: Float, normY: Float): List<UnderPress> {
        val ray = doc.camera.screenRay(normX, normY, doc.viewportAspect())
        val meshes = doc.raycaster.raycastAll(ray.query()).filter { doc.state.isEffectivelyVisible(it.meshId) }
        val byDepth = meshes.map { it.meshId to it.t } + doc.skeletonsAtRay(ray).map { it.id to it.depth }
        val first = doc.objectForClick(ray, meshes.firstOrNull()?.meshId, adds = false)
        val ids = (listOfNotNull(first) + byDepth.sortedBy { it.second }.map { it.first }).distinct()
        return ids.mapNotNull(doc.state::objectById).map { info ->
            val type = if (info.kind == SceneObjectKind.Skeleton) Ditto3dStrings.meshSkeleton() else Ditto3dStrings.actionMenuMesh()
            thing(info.name, hierarchyKindIcon(info.kind), LitThing.Object(info.id), type) { adds ->
                if (doc.state.objectById(info.id) != null) doc.selectObjectWithModifiers(info.id, shift = false, ctrl = adds)
            }
        }
    }

    private suspend fun elementsAt(meshId: Long, domain: SelectionDomain, normX: Float, normY: Float): List<UnderPress> {
        val aspect = doc.viewportAspect()
        val matrix = doc.camera.viewProjectionMatrix(aspect)
        val (x, y) = normX * 2f - 1f to 1f - normY * 2f
        val reach = 2f * REACH_DP * doc.viewportDensity / doc.viewportHeightPx()
        doc.primitives.setMode(meshId, MeshMode.Edit)
        val first = doc.elementForClick(meshId, domain, normX, normY)
        val all = doc.input.elementsUnder(meshId, ElementsUnderQuery(matrix, domain, ViewPlace(x, y, reach, aspect), MOST_ELEMENTS))
        val (name, icon) = when (domain) {
            SelectionDomain.Vertex -> Ditto3dStrings.editDomainVertex() to Ditto3dActionIcons.domainVertex
            SelectionDomain.Edge -> Ditto3dStrings.editDomainEdge() to Ditto3dActionIcons.domainEdge
            SelectionDomain.Face -> Ditto3dStrings.editDomainFace() to Ditto3dActionIcons.domainFace
        }
        return (listOf(first) + all).filter { it >= 0 }.distinct().map { index ->
            thing(name, icon, LitThing.Element(meshId, domain, index)) { adds ->
                doc.context.scope.launch {
                    applySubPick(controller, SubPickSpec(meshId, domain, shift = false, ctrl = adds), index)
                    doc.requestRender()
                }
            }
        }
    }

    private fun bonesAt(normX: Float, normY: Float): List<UnderPress> {
        val bones = doc.skeletonBones
        return bonesAtRay(doc, normX, normY).map { index ->
            val bone = bones[index]
            // One bone is chosen at a time, so adding one chooses it.
            thing(bone.name, Ditto3dActionIcons.bone, LitThing.Bone(index)) { chooseBone(doc, bone.id) }
        }
    }

    private suspend fun shapeOf(element: LitThing.Element): LitShape = with(element) {
        val points = when (domain) {
            SelectionDomain.Vertex -> listOfNotNull(doc.input.vertex(meshId, index))
            SelectionDomain.Edge -> doc.input.edge(meshId, index)?.let { listOf(it.a, it.b) }.orEmpty()
            SelectionDomain.Face -> doc.input.face(meshId, index)?.triangles.orEmpty()
        }
        LitShape(domain, points)
    }

    private fun thing(name: String, icon: ImageVector, lit: LitThing, detail: String = "", choose: (adds: Boolean) -> Unit) =
        UnderPress(name, icon, detail = detail, light = { on -> doc.thingLight.show(lit, on, ::shapeOf) }, choose = choose)
}
