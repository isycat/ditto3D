package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.FillLayerConfig
import com.isycat.ditto3d.core.PaintAlphaPreset
import com.isycat.ditto3d.core.PbrExportPreset
import com.isycat.ditto3d.core.SmartMaterialPreset
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.addAoMask
import com.isycat.ditto3d.kernel.addCurvatureMask
import com.isycat.ditto3d.kernel.addNoiseMask
import com.isycat.ditto3d.kernel.addPositionMask
import com.isycat.ditto3d.kernel.addWorldNormalMask
import com.isycat.ditto3d.kernel.exportChannelPng
import com.isycat.ditto3d.kernel.exportExr
import com.isycat.ditto3d.kernel.exportPackedPresetPng
import com.isycat.ditto3d.kernel.exportUdimTilePng
import com.isycat.ditto3d.kernel.renameLayer
import com.isycat.ditto3d.kernel.setAnchorName
import com.isycat.ditto3d.kernel.setBrushAlpha
import kotlinx.coroutines.launch
import java.nio.file.Files
import java.nio.file.Path
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

private const val PAINT_ALPHA_SIZE = 64
private const val DEG_TO_RAD = (PI / 180.0).toFloat()
private const val HALF_F = 0.5f
private const val HASH_A = 12.9898f
private const val HASH_B = 78.233f
private const val HASH_C = 43758.547f
private const val HARD_INNER = 0.85f
private const val HARD_FEATHER = 0.15f
private const val SQUARE_HALF = 0.78f
private const val SQUARE_FEATHER = 0.08f
private const val WEAVE_FREQ = 5.0f
private const val BOLT_RADIUS = 0.76f
private const val BOLT_HEX_FREQ = 6.0f
private const val SCRATCH_FREQ = 11.0f
private const val GRUNGE_LOW_FREQ = 5.0f
private const val GRUNGE_HIGH_FREQ = 13.0f
private const val GRUNGE_BIAS = 0.22f
private const val GRUNGE_GAIN = 1.6f
private const val SPLATTER_FREQ = 9.0f
private const val SPLATTER_CORE_RADIUS = 0.55f
private const val SPLATTER_CORE_GAIN = 3.5f
private const val SPLATTER_DOT_LIMIT = 0.96f
private const val SPLATTER_DOT_THRESHOLD = 0.72f
private const val SCRATCH_WAVE_FREQ = 4.0f
private const val SCRATCH_GAIN = 2.2f
private const val SCRATCH_THRESHOLD = 0.86f
private const val BOLT_HOLE_RADIUS = 0.34f
private const val BOLT_HOLE_DEPTH = 0.25f

internal object Ditto3dSubstanceParity {
    fun applyPaintAlpha(doc: Ditto3dDocument, preset: PaintAlphaPreset, angleDeg: Float = doc.state.paintBrush.angleDeg) {
        doc.paint.updateBrush { it.copy(alphaPreset = preset, customAlphaName = null, angleDeg = angleDeg) }
        val meshId = doc.state.activeObjectId ?: return
        val data = generatePaintAlpha(preset)
        val angleRad = angleDeg * DEG_TO_RAD
        doc.context.scope.launch {
            doc.actor.runOnKernel { scene ->
                val stack = doc.paint.ensureStackSync(scene, meshId)
                stack.setBrushAlpha(
                    width = if (data != null) PAINT_ALPHA_SIZE else 0,
                    height = if (data != null) PAINT_ALPHA_SIZE else 0,
                    data = data,
                    angleRad = angleRad,
                )
            }
        }
    }

    fun renameLayer(doc: Ditto3dDocument, layerId: Int, nextName: String) {
        val clean = nextName.trim()
        if (clean.isEmpty()) return
        doc.materialLayers = doc.materialLayers.map { if (it.id == layerId) it.copy(name = clean) else it }
        doc.paint.mutateActiveStack("") { stack -> stack.renameLayer(layerId, clean) }
    }

    fun addWorldNormalMask(doc: Ditto3dDocument, layerId: Int) {
        doc.paint.mutateActiveStack("Top-Down Mask") { stack ->
            val id = doc.state.activeObjectId ?: return@mutateActiveStack
            stack.bakeMeshMaps(id)
            stack.addWorldNormalMask(layerId, dx = 0f, dy = 1f, dz = 0f, balance = 0.55f, contrast = 0.65f)
        }
    }

    fun addPositionMask(doc: Ditto3dDocument, layerId: Int) {
        doc.paint.mutateActiveStack("Ground-Up Mask") { stack ->
            val id = doc.state.activeObjectId ?: return@mutateActiveStack
            stack.bakeMeshMaps(id)
            stack.addPositionMask(layerId, axis = 1, minVal = 0f, maxVal = 0.55f, invert = true)
        }
    }

    fun tagAnchorPoint(doc: Ditto3dDocument, layerId: Int, anchorName: String) {
        doc.paint.mutateActiveStack("Anchor: $anchorName") { stack ->
            stack.setAnchorName(layerId, anchorName)
        }
    }

    /**
     * Applies a real multi-layer Substance Smart Material to the active mesh:
     * bakes mesh maps (AO, Curvature, World Normal, Position) and builds stacked Fill layers with
     * procedural Smart Masks that stay 100% editable in the Layers stack.
     */
    fun applySmartMaterial(doc: Ditto3dDocument, preset: SmartMaterialPreset) {
        val meshId = doc.state.activeObjectId ?: return
        doc.paint.mutateActiveStack(preset.label) { stack ->
            stack.bakeMeshMaps(meshId)
            buildSmartMaterialLayers(SmartMatTarget(doc, meshId, stack), preset)
        }
    }

    fun exportWithPreset(doc: Ditto3dDocument, preset: PbrExportPreset) {
        when (preset) {
            PbrExportPreset.StandardPbr -> exportStandardOrUdimPbr(doc)
            PbrExportPreset.StandardWebp -> exportStandardWebpPbr(doc)
            PbrExportPreset.OpenExr16 -> Ditto3dRound2Actions.exportPbrExr(doc)
            PbrExportPreset.UnrealOrm,
            PbrExportPreset.UnityMaskMap,
            PbrExportPreset.GltfMetallicRoughness,
            -> exportEnginePackedMaps(doc, preset)
        }
    }

    private fun exportStandardWebpPbr(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val baseName = (doc.state.activeObject()?.name ?: "mesh").replace(Regex("[^A-Za-z0-9_-]"), "_")
        val exportDir = Path.of(System.getProperty("user.home"), "ditto3D-exports", baseName)
        doc.context.scope.launch {
            val count = doc.actor.runOnKernel { scene ->
                val stack = doc.paint.ensureStackSync(scene, meshId)
                stack.evaluateDirty()
                val packed = doc.paint.packStackTextures(meshId, stack)
                Files.createDirectories(exportDir)
                val maps = listOfNotNull(
                    packed.baseColor?.let { "BaseColor" to it },
                    packed.aorm?.let { "AORM" to it },
                    packed.normal?.let { "Normal" to it },
                    packed.emissive?.let { "Emissive" to it },
                )
                var written = 0
                for ((suffix, tex) in maps) {
                    val webp = Ditto3dImageCodec.encodeTextureToWebp(tex)
                    if (webp != null && webp.isNotEmpty()) {
                        Files.write(exportDir.resolve("${baseName}_$suffix.webp"), webp)
                        written++
                    }
                }
                written
            }
            if (count > 0) doc.announce("Exported WebP PBR ($count maps)")
        }
    }

    private fun exportStandardOrUdimPbr(doc: Ditto3dDocument) {
        val meshId = doc.state.activeObjectId ?: return
        val baseName = (doc.state.activeObject()?.name ?: "mesh").replace(Regex("[^A-Za-z0-9_-]"), "_")
        val exportDir = Path.of(System.getProperty("user.home"), "ditto3D-exports", baseName)
        doc.context.scope.launch {
            val count = doc.actor.runOnKernel { scene ->
                val stack = doc.paint.ensureStackSync(scene, meshId)
                stack.evaluateDirty()
                if (stack.udimCols <= 1 && stack.udimRows <= 1) return@runOnKernel -1
                Files.createDirectories(exportDir)
                val channels = listOf(0 to "BaseColor", 1 to "Metallic", 2 to "Roughness", 3 to "Height", NORMAL_CHANNEL_IDX to "Normal")
                var written = 0
                for (tv in 0 until stack.udimRows) {
                    for (tu in 0 until stack.udimCols) {
                        val udimId = UDIM_BASE_ID + tu + tv * UDIM_ROW_STRIDE
                        for ((chCode, chName) in channels) {
                            val bytes = stack.exportUdimTilePng(chCode, tu, tv)
                            if (bytes.isNotEmpty()) {
                                Files.write(exportDir.resolve("${baseName}_$chName.$udimId.png"), bytes)
                                written++
                            }
                        }
                    }
                }
                written
            }
            if (count == -1) {
                doc.paint.exportPbrMaps()
            } else if (count > 0) {
                doc.announce("Exported UDIM PBR ($count tiles)")
            }
        }
    }

    private fun exportEnginePackedMaps(doc: Ditto3dDocument, preset: PbrExportPreset) {
        val meshId = doc.state.activeObjectId ?: return
        val baseName = (doc.state.activeObject()?.name ?: "mesh").replace(Regex("[^A-Za-z0-9_-]"), "_")
        val packedSuffix = when (preset) {
            PbrExportPreset.UnrealOrm -> "ORM"
            PbrExportPreset.UnityMaskMap -> "MaskMap"
            else -> "MetallicRoughness"
        }
        val exportDir = Path.of(System.getProperty("user.home"), "ditto3D-exports", baseName)
        doc.context.scope.launch {
            val count = doc.actor.runOnKernel { scene ->
                val stack = doc.paint.ensureStackSync(scene, meshId)
                stack.evaluateDirty()
                Files.createDirectories(exportDir)
                var written = 0
                val basePng = stack.exportChannelPng(0, srgb = true)
                if (basePng.isNotEmpty()) {
                    Files.write(exportDir.resolve("${baseName}_BaseColor.png"), basePng)
                    written++
                }
                val normPng = stack.exportChannelPng(NORMAL_CHANNEL_IDX, srgb = false)
                if (normPng.isNotEmpty()) {
                    Files.write(exportDir.resolve("${baseName}_Normal.png"), normPng)
                    written++
                }
                val packedPng = stack.exportPackedPresetPng(preset.packCode)
                if (packedPng.isNotEmpty()) {
                    Files.write(exportDir.resolve("${baseName}_$packedSuffix.png"), packedPng)
                    written++
                }
                written
            }
            if (count > 0) doc.announce("Exported ${preset.label} ($count maps)")
        }
    }

    private class SmartMatTarget(val doc: Ditto3dDocument, val meshId: Long, val stack: DittoSceneMaterialStack) {
        fun addFill(name: String, cfg: FillLayerConfig): Int {
            val id = stack.addFillLayer(cfg.baseR, cfg.baseG, cfg.baseB, cfg.metallic, cfg.roughness)
            stack.renameLayer(id, name)
            doc.paint.fillConfigs[meshId to id] = cfg
            return id
        }

        fun twoLayer(base: Pair<String, FillLayerConfig>, top: Pair<String, FillLayerConfig>, applyMask: (Int) -> Unit) {
            addFill(base.first, base.second)
            val topId = addFill(top.first, top.second)
            applyMask(topId)
            doc.activePaintLayerId = topId
        }
    }

    private fun buildSmartMaterialLayers(target: SmartMatTarget, preset: SmartMaterialPreset) {
        when (preset) {
            SmartMaterialPreset.PaintedMetalEdgeWear -> buildPaintedMetalEdgeWear(target)
            SmartMaterialPreset.WeatheredRust -> buildWeatheredRust(target)
            SmartMaterialPreset.WornLeather -> target.twoLayer(
                "Base Hide" to FillLayerConfig(baseR = 0.28f, baseG = 0.16f, baseB = 0.09f, metallic = 0f, roughness = 0.62f),
                "Worn Edges" to FillLayerConfig(baseR = 0.46f, baseG = 0.31f, baseB = 0.18f, metallic = 0f, roughness = 0.78f),
            ) { target.stack.addCurvatureMask(it, balance = 0.52f, contrast = 0.68f) }
            SmartMaterialPreset.MossyStone -> target.twoLayer(
                "Granite Base" to FillLayerConfig(baseR = 0.44f, baseG = 0.43f, baseB = 0.42f, metallic = 0f, roughness = 0.85f),
                "Top Moss" to FillLayerConfig(baseR = 0.19f, baseG = 0.34f, baseB = 0.14f, metallic = 0f, roughness = 0.90f),
            ) { target.stack.addWorldNormalMask(it, dx = 0f, dy = 1f, dz = 0f, balance = 0.56f, contrast = 0.70f) }
            SmartMaterialPreset.MuddySteel -> target.twoLayer(
                "Steel Hull" to FillLayerConfig(baseR = 0.56f, baseG = 0.58f, baseB = 0.62f, metallic = 0.85f, roughness = 0.36f),
                "Ground Mud" to FillLayerConfig(baseR = 0.25f, baseG = 0.19f, baseB = 0.13f, metallic = 0f, roughness = 0.92f),
            ) { target.stack.addPositionMask(it, axis = 1, minVal = 0f, maxVal = 0.48f, invert = true) }
            SmartMaterialPreset.ScratchedChrome -> target.twoLayer(
                "Chrome Mirror" to FillLayerConfig(baseR = 0.88f, baseG = 0.90f, baseB = 0.93f, metallic = 1.0f, roughness = 0.08f),
                "Edge Scuffs" to FillLayerConfig(baseR = 0.62f, baseG = 0.63f, baseB = 0.66f, metallic = 0.85f, roughness = 0.52f),
            ) { target.stack.addCurvatureMask(it, balance = 0.45f, contrast = 0.80f) }
        }
    }

    private fun buildPaintedMetalEdgeWear(target: SmartMatTarget) {
        target.addFill("Steel Base", FillLayerConfig(baseR = 0.72f, baseG = 0.74f, baseB = 0.78f, metallic = 0.95f, roughness = 0.28f))
        val coat =
            target.addFill("Enamel Coat", FillLayerConfig(baseR = 0.14f, baseG = 0.34f, baseB = 0.56f, metallic = 0.08f, roughness = 0.42f))
        target.stack.addCurvatureMask(coat, balance = 0.48f, contrast = 0.76f)
        val dirt =
            target.addFill("Crevice Grime", FillLayerConfig(baseR = 0.16f, baseG = 0.14f, baseB = 0.11f, metallic = 0f, roughness = 0.88f))
        target.stack.addAoMask(dirt, balance = 0.52f, contrast = 0.72f)
        target.doc.activePaintLayerId = coat
    }

    private fun buildWeatheredRust(target: SmartMatTarget) {
        target.addFill("Iron Core", FillLayerConfig(baseR = 0.36f, baseG = 0.37f, baseB = 0.40f, metallic = 0.90f, roughness = 0.45f))
        val rust =
            target.addFill("Oxide Rust", FillLayerConfig(baseR = 0.48f, baseG = 0.20f, baseB = 0.09f, metallic = 0.05f, roughness = 0.86f))
        target.stack.addAoMask(rust, balance = 0.55f, contrast = 0.65f)
        target.stack.addNoiseMask(rust, scale = 5.5f, balance = 0.50f, contrast = 0.60f, seed = 19)
        target.doc.activePaintLayerId = rust
    }

    private const val NORMAL_CHANNEL_IDX = 4
    private const val UDIM_BASE_ID = 1001
    private const val UDIM_ROW_STRIDE = 10
}

internal fun generatePaintAlpha(preset: PaintAlphaPreset): FloatArray? {
    if (preset == PaintAlphaPreset.None) return null
    val out = FloatArray(PAINT_ALPHA_SIZE * PAINT_ALPHA_SIZE)
    val inv = 1f / (PAINT_ALPHA_SIZE - 1).toFloat()
    for (y in 0 until PAINT_ALPHA_SIZE) {
        val ny = y * inv * 2f - 1f
        for (x in 0 until PAINT_ALPHA_SIZE) {
            val nx = x * inv * 2f - 1f
            out[y * PAINT_ALPHA_SIZE + x] = evalPaintAlpha(preset, nx, ny).coerceIn(0f, 1f)
        }
    }
    return out
}

private fun evalPaintAlpha(preset: PaintAlphaPreset, nx: Float, ny: Float): Float {
    val r = hypot(nx, ny)
    return when (preset) {
        PaintAlphaPreset.None -> 1f
        PaintAlphaPreset.HardRound -> ((1f - r) / HARD_FEATHER).coerceIn(0f, 1f).let { if (r < HARD_INNER) 1f else it }
        PaintAlphaPreset.Square -> {
            val d = max(abs(nx), abs(ny))
            ((SQUARE_HALF + SQUARE_FEATHER - d) / SQUARE_FEATHER).coerceIn(0f, 1f)
        }
        PaintAlphaPreset.Grunge -> {
            val mask = ((1f - r) / 0.25f).coerceIn(0f, 1f)
            val n = pseudoNoise2d(nx * GRUNGE_LOW_FREQ, ny * GRUNGE_LOW_FREQ) * 0.6f +
                pseudoNoise2d(nx * GRUNGE_HIGH_FREQ, ny * GRUNGE_HIGH_FREQ) * 0.4f
            mask * ((n - GRUNGE_BIAS) * GRUNGE_GAIN).coerceIn(0f, 1f)
        }
        PaintAlphaPreset.Splatter -> {
            val core = ((SPLATTER_CORE_RADIUS - r) * SPLATTER_CORE_GAIN).coerceIn(0f, 1f)
            val dots = if (r < SPLATTER_DOT_LIMIT && pseudoNoise2d(nx * SPLATTER_FREQ, ny * SPLATTER_FREQ) > SPLATTER_DOT_THRESHOLD) {
                1f
            } else {
                0f
            }
            max(core, dots)
        }
        PaintAlphaPreset.Scratches -> {
            val mask = ((1f - r) * SCRATCH_GAIN).coerceIn(0f, 1f)
            val stripe = abs(sin((nx * SCRATCH_FREQ + sin(ny * SCRATCH_WAVE_FREQ)) * HALF_F))
            mask * if (stripe > SCRATCH_THRESHOLD) 1f else 0f
        }
        PaintAlphaPreset.Bolts -> {
            val ang = kotlin.math.atan2(ny, nx)
            val hexR = BOLT_RADIUS * (0.92f + 0.08f * cos(ang * BOLT_HEX_FREQ))
            val body = if (r < hexR) 1f else 0f
            val innerHole = if (r < BOLT_HOLE_RADIUS) BOLT_HOLE_DEPTH else 1f
            body * innerHole
        }
        PaintAlphaPreset.Weave -> {
            val mask = ((1f - r) / 0.2f).coerceIn(0f, 1f)
            val u = sin(nx * PI.toFloat() * WEAVE_FREQ)
            val v = sin(ny * PI.toFloat() * WEAVE_FREQ)
            mask * (HALF_F + HALF_F * u * v)
        }
    }
}

private fun pseudoNoise2d(x: Float, y: Float): Float {
    val s = sin(x * HASH_A + y * HASH_B) * HASH_C
    return s - kotlin.math.floor(s)
}
