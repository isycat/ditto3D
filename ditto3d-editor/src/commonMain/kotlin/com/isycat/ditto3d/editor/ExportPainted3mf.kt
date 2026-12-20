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
    val rawName = state.objectById(meshId)?.name?.takeIf { it.isNotBlank() } ?: title
    val safeName = rawName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "model" }
    val ext = clean.format.fileExtension()
    val suggested = "$safeName.$ext"
    context.scope.launch {
        val picked = pickExportDestination(clean.format, suggested) ?: return@launch
        val target = if (picked.extension.equals(ext, ignoreCase = true)) picked else FilePath.of("$picked.$ext")
        runCatching {
            val bytes = when (clean.format) {
                MeshExportFormat.ThreeMf -> exportThreeMfBytes(meshId, rawName, clean)
                else -> meshExporter.exportMesh(meshId, clean.format)
            }
            check(bytes.isNotEmpty()) { "${clean.format.shortLabel()} export produced empty output" }
            context.files.write(target, bytes)
        }.onSuccess {
            announce("Exported ${target.name}")
        }.onFailure { failure ->
            if (failure !is Exception || failure is CancellationException) throw failure
            announce(Ditto3dStrings.statusExportFailed(failure.message ?: target.name))
        }
    }
}

private suspend fun pickExportDestination(format: MeshExportFormat, suggested: String): FilePath? {
    val ext = format.fileExtension()
    val generalPicker = Ditto3dHostHooks.onPickExportFile
    if (generalPicker != null) {
        return generalPicker(
            "Export ${format.shortLabel()}",
            suggested,
            listOf("*.$ext"),
            format.fileFilterDescription(),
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
