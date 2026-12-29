package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.MeshExportFormat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import toolkit.files.FilePath

internal fun Ditto3dDocument.openExportDialog(initialFormat: MeshExportFormat? = null) {
    exportDialog = if (initialFormat != null) {
        lastExportSettings.copy(format = initialFormat)
    } else {
        lastExportSettings
    }
}

internal fun Ditto3dDocument.exportWithDialogConfig(config: ExportDialogState) {
    val clean = config.clamped()
    val meshId = state.activeObjectId ?: state.order.firstOrNull() ?: return
    val safeName = exportedName(meshId).replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "model" }
    val ext = clean.format.fileExtension()
    val suggested = "$safeName.$ext"
    context.scope.launch {
        val picked = pickExportDestination(clean.format, suggested) ?: return@launch
        val target = if (picked.extension.equals(ext, ignoreCase = true)) picked else FilePath.of("$picked.$ext")
        runCatching {
            writeExport(meshId, clean, target)
        }.onSuccess {
            announce(Ditto3dStrings.exportDone(target.name))
        }.onFailure { failure ->
            if (failure !is Exception || failure is CancellationException) throw failure
            noticeFailure(Ditto3dStrings.statusExportFailed(failure.message ?: target.name))
        }
    }
}

/** Writes one object to [target], in the format and with the options of [config]. */
internal suspend fun Ditto3dDocument.writeExport(meshId: Long, config: ExportDialogState, target: FilePath) {
    paint.finishEdits()
    val bytes = when (config.format) {
        MeshExportFormat.ThreeMf -> exportThreeMfBytes(meshId, exportedName(meshId), config)
        MeshExportFormat.Glb -> paint.exportPaintedGlb(meshId, config.glbTextures)
        else -> exportMesh(meshId, config.format)
    }
    check(bytes.isNotEmpty()) { "${config.format.shortLabel()} export produced empty output" }
    context.files.write(target, bytes)
    if (config.format == MeshExportFormat.Glb && config.withMaterialX) saveMaterialXBeside(target, meshId)
}

private fun Ditto3dDocument.exportedName(meshId: Long): String = state.objectById(meshId)?.name?.takeIf { it.isNotBlank() } ?: title

/** Saves the MaterialX document and textures of a mesh that has paint or textures beside its [model]. */
private suspend fun Ditto3dDocument.saveMaterialXBeside(model: FilePath, meshId: Long) {
    val name = model.nameWithoutExtension
    val folder = if (exportsHaveFolders) "${name}_textures" else ""
    paint.saveMaterialXFiles(meshId, name, folder) { context.files.write(model.sibling(it.path), it.bytes) }
}

internal suspend fun SceneEditorDocument.exportMesh(meshId: Long, format: MeshExportFormat): ByteArray =
    meshExporter.exportMesh(meshId, format, skeletonOf(meshId))

private suspend fun pickExportDestination(format: MeshExportFormat, suggested: String): FilePath? {
    val ext = format.fileExtension()
    val generalPicker = Ditto3dHostHooks.onPickExportFile
    if (generalPicker != null) {
        return generalPicker(
            Ditto3dStrings.exportPickerTitle(format.shortLabel()),
            suggested,
            listOf("*.$ext"),
            format.fileKind(),
        )
    }
    if (format == MeshExportFormat.ThreeMf) {
        return Ditto3dHostHooks.onPickExport3mfFile?.invoke(suggested)
    }
    return null
}

private suspend fun Ditto3dDocument.exportThreeMfBytes(meshId: Long, modelName: String, config: ExportDialogState): ByteArray =
    when (config.threeMfPaintMethod) {
        ThreeMfPaintMethod.GeometryOnly -> paint.exportPaintedThreeMf(
            meshId = meshId,
            modelName = modelName,
            maxColors = 1,
            maxSubdiv = 0,
            paintMode = config.threeMfPaintMethod.code,
        )
        ThreeMfPaintMethod.StandardMaterials -> paint.exportPaintedThreeMf(
            meshId = meshId,
            modelName = modelName,
            maxColors = 16,
            maxSubdiv = 0,
            paintMode = config.threeMfPaintMethod.code,
        )
        ThreeMfPaintMethod.BambuPaint -> paint.exportPaintedThreeMf(
            meshId = meshId,
            modelName = modelName,
            maxColors = config.bambuColorCount,
            maxSubdiv = config.bambuBoundaryDetail,
            paintMode = config.threeMfPaintMethod.code,
        )
    }
