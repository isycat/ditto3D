package com.isycat.ditto3d.core.exchange

import nl.adaptivity.xmlutil.XmlReader

/** [triangleColors] has a 0xRRGGBB for each triangle, or a negative number where the file gives none. */
class Parsed3mfMesh(val name: String, val positionsXyz: FloatArray, val triIndices: IntArray, val triangleColors: IntArray? = null)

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
private const val COLOR_GROUP_INIT_CAP = 16
private const val VEC3_STEP = 3
private const val UNCOLORED_PACKED = -1
private const val UNSET_INDEX = -1
private const val SHIFT_R = 16
private const val SHIFT_G = 8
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

    fun fill(count: Int, value: Int) {
        if (count <= 0) return
        if (size + count > data.size) data = data.copyOf(maxOf(data.size * 2, size + count))
        data.fill(value, size, size + count)
        size += count
    }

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

private class ModelParseState(val palette: ThreeMfPaletteData, val filamentPacked: IntArray) {
    var unitScale: Float = MM_SCALE
    var inBuild: Boolean = false
    var currentObjId: String? = null
    var currentObjName: String = ""
    var currentObjPid: String? = null
    var currentObjPindex: Int = 0
    var currentObjExtruder: Int = 1
    var currentObjGroup: IntArray? = null
    var currentObjDefaultPacked: Int = UNCOLORED_PACKED
    var lastPaintHex: String? = null
    var lastPaintPacked: Int = UNCOLORED_PACKED
    val paintHexCache = HashMap<String, Int>()
    val paintCountsScratch = IntArray(ThreeMfColorDecoder.MAX_EXTRUDER_SLOTS)
    var lastAttrPid: String? = null
    var lastAttrGroup: IntArray? = null
    var curVerts: FloatBuf? = null
    var curTris: IntBuf? = null
    var curTriColors: IntBuf? = null
    var curHasAnyColor: Boolean = false
    var curComps: ArrayList<Raw3mfComponent>? = null
    var curColorGroupId: String? = null
    var curColorGroupList: IntBuf? = null
    val colorGroups = LinkedHashMap<String, IntArray>()
    val objects = LinkedHashMap<String, Raw3mfObject>()
    val buildItems = ArrayList<Raw3mfComponent>()

    fun packedFilamentColor(extruder1Based: Int): Int {
        val idx = extruder1Based - 1
        return if (idx in filamentPacked.indices) filamentPacked[idx] else UNCOLORED_PACKED
    }

    companion object {
        const val MM_SCALE = 0.001f
    }
}

/**
 * Streaming Central-Directory 3MF archive importer supporting core 3MF + Production Extension
 * (`p:path` sub-models), Bambu Studio / OrcaSlicer / PrusaSlicer `paint_color` MMU color painting,
 * and standard `<m:colorgroup>` / `<basematerials>` colors. XML events feed the mesh builder directly.
 */
object ThreeMfImporter {
    private const val MODEL_SUFFIX = ".model"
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

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val IDENTITY = floatArrayOf(
        1f, 0f, 0f,
        0f, 1f, 0f,
        0f, 0f, 1f,
        0f, 0f, 0f,
    )

    /** Entries the browser needs to expand from the selected archive. */
    fun reads(path: String): Boolean {
        val normalized = normalizeZipPath(path)
        return normalized.endsWith(MODEL_SUFFIX) || ThreeMfColorDecoder.reads(normalized)
    }

    fun parse(fallbackName: String, archive: ThreeMfArchive): List<Parsed3mfMesh> {
        val entries = archive.files.associateBy(::normalizeZipPath)
        val palette = ThreeMfColorDecoder.readMetadata(archive, entries)
        val modelEntries = entries.filterKeys { it.endsWith(MODEL_SUFFIX) }
        val rootPath = findPrimaryModelPath(modelEntries.keys) ?: return emptyList()
        val filamentPacked = IntArray(palette.filamentColorsRgb.size) { packRgb(palette.filamentColorsRgb[it]) }
        val models = modelEntries.mapValues { (path, entry) ->
            val state = ModelParseState(palette, filamentPacked)
            archive.readElements(entry, { handleStartElement(it, state) }, { handleEndElement(it, state) })
            Raw3mfModel(path, state.unitScale, state.objects, state.buildItems)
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

    private fun handleStartElement(r: XmlReader, s: ModelParseState) {
        when (r.localName) {
            "vertex" -> parseVertex(r, s)
            "triangle" -> parseTriangle(r, s)
            "model" -> r.attribute("unit")?.let { s.unitScale = unitToMeters(it) }
            "colorgroup", "basematerials" -> beginColorGroup(r, s)
            "color" -> appendColorEntry(r, s, "color")
            "base" -> appendColorEntry(r, s, "displaycolor")
            "object" -> beginObject(r, s)
            "mesh" -> {
                s.curVerts = FloatBuf()
                s.curTris = IntBuf()
                s.curTriColors = null
                s.curHasAnyColor = false
            }
            "component" -> parseComponentRef(r)?.let { s.curComps?.add(it) }
            "build" -> s.inBuild = true
            "item" -> if (s.inBuild) parseComponentRef(r)?.let(s.buildItems::add)
        }
    }

    private fun parseVertex(r: XmlReader, s: ModelParseState) {
        var x = 0f
        var y = 0f
        var z = 0f
        for (i in 0 until r.attributeCount) {
            val name = r.getAttributeLocalName(i)
            when (name) {
                "x", "X" -> x = r.getAttributeValue(i).toFloatOrNull() ?: 0f
                "y", "Y" -> y = r.getAttributeValue(i).toFloatOrNull() ?: 0f
                "z", "Z" -> z = r.getAttributeValue(i).toFloatOrNull() ?: 0f
            }
        }
        s.curVerts?.add3(x, y, z)
    }

    private fun parseIndexAttr(r: XmlReader, index: Int): Int = r.getAttributeValue(index).toIntOrNull() ?: UNSET_INDEX

    private fun parseTriangle(r: XmlReader, s: ModelParseState) {
        var v1 = UNSET_INDEX
        var v2 = UNSET_INDEX
        var v3 = UNSET_INDEX
        var paintHex: String? = null
        var pid: String? = null
        var p1 = UNSET_INDEX
        for (i in 0 until r.attributeCount) {
            when (val name = r.getAttributeLocalName(i)) {
                "v1" -> v1 = parseIndexAttr(r, i)
                "v2" -> v2 = parseIndexAttr(r, i)
                "v3" -> v3 = parseIndexAttr(r, i)
                "paint_color" -> paintHex = r.getAttributeValue(i)
                "pid" -> pid = r.getAttributeValue(i)
                "p1" -> p1 = parseIndexAttr(r, i)
                else -> when {
                    name.equals("v1", ignoreCase = true) -> v1 = parseIndexAttr(r, i)
                    name.equals("v2", ignoreCase = true) -> v2 = parseIndexAttr(r, i)
                    name.equals("v3", ignoreCase = true) -> v3 = parseIndexAttr(r, i)
                    name.equals("paint_color", ignoreCase = true) -> paintHex = r.getAttributeValue(i)
                    name.equals("pid", ignoreCase = true) -> pid = r.getAttributeValue(i)
                    name.equals("p1", ignoreCase = true) -> p1 = parseIndexAttr(r, i)
                }
            }
        }
        if (v1 < 0 || v2 < 0 || v3 < 0) return
        val tris = s.curTris ?: return
        val triIndex = tris.size / TRI_STRIDE
        tris.add3(v1, v2, v3)
        val packed = resolveTrianglePackedColor(paintHex, pid, p1, s)
        recordTriangleColor(s, triIndex, packed)
    }

    private fun recordTriangleColor(s: ModelParseState, triIndex: Int, packed: Int) {
        val colors = s.curTriColors
        if (colors != null) {
            if (packed != UNCOLORED_PACKED) s.curHasAnyColor = true
            colors.add1(packed)
            return
        }
        if (packed == UNCOLORED_PACKED) return
        val lazy = IntBuf((triIndex + 1).coerceAtLeast(BUF_INIT_CAP))
        lazy.fill(triIndex, UNCOLORED_PACKED)
        lazy.add1(packed)
        s.curTriColors = lazy
        s.curHasAnyColor = true
    }

    private fun resolveTrianglePackedColor(paintHex: String?, attrPid: String?, attrP1: Int, s: ModelParseState): Int {
        if (paintHex != null && s.filamentPacked.isNotEmpty()) {
            val packed = resolvePaintHexColor(paintHex, s)
            if (packed != UNCOLORED_PACKED) return packed
        }
        val group = resolveAttrColorGroup(attrPid, s)
        if (group != null && group.isNotEmpty()) {
            val p1 = if (attrP1 >= 0) attrP1 else s.currentObjPindex
            if (p1 in group.indices) return group[p1]
        }
        return s.currentObjDefaultPacked
    }

    private fun resolvePaintHexColor(paintHex: String, s: ModelParseState): Int {
        if (paintHex == s.lastPaintHex) return s.lastPaintPacked
        s.paintHexCache[paintHex]?.let { cached ->
            s.lastPaintHex = paintHex
            s.lastPaintPacked = cached
            return cached
        }
        if (paintHex.isBlank()) return UNCOLORED_PACKED
        val ext = ThreeMfColorDecoder.decodePaintColorExtruder(paintHex, s.currentObjExtruder, s.paintCountsScratch)
        val fil = s.packedFilamentColor(ext)
        val packed = if (fil != UNCOLORED_PACKED) fil else s.currentObjDefaultPacked
        s.paintHexCache[paintHex] = packed
        s.lastPaintHex = paintHex
        s.lastPaintPacked = packed
        return packed
    }

    private fun resolveAttrColorGroup(attrPid: String?, s: ModelParseState): IntArray? {
        if (attrPid == null) return s.currentObjGroup
        if (attrPid == s.lastAttrPid) return s.lastAttrGroup
        val group = s.colorGroups[attrPid]
        s.lastAttrPid = attrPid
        s.lastAttrGroup = group
        return group
    }

    private fun beginColorGroup(r: XmlReader, s: ModelParseState) {
        val id = r.attribute("id")?.trim().orEmpty()
        if (id.isEmpty()) return
        s.curColorGroupId = id
        s.curColorGroupList = IntBuf(COLOR_GROUP_INIT_CAP)
    }

    private fun appendColorEntry(r: XmlReader, s: ModelParseState, attrName: String) {
        val list = s.curColorGroupList ?: return
        val rgb = r.attribute(attrName)?.let(ThreeMfColorDecoder::parseHexRgb)
        list.add1(if (rgb != null) packRgb(rgb) else UNCOLORED_PACKED)
    }

    private fun beginObject(r: XmlReader, s: ModelParseState) {
        val id = r.attribute("id")?.trim().orEmpty()
        if (id.isEmpty()) return
        s.currentObjId = id
        s.currentObjName = r.attribute("name")?.trim().orEmpty()
        s.currentObjPid = r.attribute("pid")?.trim()?.takeIf { it.isNotEmpty() }
        s.currentObjPindex = r.attribute("pindex")?.toIntOrNull() ?: 0
        s.currentObjExtruder = s.palette.defaultExtruderByObjId[id] ?: 1
        s.currentObjGroup = s.currentObjPid?.let { s.colorGroups[it] }
        s.currentObjDefaultPacked = if (s.filamentPacked.isNotEmpty()) {
            s.packedFilamentColor(s.currentObjExtruder)
        } else {
            UNCOLORED_PACKED
        }
        s.lastPaintHex = null
        s.lastPaintPacked = UNCOLORED_PACKED
        s.paintHexCache.clear()
        s.lastAttrPid = null
        s.lastAttrGroup = null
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
                if (id != null && list != null) s.colorGroups[id] = list.toArray()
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

    private fun parseComponentRef(r: XmlReader): Raw3mfComponent? {
        val objectId = r.attribute("objectid")?.trim().orEmpty()
        if (objectId.isEmpty()) return null
        val targetPath = r.attribute("path")?.takeIf { it.isNotBlank() }?.let(::normalizeZipPath)
        val transform = parseTransform(r.attribute("transform").orEmpty())
        return Raw3mfComponent(objectId, targetPath, transform)
    }

    private fun parseTransform(raw: String): FloatArray {
        if (raw.isBlank()) return IDENTITY
        val parts = raw.trim().split(WHITESPACE_REGEX)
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
        if (a === IDENTITY) return b
        if (b === IDENTITY) return a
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
        val triCount = srcTris.size / TRI_STRIDE
        if (vertCount == 0 || triCount == 0) return null
        val pos = transformPositionsToYUp(srcVerts, vertCount, m, unitScale)
        val mirrored = mirrors(m)
        val (tris, colors) = if (allTrianglesValid(srcTris, triCount, vertCount)) {
            val outTris = copyAllTriangles(srcTris, triCount, mirrored)
            val srcColors = obj.triColorsPacked
            val outColors = when {
                srcColors == null -> null
                srcColors.size == triCount -> srcColors
                else -> srcColors.copyOf(triCount).takeIf { it.any { color -> color != UNCOLORED_PACKED } }
            }
            outTris to outColors
        } else {
            val filtered = filterValidTriangles(srcTris, obj.triColorsPacked, vertCount, mirrored) ?: return null
            filtered.first to filtered.second?.takeIf { it.any { color -> color != UNCOLORED_PACKED } }
        }
        return Parsed3mfMesh(name, pos, tris, colors)
    }

    private fun copyAllTriangles(srcTris: IntArray, triCount: Int, mirrored: Boolean): IntArray {
        if (!mirrored) return srcTris.copyOf(triCount * TRI_STRIDE)
        return IntArray(triCount * TRI_STRIDE).also { dst ->
            for (t in 0 until triCount) {
                val b = t * TRI_STRIDE
                dst[b] = srcTris[b]
                dst[b + 1] = srcTris[b + 2]
                dst[b + 2] = srcTris[b + 1]
            }
        }
    }

    private fun filterValidTriangles(
        srcTris: IntArray,
        srcColors: IntArray?,
        vertCount: Int,
        mirrored: Boolean,
    ): Pair<IntArray, IntArray?>? {
        val valid = validTriangles(srcTris, vertCount)
        if (valid.isEmpty()) return null
        val tris = IntArray(valid.size * TRI_STRIDE)
        // A mirrored part has its outside where the order of its corners says inside.
        val (second, third) = if (mirrored) 2 to 1 else 1 to 2
        for (out in valid.indices) {
            val t = valid[out]
            val dstBase = out * TRI_STRIDE
            val srcBase = t * TRI_STRIDE
            tris[dstBase] = srcTris[srcBase]
            tris[dstBase + 1] = srcTris[srcBase + second]
            tris[dstBase + 2] = srcTris[srcBase + third]
        }
        val colors = srcColors?.let { all -> IntArray(valid.size) { all[valid[it]] } }
        return tris to colors
    }

    private fun packRgb(rgb: FloatArray): Int {
        val r = (rgb[0].coerceIn(0f, 1f) * BYTE_MAX_F + 0.5f).toInt()
        val g = (rgb[1].coerceIn(0f, 1f) * BYTE_MAX_F + 0.5f).toInt()
        val b = (rgb[2].coerceIn(0f, 1f) * BYTE_MAX_F + 0.5f).toInt()
        return (r shl SHIFT_R) or (g shl SHIFT_G) or b
    }

    private fun transformPositionsToYUp(srcVerts: FloatArray, vertCount: Int, m: FloatArray, unitScale: Float): FloatArray {
        val pos = FloatArray(srcVerts.size)
        if (m === IDENTITY) {
            for (v in 0 until vertCount) {
                val b = v * TRI_STRIDE
                pos[b] = srcVerts[b] * unitScale
                pos[b + 1] = srcVerts[b + 2] * unitScale
                pos[b + 2] = -(srcVerts[b + 1] * unitScale)
            }
            return pos
        }
        val m00 = m[0] * unitScale
        val m01 = m[1] * unitScale
        val m02 = m[2] * unitScale
        val m10 = m[ROW_1_OFF] * unitScale
        val m11 = m[ROW_1_OFF + 1] * unitScale
        val m12 = m[ROW_1_OFF + 2] * unitScale
        val m20 = m[ROW_2_OFF] * unitScale
        val m21 = m[ROW_2_OFF + 1] * unitScale
        val m22 = m[ROW_2_OFF + 2] * unitScale
        val tx = m[TX_IDX] * unitScale
        val ty = m[TY_IDX] * unitScale
        val tz = m[TZ_IDX] * unitScale
        for (v in 0 until vertCount) {
            val b = v * TRI_STRIDE
            val x = srcVerts[b]
            val y = srcVerts[b + 1]
            val z = srcVerts[b + 2]
            pos[b] = x * m00 + y * m10 + z * m20 + tx
            pos[b + 1] = x * m02 + y * m12 + z * m22 + tz
            pos[b + 2] = -(x * m01 + y * m11 + z * m21 + ty)
        }
        return pos
    }

    private fun mirrors(m: FloatArray): Boolean {
        if (m === IDENTITY) return false
        val x = m[0] * (m[ROW_1_OFF + 1] * m[ROW_2_OFF + 2] - m[ROW_1_OFF + 2] * m[ROW_2_OFF + 1])
        val y = m[1] * (m[ROW_1_OFF + 2] * m[ROW_2_OFF] - m[ROW_1_OFF] * m[ROW_2_OFF + 2])
        val z = m[2] * (m[ROW_1_OFF] * m[ROW_2_OFF + 1] - m[ROW_1_OFF + 1] * m[ROW_2_OFF])
        return x + y + z < 0f
    }

    private fun allTrianglesValid(srcTris: IntArray, triCount: Int, vertCount: Int): Boolean {
        for (t in 0 until triCount) {
            val b = t * TRI_STRIDE
            if (!isValidTriangle(srcTris[b], srcTris[b + 1], srcTris[b + 2], vertCount)) return false
        }
        return true
    }

    /** The places of the triangles that have three different corners, all of them in the mesh. */
    private fun validTriangles(srcTris: IntArray, vertCount: Int): IntArray {
        val valid = IntArray(srcTris.size / TRI_STRIDE)
        var count = 0
        for (t in valid.indices) {
            val b = t * TRI_STRIDE
            if (isValidTriangle(srcTris[b], srcTris[b + 1], srcTris[b + 2], vertCount)) valid[count++] = t
        }
        return if (count == valid.size) valid else valid.copyOf(count)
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
