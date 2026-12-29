package com.isycat.ditto3d.core

import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ProjectPaintTest {
    @Test
    fun preservesLegacyScenesAndBindsStacksByOrdinal() {
        val scene = ByteArray(48)
        assertNull(read(scene))
        val first = ProjectLayerInfo(0, 3, mapOf(2 to FillLayerConfig(metallic = .7f)))
        val second = ProjectLayerInfo(2, 1, emptyMap())
        val index = ProjectPaint(listOf(first, second), listOf("Patina"))
        val bytes = scene + byteArrayOf(1, 2, 3, 4) + index.tail()
        val restored = checkNotNull(read(bytes))
        assertEquals(index, restored.index)
        assertEquals(scene.size.toLong(), restored.offset)
        assertContentEquals(scene, bytes.copyOf(scene.size))
        assertContentEquals(byteArrayOf(1, 2, 3, 4), bytes.copyOfRange(scene.size, scene.size + 4))
        bytes[bytes.size - 9] = -1
        assertFailsWith<IllegalArgumentException> { read(bytes) }
    }

    @Test
    fun roundTripsModifiersAndGeoGraphWithoutPaintStacks() {
        val scene = ByteArray(48) { it.toByte() }
        val mods = mapOf(
            0 to listOf(
                SavedModifierSlot(kind = 0, enabled = true, collapsed = false, params = listOf(2f)),
                SavedModifierSlot(kind = 2, enabled = false, collapsed = true, params = listOf(0.08f, -0.5f)),
            ),
        )
        val graph = SavedGeoNodesGraph(
            nodes = listOf(
                SavedGeoNode(id = 1, kind = 0, x = 24f, y = 40f, params = listOf(1.5f)),
                SavedGeoNode(id = 2, kind = 15, x = 260f, y = 40f, in0 = 1, params = listOf(2f)),
            ),
            outputNodeId = 2,
            selectedNodeId = 2,
            targetMeshOrdinal = 0,
            nextNodeId = 3,
            outputX = 500f,
            outputY = 40f,
            autoEvaluate = false,
        )
        val index = ProjectPaint(emptyList(), emptyList(), modifiers = mods, geoGraph = graph)
        val bytes = scene + index.tail()
        val restored = checkNotNull(read(bytes))
        assertEquals(index, restored.index)
        assertEquals(scene.size.toLong(), restored.offset)
        assertContentEquals(scene, bytes.copyOf(scene.size))
    }

    @Test
    fun aProjectFromALaterVersionSaysSo() {
        val later = ProjectPaint.FORMAT + 1
        // Nothing but the format has to be known here: this has no valid stacks.
        val index = """{"stacks":"elsewhere","format":$later}""".encodeToByteArray()
        val footer = ProjectPaint().tail().takeLast(12).toByteArray()
        footer[0] = index.size.toByte()
        footer[1] = 0
        assertEquals(later, assertFailsWith<NewerProjectException> { read(ByteArray(48) + index + footer) }.format)
    }

    @Test
    fun paintBeyondTwoGigabytesIsFound() {
        val paint = 5L shl 30
        val index = ProjectPaint(listOf(ProjectLayerInfo(0, paint, emptyMap())))
        val tail = index.tail()
        val source = object : ProjectSource {
            override val size = 48 + paint + tail.size
            override suspend fun read(offset: Long, count: Int): ByteArray {
                val from = (offset - 48 - paint).toInt()
                return tail.copyOfRange(from, from + count)
            }
        }
        assertEquals(PaintedScene(index, 48L), read(source))
    }

    @Test
    fun picturesStandBeforeThePaint() {
        val pictures = listOf(SavedPicture("a.png", 5), SavedPicture("b.png", 2))
        val sets = mapOf(1 to listOf(SavedTextureSet(baseColor = 1), SavedTextureSet(normal = 0)))
        val index = ProjectPaint(listOf(ProjectLayerInfo(0, 3, emptyMap())), pictures = pictures, textures = sets)
        val restored = checkNotNull(read(ByteArray(48 + 10) + index.tail()))
        assertEquals(PaintedScene(index, 48L), restored)
        assertEquals(55L, restored.stacksOffset)
        val missing = index.copy(textures = mapOf(1 to listOf(SavedTextureSet(baseColor = 2))))
        assertFailsWith<IllegalArgumentException> { read(ByteArray(48 + 10) + missing.tail()) }
    }

    @Test
    fun objectsSurvive() {
        val plane = ConstructionData.Plane(Vec3(1f, 2f, 3f), Vec3.UNIT_Y, extent = 4f)
        val bone = SavedBone(2, "Tip", parent = 0, pose = Vec3(10f, 0f, 0f))
        val index = ProjectPaint(
            objects = listOf(
                SavedObject("Group", SceneObjectKind.Group, locked = true),
                SavedObject("Cube", mesh = 0, parent = 0, visible = false),
                SavedObject("Plane", SceneObjectKind.ConstructionPlane, construction = plane),
                SavedObject("Rig", SceneObjectKind.Skeleton, target = 1, skeleton = SavedSkeleton(0, listOf(bone))),
            ),
            organic = mapOf(0 to OrganicObjectData.Metaball(MetaballFieldSpec(listOf(MetaballElementSpec())))),
            faceGroupNames = mapOf(0 to mapOf(3 to "Sleeve")),
        )
        assertEquals(index, checkNotNull(read(ByteArray(48) + index.tail())).index)
    }

    private fun read(bytes: ByteArray) = read(ByteArraySource(bytes))

    /** Nothing in here really waits. */
    private fun read(source: ProjectSource): PaintedScene? {
        var result: Result<PaintedScene?>? = null
        suspend { ProjectPaint.read(source) }.startCoroutine(Continuation(EmptyCoroutineContext) { result = it })
        return checkNotNull(result).getOrThrow()
    }
}
