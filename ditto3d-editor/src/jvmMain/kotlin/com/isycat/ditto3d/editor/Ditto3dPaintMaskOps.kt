package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.BrushAlignmentMode
import com.isycat.ditto3d.core.PaintToolKind
import com.isycat.ditto3d.core.SymmetrySettings
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.DittoSceneMaterialStack
import com.isycat.ditto3d.kernel.MaskDab3dParams
import com.isycat.ditto3d.kernel.MaterialDab3dParams
import com.isycat.ditto3d.kernel.PaintDab3dParams
import com.isycat.ditto3d.kernel.ParticleDab3dParams
import com.isycat.ditto3d.kernel.SmudgeDabParams
import com.isycat.ditto3d.kernel.addMaskFill
import com.isycat.ditto3d.kernel.clearMask
import com.isycat.ditto3d.kernel.duplicateLayer
import com.isycat.ditto3d.kernel.exportChannelPng
import com.isycat.ditto3d.kernel.invertMask
import com.isycat.ditto3d.kernel.paint3dMaterialDab
import com.isycat.ditto3d.kernel.paint3dSmudge
import com.isycat.ditto3d.kernel.paintMask3dDab
import com.isycat.ditto3d.kernel.paintParticleBrush
import com.isycat.ditto3d.kernel.polygonFill3d
import com.isycat.ditto3d.kernel.samplePbrAtWorld
import com.isycat.ditto3d.kernel.setBrushAlignment
import com.isycat.dittomat.DittoMatRegistry
import com.isycat.dittomat.MatAlignment
import kotlinx.coroutines.launch
import java.nio.file.Files
import java.nio.file.Path

private const val MIN_PICK_ROUGHNESS = 0.02f
private const val PARTICLE_SEED_X = 997f
private const val PARTICLE_SEED_Y = 577f
private const val PARTICLE_SEED_Z = 313f

internal fun Ditto3dPaintController.pickSurfaceMaterialSync(stack: DittoSceneMaterialStack, meshId: Long, hitPos: Vec3) {
    val brush = doc.state.paintBrush
    stack.samplePbrAtWorld(meshId, hitPos.x, hitPos.y, hitPos.z)?.let { picked ->
        doc.state = doc.state.copy(
            paintBrush = brush.copy(
                materialPresetName = null,
                baseR = picked.r.coerceIn(0f, 1f),
                baseG = picked.g.coerceIn(0f, 1f),
                baseB = picked.b.coerceIn(0f, 1f),
                metallic = picked.metallic.coerceIn(0f, 1f),
                roughness = picked.roughness.coerceIn(MIN_PICK_ROUGHNESS, 1f),
                height = picked.height.coerceIn(0f, 1f),
            ),
        )
        doc.announce(Ditto3dStrings.paintPickedMaterial())
    }
}

internal data class PaintDispatchSpec(
    val meshId: Long,
    val triIndex: Int,
    val prevPos: Vec3,
    val hitPos: Vec3,
    val dab: PaintDab3dParams,
    val sym: SymmetrySettings,
    val useEraser: Boolean,
)

internal fun Ditto3dPaintController.dispatchPaintToolSync(stack: DittoSceneMaterialStack, spec: PaintDispatchSpec) {
    val brush = doc.state.paintBrush
    val targetLayerId = doc.activePaintLayerId ?: spec.dab.layerId
    when (brush.tool) {
        PaintToolKind.Smudge -> stack.paint3dSmudge(
            spec.meshId,
            SmudgeDabParams(
                layerId = spec.dab.layerId,
                px = spec.prevPos.x,
                py = spec.prevPos.y,
                pz = spec.prevPos.z,
                cx = spec.hitPos.x,
                cy = spec.hitPos.y,
                cz = spec.hitPos.z,
                radius = spec.dab.radius,
                strength = spec.dab.strength,
                falloff = spec.dab.falloff,
            ),
        )
        PaintToolKind.MaskPaint -> stack.paintMask3dDab(
            spec.meshId,
            MaskDab3dParams(
                layerId = targetLayerId,
                cx = spec.hitPos.x,
                cy = spec.hitPos.y,
                cz = spec.hitPos.z,
                targetValue = if (brush.maskPaintWhite && !spec.useEraser) 1f else 0f,
                radius = spec.dab.radius,
                strength = spec.dab.strength,
                falloff = spec.dab.falloff,
                symmetryMask = spec.sym.axisMask,
            ),
        )
        PaintToolKind.Particle -> paintParticleSync(stack, spec)
        PaintToolKind.PolygonFill -> stack.polygonFill3d(
            spec.meshId,
            spec.triIndex,
            spec.dab,
            fillMode = brush.polygonFillMode.code,
        )
        PaintToolKind.Brush, PaintToolKind.Eraser, PaintToolKind.Eyedropper -> paintMaterialBrushSync(stack, spec)
    }
}

private fun Ditto3dPaintController.paintMaterialBrushSync(stack: DittoSceneMaterialStack, spec: PaintDispatchSpec) {
    val brush = doc.state.paintBrush
    val matMaps = brush.materialPresetName?.let(::resolveNativeMaterialMaps)
    val alignCode = when (brush.alignmentMode) {
        BrushAlignmentMode.MaterialDefault ->
            brush.materialPresetName?.let { DittoMatRegistry.findByName(it).alignment.code }
                ?: MatAlignment.ModelAligned.code
        BrushAlignmentMode.BrushAligned -> MatAlignment.BrushAligned.code
        BrushAlignmentMode.ModelAligned -> MatAlignment.ModelAligned.code
        BrushAlignmentMode.WorldAligned -> MatAlignment.WorldAligned.code
        BrushAlignmentMode.Uv -> MatAlignment.Uv.code
    }
    stack.setBrushAlignment(alignCode)
    stack.paint3dMaterialDab(
        spec.meshId,
        MaterialDab3dParams(
            dab = spec.dab,
            symOriginX = spec.sym.origin.x,
            symOriginY = spec.sym.origin.y,
            symOriginZ = spec.sym.origin.z,
            radialCount = spec.sym.radialCount,
            radialAxis = spec.sym.radialAxis,
            tiling = brush.materialTiling,
            maps = matMaps,
        ),
    )
}

private fun Ditto3dPaintController.paintParticleSync(stack: DittoSceneMaterialStack, spec: PaintDispatchSpec) {
    val brush = doc.state.paintBrush
    val seed = (spec.hitPos.x * PARTICLE_SEED_X + spec.hitPos.y * PARTICLE_SEED_Y + spec.hitPos.z * PARTICLE_SEED_Z).toInt()
    stack.paintParticleBrush(
        spec.meshId,
        ParticleDab3dParams(
            layerId = spec.dab.layerId,
            ex = spec.hitPos.x,
            ey = spec.hitPos.y,
            ez = spec.hitPos.z,
            kindCode = brush.particleKind.code,
            r = brush.baseR,
            g = brush.baseG,
            b = brush.baseB,
            metallic = brush.metallic,
            roughness = brush.roughness,
            height = brush.height,
            radius = spec.dab.radius,
            strength = spec.dab.strength,
            seed = seed,
        ),
    )
}

internal fun Ditto3dPaintController.duplicateActiveLayer(layerId: Int) {
    val meshId = doc.state.activeObjectId ?: return
    val srcFill = fillConfigs[meshId to layerId]
    mutateActiveStack(Ditto3dStrings.paintLayerDuplicate()) { stack ->
        val newId = stack.duplicateLayer(layerId)
        if (newId > 0) {
            if (srcFill != null) fillConfigs[meshId to newId] = srcFill
            doc.activePaintLayerId = newId
        }
    }
}

internal fun Ditto3dPaintController.addMaskFill(layerId: Int, white: Boolean) {
    val label = if (white) Ditto3dStrings.paintMaskWhite() else Ditto3dStrings.paintMaskBlack()
    mutateActiveStack(label) { stack -> stack.addMaskFill(layerId, white = white) }
}

internal fun Ditto3dPaintController.invertLayerMask(layerId: Int) {
    mutateActiveStack(Ditto3dStrings.paintMaskInvert()) { stack -> stack.invertMask(layerId) }
}

internal fun Ditto3dPaintController.clearLayerMask(layerId: Int) {
    mutateActiveStack(Ditto3dStrings.paintMaskClear()) { stack -> stack.clearMask(layerId) }
}

internal fun Ditto3dPaintController.exportPbrMaps() {
    val meshId = doc.state.activeObjectId ?: return
    val baseName = (doc.state.activeObject()?.name ?: "mesh").replace(Regex("[^A-Za-z0-9_-]"), "_")
    val exportDir = Path.of(System.getProperty("user.home"), "ditto3D-exports", baseName)
    doc.context.scope.launch {
        val written = doc.actor.runOnKernel { scene ->
            val stack = ensureStackSync(scene, meshId)
            stack.evaluateDirty()
            Files.createDirectories(exportDir)
            val maps = listOf(
                0 to "BaseColor",
                1 to "Metallic",
                2 to "Roughness",
                3 to "Height",
                4 to "Normal",
                5 to "Emissive",
                6 to "AO",
            )
            var count = 0
            for ((idx, suffix) in maps) {
                val png = stack.exportChannelPng(idx, srgb = idx == 0)
                if (png.isNotEmpty()) {
                    Files.write(exportDir.resolve("${baseName}_$suffix.png"), png)
                    count++
                }
            }
            count
        }
        if (written > 0) {
            doc.announce("${Ditto3dStrings.paintExportedMaps()} ($written)")
        }
    }
}
