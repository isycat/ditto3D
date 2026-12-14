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

internal class Parsed3mfMesh(
    val name: String,
    val positionsXyz: FloatArray,
    val triIndices: IntArray,
    val vertexColorsRgba: FloatArray? = null,
)

private class Raw3mfObject(
    val id: String,
    val name: String,
    val vertices: FloatArray?,
    val triangles: IntArray?,
    val triColorsPacked: IntArray?,
    val components: List<Raw3mfComponent>,
)

private class Raw3mfComponent(val objectId: String, val targetPath: String?, val transform: FloatArray)

private class Raw3mfModel(
    val path: String,
    val unitScale: Float,
    val objects: Map<String, Raw3mfObject>,
    val buildItems: List<Raw3mfComponent>,
)

private class Emit3mfContext(val models: Map<String, Raw3mfModel>, val palette: ThreeMfPaletteData, val out: MutableList<Parsed3mfMesh>)

private class Emit3mfFrame(
    val currentModelPath: String,
    val parentTransform: FloatArray,
    val depth: Int,
    val fallbackName: String,
    val inheritedExtruder: Int,
)

private const val BUF_INIT_CAP = 1024
private const val VEC3_STEP = 3
private const val RGBA_STRIDE = 4
private const val UNCOLORED_PACKED = -1
private const val SHIFT_R = 16
private const val SHIFT_G = 8
private const val BYTE_MASK = 0xFF
private const val BYTE_MAX_F = 255f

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

    fun add1(v: Int) {
        if (size + 1 > data.size) data = data.copyOf(data.size * 2)
        data[size++] = v
    }

    fun add3(a: Int, b: Int, c: Int) {
        if (size + VEC3_STEP > data.size) data = data.copyOf(data.size * 2)
        data[size++] = a
        data[size++] = b
        data[size++] = c
    }

    fun toArray(): IntArray = if (size == data.size) data else data.copyOf(size)
}

private class ModelParseState(val palette: ThreeMfPaletteData) {
    var unitScale: Float = MM_SCALE
    var inBuild: Boolean = false
    var currentObjId: String? = null
    var currentObjName: String = ""
    var currentObjPid: String? = null
    var currentObjPindex: Int = 0
    var currentObjExtruder: Int = 1
    var curVerts: FloatBuf? = null
    var curTris: IntBuf? = null
    var curTriColors: IntBuf? = null
    var curHasAnyColor: Boolean = false
    var curComps: ArrayList<Raw3mfComponent>? = null
    var curColorGroupId: String? = null
    var curColorGroupList: ArrayList<Int>? = null
    val colorGroups = LinkedHashMap<String, List<Int>>()
    val objects = LinkedHashMap<String, Raw3mfObject>()
    val buildItems = ArrayList<Raw3mfComponent>()

    companion object {
        const val MM_SCALE = 0.001f
    }
}

/**
 * Streaming Central-Directory 3MF archive importer supporting core 3MF + Production Extension
 * (`p:path` sub-models), Bambu Studio / OrcaSlicer / PrusaSlicer `paint_color` MMU color painting,
 * and standard `<m:colorgroup>` / `<basematerials>` colors. Uses [ZipFile] and StAX
 * [XMLStreamReader] so multi-hundred-megabyte `.model` meshes stream with zero DOM allocation.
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
    private const val ALPHA_OFFSET = 3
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
        val palette = ThreeMfColorDecoder.readMetadata(zip)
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
                models[normPath] = parseModelStream(normPath, BufferedInputStream(raw, STREAM_BUF_BYTES), palette)
            }
        }
        val rootModel = models[rootPath] ?: return emptyList()
        val results = ArrayList<Parsed3mfMesh>()
        val ctx = Emit3mfContext(models, palette, results)
        if (rootModel.buildItems.isNotEmpty()) {
            val multiItems = rootModel.buildItems.size > 1
            rootModel.buildItems.forEachIndexed { idx, item ->
                val itemLabel = palette.objectNamesById[item.objectId]
                    ?: if (multiItems) "$fallbackName ${idx + 1}" else fallbackName
                val baseExt = palette.defaultExtruderByObjId[item.objectId] ?: 1
                emitComponent(ctx, item, Emit3mfFrame(rootPath, IDENTITY, depth = 0, fallbackName = itemLabel, inheritedExtruder = baseExt))
            }
        } else {
            emitFallbackObjects(rootModel, palette, fallbackName, results)
        }
        return results
    }

    private fun emitFallbackObjects(
        rootModel: Raw3mfModel,
        palette: ThreeMfPaletteData,
        fallbackName: String,
        out: MutableList<Parsed3mfMesh>,
    ) {
        rootModel.objects.values.forEachIndexed { idx, obj ->
            val verts = obj.vertices
            val tris = obj.triangles
            if (verts != null && tris != null) {
                val label = obj.name.ifBlank {
                    palette.objectNamesById[obj.id]
                        ?: if (rootModel.objects.size == 1) fallbackName else "$fallbackName ${idx + 1}"
                }
                buildTransformedMesh(label, obj, IDENTITY, rootModel.unitScale)?.let(out::add)
            }
        }
    }

    private fun normalizeZipPath(path: String): String = path.replace('\\', '/').trimStart('/').lowercase()

    private fun findPrimaryModelPath(keys: Set<String>): String? = keys.firstOrNull { it == "3d/3dmodel.model" }
        ?: keys.firstOrNull { it.endsWith("/3dmodel.model") }
        ?: keys.firstOrNull()

    private fun parseModelStream(path: String, stream: InputStream, palette: ThreeMfPaletteData): Raw3mfModel {
        val factory = XMLInputFactory.newInstance().apply {
            runCatching { setProperty(XMLInputFactory.SUPPORT_DTD, false) }
            runCatching { setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, false) }
            runCatching { setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, true) }
        }
        val reader = factory.createXMLStreamReader(stream)
        val state = ModelParseState(palette)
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
            "vertex" -> parseVertex(r, s)
            "triangle" -> parseTriangle(r, s)
            "model" -> attrValue(r, "unit")?.let { s.unitScale = unitToMeters(it) }
            "colorgroup", "basematerials" -> beginColorGroup(r, s)
            "color" -> appendColorEntry(r, s, "color")
            "base" -> appendColorEntry(r, s, "displaycolor")
            "object" -> beginObject(r, s)
            "mesh" -> {
                s.curVerts = FloatBuf()
                s.curTris = IntBuf()
                s.curTriColors = IntBuf()
                s.curHasAnyColor = false
            }
            "component" -> parseComponentRef(r)?.let { s.curComps?.add(it) }
            "build" -> s.inBuild = true
            "item" -> if (s.inBuild) parseComponentRef(r)?.let(s.buildItems::add)
        }
    }

    private fun parseVertex(r: XMLStreamReader, s: ModelParseState) {
        val x = attrValue(r, "x")?.toFloatOrNull() ?: 0f
        val y = attrValue(r, "y")?.toFloatOrNull() ?: 0f
        val z = attrValue(r, "z")?.toFloatOrNull() ?: 0f
        s.curVerts?.add3(x, y, z)
    }

    private fun parseTriangle(r: XMLStreamReader, s: ModelParseState) {
        val v1 = attrValue(r, "v1")?.toIntOrNull()
        val v2 = attrValue(r, "v2")?.toIntOrNull()
        val v3 = attrValue(r, "v3")?.toIntOrNull()
        if (v1 == null || v2 == null || v3 == null) return
        s.curTris?.add3(v1, v2, v3)
        val packed = resolveTrianglePackedColor(r, s)
        if (packed != UNCOLORED_PACKED) s.curHasAnyColor = true
        s.curTriColors?.add1(packed)
    }

    private fun resolveTrianglePackedColor(r: XMLStreamReader, s: ModelParseState): Int {
        val paintHex = attrValue(r, "paint_color")
        if (!paintHex.isNullOrBlank() && s.palette.filamentColorsRgb.isNotEmpty()) {
            val ext = ThreeMfColorDecoder.decodePaintColorExtruder(paintHex, s.currentObjExtruder)
            val rgb = s.palette.filamentColor(ext) ?: s.palette.filamentColor(s.currentObjExtruder)
            if (rgb != null) return packRgb(rgb)
        }
        val pid = attrValue(r, "pid") ?: s.currentObjPid
        val group = pid?.let { s.colorGroups[it] }
        if (group != null && group.isNotEmpty()) {
            val p1 = attrValue(r, "p1")?.toIntOrNull() ?: s.currentObjPindex
            if (p1 in group.indices) return group[p1]
        }
        return if (s.palette.filamentColorsRgb.isNotEmpty()) {
            s.palette.filamentColor(s.currentObjExtruder)?.let(::packRgb) ?: UNCOLORED_PACKED
        } else {
            UNCOLORED_PACKED
        }
    }

    private fun beginColorGroup(r: XMLStreamReader, s: ModelParseState) {
        val id = attrValue(r, "id")?.trim().orEmpty()
        if (id.isEmpty()) return
        s.curColorGroupId = id
        s.curColorGroupList = ArrayList()
    }

    private fun appendColorEntry(r: XMLStreamReader, s: ModelParseState, attrName: String) {
        val list = s.curColorGroupList ?: return
        val rgb = attrValue(r, attrName)?.let(ThreeMfColorDecoder::parseHexRgb)
        list.add(if (rgb != null) packRgb(rgb) else UNCOLORED_PACKED)
    }

    private fun beginObject(r: XMLStreamReader, s: ModelParseState) {
        val id = attrValue(r, "id")?.trim().orEmpty()
        if (id.isEmpty()) return
        s.currentObjId = id
        s.currentObjName = attrValue(r, "name")?.trim().orEmpty()
        s.currentObjPid = attrValue(r, "pid")?.trim()?.takeIf { it.isNotEmpty() }
        s.currentObjPindex = attrValue(r, "pindex")?.toIntOrNull() ?: 0
        s.currentObjExtruder = s.palette.defaultExtruderByObjId[id] ?: 1
        s.curVerts = null
        s.curTris = null
        s.curTriColors = null
        s.curHasAnyColor = false
        s.curComps = ArrayList()
    }

    private fun handleEndElement(localName: String, s: ModelParseState) {
        when (localName) {
            "build" -> s.inBuild = false
            "colorgroup", "basematerials" -> {
                val id = s.curColorGroupId
                val list = s.curColorGroupList
                if (id != null && list != null) s.colorGroups[id] = list
                s.curColorGroupId = null
                s.curColorGroupList = null
            }
            "object" -> finishObject(s)
        }
    }

    private fun finishObject(s: ModelParseState) {
        val id = s.currentObjId ?: return
        s.objects[id] = Raw3mfObject(
            id = id,
            name = s.currentObjName,
            vertices = s.curVerts?.toArray(),
            triangles = s.curTris?.toArray(),
            triColorsPacked = if (s.curHasAnyColor) s.curTriColors?.toArray() else null,
            components = s.curComps.orEmpty(),
        )
        s.currentObjId = null
        s.curVerts = null
        s.curTris = null
        s.curTriColors = null
        s.curHasAnyColor = false
        s.curComps = null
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
        val name = obj.name.ifBlank { ctx.palette.objectNamesById[obj.id] ?: frame.fallbackName }
        val nextExt = ctx.palette.defaultExtruderByObjId[obj.id] ?: frame.inheritedExtruder
        if (obj.vertices != null && obj.triangles != null && obj.triangles.isNotEmpty()) {
            buildTransformedMesh(name, obj, combined, model.unitScale)?.let(ctx.out::add)
        }
        val multiChildren = obj.components.size > 1
        obj.components.forEachIndexed { idx, child ->
            val childLabel = if (multiChildren) "$name ${idx + 1}" else name
            emitComponent(ctx, child, Emit3mfFrame(targetPath, combined, frame.depth + 1, childLabel, nextExt))
        }
    }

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

    private fun buildTransformedMesh(name: String, obj: Raw3mfObject, m: FloatArray, unitScale: Float): Parsed3mfMesh? {
        val srcVerts = obj.vertices ?: return null
        val srcTris = obj.triangles ?: return null
        val vertCount = srcVerts.size / TRI_STRIDE
        if (vertCount == 0 || srcTris.size < TRI_STRIDE) return null
        val pos = transformPositionsToYUp(srcVerts, vertCount, m, unitScale)
        val tris = filterValidTriangles(srcTris, vertCount)
        if (tris.isEmpty()) return null
        val vColors = obj.triColorsPacked?.let { buildVertexColors(vertCount, srcTris, it) }
        return Parsed3mfMesh(name, pos, tris, vColors)
    }

    private fun buildVertexColors(vertCount: Int, srcTris: IntArray, triColors: IntArray): FloatArray? {
        val rgba = FloatArray(vertCount * RGBA_STRIDE)
        val counts = IntArray(vertCount)
        val triTotal = minOf(srcTris.size / TRI_STRIDE, triColors.size)
        for (t in 0 until triTotal) {
            val packed = triColors[t]
            if (packed == UNCOLORED_PACKED) continue
            val r = ((packed ushr SHIFT_R) and BYTE_MASK) / BYTE_MAX_F
            val g = ((packed ushr SHIFT_G) and BYTE_MASK) / BYTE_MAX_F
            val b = (packed and BYTE_MASK) / BYTE_MAX_F
            val base = t * TRI_STRIDE
            for (k in 0 until TRI_STRIDE) {
                val vi = srcTris[base + k]
                if (vi in 0 until vertCount) {
                    val o = vi * RGBA_STRIDE
                    rgba[o] += r
                    rgba[o + 1] += g
                    rgba[o + 2] += b
                    counts[vi]++
                }
            }
        }
        var colored = 0
        for (v in 0 until vertCount) {
            val c = counts[v]
            val o = v * RGBA_STRIDE
            if (c > 0) {
                val inv = 1f / c.toFloat()
                rgba[o] *= inv
                rgba[o + 1] *= inv
                rgba[o + 2] *= inv
                rgba[o + ALPHA_OFFSET] = 1f
                colored++
            } else {
                rgba[o] = 1f
                rgba[o + 1] = 1f
                rgba[o + 2] = 1f
                rgba[o + ALPHA_OFFSET] = 1f
            }
        }
        return if (colored > 0) rgba else null
    }

    private fun packRgb(rgb: FloatArray): Int {
        val r = (rgb[0].coerceIn(0f, 1f) * BYTE_MAX_F).toInt()
        val g = (rgb[1].coerceIn(0f, 1f) * BYTE_MAX_F).toInt()
        val b = (rgb[2].coerceIn(0f, 1f) * BYTE_MAX_F).toInt()
        return (r shl SHIFT_R) or (g shl SHIFT_G) or b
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
            mesh.vertexColorsRgba?.let { scene.primitives.setVertexColors(id, it) }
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
