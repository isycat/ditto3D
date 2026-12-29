package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.GeoGraphBytecode
import com.isycat.ditto3d.i18n.Ditto3dStrings

internal enum class GeoSocketType {
    Mesh,
    Curve,
    Points,
    Any,
}

internal fun GeoSocketType.accepts(src: GeoSocketType): Boolean = this == GeoSocketType.Any || src == GeoSocketType.Any || this == src

internal enum class GeoNodeCategory {
    Primitives,
    Curves,
    MeshOps,
    Combine,
}

internal enum class GeoNodeKind(
    val code: Int,
    val category: GeoNodeCategory,
    val input0: GeoSocketType?,
    val input1: GeoSocketType?,
    val output: GeoSocketType,
) {
    SceneObject(GEO_SCENE_OBJECT, GeoNodeCategory.Primitives, null, null, GeoSocketType.Mesh),
    Cube(GEO_CUBE, GeoNodeCategory.Primitives, null, null, GeoSocketType.Mesh),
    Icosphere(GEO_ICOSPHERE, GeoNodeCategory.Primitives, null, null, GeoSocketType.Mesh),
    UvSphere(GEO_UV_SPHERE, GeoNodeCategory.Primitives, null, null, GeoSocketType.Mesh),
    Cylinder(GEO_CYLINDER, GeoNodeCategory.Primitives, null, null, GeoSocketType.Mesh),
    Cone(GEO_CONE, GeoNodeCategory.Primitives, null, null, GeoSocketType.Mesh),
    Torus(GEO_TORUS, GeoNodeCategory.Primitives, null, null, GeoSocketType.Mesh),
    Grid(GEO_GRID, GeoNodeCategory.Primitives, null, null, GeoSocketType.Mesh),
    Capsule(GEO_CAPSULE, GeoNodeCategory.Primitives, null, null, GeoSocketType.Mesh),
    CurveLine(GEO_CURVE_LINE, GeoNodeCategory.Curves, null, null, GeoSocketType.Curve),
    CurveCircle(GEO_CURVE_CIRCLE, GeoNodeCategory.Curves, null, null, GeoSocketType.Curve),
    CurveHelix(GEO_CURVE_HELIX, GeoNodeCategory.Curves, null, null, GeoSocketType.Curve),
    Transform(GEO_TRANSFORM, GeoNodeCategory.MeshOps, GeoSocketType.Mesh, null, GeoSocketType.Mesh),
    SetPositionNoise(GEO_NOISE, GeoNodeCategory.MeshOps, GeoSocketType.Mesh, null, GeoSocketType.Mesh),
    Subdivide(GEO_SUBDIVIDE, GeoNodeCategory.MeshOps, GeoSocketType.Mesh, null, GeoSocketType.Mesh),
    Solidify(GEO_SOLIDIFY, GeoNodeCategory.MeshOps, GeoSocketType.Mesh, null, GeoSocketType.Mesh),
    Extrude(GEO_EXTRUDE, GeoNodeCategory.MeshOps, GeoSocketType.Mesh, null, GeoSocketType.Mesh),
    VoxelRemesh(GEO_VOXEL_REMESH, GeoNodeCategory.MeshOps, GeoSocketType.Mesh, null, GeoSocketType.Mesh),
    DualMesh(GEO_DUAL_MESH, GeoNodeCategory.MeshOps, GeoSocketType.Mesh, null, GeoSocketType.Mesh),
    ConvexHull(GEO_CONVEX_HULL, GeoNodeCategory.MeshOps, GeoSocketType.Mesh, null, GeoSocketType.Mesh),
    CurveToMesh(GEO_CURVE_TO_MESH, GeoNodeCategory.MeshOps, GeoSocketType.Curve, null, GeoSocketType.Mesh),
    DistributePoints(GEO_DISTRIBUTE_PTS, GeoNodeCategory.MeshOps, GeoSocketType.Mesh, null, GeoSocketType.Points),
    JoinGeometry(GEO_JOIN, GeoNodeCategory.Combine, GeoSocketType.Mesh, GeoSocketType.Mesh, GeoSocketType.Mesh),
    BooleanOp(GEO_BOOLEAN, GeoNodeCategory.Combine, GeoSocketType.Mesh, GeoSocketType.Mesh, GeoSocketType.Mesh),
    InstanceOnPoints(GEO_INSTANCE_PTS, GeoNodeCategory.Combine, GeoSocketType.Points, GeoSocketType.Mesh, GeoSocketType.Mesh),
}

internal fun GeoNodeKind.localizedLabel(): String = when (this) {
    GeoNodeKind.SceneObject -> Ditto3dStrings.geoNodeSceneObject()
    GeoNodeKind.Cube -> Ditto3dStrings.geoNodeCube()
    GeoNodeKind.Icosphere -> Ditto3dStrings.geoNodeIcosphere()
    GeoNodeKind.UvSphere -> Ditto3dStrings.geoNodeUvsphere()
    GeoNodeKind.Cylinder -> Ditto3dStrings.geoNodeCylinder()
    GeoNodeKind.Cone -> Ditto3dStrings.geoNodeCone()
    GeoNodeKind.Torus -> Ditto3dStrings.geoNodeTorus()
    GeoNodeKind.Grid -> Ditto3dStrings.geoNodeGrid()
    GeoNodeKind.Capsule -> Ditto3dStrings.geoNodeCapsule()
    GeoNodeKind.CurveLine -> Ditto3dStrings.geoNodeCurveLine()
    GeoNodeKind.CurveCircle -> Ditto3dStrings.geoNodeCurveCircle()
    GeoNodeKind.CurveHelix -> Ditto3dStrings.geoNodeCurveHelix()
    GeoNodeKind.Transform -> Ditto3dStrings.geoNodeTransform()
    GeoNodeKind.SetPositionNoise -> Ditto3dStrings.geoNodeNoise()
    GeoNodeKind.Subdivide -> Ditto3dStrings.geoNodeSubdivide()
    GeoNodeKind.Solidify -> Ditto3dStrings.geoNodeSolidify()
    GeoNodeKind.Extrude -> Ditto3dStrings.geoNodeExtrude()
    GeoNodeKind.VoxelRemesh -> Ditto3dStrings.geoNodeRemesh()
    GeoNodeKind.DualMesh -> Ditto3dStrings.geoNodeDual()
    GeoNodeKind.ConvexHull -> Ditto3dStrings.geoNodeHull()
    GeoNodeKind.CurveToMesh -> Ditto3dStrings.geoNodeCurveToMesh()
    GeoNodeKind.DistributePoints -> Ditto3dStrings.geoNodeDistribute()
    GeoNodeKind.JoinGeometry -> Ditto3dStrings.geoNodeJoin()
    GeoNodeKind.BooleanOp -> Ditto3dStrings.geoNodeBoolean()
    GeoNodeKind.InstanceOnPoints -> Ditto3dStrings.geoNodeInstance()
}

internal fun GeoNodeKind.inputLabel(slot: Int): String = when (this) {
    GeoNodeKind.CurveToMesh -> Ditto3dStrings.geoSockCurve()
    GeoNodeKind.BooleanOp, GeoNodeKind.JoinGeometry -> if (slot == 0) Ditto3dStrings.geoSockA() else Ditto3dStrings.geoSockB()
    GeoNodeKind.InstanceOnPoints -> if (slot == 0) Ditto3dStrings.geoSockPoints() else Ditto3dStrings.geoSockInstance()
    else -> Ditto3dStrings.geoSockMesh()
}

internal fun GeoNodeKind.defaultParams(): List<Float> = when (this) {
    GeoNodeKind.SceneObject -> padGeoParams()
    GeoNodeKind.Cube -> padGeoParams(DEFAULT_CUBE_SIZE)
    GeoNodeKind.Icosphere -> padGeoParams(DEFAULT_SPHERE_R, DEFAULT_ICO_SUBDIV)
    GeoNodeKind.UvSphere -> padGeoParams(DEFAULT_SPHERE_R, DEFAULT_SEGS, DEFAULT_RINGS)
    GeoNodeKind.Cylinder -> padGeoParams(DEFAULT_SPHERE_R, DEFAULT_CUBE_SIZE, DEFAULT_SEGS, 1f)
    GeoNodeKind.Cone -> padGeoParams(DEFAULT_SPHERE_R, 0f, DEFAULT_CUBE_SIZE, DEFAULT_SEGS, 1f)
    GeoNodeKind.Torus -> padGeoParams(DEFAULT_SPHERE_R, DEFAULT_TORUS_MINOR, DEFAULT_TORUS_MAJOR_S, DEFAULT_RINGS)
    GeoNodeKind.Grid -> padGeoParams(DEFAULT_GRID_SIZE, DEFAULT_GRID_SIZE, DEFAULT_RINGS, DEFAULT_RINGS)
    GeoNodeKind.Capsule -> padGeoParams(DEFAULT_CAPSULE_R, DEFAULT_CAPSULE_H, DEFAULT_SEGS, DEFAULT_CAPSULE_RINGS)
    GeoNodeKind.CurveLine -> padGeoParams(0f, 0f, 0f, 0f, DEFAULT_HELIX_H, 0f, DEFAULT_RINGS)
    GeoNodeKind.CurveCircle -> padGeoParams(DEFAULT_SPHERE_R, DEFAULT_CIRCLE_RES)
    GeoNodeKind.CurveHelix -> padGeoParams(DEFAULT_HELIX_R, DEFAULT_HELIX_H, DEFAULT_HELIX_TURNS, DEFAULT_HELIX_RES)
    GeoNodeKind.Transform -> padGeoParams(0f, 0f, 0f, 0f, 0f, 0f, 1f, 1f, 1f)
    GeoNodeKind.SetPositionNoise -> padGeoParams(DEFAULT_NOISE_SCALE, DEFAULT_NOISE_AMP, DEFAULT_NOISE_OCT, 1f, 1f)
    GeoNodeKind.Subdivide -> padGeoParams(1f)
    GeoNodeKind.Solidify -> padGeoParams(DEFAULT_SOLIDIFY_T, 0f)
    GeoNodeKind.Extrude -> padGeoParams(DEFAULT_EXTRUDE_O)
    GeoNodeKind.VoxelRemesh -> padGeoParams(DEFAULT_REMESH_V, DEFAULT_REMESH_S)
    GeoNodeKind.DualMesh, GeoNodeKind.ConvexHull -> padGeoParams()
    GeoNodeKind.CurveToMesh -> padGeoParams(DEFAULT_TUBE_R, DEFAULT_TUBE_SIDES, 1f)
    GeoNodeKind.DistributePoints -> padGeoParams(DEFAULT_PTS_COUNT, DEFAULT_PTS_DIST, DEFAULT_PTS_SEED)
    GeoNodeKind.JoinGeometry -> padGeoParams()
    GeoNodeKind.BooleanOp -> padGeoParams(1f)
    GeoNodeKind.InstanceOnPoints -> padGeoParams(1f, DEFAULT_INST_MIN, DEFAULT_INST_MAX, 1f, DEFAULT_PTS_SEED)
}

internal fun padGeoParams(vararg values: Float): List<Float> = List(GEO_PARAM_STRIDE) { i -> values.getOrElse(i) { 0f } }

internal fun encodeSceneMeshIdParams(meshId: Long): List<Float> {
    val safe = meshId.coerceAtLeast(0L)
    val lo = (safe and ID_LANE_MASK).toFloat()
    val mid = ((safe ushr ID_LANE_SHIFT_1) and ID_LANE_MASK).toFloat()
    val hi = ((safe ushr ID_LANE_SHIFT_2) and ID_LANE_MASK).toFloat()
    return padGeoParams(lo, mid, hi)
}

internal fun decodeSceneMeshIdParams(params: List<Float>): Long {
    val lo = params.getOrElse(0) { 0f }.toLong().coerceAtLeast(0L) and ID_LANE_MASK
    val mid = params.getOrElse(1) { 0f }.toLong().coerceAtLeast(0L) and ID_LANE_MASK
    val hi = params.getOrElse(2) { 0f }.toLong().coerceAtLeast(0L) and ID_LANE_MASK
    return lo or (mid shl ID_LANE_SHIFT_1) or (hi shl ID_LANE_SHIFT_2)
}

internal data class GeoNodeItem(
    val id: Int,
    val kind: GeoNodeKind,
    val x: Float,
    val y: Float,
    val in0: Int? = null,
    val in1: Int? = null,
    val params: List<Float> = kind.defaultParams(),
)

/** The key of the card that takes the graph's result, among the nodes' ids. */
internal const val GEO_GROUP_OUTPUT = -1

/** An input of a node, or of [GEO_GROUP_OUTPUT]. */
internal data class GeoInput(val node: Int, val slot: Int)

/** What the node [source] makes goes into [input]. */
internal data class GeoLink(val source: Int, val input: GeoInput)

internal enum class GeoRefusal { Kind, Loop }

internal data class GeoNodesGraphState(
    val nodes: List<GeoNodeItem>,
    val outputNodeId: Int?,
    val selectedNodeId: Int?,
    val targetMeshId: Long = 0L,
    val autoEvaluate: Boolean = true,
    val nextNodeId: Int,
    val outputX: Float = DEFAULT_OUT_X,
    val outputY: Float = DEFAULT_OUT_Y,
) {
    private val nodesById: Map<Int, GeoNodeItem> by lazy(LazyThreadSafetyMode.NONE) { nodes.associateBy { it.id } }

    fun nodeById(id: Int): GeoNodeItem? = nodesById[id]

    fun inputType(input: GeoInput): GeoSocketType? = when {
        input.node == GEO_GROUP_OUTPUT -> GeoSocketType.Mesh
        input.slot == 0 -> nodeById(input.node)?.kind?.input0
        else -> nodeById(input.node)?.kind?.input1
    }

    /** Why [link] can't be made, or null where it can. */
    fun refusalOf(link: GeoLink): GeoRefusal? {
        val given = nodeById(link.source)?.kind?.output
        return when {
            given == null || inputType(link.input)?.accepts(given) != true -> GeoRefusal.Kind
            wouldCreateCycle(link.source, link.input.node) -> GeoRefusal.Loop
            else -> null
        }
    }

    /** With [source] going into [input], or nothing where it is null. */
    fun wired(input: GeoInput, source: Int?): GeoNodesGraphState = if (input.node == GEO_GROUP_OUTPUT) {
        copy(outputNodeId = source)
    } else {
        copy(
            nodes = nodes.map { n ->
                when {
                    n.id != input.node -> n
                    input.slot == 0 -> n.copy(in0 = source)
                    else -> n.copy(in1 = source)
                }
            },
        )
    }

    fun wouldCreateCycle(sourceId: Int, targetId: Int): Boolean {
        if (sourceId == targetId) return true
        val visited = HashSet<Int>()
        val stack = ArrayDeque<Int>()
        stack.addLast(sourceId)
        while (stack.isNotEmpty()) {
            val cur = stack.removeLast()
            if (cur == targetId) return true
            if (!visited.add(cur)) continue
            val node = nodeById(cur) ?: continue
            node.in0?.let(stack::addLast)
            node.in1?.let(stack::addLast)
        }
        return false
    }

    /** The scene objects that the output is made from. */
    fun sources(): List<Long> = outputNodeId?.let(::topologicalOrder).orEmpty()
        .filter { it.kind == GeoNodeKind.SceneObject }
        .map { decodeSceneMeshIdParams(it.params) }

    /** With [keepsUvs], a Voxel Remesh in the graph goes on showing the texture of the mesh that goes into it. */
    fun compileBytecode(keepsUvs: Boolean = false): GeoGraphBytecode? {
        val outId = outputNodeId ?: return null
        val ordered = topologicalOrder(outId) ?: return null
        val indexMap = ordered.withIndex().associate { (idx, item) -> item.id to idx }
        val n = ordered.size
        val kinds = IntArray(n) { ordered[it].kind.code }
        val in0s = IntArray(n) { i -> ordered[i].in0?.let { indexMap[it] } ?: -1 }
        val in1s = IntArray(n) { i -> ordered[i].in1?.let { indexMap[it] } ?: -1 }
        val params = FloatArray(n * GEO_PARAM_STRIDE)
        for (i in 0 until n) {
            val p = ordered[i].params
            for (k in 0 until GEO_PARAM_STRIDE) {
                params[i * GEO_PARAM_STRIDE + k] = p.getOrElse(k) { 0f }
            }
            if (ordered[i].kind == GeoNodeKind.VoxelRemesh) params[i * GEO_PARAM_STRIDE + REMESH_KEEPS_UVS] = if (keepsUvs) 1f else 0f
        }
        return GeoGraphBytecode(kinds, in0s, in1s, params, indexMap[outId] ?: (n - 1))
    }

    private fun topologicalOrder(outId: Int): List<GeoNodeItem>? {
        val ordered = ArrayList<GeoNodeItem>()
        val marks = HashMap<Int, Int>()
        fun visit(id: Int): Boolean {
            val node = nodeById(id)
            val mark = marks[id]
            val ready = when {
                mark == 2 -> true
                mark == 1 || node == null -> false
                else -> {
                    marks[id] = 1
                    val ok = visitDependencies(node, ::visit)
                    if (ok) {
                        marks[id] = 2
                        ordered.add(node)
                    }
                    ok
                }
            }
            return ready
        }
        return ordered.takeIf { visit(outId) && it.isNotEmpty() }
    }

    private fun visitDependencies(node: GeoNodeItem, visit: (Int) -> Boolean): Boolean {
        val ok0 = node.kind.input0 == null || (node.in0 != null && visit(node.in0))
        val needIn1 = node.kind.input1 != null && node.kind != GeoNodeKind.JoinGeometry
        val ok1 = when {
            needIn1 -> node.in1 != null && visit(node.in1)
            node.kind == GeoNodeKind.JoinGeometry && node.in1 != null -> visit(node.in1)
            else -> true
        }
        return ok0 && ok1
    }

    fun autoLayout(): GeoNodesGraphState {
        val depthMap = HashMap<Int, Int>()
        fun depth(id: Int, seen: MutableSet<Int>): Int = depthMap[id] ?: run {
            val node = if (seen.add(id)) nodeById(id) else null
            val d = if (node == null) {
                0
            } else {
                maxOf(node.in0?.let { depth(it, seen) + 1 } ?: 0, node.in1?.let { depth(it, seen) + 1 } ?: 0)
            }
            depthMap[id] = d
            d
        }
        for (n in nodes) depth(n.id, HashSet())
        val byCol = nodes.groupBy { depthMap[it.id] ?: 0 }
        val maxCol = byCol.keys.maxOrNull() ?: 0
        val laidOut = nodes.map { n ->
            val col = depthMap[n.id] ?: 0
            val row = byCol[col].orEmpty().indexOfFirst { it.id == n.id }.coerceAtLeast(0)
            n.copy(x = LAYOUT_MARGIN_X + col * LAYOUT_COL_STEP, y = LAYOUT_MARGIN_Y + row * LAYOUT_ROW_STEP)
        }
        return copy(nodes = laidOut, outputX = LAYOUT_MARGIN_X + (maxCol + 1) * LAYOUT_COL_STEP, outputY = LAYOUT_MARGIN_Y)
    }

    companion object {
        fun preset(name: String, targetMeshId: Long = 0L): GeoNodesGraphState = when (name) {
            "helix" -> helixPreset(targetMeshId)
            "scatter" -> scatterPreset(targetMeshId)
            "boolean" -> booleanPreset(targetMeshId)
            "dual" -> dualPreset(targetMeshId)
            else -> noisePreset(targetMeshId)
        }

        private fun noisePreset(targetMeshId: Long) = GeoNodesGraphState(
            nodes = listOf(
                GeoNodeItem(
                    id = 1,
                    kind = GeoNodeKind.Icosphere,
                    x = LAYOUT_MARGIN_X,
                    y = LAYOUT_MARGIN_Y,
                    params = padGeoParams(PRESET_SPHERE_R, PRESET_SUBDIV_HI),
                ),
                GeoNodeItem(2, GeoNodeKind.SetPositionNoise, LAYOUT_MARGIN_X + LAYOUT_COL_STEP, LAYOUT_MARGIN_Y, in0 = 1),
            ),
            outputNodeId = 2,
            selectedNodeId = 2,
            targetMeshId = targetMeshId,
            nextNodeId = PRESET_NEXT_3,
            outputX = LAYOUT_MARGIN_X + 2 * LAYOUT_COL_STEP,
            outputY = LAYOUT_MARGIN_Y,
        )

        private fun helixPreset(targetMeshId: Long) = GeoNodesGraphState(
            nodes = listOf(
                GeoNodeItem(1, GeoNodeKind.CurveHelix, LAYOUT_MARGIN_X, LAYOUT_MARGIN_Y),
                GeoNodeItem(2, GeoNodeKind.CurveToMesh, LAYOUT_MARGIN_X + LAYOUT_COL_STEP, LAYOUT_MARGIN_Y, in0 = 1),
            ),
            outputNodeId = 2,
            selectedNodeId = 1,
            targetMeshId = targetMeshId,
            nextNodeId = PRESET_NEXT_3,
            outputX = LAYOUT_MARGIN_X + 2 * LAYOUT_COL_STEP,
            outputY = LAYOUT_MARGIN_Y,
        )

        private fun scatterPreset(targetMeshId: Long) = GeoNodesGraphState(
            nodes = listOf(
                GeoNodeItem(1, GeoNodeKind.Icosphere, LAYOUT_MARGIN_X, LAYOUT_MARGIN_Y, params = padGeoParams(SCATTER_R, 2f)),
                GeoNodeItem(2, GeoNodeKind.DistributePoints, LAYOUT_MARGIN_X + LAYOUT_COL_STEP, LAYOUT_MARGIN_Y, in0 = 1),
                GeoNodeItem(
                    PRESET_ID_3,
                    GeoNodeKind.Cube,
                    LAYOUT_MARGIN_X + LAYOUT_COL_STEP,
                    LAYOUT_MARGIN_Y + LAYOUT_ROW_STEP,
                    params = padGeoParams(SCATTER_CUBE),
                ),
                GeoNodeItem(
                    PRESET_ID_4,
                    GeoNodeKind.InstanceOnPoints,
                    LAYOUT_MARGIN_X + 2 * LAYOUT_COL_STEP,
                    LAYOUT_MARGIN_Y,
                    in0 = 2,
                    in1 = PRESET_ID_3,
                ),
            ),
            outputNodeId = PRESET_ID_4,
            selectedNodeId = PRESET_ID_4,
            targetMeshId = targetMeshId,
            nextNodeId = PRESET_NEXT_5,
            outputX = LAYOUT_MARGIN_X + PRESET_COL_3 * LAYOUT_COL_STEP,
            outputY = LAYOUT_MARGIN_Y,
        )

        private fun booleanPreset(targetMeshId: Long) = GeoNodesGraphState(
            nodes = listOf(
                GeoNodeItem(1, GeoNodeKind.Cube, LAYOUT_MARGIN_X, LAYOUT_MARGIN_Y),
                GeoNodeItem(
                    2,
                    GeoNodeKind.Icosphere,
                    LAYOUT_MARGIN_X,
                    LAYOUT_MARGIN_Y + LAYOUT_ROW_STEP,
                    params = padGeoParams(BOOL_SPHERE_R, 2f),
                ),
                GeoNodeItem(
                    PRESET_ID_3,
                    GeoNodeKind.BooleanOp,
                    LAYOUT_MARGIN_X + LAYOUT_COL_STEP,
                    LAYOUT_MARGIN_Y,
                    in0 = 1,
                    in1 = 2,
                    params = padGeoParams(1f),
                ),
            ),
            outputNodeId = PRESET_ID_3,
            selectedNodeId = PRESET_ID_3,
            targetMeshId = targetMeshId,
            nextNodeId = PRESET_ID_4,
            outputX = LAYOUT_MARGIN_X + 2 * LAYOUT_COL_STEP,
            outputY = LAYOUT_MARGIN_Y,
        )

        private fun dualPreset(targetMeshId: Long) = GeoNodesGraphState(
            nodes = listOf(
                GeoNodeItem(1, GeoNodeKind.Icosphere, LAYOUT_MARGIN_X, LAYOUT_MARGIN_Y, params = padGeoParams(PRESET_SPHERE_R, 2f)),
                GeoNodeItem(2, GeoNodeKind.DualMesh, LAYOUT_MARGIN_X + LAYOUT_COL_STEP, LAYOUT_MARGIN_Y, in0 = 1),
                GeoNodeItem(
                    PRESET_ID_3,
                    GeoNodeKind.Solidify,
                    LAYOUT_MARGIN_X + 2 * LAYOUT_COL_STEP,
                    LAYOUT_MARGIN_Y,
                    in0 = 2,
                    params = padGeoParams(DEFAULT_SOLIDIFY_T, 0f),
                ),
            ),
            outputNodeId = PRESET_ID_3,
            selectedNodeId = PRESET_ID_3,
            targetMeshId = targetMeshId,
            nextNodeId = PRESET_ID_4,
            outputX = LAYOUT_MARGIN_X + PRESET_COL_3 * LAYOUT_COL_STEP,
            outputY = LAYOUT_MARGIN_Y,
        )
    }
}

internal const val GEO_PARAM_STRIDE = 9

/** The parameter of a Voxel Remesh node that is no setting: whether the result keeps the UVs. */
private const val REMESH_KEEPS_UVS = 2

private const val GEO_SCENE_OBJECT = 29
private const val ID_LANE_MASK = 0xFFFFL
private const val ID_LANE_SHIFT_1 = 16
private const val ID_LANE_SHIFT_2 = 32
private const val GEO_CUBE = 0
private const val GEO_ICOSPHERE = 1
private const val GEO_UV_SPHERE = 2
private const val GEO_CYLINDER = 3
private const val GEO_CONE = 4
private const val GEO_TORUS = 5
private const val GEO_GRID = 6
private const val GEO_CAPSULE = 7
private const val GEO_CURVE_LINE = 10
private const val GEO_CURVE_CIRCLE = 11
private const val GEO_CURVE_HELIX = 12
private const val GEO_TRANSFORM = 20
private const val GEO_NOISE = 21
private const val GEO_SUBDIVIDE = 22
private const val GEO_SOLIDIFY = 23
private const val GEO_EXTRUDE = 24
private const val GEO_VOXEL_REMESH = 25
private const val GEO_DUAL_MESH = 27
private const val GEO_CONVEX_HULL = 28
private const val GEO_CURVE_TO_MESH = 32
private const val GEO_DISTRIBUTE_PTS = 34
private const val GEO_JOIN = 40
private const val GEO_BOOLEAN = 41
private const val GEO_INSTANCE_PTS = 42

private const val DEFAULT_CUBE_SIZE = 2f
private const val DEFAULT_SPHERE_R = 1f
private const val DEFAULT_ICO_SUBDIV = 2f
private const val DEFAULT_SEGS = 24f
private const val DEFAULT_RINGS = 16f
private const val DEFAULT_TORUS_MINOR = 0.35f
private const val DEFAULT_TORUS_MAJOR_S = 28f
private const val DEFAULT_GRID_SIZE = 4f
private const val DEFAULT_CAPSULE_R = 0.6f
private const val DEFAULT_CAPSULE_H = 1.6f
private const val DEFAULT_CAPSULE_RINGS = 8f
private const val DEFAULT_CIRCLE_RES = 32f
private const val DEFAULT_HELIX_R = 0.8f
private const val DEFAULT_HELIX_H = 2.4f
private const val DEFAULT_HELIX_TURNS = 3f
private const val DEFAULT_HELIX_RES = 48f
private const val DEFAULT_NOISE_SCALE = 2.5f
private const val DEFAULT_NOISE_AMP = 0.25f
private const val DEFAULT_NOISE_OCT = 3f
private const val DEFAULT_SOLIDIFY_T = 0.08f
private const val DEFAULT_EXTRUDE_O = 0.2f
private const val DEFAULT_REMESH_V = 0.14f
private const val DEFAULT_REMESH_S = 2f
private const val DEFAULT_TUBE_R = 0.14f
private const val DEFAULT_TUBE_SIDES = 12f
private const val DEFAULT_PTS_COUNT = 24f
private const val DEFAULT_PTS_DIST = 0.2f
private const val DEFAULT_PTS_SEED = 7f
private const val DEFAULT_INST_MIN = 0.6f
private const val DEFAULT_INST_MAX = 1.3f
private const val SCATTER_R = 1.4f
private const val SCATTER_CUBE = 0.25f
private const val BOOL_SPHERE_R = 1.25f

internal const val LAYOUT_MARGIN_X = 24f
internal const val LAYOUT_MARGIN_Y = 24f
internal const val LAYOUT_COL_STEP = 232f
internal const val LAYOUT_ROW_STEP = 148f
internal const val DEFAULT_OUT_X = 488f
internal const val DEFAULT_OUT_Y = 24f
private const val PRESET_SPHERE_R = 1.2f
private const val PRESET_SUBDIV_HI = 3f
private const val PRESET_ID_3 = 3
private const val PRESET_ID_4 = 4
private const val PRESET_NEXT_3 = 3
private const val PRESET_NEXT_5 = 5
private const val PRESET_COL_3 = 3
