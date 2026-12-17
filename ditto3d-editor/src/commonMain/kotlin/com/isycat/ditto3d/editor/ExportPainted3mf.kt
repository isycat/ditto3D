package com.isycat.ditto3d.editor

import com.isycat.ditto3d.i18n.Ditto3dStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import toolkit.files.FilePath
import toolkit.ui.MenuItem

private const val AMS_SINGLE_COLORS = 4
private const val AMS_DUAL_COLORS = 8
private const val AMS_QUAD_COLORS = 16

internal fun bambuThreeMfMenuItems(doc: Ditto3dDocument): List<MenuItem> = listOf(
    MenuItem(Ditto3dStrings.export3mfBambu4()) { doc.exportPaintedThreeMfInteractive(AMS_SINGLE_COLORS) },
    MenuItem(Ditto3dStrings.export3mfBambu8()) { doc.exportPaintedThreeMfInteractive(AMS_DUAL_COLORS) },
    MenuItem(Ditto3dStrings.export3mfBambu16()) { doc.exportPaintedThreeMfInteractive(AMS_QUAD_COLORS) },
)

internal fun Ditto3dDocument.exportPaintedThreeMfInteractive(maxColors: Int = AMS_DUAL_COLORS) {
    val meshId = state.activeObjectId ?: state.order.firstOrNull() ?: return
    val rawName = state.objectById(meshId)?.name?.takeIf { it.isNotBlank() } ?: title
    val safeName = rawName.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "model" }
    context.scope.launch {
        val picked = Ditto3dHostHooks.onPickExport3mfFile?.invoke("$safeName.3mf") ?: return@launch
        val target = if (picked.extension.equals("3mf", ignoreCase = true)) picked else FilePath.of("$picked.3mf")
        runCatching {
            val bytes = paint.exportPaintedThreeMf(meshId = meshId, modelName = rawName, maxColors = maxColors)
            check(bytes.isNotEmpty()) { "3MF export produced empty output" }
            context.files.write(target, bytes)
        }.onSuccess {
            announce(Ditto3dStrings.statusExported3mf(target.name))
        }.onFailure { failure ->
            if (failure !is Exception || failure is CancellationException) throw failure
            announce(Ditto3dStrings.statusExportFailed(failure.message ?: target.name))
        }
    }
}
