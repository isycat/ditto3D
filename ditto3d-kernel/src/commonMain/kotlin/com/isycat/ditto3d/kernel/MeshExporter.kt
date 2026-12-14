package com.isycat.ditto3d.kernel

enum class MeshExportFormat {
    Stl,
    Glb,
    Fbx,
    Usda,
    ;

    companion object {
        fun fromExtension(extension: String): MeshExportFormat = when (extension.lowercase()) {
            "stl" -> Stl
            "fbx" -> Fbx
            "usd", "usda" -> Usda
            else -> Glb
        }
    }
}

/** Produces interchange bytes for an explicit mesh on the scene's kernel thread or worker. */
interface MeshExporter {
    suspend fun exportMesh(meshId: Long, format: MeshExportFormat): ByteArray
}
