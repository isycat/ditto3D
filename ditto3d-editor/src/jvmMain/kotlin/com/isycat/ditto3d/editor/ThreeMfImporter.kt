package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.MeshSummary
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.kernel.DittoScene
import kotlinx.coroutines.launch
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.nio.file.Path
import java.util.zip.ZipInputStream
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.sqrt

internal class Parsed3mfMesh(val name: String, val positionsXyz: FloatArray, val normalsXyz: FloatArray, val triIndices: IntArray)

private class Raw3mfObject(
    val id: String,
    val name: String,
    val vertices: FloatArray?,
    val triangles: IntArray?,
    val components: List<Raw3mfComponent>,
)

private class Raw3mfComponent(val objectId: String, val targetPath: String?, val transform: FloatArray)

private class Raw3mfModel(
    val path: String,
    val unitScale: Float,
    val objects: Map<String, Raw3mfObject>,
    val buildItems: List<Raw3mfComponent>,
)

private class Emit3mfContext(val models: Map<String, Raw3mfModel>, val out: MutableList<Parsed3mfMesh>)

private class Emit3mfFrame(val currentModelPath: String, val parentTransform: FloatArray, val depth: Int, val fallbackName: String)

/**
 * Pure-JVM 3MF archive importer supporting core 3MF + Production Extension (`p:path` sub-models
 * exported by Bambu Studio, PrusaSlicer, OrcaSlicer, Fusion 360, SolidWorks, and 3D Builder),
 * multi-part builds, recursive `<components>` transforms, and `<model unit="...">` scaling.
 */
internal object ThreeMfImporter {
    private const val PRIMARY_MODEL_SUFFIX = ".model"
    private const val MATRIX_LEN = 12
    private const val ROW_COUNT = 3
    private const val COL_COUNT = 3
    private const val ROW_1_OFF = 3
    private const val ROW_2_OFF = 6
    private const val TX_IDX = 9
    private const val TY_IDX = 10
    private const val TZ_IDX = 11
    private const val TRI_STRIDE = 3
    private const val NORMAL_EPS = 1e-10f
    private const val MAX_COMPONENT_DEPTH = 32
    private const val MM_SCALE = 0.001f
    private const val CM_SCALE = 0.01f
    private const val INCH_SCALE = 0.0254f
    private const val FOOT_SCALE = 0.3048f
    private const val MICRON_SCALE = 1e-6f

    private val IDENTITY = floatArrayOf(
        1f, 0f, 0f,
        0f, 1f, 0f,
        0f, 0f, 1f,
        0f, 0f, 0f,
    )

    fun parse(fallbackName: String, bytes: ByteArray): List<Parsed3mfMesh> {
        val modelBytesByPath = readZipModels(bytes)
        val models = LinkedHashMap<String, Raw3mfModel>()
        for ((path, xmlBytes) in modelBytesByPath) {
            parseModelXml(path, xmlBytes)?.let { models[path] = it }
        }
        val rootPath = findPrimaryModelPath(models.keys) ?: return emptyList()
        val rootModel = models[rootPath] ?: return emptyList()
        val results = ArrayList<Parsed3mfMesh>()
        val ctx = Emit3mfContext(models, results)
        if (rootModel.buildItems.isNotEmpty()) {
            rootModel.buildItems.forEachIndexed { idx, item ->
                emitComponent(ctx, item, Emit3mfFrame(rootPath, IDENTITY, depth = 0, fallbackName = "$fallbackName ${idx + 1}"))
            }
        } else {
            emitFallbackObjects(rootModel, fallbackName, results)
        }
        return results
    }

    private fun emitFallbackObjects(rootModel: Raw3mfModel, fallbackName: String, out: MutableList<Parsed3mfMesh>) {
        rootModel.objects.values.forEachIndexed { idx, obj ->
            val verts = obj.vertices
            val tris = obj.triangles
            if (verts != null && tris != null) {
                val label = obj.name.ifBlank { if (rootModel.objects.size == 1) fallbackName else "$fallbackName ${idx + 1}" }
                buildTransformedMesh(label, verts, tris, IDENTITY, rootModel.unitScale)?.let(out::add)
            }
        }
    }

    private fun readZipModels(bytes: ByteArray): Map<String, ByteArray> {
        val map = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory && entry.name.lowercase().endsWith(PRIMARY_MODEL_SUFFIX)) {
                    map[normalizeZipPath(entry.name)] = zis.readBytes()
                }
                entry = zis.nextEntry
            }
        }
        return map
    }

    private fun normalizeZipPath(path: String): String = path.replace('\\', '/').trimStart('/').lowercase()

    private fun findPrimaryModelPath(keys: Set<String>): String? = keys.firstOrNull { it == "3d/3dmodel.model" }
        ?: keys.firstOrNull { it.endsWith("/3dmodel.model") }
        ?: keys.firstOrNull()

    private fun parseModelXml(path: String, xmlBytes: ByteArray): Raw3mfModel? {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            runCatching { setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true) }
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }
        val doc = factory.newDocumentBuilder().parse(ByteArrayInputStream(xmlBytes))
        val root = doc.documentElement ?: return null
        val unitScale = unitToMeters(root.getAttribute("unit"))
        return Raw3mfModel(
            path = path,
            unitScale = unitScale,
            objects = parseObjects(root),
            buildItems = parseBuildItems(root),
        )
    }

    private fun parseObjects(root: Element): Map<String, Raw3mfObject> {
        val objects = LinkedHashMap<String, Raw3mfObject>()
        val objNodes = root.getElementsByTagNameNS("*", "object")
        for (i in 0 until objNodes.length) {
            val el = objNodes.item(i) as? Element
            val parsed = el?.let(::parseObjectElement)
            if (parsed != null) objects[parsed.id] = parsed
        }
        return objects
    }

    private fun parseBuildItems(root: Element): List<Raw3mfComponent> {
        val buildItems = ArrayList<Raw3mfComponent>()
        val buildNodes = root.getElementsByTagNameNS("*", "build")
        for (b in 0 until buildNodes.length) {
            val buildEl = buildNodes.item(b) as? Element ?: continue
            val itemNodes = buildEl.getElementsByTagNameNS("*", "item")
            for (i in 0 until itemNodes.length) {
                (itemNodes.item(i) as? Element)?.let(::parseComponentRef)?.let(buildItems::add)
            }
        }
        return buildItems
    }

    private fun parseComponentRef(el: Element): Raw3mfComponent? {
        val objectId = el.getAttribute("objectid").trim()
        if (objectId.isEmpty()) return null
        return Raw3mfComponent(objectId, extractPathAttribute(el), parseTransform(el.getAttribute("transform")))
    }

    private fun parseObjectElement(el: Element): Raw3mfObject? {
        val id = el.getAttribute("id").trim()
        if (id.isEmpty()) return null
        val name = el.getAttribute("name").trim()
        val meshEl = el.getElementsByTagNameNS("*", "mesh").let { if (it.length > 0) it.item(0) as? Element else null }
        val vertices = meshEl?.let(::parseVertices)
        val triangles = meshEl?.let(::parseTriangles)
        val components = ArrayList<Raw3mfComponent>()
        val compNodes = el.getElementsByTagNameNS("*", "component")
        for (c in 0 until compNodes.length) {
            (compNodes.item(c) as? Element)?.let(::parseComponentRef)?.let(components::add)
        }
        return Raw3mfObject(id, name, vertices, triangles, components)
    }

    private fun parseVertices(meshEl: Element): FloatArray {
        val nodes = meshEl.getElementsByTagNameNS("*", "vertex")
        val out = FloatArray(nodes.length * TRI_STRIDE)
        for (i in 0 until nodes.length) {
            val v = nodes.item(i) as? Element
            if (v != null) {
                val base = i * TRI_STRIDE
                out[base] = v.getAttribute("x").toFloatOrNull() ?: 0f
                out[base + 1] = v.getAttribute("y").toFloatOrNull() ?: 0f
                out[base + 2] = v.getAttribute("z").toFloatOrNull() ?: 0f
            }
        }
        return out
    }

    private fun parseTriangles(meshEl: Element): IntArray {
        val nodes = meshEl.getElementsByTagNameNS("*", "triangle")
        val out = IntArray(nodes.length * TRI_STRIDE)
        var count = 0
        for (i in 0 until nodes.length) {
            val t = nodes.item(i) as? Element
            val v1 = t?.getAttribute("v1")?.toIntOrNull()
            val v2 = t?.getAttribute("v2")?.toIntOrNull()
            val v3 = t?.getAttribute("v3")?.toIntOrNull()
            if (v1 != null && v2 != null && v3 != null) {
                val base = count * TRI_STRIDE
                out[base] = v1
                out[base + 1] = v2
                out[base + 2] = v3
                count++
            }
        }
        return if (count == nodes.length) out else out.copyOf(count * TRI_STRIDE)
    }

    private fun extractPathAttribute(el: Element): String? {
        val attrs = el.attributes
        for (i in 0 until attrs.length) {
            val attr = attrs.item(i)
            val local = attr.localName ?: attr.nodeName.substringAfter(':')
            if (local.equals("path", ignoreCase = true) && attr.nodeValue.isNotBlank()) {
                return normalizeZipPath(attr.nodeValue)
            }
        }
        return null
    }

    private fun parseTransform(raw: String): FloatArray {
        if (raw.isBlank()) return IDENTITY
        val parts = raw.trim().split(Regex("\\s+"))
        if (parts.size != MATRIX_LEN) return IDENTITY
        val m = FloatArray(MATRIX_LEN)
        for (i in 0 until MATRIX_LEN) {
            m[i] = parts[i].toFloatOrNull() ?: return IDENTITY
        }
        return m
    }

    private fun emitComponent(ctx: Emit3mfContext, component: Raw3mfComponent, frame: Emit3mfFrame) {
        if (frame.depth > MAX_COMPONENT_DEPTH) return
        val targetPath = component.targetPath ?: frame.currentModelPath
        val model = ctx.models[targetPath] ?: return
        val obj = model.objects[component.objectId] ?: return
        val combined = multiply3mf(component.transform, frame.parentTransform)
        val name = obj.name.ifBlank { frame.fallbackName }
        if (obj.vertices != null && obj.triangles != null && obj.triangles.isNotEmpty()) {
            buildTransformedMesh(name, obj.vertices, obj.triangles, combined, model.unitScale)?.let(ctx.out::add)
        }
        obj.components.forEachIndexed { idx, child ->
            emitComponent(ctx, child, Emit3mfFrame(targetPath, combined, frame.depth + 1, "$name ${idx + 1}"))
        }
    }

    // 3MF row-vector affine multiplication: v' = (v * local) * parent.
    private fun multiply3mf(a: FloatArray, b: FloatArray): FloatArray {
        val r = FloatArray(MATRIX_LEN)
        for (row in 0 until ROW_COUNT) {
            val rowOff = row * COL_COUNT
            val a0 = a[rowOff]
            val a1 = a[rowOff + 1]
            val a2 = a[rowOff + 2]
            for (col in 0 until COL_COUNT) {
                r[rowOff + col] = a0 * b[col] + a1 * b[ROW_1_OFF + col] + a2 * b[ROW_2_OFF + col]
            }
        }
        val tx = a[TX_IDX]
        val ty = a[TY_IDX]
        val tz = a[TZ_IDX]
        r[TX_IDX] = tx * b[0] + ty * b[ROW_1_OFF] + tz * b[ROW_2_OFF] + b[TX_IDX]
        r[TY_IDX] = tx * b[1] + ty * b[ROW_1_OFF + 1] + tz * b[ROW_2_OFF + 1] + b[TY_IDX]
        r[TZ_IDX] = tx * b[2] + ty * b[ROW_1_OFF + 2] + tz * b[ROW_2_OFF + 2] + b[TZ_IDX]
        return r
    }

    private fun buildTransformedMesh(
        name: String,
        srcVerts: FloatArray,
        srcTris: IntArray,
        m: FloatArray,
        unitScale: Float,
    ): Parsed3mfMesh? {
        val vertCount = srcVerts.size / TRI_STRIDE
        if (vertCount == 0 || srcTris.size < TRI_STRIDE) return null
        val pos = transformPositionsToYUp(srcVerts, vertCount, m, unitScale)
        val tris = filterValidTriangles(srcTris, vertCount)
        if (tris.isEmpty()) return null
        return Parsed3mfMesh(name, pos, computeSmoothNormals(pos, tris), tris)
    }

    private fun transformPositionsToYUp(srcVerts: FloatArray, vertCount: Int, m: FloatArray, unitScale: Float): FloatArray {
        val pos = FloatArray(srcVerts.size)
        for (v in 0 until vertCount) {
            val b = v * TRI_STRIDE
            val x = srcVerts[b]
            val y = srcVerts[b + 1]
            val z = srcVerts[b + 2]
            val wx = (x * m[0] + y * m[ROW_1_OFF] + z * m[ROW_2_OFF] + m[TX_IDX]) * unitScale
            val wy = (x * m[1] + y * m[ROW_1_OFF + 1] + z * m[ROW_2_OFF + 1] + m[TY_IDX]) * unitScale
            val wz = (x * m[2] + y * m[ROW_1_OFF + 2] + z * m[ROW_2_OFF + 2] + m[TZ_IDX]) * unitScale
            // Convert 3MF Z-up right-handed to ditto3D Y-up right-handed: (x, z, -y).
            pos[b] = wx
            pos[b + 1] = wz
            pos[b + 2] = -wy
        }
        return pos
    }

    private fun filterValidTriangles(srcTris: IntArray, vertCount: Int): IntArray {
        val validTris = IntArray(srcTris.size)
        var outTris = 0
        for (t in 0 until srcTris.size / TRI_STRIDE) {
            val b = t * TRI_STRIDE
            val i0 = srcTris[b]
            val i1 = srcTris[b + 1]
            val i2 = srcTris[b + 2]
            if (isValidTriangle(i0, i1, i2, vertCount)) {
                val ob = outTris * TRI_STRIDE
                validTris[ob] = i0
                validTris[ob + 1] = i1
                validTris[ob + 2] = i2
                outTris++
            }
        }
        return if (outTris * TRI_STRIDE == validTris.size) validTris else validTris.copyOf(outTris * TRI_STRIDE)
    }

    private fun isValidTriangle(i0: Int, i1: Int, i2: Int, vertCount: Int): Boolean {
        val inBounds = i0 in 0 until vertCount && i1 in 0 until vertCount && i2 in 0 until vertCount
        return inBounds && i0 != i1 && i1 != i2 && i2 != i0
    }

    private fun computeSmoothNormals(pos: FloatArray, tris: IntArray): FloatArray {
        val nrm = FloatArray(pos.size)
        for (t in 0 until tris.size / TRI_STRIDE) {
            val b = t * TRI_STRIDE
            val a = tris[b] * TRI_STRIDE
            val c = tris[b + 1] * TRI_STRIDE
            val d = tris[b + 2] * TRI_STRIDE
            val e1x = pos[c] - pos[a]
            val e1y = pos[c + 1] - pos[a + 1]
            val e1z = pos[c + 2] - pos[a + 2]
            val e2x = pos[d] - pos[a]
            val e2y = pos[d + 1] - pos[a + 1]
            val e2z = pos[d + 2] - pos[a + 2]
            val nx = e1y * e2z - e1z * e2y
            val ny = e1z * e2x - e1x * e2z
            val nz = e1x * e2y - e1y * e2x
            for (v in intArrayOf(a, c, d)) {
                nrm[v] += nx
                nrm[v + 1] += ny
                nrm[v + 2] += nz
            }
        }
        for (v in 0 until pos.size / TRI_STRIDE) {
            val b = v * TRI_STRIDE
            val lenSq = nrm[b] * nrm[b] + nrm[b + 1] * nrm[b + 1] + nrm[b + 2] * nrm[b + 2]
            if (lenSq > NORMAL_EPS) {
                val inv = 1f / sqrt(lenSq)
                nrm[b] *= inv
                nrm[b + 1] *= inv
                nrm[b + 2] *= inv
            } else {
                nrm[b + 1] = 1f
            }
        }
        return nrm
    }

    private fun unitToMeters(unit: String): Float = when (unit.trim().lowercase()) {
        "micron" -> MICRON_SCALE
        "centimeter" -> CM_SCALE
        "meter" -> 1f
        "inch" -> INCH_SCALE
        "foot" -> FOOT_SCALE
        else -> MM_SCALE
    }
}

fun Ditto3dDocumentActions.importMeshFile() {
    val picked = Ditto3dHostHooks.onPickImportFile?.invoke() ?: return
    doc.context.scope.launch {
        runCatching {
            val bytes = doc.context.files.read(picked)
            doc.loadBytesSync(picked.extension, picked.nameWithoutExtension, bytes, sourcePath = Path.of(picked.text))
            doc.announce("Imported ${picked.name}")
        }.onFailure { err ->
            doc.liveHeadsUp = ""
            doc.announce("Import failed: ${err.message ?: picked.name}")
        }
    }
}

internal fun importBytesOnKernel(
    actor: JvmSceneActor,
    scene: DittoScene,
    ext: String,
    name: String,
    bytes: ByteArray,
): List<Pair<SceneObjectInfo, List<String>>> = when (ext) {
    "d3d" -> scene.interchange.importD3d(bytes).meshIds.mapIndexed { idx, id ->
        val summary = actor.summarizeSync(scene, id)
        val meshName = scene.surface.meshName(id).ifBlank { "$name ${idx + 1}" }
        sceneObjectFromSummary(id, meshName, summary) to summary.materialNames
    }
    "3mf" -> {
        val parsed = ThreeMfImporter.parse(name, bytes)
        check(parsed.isNotEmpty()) { "Failed to import .3mf file: $name (no mesh geometry found)" }
        parsed.mapIndexed { idx, mesh ->
            val faceIds = IntArray(mesh.triIndices.size / 3) { it }
            val id = scene.primitives.ingestCadTessellation(
                bodyId = (idx + 1).toLong(),
                positionsXyz = mesh.positionsXyz,
                normalsXyz = mesh.normalsXyz,
                triIndices = mesh.triIndices,
                triCadFaceIds = faceIds,
            )
            val summary = actor.summarizeSync(scene, id)
            sceneObjectFromSummary(id, mesh.name, summary) to summary.materialNames
        }
    }
    else -> {
        val id = scene.interchange.importBytes(ext, bytes)
        check(id > 0L) { "Failed to import .$ext file: $name (${scene.surface.lastError()})" }
        val summary = actor.summarizeSync(scene, id)
        listOf(sceneObjectFromSummary(id, name, summary) to summary.materialNames)
    }
}

private fun sceneObjectFromSummary(id: Long, name: String, summary: MeshSummary): SceneObjectInfo = SceneObjectInfo(
    id = id,
    name = name,
    location = summary.bounds.center,
    vertexCount = summary.vertexCount,
    triangleCount = summary.triangleCount,
    edgeCount = summary.edgeCount,
    bounds = summary.bounds,
)
