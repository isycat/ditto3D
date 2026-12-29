package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.SceneObjectKind
import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.core.exchange.Parsed3mfMesh
import com.isycat.ditto3d.core.skeletonBoundMeshIds
import com.isycat.ditto3d.kernel.MeshExportFormat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import toolkit.files.FilePath
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.imageio.ImageIO
import kotlin.io.path.createTempDirectory
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val EDGE = 64
private const val RED = 0xFFFF0000.toInt()
private const val GREEN = 0xFF00FF00.toInt()
private val SIDES = listOf(0xFF0000, 0x00FF00, 0x0000FF, 0xFFFF00, 0xFF00FF, 0x00FFFF)

/** Models keep what they are made of on their way in and out of other programs. */
class ModelExchangeTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val documents = ArrayList<Ditto3dDocument>()

    private fun document() = emptyDocument(scope).also(documents::add)

    private fun scenes(test: suspend () -> Unit) = runBlocking {
        try {
            test()
        } finally {
            documents.forEach { it.close() }
            scope.cancel()
        }
    }

    private fun Ditto3dDocument.only(kind: SceneObjectKind) = state.objectsById.values.single { it.kind == kind }

    private suspend fun riggedCube(): Ditto3dDocument {
        val doc = document()
        val cube = doc.primitives.cube(2f)
        doc.state = doc.state.withAddedObject(doc.primitives.objectInfo(cube, "Cube"))
        val rig = Ditto3dHierarchyOps.addSkeletonObject(doc, cube)
        doc.skeletons.addBone(rig, -1, Vec3(0f, -1f, 0f), Vec3.ZERO)
        doc.skeletons.addBone(rig, 0, Vec3.ZERO, Vec3(0f, 1f, 0f))
        doc.skeletons.rename(rig, 0, "Hip")
        doc.skeletons.rename(rig, 1, "Knee")
        assertTrue(doc.skeletons.bindSkin(rig, cube))
        return doc
    }

    @Test
    fun aSkeletonGoesOutAndComesBackWithItsMesh() = scenes {
        val doc = riggedCube()
        val cube = doc.only(SceneObjectKind.Mesh).id
        val files = listOf(MeshExportFormat.Fbx, MeshExportFormat.Usda, MeshExportFormat.Glb).associateWith { doc.exportMesh(cube, it) }
        val painted = MeshExportFormat.Glb to doc.paint.exportPaintedGlb(cube)
        for ((format, bytes) in files.toList() + painted) {
            val copy = document()
            assertTrue(copy.loadSceneFile(format.fileExtension(), "Copy", bytes.asSource()))
            val rig = copy.only(SceneObjectKind.Skeleton)
            val mesh = copy.only(SceneObjectKind.Mesh)
            assertEquals(mesh.id, rig.targetGroupId, "$format")
            assertEquals(listOf("Hip" to -1, "Knee" to 0), copy.bonesBySkeletonId.getValue(rig.id).map { it.name to it.parentId })
            copy.skeletons.pose(rig.id, mesh.id, 1, Vec3(1f, 0f, 0.5f))
            assertTrue(copy.primitives.objectInfo(mesh.id, "").bounds != mesh.bounds, "The bones of $format still move the mesh")
        }
    }

    /** A square on the floor at [height], which moves with one joint. */
    private fun body(name: String, height: Int, joint: Int) = """
        def Mesh "$name" (prepend apiSchemas = ["SkelBindingAPI"]) {
            point3f[] points = [(0, $height, 0), (1, $height, 0), (1, $height, -1), (0, $height, -1)]
            int[] faceVertexCounts = [4]
            int[] faceVertexIndices = [0, 1, 2, 3]
            int[] primvars:skel:jointIndices = [$joint, $joint, $joint, $joint] (elementSize = 1 interpolation = "vertex")
            float[] primvars:skel:jointWeights = [1, 1, 1, 1] (elementSize = 1 interpolation = "vertex")
            rel skel:skeleton = </Crab/Rig>
        }
    """

    @Test
    fun theBodiesOfAFileAreObjectsOnOneSkeleton() = scenes {
        val still = "((1, 0, 0, 0), (0, 1, 0, 0), (0, 0, 1, 0), (0, 0, 0, 1))"
        val file = """
            #usda 1.0
            ( metersPerUnit = 1 upAxis = "Y" )
            def SkelRoot "Crab" {
                def Skeleton "Rig" {
                    uniform token[] joints = ["Hip", "Hip/Knee"]
                    uniform matrix4d[] bindTransforms = [$still, $still]
                    uniform matrix4d[] restTransforms = [$still, $still]
                }
                ${body("body", 1, 0)}
                ${body("body_old", 2, 1)}
            }
        """.trimIndent()
        val doc = document()
        assertTrue(doc.loadSceneFile("usda", "rockcrab", file.toByteArray().asSource()))
        val group = doc.only(SceneObjectKind.Group)
        val rig = doc.only(SceneObjectKind.Skeleton)
        val bodies = doc.state.objectsById.values.filter { it.isMesh }
        assertEquals("rockcrab", group.name)
        assertEquals(listOf("body", "body_old"), bodies.map { it.name })
        assertTrue(bodies.all { it.parentId == group.id })
        assertEquals(bodies.map { it.id }, doc.state.skeletonBoundMeshIds(rig.id))
        for (body in bodies) {
            assertEquals(rig.id, doc.skeletonOf(body.id))
            doc.skeletons.pose(rig.id, body.id, 0, Vec3(1f, 0f, 0f))
            assertTrue(doc.primitives.objectInfo(body.id, "").bounds != body.bounds, "The bones move ${body.name}")
        }
    }

    private fun picture(file: File, argb: Int) {
        val image = BufferedImage(EDGE, EDGE, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, EDGE, EDGE, IntArray(EDGE * EDGE) { argb }, 0, EDGE)
        ImageIO.write(image, "png", file)
    }

    @Test
    fun anObjShowsAndExportsTheTexturesOfAllItsMaterials() = scenes {
        val folder = createTempDirectory("obj").toFile()
        try {
            picture(File(folder, "Leather_BaseColor.png"), RED)
            picture(File(folder, "Brass_BaseColor.png"), GREEN)
            val text = """
                # Caf${'\u00E9'}, the way old programs write it
                v 0 0 0
                v 1 0 0
                v 1 1 0
                v 0 1 0
                v 2 0 0
                v 2 1 0
                vt 0 0
                vt 0.5 0
                vt 0.5 1
                vt 0 1
                vt 1 0
                vt 1 1
                usemtl Leather
                f 1/1 2/2 3/3 4/4
                usemtl Brass
                f 2/2 5/5 6/6 3/3
            """.trimIndent()
            val doc = document()
            val source = text.toByteArray(Charsets.ISO_8859_1).asSource()
            assertTrue(doc.loadSceneFile("obj", "Bag", source, FilePath.of(File(folder, "bag.obj").path)))
            val mesh = doc.only(SceneObjectKind.Mesh)
            assertEquals(4, mesh.triangleCount)
            val shown = doc.texturesByMesh.getValue(mesh.id).map { assertNotNull(it.baseColor).pixels[0] }
            assertEquals(listOf(RED, GREEN), shown)

            val bytes = doc.paint.exportPaintedThreeMf(mesh.id, "Bag", paintMode = ThreeMfPaintMethod.StandardMaterials.code)
            val colors = parseThreeMf("Bag", bytes, null).single().triangleColors?.toSet().orEmpty()
            assertEquals(2, colors.size, "A model that was never painted has its textures in the file: $colors")
            assertTrue(colors.any { it shr 16 > 200 } && colors.any { it shr 8 and 0xFF > 200 }, "$colors")
        } finally {
            folder.deleteRecursively()
        }
    }

    /** A cube of 10 mm whose sides have different colours, mirrored where it is placed. */
    private fun mirroredCube(): ByteArray {
        val corners = (0..7).joinToString("") { """<vertex x="${it % 2 * 10}" y="${it / 2 % 2 * 10}" z="${it / 4 * 10}"/>""" }
        val sides = listOf("0231", "4576", "0154", "2673", "0462", "1375")
        val triangles = sides.withIndex().joinToString("") { (side, c) ->
            listOf("" + c[0] + c[1] + c[2], "" + c[0] + c[2] + c[3]).joinToString("") {
                """<triangle v1="${it[0]}" v2="${it[1]}" v3="${it[2]}" pid="5" p1="$side"/>"""
            }
        }
        val colors = SIDES.joinToString("") { """<m:color color="#${it.toString(16).padStart(6, '0')}FF"/>""" }
        val model = """<?xml version="1.0" encoding="UTF-8"?>
            <model unit="millimeter" xmlns="http://schemas.microsoft.com/3dmanufacturing/core/2015/02"
             xmlns:m="http://schemas.microsoft.com/3dmanufacturing/material/2015/02"><resources>
            <m:colorgroup id="5">$colors</m:colorgroup>
            <object id="1" type="model"><mesh><vertices>$corners</vertices><triangles>$triangles</triangles></mesh></object>
            </resources><build><item objectid="1" transform="-1 0 0 0 1 0 0 0 1 30 0 0"/></build></model>"""
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry("3D/3dmodel.model"))
            it.write(model.toByteArray())
        }
        return out.toByteArray()
    }

    /** Positive when the triangles face outwards. */
    private fun volume(mesh: Parsed3mfMesh): Float {
        val corner = { at: Int -> List(3) { mesh.positionsXyz[mesh.triIndices[at] * 3 + it] } }
        return mesh.triIndices.indices.step(3).map { t ->
            val (a, b, c) = List(3) { corner(t + it) }
            a[0] * (b[1] * c[2] - b[2] * c[1]) + a[1] * (b[2] * c[0] - b[0] * c[2]) + a[2] * (b[0] * c[1] - b[1] * c[0])
        }.sum() / 6f
    }

    @Test
    fun aMirroredThreeMfKeepsItsOutsideAndTheColourOfEverySide() = scenes {
        val doc = document()
        assertTrue(doc.loadSceneFile("3mf", "Dice", mirroredCube().asSource()))
        val mesh = doc.only(SceneObjectKind.Mesh)
        for (method in listOf(ThreeMfPaintMethod.StandardMaterials, ThreeMfPaintMethod.BambuPaint)) {
            val bytes = doc.paint.exportPaintedThreeMf(mesh.id, "Dice", maxColors = 8, maxSubdiv = 0, paintMode = method.code)
            val copy = parseThreeMf("Dice", bytes, null).single()
            assertTrue(abs(volume(copy) - 1e-6f) < 1e-9f, "The cube has ${volume(copy)} m3")
            val colors = assertNotNull(copy.triangleColors)
            assertEquals(SIDES.toSet(), colors.toSet(), "$method")
            assertTrue(SIDES.all { side -> colors.count { it == side } == 2 }, "$method")
        }
    }
}
