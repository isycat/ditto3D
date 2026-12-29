package com.isycat.ditto3d.editor

import androidx.compose.ui.graphics.vector.ImageVector
import com.isycat.compose.ditto.DittoIcons
import com.isycat.ditto3d.i18n.Ditto3dStrings
import com.isycat.ditto3d.kernel.GlbTextureFormat
import com.isycat.ditto3d.kernel.MeshExportFormat
import toolkit.ui.Icons

internal const val MIN_BAMBU_COLORS = 1
internal const val MAX_BAMBU_COLORS = 16
internal const val MAX_BOUNDARY_DETAIL = 3
private const val DEFAULT_BAMBU_COLORS = 4
private const val DEFAULT_BOUNDARY_DETAIL = 2

/** Paint/color encoding method when exporting a `.3mf` package. */
enum class ThreeMfPaintMethod(val code: Int) {
    GeometryOnly(0),
    StandardMaterials(1),
    BambuPaint(2),
}

/** User-configured parameters for the unified Export dialog. */
data class ExportDialogState(
    val format: MeshExportFormat = MeshExportFormat.ThreeMf,
    val threeMfPaintMethod: ThreeMfPaintMethod = ThreeMfPaintMethod.StandardMaterials,
    val bambuColorCount: Int = DEFAULT_BAMBU_COLORS,
    val bambuBoundaryDetail: Int = DEFAULT_BOUNDARY_DETAIL,
    val glbTextures: GlbTextureFormat = GlbTextureFormat.Webp,
    /** Whether a GLB, which holds everything itself, gets a MaterialX document and its textures beside it as well. */
    val withMaterialX: Boolean = false,
) {
    fun clamped(): ExportDialogState = copy(
        bambuColorCount = bambuColorCount.coerceIn(MIN_BAMBU_COLORS, MAX_BAMBU_COLORS),
        bambuBoundaryDetail = bambuBoundaryDetail.coerceIn(0, MAX_BOUNDARY_DETAIL),
    )
}

internal val EXPORT_FORMATS = listOf(
    MeshExportFormat.ThreeMf,
    MeshExportFormat.Stl,
    MeshExportFormat.Glb,
    MeshExportFormat.Fbx,
    MeshExportFormat.Usda,
)

private val triangle = Icons.line("M12,4.5 L21,19.5 L3,19.5 Z")
private val peaks = Icons.line("M3,18 L8.5,9.5 L14,18 Z", "M11.5,14 L15,7.5 L21,18 L14,18")

internal fun ThreeMfPaintMethod.label(): String = when (this) {
    ThreeMfPaintMethod.GeometryOnly -> Ditto3dStrings.exportPaintNone()
    ThreeMfPaintMethod.StandardMaterials -> Ditto3dStrings.exportPaintStandard()
    ThreeMfPaintMethod.BambuPaint -> Ditto3dStrings.exportPaintBambu()
}

internal fun ThreeMfPaintMethod.summary(): String = when (this) {
    ThreeMfPaintMethod.GeometryOnly -> Ditto3dStrings.exportPaintNoneAbout()
    ThreeMfPaintMethod.StandardMaterials -> Ditto3dStrings.exportPaintStandardAbout()
    ThreeMfPaintMethod.BambuPaint -> Ditto3dStrings.exportPaintBambuAbout()
}

internal fun GlbTextureFormat.label(): String = when (this) {
    GlbTextureFormat.Webp -> "WebP"
    GlbTextureFormat.Png -> "PNG"
    GlbTextureFormat.Jpeg -> "JPG"
}

internal fun GlbTextureFormat.summary(): String = when (this) {
    GlbTextureFormat.Webp -> Ditto3dStrings.exportTexturesWebp()
    GlbTextureFormat.Png -> Ditto3dStrings.exportTexturesPng()
    GlbTextureFormat.Jpeg -> Ditto3dStrings.exportTexturesJpg()
}

internal fun MeshExportFormat.icon(): ImageVector = when (this) {
    MeshExportFormat.ThreeMf -> Icons.Layers
    MeshExportFormat.Glb -> DittoIcons.ViewInAr
    MeshExportFormat.Fbx -> Ditto3dActionIcons.meshCube
    MeshExportFormat.Stl -> triangle
    MeshExportFormat.Usda -> peaks
}

internal fun MeshExportFormat.shortLabel(): String = when (this) {
    MeshExportFormat.ThreeMf -> "3MF"
    MeshExportFormat.Glb -> "GLB"
    MeshExportFormat.Fbx -> "FBX"
    MeshExportFormat.Stl -> "STL"
    MeshExportFormat.Usda -> "USD"
}

internal fun MeshExportFormat.fileExtension(): String = when (this) {
    MeshExportFormat.ThreeMf -> "3mf"
    MeshExportFormat.Glb -> "glb"
    MeshExportFormat.Fbx -> "fbx"
    MeshExportFormat.Stl -> "stl"
    MeshExportFormat.Usda -> "usda"
}

internal fun MeshExportFormat.fileKind(): String = when (this) {
    MeshExportFormat.ThreeMf -> Ditto3dStrings.exportFilter3mf()
    MeshExportFormat.Glb -> Ditto3dStrings.exportFilterGlb()
    MeshExportFormat.Fbx -> Ditto3dStrings.exportFilterFbx()
    MeshExportFormat.Stl -> Ditto3dStrings.exportFilterStl()
    MeshExportFormat.Usda -> Ditto3dStrings.exportFilterUsda()
}

internal fun MeshExportFormat.formatDescription(): String = when (this) {
    MeshExportFormat.ThreeMf -> Ditto3dStrings.exportAbout3mf()
    MeshExportFormat.Glb -> Ditto3dStrings.exportAboutGlb()
    MeshExportFormat.Fbx -> Ditto3dStrings.exportAboutFbx()
    MeshExportFormat.Stl -> Ditto3dStrings.exportAboutStl()
    MeshExportFormat.Usda -> Ditto3dStrings.exportAboutUsda()
}
