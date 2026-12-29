package com.isycat.ditto3d.kernel

enum class MeshExportFormat {
    Stl,
    Glb,
    Fbx,
    Usda,
    ThreeMf,
    ;

    companion object {
        fun fromExtension(extension: String): MeshExportFormat = when (extension.lowercase()) {
            "stl" -> Stl
            "3mf" -> ThreeMf
            "fbx" -> Fbx
            "usd", "usda" -> Usda
            else -> Glb
        }
    }
}

/** How the textures inside a GLB are written. What a format can't hold unchanged stays a PNG. [code] is the kernel's number for it. */
enum class GlbTextureFormat(val code: Int) {
    /** Without loss, and the smallest. */
    Webp(1),
    Png(0),

    /** Loses quality, so only colors without transparency are written this way. */
    Jpeg(2),
}

/** Produces interchange bytes for an explicit mesh on the scene's kernel thread or worker. */
fun interface MeshExporter {
    /** With [skeletonId], a mesh that is bound to that skeleton takes it along in the formats that have bones. */
    suspend fun exportMesh(meshId: Long, format: MeshExportFormat, skeletonId: Long?): ByteArray
}
