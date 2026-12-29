package com.isycat.ditto3d.editor

import com.isycat.ditto3d.core.Vec3
import com.isycat.ditto3d.kernel.RayHit
import com.isycat.ditto3d.kernel.RayQuery
import kotlin.math.abs

/** One place the pointer passed: the ray under it, the pen there, and how far apart that pen's dabs sit. */
internal data class PaintSample(val ray: RayQuery, val pen: PaintPen, val radius: Float, val spacing: Float)

/** The first dab of a stroke that waits for the way it goes. A click without a way lays it at the end. */
internal data class WaitingDab(val at: Vec3, val triIndex: Int, val pen: PaintPen)

/** Where a stroke has got to: the ray it ended on, what that hit (null off the mesh), and how far it went since its last dab. */
internal data class PaintPathEnd(
    val ray: RayQuery,
    val hit: Vec3?,
    val sinceDab: Float = 0f,
    val lastDab: Vec3? = hit,
    val waiting: WaitingDab? = null,
)

/**
 * Dabs in a row that one pen setting paints. [from] is the dab before them, or null where the stroke lands on the mesh. [landings] has the
 * way the stroke goes at each dab that lands, by its place in [points]: the dab before it lies on another part, or there is none.
 */
internal data class PaintRun(
    val points: List<Vec3>,
    val pen: PaintPen,
    val triIndex: Int,
    val from: Vec3?,
    val landings: Map<Int, Vec3> = emptyMap(),
)

internal data class PaintTrace(val runs: List<PaintRun>, val end: PaintPathEnd, val lastHit: RayHit?)

/**
 * Lays a stroke's dabs on the mesh along the path the pointer took.
 *
 * Dabs sit an even [PaintSample.spacing] apart however fast the pointer went. The stroke follows the surface, rather
 * than the straight line between two hits, and stops where the pointer leaves the mesh or jumps to a part behind, so
 * it does not paint what lies between. The browser's scene worker does the same in `paint-path.mjs`; keep them alike.
 *
 * With [everyDab] false a tool acts once where the path ends instead.
 */
internal fun tracePaintPath(
    start: PaintPathEnd,
    samples: List<PaintSample>,
    everyDab: Boolean = true,
    cast: (RayQuery) -> RayHit?,
): PaintTrace = PaintPathTracer(start, everyDab, cast).trace(samples)

private class PathNode(val ray: RayQuery, val hit: RayHit?, val pos: Vec3?)

private class PaintPathTracer(private val start: PaintPathEnd, private val everyDab: Boolean, private val cast: (RayQuery) -> RayHit?) {
    private class MutableRun(
        val points: ArrayList<Vec3>,
        val pen: PaintPen,
        var triIndex: Int,
        val from: Vec3?,
        var landings: HashMap<Int, Vec3>? = null,
    ) {
        fun toPaintRun(): PaintRun = PaintRun(points, pen, triIndex, from, landings ?: emptyMap())
    }

    private val runs = ArrayList<MutableRun>()
    private var sinceDab = start.sinceDab
    private var lastDab = start.lastDab

    /** The strands of surface under the way being followed, and the brush [radius] that says how closely to follow it. */
    private class Way(val radius: Float, val strands: MutableList<ArrayList<PathNode>>)

    fun trace(samples: List<PaintSample>): PaintTrace {
        var at = PathNode(start.ray, null, start.hit)
        for (sample in samples) {
            val next = nodeAt(sample.ray)
            val strands = arrayListOf(ArrayList(listOf(at).filter { it.pos != null }))
            follow(at, next, MAX_SPLITS, Float.MAX_VALUE, Way(sample.radius, strands))
            layDabs(strands, sample, next.hit?.triIndex ?: 0, at.ray)
            at = next
        }
        return PaintTrace(runs.map { it.toPaintRun() }, PaintPathEnd(at.ray, at.pos, sinceDab, lastDab), at.hit)
    }

    private fun nodeAt(ray: RayQuery): PathNode {
        val hit = cast(ray)
        return PathNode(ray, hit, hit?.let { Vec3(it.posX, it.posY, it.posZ) })
    }

    /** Adds the surface between [a] and [b] to the last strand of [way], and begins a new one wherever the surface breaks off. */
    private fun follow(a: PathNode, b: PathNode, splits: Int, wider: Float, way: Way) {
        val from = a.pos
        val to = b.pos
        val gap = if (from != null && to != null) (to - from).length() else Float.MAX_VALUE
        val offMesh = from == null && to == null
        val done = splits == 0 || gap <= way.radius * CLOSE_RADII || (offMesh && splits <= MAX_SPLITS - OFF_MESH_SPLITS)
        if (!done) {
            val middle = nodeAt(midway(a.ray, b.ray))
            if (!isStraight(a, middle, b, splits, way.radius)) {
                follow(a, middle, splits - 1, gap, way)
                follow(middle, b, splits - 1, gap, way)
                return
            }
        }
        // Halving the way halves the gap on one surface, however steep, but not from one part to another.
        val joined = gap <= way.radius * CLOSE_RADII || (gap < Float.MAX_VALUE && gap <= wider * SAME_SURFACE_RATIO)
        if (to == null || !joined) way.strands.add(arrayListOf())
        if (to != null) way.strands.last().add(b)
    }

    /** Whether the surface runs straight from [a] to [b]. Only the last [splits] ask, where a brush is so small that it would split on and on. */
    private fun isStraight(a: PathNode, middle: PathNode, b: PathNode, splits: Int, radius: Float): Boolean {
        val from = a.pos?.takeIf { splits <= FINE_SPLITS } ?: return false
        val to = b.pos ?: return false
        return (middle.pos ?: return false).awayFrom(from, to) <= radius * STRAIGHT_RADII
    }

    private fun layDabs(nodes: List<List<PathNode>>, sample: PaintSample, triIndex: Int, before: RayQuery) {
        val strands = nodes.map { strand -> strand.mapNotNull { it.pos } }
        val length = strands.sumOf { lengthOf(it).toDouble() }.toFloat()
        // A fast stroke gets fewer dabs, but never so few that they come apart.
        val sparse = minOf(length / MAX_DABS_PER_SAMPLE, sample.radius * CLOSE_RADII)
        val spacing = maxOf(sample.spacing, sparse, length / MOST_DABS_PER_SAMPLE)
        strands.forEachIndexed { i, strand ->
            if (strand.isEmpty()) return@forEachIndexed
            // The first strand goes on from the stroke so far; any other lands on the mesh, with a dab where it does.
            val landing = i > 0
            val way = if (landing) nodes[i].first().wayAlong(before, sample.ray) else null
            val from = if (landing) null else lastDab
            addRun(dabsAlong(strand, spacing, landing), sample.pen, triIndex, from, way)
        }
    }

    private fun lengthOf(strand: List<Vec3>): Float {
        var sum = 0f
        for (i in 1 until strand.size) sum += (strand[i] - strand[i - 1]).length()
        return sum
    }

    private fun dabsAlong(strand: List<Vec3>, spacing: Float, landing: Boolean): ArrayList<Vec3> {
        val dabs = ArrayList<Vec3>()
        if (landing) {
            dabs.add(strand.first())
            sinceDab = 0f
        }
        for (i in 1 until strand.size) {
            val from = strand[i - 1]
            val step = strand[i] - from
            val length = step.length()
            var along = spacing - sinceDab
            while (along <= length) {
                dabs.add(from + step * (along / length).coerceIn(0f, 1f))
                along += spacing
            }
            sinceDab = (length - (along - spacing)).coerceAtLeast(0f)
        }
        return dabs
    }

    private fun addRun(dabs: ArrayList<Vec3>, pen: PaintPen, triIndex: Int, from: Vec3?, landingWay: Vec3?) {
        if (dabs.isEmpty()) return
        lastDab = dabs.last()
        val previous = runs.lastOrNull()
        when {
            !everyDab -> {
                runs.clear()
                runs.add(MutableRun(arrayListOf(dabs.last()), pen, triIndex, null))
            }
            previous != null && previous.pen == pen && previous.points.size + dabs.size <= MAX_RUN_DABS -> {
                val baseIndex = previous.points.size
                previous.points.addAll(dabs)
                previous.triIndex = triIndex
                if (landingWay != null) {
                    val map = previous.landings ?: HashMap<Int, Vec3>().also { previous.landings = it }
                    map[baseIndex] = landingWay
                }
            }
            else -> {
                val landings = landingWay?.let { hashMapOf(0 to it) }
                runs.add(MutableRun(dabs, pen, triIndex, from, landings))
            }
        }
    }
}

/** How far a point is from the line between [a] and [b]. */
private fun Vec3.awayFrom(a: Vec3, b: Vec3): Float {
    val way = b - a
    val along = way.dot(way)
    val share = if (along > 0f) ((this - a).dot(way) / along).coerceIn(0f, 1f) else 0f
    return (this - (a + way * share)).length()
}

/** The way along the surface here for a pointer that goes from the ray [a] to [b], or null where the surface is seen from its edge. */
private fun PathNode.wayAlong(a: RayQuery, b: RayQuery): Vec3? {
    val at = hit ?: return null
    val seen = Vec3(b.ox - a.ox, b.oy - a.oy, b.oz - a.oz) + Vec3(b.dx - a.dx, b.dy - a.dy, b.dz - a.dz) * at.t
    val normal = Vec3(at.normX, at.normY, at.normZ)
    val into = Vec3(ray.dx, ray.dy, ray.dz)
    val facing = into.dot(normal)
    if (abs(facing) < LEAST_FACING) return null
    return (seen - into * (seen.dot(normal) / facing)).takeIf { it.length() > 0f }
}

/** The ray halfway between two that the same camera sent: they share an origin in perspective and a direction without it. */
private fun midway(a: RayQuery, b: RayQuery): RayQuery {
    val dir = Vec3(a.dx + b.dx, a.dy + b.dy, a.dz + b.dz).normalized()
    return RayQuery((a.ox + b.ox) * HALF, (a.oy + b.oy) * HALF, (a.oz + b.oz) * HALF, dir.x, dir.y, dir.z, b.tMax)
}

private const val HALF = 0.5f
private const val MAX_SPLITS = 9

/** The last splits, which only follow a surface that bends. */
private const val FINE_SPLITS = 3
private const val STRAIGHT_RADII = 0.2f
private const val OFF_MESH_SPLITS = 3
private const val LEAST_FACING = 1e-3f
private const val CLOSE_RADII = 0.5f
private const val SAME_SURFACE_RATIO = 0.75f
private const val MAX_DABS_PER_SAMPLE = 192f
private const val MOST_DABS_PER_SAMPLE = 4096f
private const val MAX_RUN_DABS = 256
