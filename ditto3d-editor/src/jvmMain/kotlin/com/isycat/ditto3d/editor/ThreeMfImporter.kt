package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.JvmSceneActor
import com.isycat.ditto3d.core.MeshSummary
import com.isycat.ditto3d.core.SceneObjectInfo
import com.isycat.ditto3d.kernel.DittoScene
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamReader

internal class Parsed3mfMesh(val name: String, val positionsXyz: FloatArray, val triIndices: IntArray)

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

private const val BUF_INIT_CAP = 1024
private const val VEC3_STEP = 3

private class FloatBuf(initialCapacity: Int = BUF_INIT_CAP) {
    private var data = FloatArray(initialCapacity)
    var size: Int = 0
        private set

    fun add3(a: Float, b: Float, c: Float) {
        if (size + VEC3_STEP > data.size) data = data.copyOf(data.size * 2)
        data[size++] = a
        data[size++] = b
        data[size++] = c
    }

    fun toArray(): FloatArray = if (size == data.size) data else data.copyOf(size)
}

private class IntBuf(initialCapacity: Int = BUF_INIT_CAP) {
    private var data = IntArray(initialCapacity)
    var size: Int = 0
        private set

    fun add3(a: Int, b: Int, c: Int) {
        if (size + VEC3_STEP > data.size) data = data.copyOf(data.size * 2)
        data[size++] = a
        data[size++] = b
        data[size++] = c
    }

    fun toArray(): IntArray = if (size == data.size) data else data.copyOf(size)
}

private class ModelParseState {
    var unitScale: Float = MM_SCALE
    var inBuild: Boolean = false
    var currentObjId: String? = null
    var currentObjName: String = ""
    var curVerts: FloatBuf? = null
    var curTris: IntBuf? = null
    var curComps: ArrayList<Raw3mfComponent>? = null
    val objects = LinkedHashMap<String, Raw3mfObject>()
    val buildItems = ArrayList<Raw3mfComponent>()

    companion object {
        const val MM_SCALE = 0.001f
    }
}

/**
 * Streaming Central-Directory 3MF archive importer supporting core 3MF + Production Extension
 * (`p:path` sub-models from Bambu Studio, PrusaSlicer, OrcaSlicer, Fusion 360, SolidWorks, and
 * Microsoft 3D Builder). Uses [ZipFile] (avoiding `ZipInputStream`'s failure on STORED entries
 * with EXT data descriptors) and StAX [XMLStreamReader] so multi-hundred-megabyte `.model` XML
 * meshes stream with zero DOM tree allocation.
 */
internal object ThreeMfImporter {
    private const val MODEL_SUFFIX = ".model"
    private const val STREAM_BUF_BYTES = 65_536
    private const val MATRIX_LEN = 12
    private const val ROW_COUNT = 3
    private const val COL_COUNT = 3
    private const val ROW_1_OFF = 3
    private const val ROW_2_OFF = 6
    private const val TX_IDX = 9
    private const val TY_IDX = 10
    private const val TZ_IDX = 11
    private const val TRI_STRIDE = 3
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

    fun parseFile(fallbackName: String, path: Path): List<Parsed3mfMesh> = ZipFile(path.toFile()).use { zip -> parseZip(fallbackName, zip) }

    fun parse(fallbackName: String, bytes: ByteArray): List<Parsed3mfMesh> {
        val tmp = Files.createTempFile("ditto3d-3mf-", ".3mf")
        return try {
            Files.write(tmp, bytes)
            ZipFile(tmp.toFile()).use { zip -> parseZip(fallbackName, zip) }
        } finally {
            runCatching { Files.deleteIfExists(tmp) }
        }
    }

    private fun parseZip(fallbackName: String, zip: ZipFile): List<Parsed3mfMesh> {
        val modelEntries = LinkedHashMap<String, ZipEntry>()
        val entries = zip.entries()
        while (entries.hasMoreElements()) {
            val entry = entries.nextElement()
            if (!entry.isDirectory && entry.name.lowercase().endsWith(MODEL_SUFFIX)) {
                modelEntries[normalizeZipPath(entry.name)] = entry
            }
        }
        val rootPath = findPrimaryModelPath(modelEntries.keys) ?: return emptyList()
        val models = LinkedHashMap<String, Raw3mfModel>()
        for ((normPath, entry) in modelEntries) {
            zip.getInputStream(entry).use { raw ->
                models[normPath] = parseModelStream(normPath, BufferedInputStream(raw, STREAM_BUF_BYTES))
            }
        }
        val rootModel = models[rootPath] ?: return emptyList()
        val results = ArrayList<Parsed3mfMesh>()
        val ctx = Emit3mfContext(models, results)
        if (rootModel.buildItems.isNotEmpty()) {
            val multiItems = rootModel.buildItems.size > 1
            rootModel.buildItems.forEachIndexed { idx, item ->
                val itemLabel = if (multiItems) "$fallbackName ${idx + 1}" else fallbackName
                emitComponent(ctx, item, Emit3mfFrame(rootPath, IDENTITY, depth = 0, fallbackName = itemLabel))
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

    private fun normalizeZipPath(path: String): String = path.replace('\\', '/').trimStart('/').lowercase()

    private fun findPrimaryModelPath(keys: Set<String>): String? = keys.firstOrNull { it == "3d/3dmodel.model" }
        ?: keys.firstOrNull { it.endsWith("/3dmodel.model") }
        ?: keys.firstOrNull()

    private fun parseModelStream(path: String, stream: InputStream): Raw3mfModel {
        val factory = XMLInputFactory.newInstance().apply {
            runCatching { setProperty(XMLInputFactory.SUPPORT_DTD, false) }
            runCatching { setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false) }
            runCatching { setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true) }
        }
        val reader = factory.createXMLStreamReader(stream)
        val state = ModelParseState()
        try {
            while (reader.hasNext()) {
                when (reader.next()) {
                    XMLStreamConstants.START_ELEMENT -> handleStartElement(reader, state)
                    XMLStreamConstants.END_ELEMENT -> handleEndElement(reader.localName, state)
                }
            }
        } finally {
            runCatching { reader.close() }
        }
        return Raw3mfModel(path, state.unitScale, state.objects, state.buildItems)
    }

    private fun handleStartElement(r: XMLStreamReader, s: ModelParseState) {
        when (r.localName) {
            "vertex" -> {
                val x = attrValue(r, "x")?.toFloatOrNull() ?: 0f
                val y = attrValue(r, "y")?.toFloatOrNull() ?: 0f
                val z = attrValue(r, "z")?.toFloatOrNull() ?: 0f
                s.curVerts?.add3(x, y, z)
            }
            "triangle" -> {
                val v1 = attrValue(r, "v1")?.toIntOrNull()
                val v2 = attrValue(r, "v2")?.toIntOrNull()
                val v3 = attrValue(r, "v3")?.toIntOrNull()
                if (v1 != null && v2 != null && v3 != null) s.curTris?.add3(v1, v2, v3)
            }
            "model" -> attrValue(r, "unit")?.let { s.unitScale = unitToMeters(it) }
            "object" -> beginObject(r, s)
            "mesh" -> {
                s.curVerts = FloatBuf()
                s.curTris = IntBuf()
            }
            "component" -> parseComponentRef(r)?.let { s.curComps?.add(it) }
            "build" -> s.inBuild = true
            "item" -> if (s.inBuild) parseComponentRef(r)?.let(s.buildItems::add)
        }
    }

    private fun beginObject(r: XMLStreamReader, s: ModelParseState) {
        val id = attrValue(r, "id")?.trim().orEmpty()
        if (id.isEmpty()) return
        s.currentObjId = id
        s.currentObjName = attrValue(r, "name")?.trim().orEmpty()
        s.curVerts = null
        s.curTris = null
        s.curComps = ArrayList()
    }

    private fun handleEndElement(localName: String, s: ModelParseState) {
        when (localName) {
            "build" -> s.inBuild = false
            "object" -> {
                val id = s.currentObjId ?: return
                s.objects[id] = Raw3mfObject(
                    id = id,
                    name = s.currentObjName,
                    vertices = s.curVerts?.toArray(),
                    triangles = s.curTris?.toArray(),
                    components = s.curComps.orEmpty(),
                )
                s.currentObjId = null
                s.curVerts = null
                s.curTris = null
                s.curComps = null
            }
        }
    }

    private fun attrValue(r: XMLStreamReader, localName: String): String? {
        for (i in 0 until r.attributeCount) {
            if (r.getAttributeLocalName(i).equals(localName, ignoreCase = true)) {
                return r.getAttributeValue(i)
            }
        }
        return null
    }

    private fun parseComponentRef(r: XMLStreamReader): Raw3mfComponent? {
        val objectId = attrValue(r, "objectid")?.trim().orEmpty()
        if (objectId.isEmpty()) return null
        val targetPath = attrValue(r, "path")?.takeIf { it.isNotBlank() }?.let(::normalizeZipPath)
        val transform = parseTransform(attrValue(r, "transform").orEmpty())
        return Raw3mfComponent(objectId, targetPath, transform)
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
        val multiChildren = obj.components.size > 1
        obj.components.forEachIndexed { idx, child ->
            val childLabel = if (multiChildren) "$name ${idx + 1}" else name
            emitComponent(ctx, child, Emit3mfFrame(targetPath, combined, frame.depth + 1, childLabel))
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
        return Parsed3mfMesh(name, pos, tris)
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
            val srcPath = Path.of(picked.text)
            val bytes = if (picked.extension.equals("3mf", ignoreCase = true) && Files.isRegularFile(srcPath)) {
                ByteArray(0)
            } else {
                doc.context.files.read(picked)
            }
            doc.loadBytesSync(picked.extension, picked.nameWithoutExtension, bytes, sourcePath = srcPath)
            doc.announce("Imported ${picked.name}")
        }.onFailure { err ->
            doc.liveHeadsUp = ""
            doc.announce("Import failed: ${err.message ?: picked.name}")
        }
    }
}

internal class KernelImportSpec(val ext: String, val name: String, val bytes: ByteArray, val sourcePath: Path?)

internal fun importBytesOnKernel(
    actor: JvmSceneActor,
    scene: DittoScene,
    spec: KernelImportSpec,
): List<Pair<SceneObjectInfo, List<String>>> = when (spec.ext) {
    "ditto3d" -> scene.interchange.importD3d(spec.bytes).meshIds.mapIndexed { idx, id ->
        val summary = actor.summarizeSync(scene, id)
        val meshName = scene.surface.meshName(id).ifBlank { "${spec.name} ${idx + 1}" }
        sceneObjectFromSummary(id, meshName, summary) to summary.materialNames
    }
    "3mf" -> {
        val src = spec.sourcePath
        val parsed = if (src != null && Files.isRegularFile(src)) {
            ThreeMfImporter.parseFile(spec.name, src)
        } else {
            ThreeMfImporter.parse(spec.name, spec.bytes)
        }
        check(parsed.isNotEmpty()) { "Failed to import .3mf file: ${spec.name} (no mesh geometry found)" }
        parsed.mapIndexed { idx, mesh ->
            val faceIds = IntArray(mesh.triIndices.size / 3) { it }
            val id = scene.primitives.ingestCadTessellation(
                bodyId = (idx + 1).toLong(),
                positionsXyz = mesh.positionsXyz,
                normalsXyz = null,
                triIndices = mesh.triIndices,
                triCadFaceIds = faceIds,
            )
            val summary = actor.summarizeSync(scene, id)
            sceneObjectFromSummary(id, mesh.name, summary) to summary.materialNames
        }
    }
    else -> {
        val id = scene.interchange.importBytes(spec.ext, spec.bytes)
        check(id > 0L) { "Failed to import .${spec.ext} file: ${spec.name} (${scene.surface.lastError()})" }
        val summary = actor.summarizeSync(scene, id)
        listOf(sceneObjectFromSummary(id, spec.name, summary) to summary.materialNames)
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
