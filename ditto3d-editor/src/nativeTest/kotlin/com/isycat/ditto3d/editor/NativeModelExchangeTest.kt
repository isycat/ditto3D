@file:OptIn(ExperimentalForeignApi::class)

package com.isycat.ditto3d.editor

import cnames.structs.DmSkeleton
import com.isycat.ditto3d.core.NativeSceneActor
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.MeshExportFormat
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_add_bone
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_compute_heat_weights
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_create
import com.isycat.ditto3d.kernel.cinterop.dm_skeleton_destroy
import com.isycat.ditto3d.viewport.PicturesBeside
import kotlinx.cinterop.CPointer
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.toCPointer
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

private const val HEAT_STEPS = 6u
private const val ORANGE = 0xFFFFBC00.toInt()
private const val WHITE = 0xFFFFFFFF.toInt()

/** The calls into the kernel that read and write files of other programs. */
class NativeModelExchangeTest {
    @Test
    fun anObjInAnOldEncodingIsReadToItsEnd() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val text = "# \u00E9\u00E9\u00E9\u00E9\u00E9\u00E9\nv 0 0 0\nv 1 0 0\nv 1 1 0\nv 0 1 0\nf 1 2 3\nf 1 3 4"
            val latin = ByteArray(text.length) { text[it].code.toByte() }
            val mesh = actor.readSceneFile("obj", latin).meshes.single()
            assertEquals(2, actor.objectInfo(mesh.id, "").triangleCount)
        } finally {
            actor.close()
        }
    }

    @Test
    fun plainColoursOfAFileBecomePictures() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val orange = mapOf("DiffuseColor" to listOf(1.0, 0.5, 0.0))
            val glowing = mapOf("EmissiveColor" to listOf(1.0, 1.0, 1.0))
            val (first, second) = actor.readSceneFile("fbx", twoMaterialBoxes(sameUvs = true, colours = listOf(orange, glowing)))
                .meshes.single().materials
            val looks = ImportedLooks()
            val base = checkNotNull(looks.textures(first, PicturesBeside()).baseColor)
            assertEquals(ORANGE, base.pixels.single())
            assertEquals(ORANGE, decodePicture(checkNotNull(base.file))?.pixels?.single(), "The file that a project keeps")
            assertEquals(WHITE, looks.textures(second, PicturesBeside()).emissive?.pixels?.single())
        } finally {
            actor.close()
        }
    }

    @Test
    fun aGlbKeepsWhichMaterialsHideTheirBacks() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val mesh = actor.readSceneFile("fbx", twoMaterialBoxes(sameUvs = true)).meshes.single()
            assertEquals(listOf(false, false), actor.objectInfo(mesh.id, "").materials.map { it.hidesBacks })
            actor.setMaterialHidesBacks(mesh.id, 1, true)
            val copy = actor.readSceneFile("glb", actor.exportMesh(mesh.id, MeshExportFormat.Glb) { null }).meshes.single()
            assertEquals(listOf(false, true), actor.objectInfo(copy.id, "").materials.map { it.hidesBacks })
        } finally {
            actor.close()
        }
    }

    @Test
    fun aSkeletonGoesOutAndComesBackWithItsMesh() = runBlocking {
        val actor = NativeSceneActor()
        val cube = actor.cube(2f)
        val rig = checkNotNull(dm_skeleton_create())
        try {
            dm_skeleton_add_bone(rig, -1, 0f, -1f, 0f, 0f, 0f, 0f, 0f)
            dm_skeleton_add_bone(rig, 0, 0f, 0f, 0f, 0f, 1f, 0f, 0f)
            actor.runOnKernel { assertNotEquals(0, dm_skeleton_compute_heat_weights(rig, it, cube.toULong(), HEAT_STEPS)) }
            for (format in listOf(MeshExportFormat.Glb, MeshExportFormat.Fbx, MeshExportFormat.Usda)) {
                val read = actor.readSceneFile(format.fileExtension(), actor.exportMesh(cube, format) { rig })
                val skeleton = read.skeletons.single()
                assertEquals(listOf(-1, 0), skeleton.bones.map { it.parent }, "$format")
                dm_skeleton_destroy(skeleton.handle.toCPointer<DmSkeleton>() as CPointer<DmSkeleton>)
                val alone = actor.readSceneFile(format.fileExtension(), actor.exportMesh(cube, format) { null })
                assertTrue(alone.skeletons.isEmpty(), "$format")
            }
        } finally {
            dm_skeleton_destroy(rig)
            actor.close()
        }
    }

    @Test
    fun theObjectsOfAFileAreMeshesOfTheirOwn() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val square = { name: String, y: Int ->
                """def Mesh "$name" { point3f[] points = [(0, $y, 0), (1, $y, 0), (1, $y, 1)]
                    int[] faceVertexCounts = [3]
                    int[] faceVertexIndices = [0, 2, 1] }"""
            }
            val file = "#usda 1.0\n( metersPerUnit = 1 upAxis = \"Y\" )\n${square("body", 1)}\n${square("body_old", 2)}\n"
            val meshes = actor.readSceneFile("usda", file.encodeToByteArray()).meshes
            assertEquals(listOf("body", "body_old"), meshes.map { it.name })
            assertEquals(meshes.map { it.id }, actor.meshIds())
            assertEquals(2f, actor.objectInfo(meshes[1].id, "").bounds.max.y)
        } finally {
            actor.close()
        }
    }

    @Test
    fun trianglesKeepTheirColours() = runBlocking {
        val actor = NativeSceneActor()
        try {
            val cube = actor.cube(1f)
            assertTrue(actor.setTriangleColors(cube, IntArray(12) { if (it < 6) 0xFF0000 else 0x0000FF }))
            val copy = parseThreeMf("Cube", actor.exportMesh(cube, MeshExportFormat.ThreeMf) { null }, null).single()
            assertEquals(setOf(0xFF0000, 0x0000FF), copy.triangleColors?.toSet())
            assertEquals(Vec3(0f, 0f, 0f), actor.objectInfo(cube, "").location)
        } finally {
            actor.close()
        }
    }
}
