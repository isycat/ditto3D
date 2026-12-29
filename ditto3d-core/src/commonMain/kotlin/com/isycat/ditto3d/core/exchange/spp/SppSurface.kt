package com.isycat.ditto3d.core.exchange.spp

import com.isycat.ditto3d.core.Vec3
import kotlin.math.abs
import kotlin.math.sqrt

private const val VECTOR = 3

/** A place on the model, and where that is on the texture. [textureScale] is how long a side of the texture is on the model there. */
internal class SurfaceHit(
    val position: Vec3,
    val normal: Vec3,
    val u: Float,
    val v: Float,
    val textureScale: Float,
    /** Which triangle of the model it is on, if it isn't on a flat texture. */
    val triangle: Int = -1,
)

/** Where a ray meets a triangle: how far away, and how much the second and third corner count there. */
internal class TriangleHit(val triangle: Int, val distance: Float, val b: Float, val c: Float)

/** All triangles of the model with their vertices. */
internal class SppTriangles(scene: SppScene) {
    // Where the model stood, and how large it was, before it was fitted into a ball of radius 1.
    val modelCenter = Vec3(scene.center[0], scene.center[1], scene.center[2])
    val modelRadius: Float = scene.radius

    /** Which material slot each triangle belongs to. */
    val materials: IntArray

    /** The three vertices of each triangle. */
    val corners: IntArray
    val positions: FloatArray
    val normals: FloatArray
    private val uvs: FloatArray

    val count: Int get() = materials.size

    init {
        val vertexCount = scene.meshes.sumOf { it.positions.size / VECTOR }
        val triangleCount = scene.meshes.sumOf { it.triangles.size / VECTOR }
        positions = FloatArray(vertexCount * VECTOR)
        normals = FloatArray(vertexCount * VECTOR)
        uvs = FloatArray(vertexCount * 2)
        corners = IntArray(triangleCount * VECTOR)
        materials = IntArray(triangleCount)
        var vertex = 0
        var triangle = 0
        for (mesh in scene.meshes) {
            mesh.positions.copyInto(positions, vertex * VECTOR)
            mesh.normals.copyInto(normals, vertex * VECTOR)
            mesh.uvs.copyInto(uvs, vertex * 2)
            for (i in mesh.triangles.indices) corners[triangle * VECTOR + i] = mesh.triangles[i] + vertex
            materials.fill(mesh.material, triangle, triangle + mesh.triangles.size / VECTOR)
            vertex += mesh.positions.size / VECTOR
            triangle += mesh.triangles.size / VECTOR
        }
    }

    fun position(vertex: Int) = Vec3(positions[vertex * VECTOR], positions[vertex * VECTOR + 1], positions[vertex * VECTOR + 2])

    fun normal(vertex: Int) = Vec3(normals[vertex * VECTOR], normals[vertex * VECTOR + 1], normals[vertex * VECTOR + 2])

    fun u(vertex: Int): Float = uvs[vertex * 2]

    fun v(vertex: Int): Float = uvs[vertex * 2 + 1]

    /** The normal of a whole triangle, on the side that the normals of its corners are on. */
    fun flatNormal(triangle: Int): Vec3 {
        val at = triangle * VECTOR
        val a = position(corners[at])
        val flat = (position(corners[at + 1]) - a).cross(position(corners[at + 2]) - a).normalized()
        val outside = normal(corners[at]) + normal(corners[at + 1]) + normal(corners[at + 2])
        return if (flat.dot(outside) < 0f) flat * -1f else flat
    }

    private fun between(at: TriangleHit, value: (Int) -> Float): Float {
        val first = at.triangle * VECTOR
        return value(corners[first]) * (1f - at.b - at.c) + value(corners[first + 1]) * at.b + value(corners[first + 2]) * at.c
    }

    fun textureU(at: TriangleHit): Float = between(at, ::u)

    fun textureV(at: TriangleHit): Float = between(at, ::v)

    /** For each triangle, one that stands for the whole part of the model that is joined to it by corners in the same places. */
    val parts: IntArray by lazy {
        val joined = IntArray(count) { it }

        fun first(triangle: Int): Int {
            var at = triangle
            while (joined[at] != at) {
                joined[at] = joined[joined[at]]
                at = joined[at]
            }
            return at
        }
        val seen = HashMap<Vec3, Int>()
        for (corner in corners.indices) {
            val triangle = corner / VECTOR
            // Adding 0 makes one number of 0 and -0.
            val other = seen.getOrPut(position(corners[corner]) + Vec3.ZERO) { triangle }
            joined[first(triangle)] = first(other)
        }
        IntArray(count, ::first)
    }

    /** How long a side of the texture is on the model, on average over some [triangles]. */
    fun textureScale(triangles: Iterable<Int>): Float {
        var onModel = 0.0
        var onTexture = 0.0
        for (triangle in triangles) {
            val a = corners[triangle * VECTOR]
            val b = corners[triangle * VECTOR + 1]
            val c = corners[triangle * VECTOR + 2]
            onModel += (position(b) - position(a)).cross(position(c) - position(a)).length()
            onTexture += abs((u(b) - u(a)) * (v(c) - v(a)) - (v(b) - v(a)) * (u(c) - u(a)))
        }
        return if (onTexture > 0.0) sqrt(onModel / onTexture).toFloat() else 0f
    }

    /** How long a side of the texture is on the model on a single [triangle]. */
    fun textureScale(triangle: Int): Float {
        val base = triangle * VECTOR
        val a = corners[base]
        val b = corners[base + 1]
        val c = corners[base + 2]
        val onModel = (position(b) - position(a)).cross(position(c) - position(a)).length().toDouble()
        val onTexture = abs((u(b) - u(a)) * (v(c) - v(a)) - (v(b) - v(a)) * (u(c) - u(a))).toDouble()
        return if (onTexture > 0.0) sqrt(onModel / onTexture).toFloat() else 0f
    }

    fun smoothNormal(at: TriangleHit): Vec3 {
        val first = at.triangle * VECTOR
        val sum = normal(corners[first]) * (1f - at.b - at.c) + normal(corners[first + 1]) * at.b + normal(corners[first + 2]) * at.c
        val smooth = sum.normalized()
        return if (smooth == Vec3.ZERO) flatNormal(at.triangle) else smooth
    }
}

/** Looks for the first of the [triangles] that a ray from [origin] along [direction] meets. It is asked so often that it makes no objects. */
private class SppRay(private val triangles: SppTriangles, private val origin: Vec3, private val direction: Vec3) {
    // By these, a box is found without a division. Along a side, the ray is beside the box or not.
    private val perX = 1f / direction.x
    private val perY = 1f / direction.y
    private val perZ = 1f / direction.z
    private var triangle = -1
    private var place = -1
    private var distance = Float.POSITIVE_INFINITY
    private var b = 0f
    private var c = 0f

    /** Where the ray is within the box that is looked at. */
    private var near = 0f
    private var far = 0f

    val hit: TriangleHit? get() = if (triangle < 0) null else TriangleHit(triangle, distance, b, c)

    /** Whether something that is so far [away] can still be the first. */
    fun reaches(away: Float): Boolean = away <= distance

    /** How far away the ray enters the box that starts at [box] in [boxes], or infinity if it is of no use to look there. */
    fun enters(boxes: FloatArray, box: Int): Float {
        near = 0f
        far = distance
        narrow(boxes[box], boxes[box + VECTOR], origin.x, perX)
        narrow(boxes[box + 1], boxes[box + VECTOR + 1], origin.y, perY)
        narrow(boxes[box + 2], boxes[box + VECTOR + 2], origin.z, perZ)
        return if (near <= far) near else Float.POSITIVE_INFINITY
    }

    private fun narrow(low: Float, high: Float, start: Float, per: Float) {
        if (abs(per) > MOST_PER) {
            if (start < low || start > high) far = -1f
            return
        }
        val one = (low - start) * per
        val other = (high - start) * per
        near = maxOf(near, minOf(one, other))
        far = minOf(far, maxOf(one, other))
    }

    /** After Moeller and Trumbore. Of triangles that are equally far away, the one with the lowest [at] counts. */
    fun meet(index: Int, at: Int) {
        val positions = triangles.positions
        val first = triangles.corners[index * VECTOR] * VECTOR
        val second = triangles.corners[index * VECTOR + 1] * VECTOR
        val third = triangles.corners[index * VECTOR + 2] * VECTOR
        val abX = positions[second] - positions[first]
        val abY = positions[second + 1] - positions[first + 1]
        val abZ = positions[second + 2] - positions[first + 2]
        val acX = positions[third] - positions[first]
        val acY = positions[third + 1] - positions[first + 1]
        val acZ = positions[third + 2] - positions[first + 2]
        val pX = direction.y * acZ - direction.z * acY
        val pY = direction.z * acX - direction.x * acZ
        val pZ = direction.x * acY - direction.y * acX
        val determinant = abX * pX + abY * pY + abZ * pZ
        if (determinant == 0f) return
        val invDet = 1f / determinant
        val sX = origin.x - positions[first]
        val sY = origin.y - positions[first + 1]
        val sZ = origin.z - positions[first + 2]
        val b = (sX * pX + sY * pY + sZ * pZ) * invDet
        // Beside the triangle, or along it, where the division gives no number.
        if (b < -EDGE || b > 1f + 2 * EDGE) return
        val qX = sY * abZ - sZ * abY
        val qY = sZ * abX - sX * abZ
        val qZ = sX * abY - sY * abX
        val c = (direction.x * qX + direction.y * qY + direction.z * qZ) * invDet
        if (c < -EDGE || b + c > 1f + EDGE) return
        val away = (acX * qX + acY * qY + acZ * qZ) * invDet
        val isNearer = away < distance || (away == distance && at < place)
        if (away > 0f && isNearer) {
            triangle = index
            place = at
            distance = away
            this.b = b
            this.c = c
        }
    }

    private companion object {
        const val EDGE = 1e-6f
        const val MOST_PER = 1e12f
    }
}

/** The triangles of the model in a tree of boxes, to find what a ray meets and what lies near a point. */
internal class SppSurface(
    val triangles: SppTriangles,
    /** The order in which the tree's leaves name the triangles. It has only those that can be found. */
    private val order: IntArray = IntArray(triangles.count) { it },
) {
    private val boxes = FloatArray(maxOf(1, 2 * order.size) * BOX)

    /** For a leaf, its first place in [order]. For a branch, the node of its second half; the first one follows directly. */
    private val links = IntArray(maxOf(1, 2 * order.size))

    /** How many triangles a leaf has, or 0 for a branch. */
    private val counts = IntArray(maxOf(1, 2 * order.size))
    private var nodes = 0

    init {
        if (order.isNotEmpty()) build(0, order.size)
    }

    private fun build(from: Int, to: Int): Int {
        val node = nodes++
        val box = node * BOX
        for (axis in 0 until VECTOR) {
            boxes[box + axis] = Float.POSITIVE_INFINITY
            boxes[box + VECTOR + axis] = Float.NEGATIVE_INFINITY
        }
        for (i in from until to) {
            for (corner in 0 until VECTOR) {
                val vertex = triangles.corners[order[i] * VECTOR + corner] * VECTOR
                for (axis in 0 until VECTOR) {
                    boxes[box + axis] = minOf(boxes[box + axis], triangles.positions[vertex + axis])
                    boxes[box + VECTOR + axis] = maxOf(boxes[box + VECTOR + axis], triangles.positions[vertex + axis])
                }
            }
        }
        if (to - from <= LEAF) {
            links[node] = from
            counts[node] = to - from
            return node
        }
        val axis = (0 until VECTOR).maxBy { boxes[box + VECTOR + it] - boxes[box + it] }
        val middle = (from + to) / 2
        splitAt(from, to - 1, middle, axis)
        build(from, middle)
        links[node] = build(middle, to)
        return node
    }

    /** Moves triangles until those before [middle] lie before those behind it along [axis]. */
    private fun splitAt(first: Int, last: Int, middle: Int, axis: Int) {
        var low = first
        var high = last
        while (low < high) {
            val pivot = center(order[(low + high) / 2], axis)
            var i = low
            var j = high
            while (i <= j) {
                while (center(order[i], axis) < pivot) i++
                while (center(order[j], axis) > pivot) j--
                if (i <= j) {
                    val kept = order[i]
                    order[i++] = order[j]
                    order[j--] = kept
                }
            }
            if (middle <= j) {
                high = j
            } else if (middle >= i) {
                low = i
            } else {
                return
            }
        }
    }

    private fun center(triangle: Int, axis: Int): Float {
        val base = triangle * VECTOR
        val pos = triangles.positions
        val corners = triangles.corners
        return pos[corners[base] * VECTOR + axis] +
            pos[corners[base + 1] * VECTOR + axis] +
            pos[corners[base + 2] * VECTOR + axis]
    }

    /** The first place where a ray from [origin] along [direction] meets the model. */
    fun cast(origin: Vec3, direction: Vec3): SurfaceHit? {
        val ray = SppRay(triangles, origin, direction)
        search(ray)
        val found = ray.hit ?: return null
        val normal = triangles.smoothNormal(found)
        val facing = if (normal.dot(direction) > 0f) normal * -1f else normal
        return SurfaceHit(
            position = origin + direction * found.distance,
            normal = facing,
            u = triangles.textureU(found),
            v = triangles.textureV(found),
            textureScale = triangles.textureScale(found.triangle),
            triangle = found.triangle,
        )
    }

    /** Shows [ray] every triangle that it might meet first. */
    private fun search(ray: SppRay) {
        val stack = IntArray(STACK)
        val distances = FloatArray(STACK)
        var depth = if (nodes == 0 || ray.enters(boxes, 0).isInfinite()) 0 else 1
        while (depth > 0) {
            val node = stack[--depth]
            // Something nearer may have been met since the box was put there.
            if (!ray.reaches(distances[depth])) continue
            if (counts[node] > 0) {
                for (i in links[node] until links[node] + counts[node]) ray.meet(order[i], i)
                continue
            }
            val one = ray.enters(boxes, (node + 1) * BOX)
            val other = ray.enters(boxes, links[node] * BOX)
            val second = links[node]
            // The nearer half is looked at first, so that most others needn't be.
            val isSecondNearer = other < one
            val further = if (isSecondNearer) one else other
            if (further.isFinite()) {
                stack[depth] = if (isSecondNearer) node + 1 else second
                distances[depth++] = further
            }
            val nearer = minOf(one, other)
            if (nearer.isFinite()) {
                stack[depth] = if (isSecondNearer) second else node + 1
                distances[depth++] = nearer
            }
        }
    }

    /** Gives [visit] every triangle whose box comes within [radius] of [center]. */
    fun eachNear(center: Vec3, radius: Float, visit: (Int) -> Unit) =
        eachTriangle({ distanceSquared(it, center) <= radius * radius }, visit)

    /** Goes down the tree wherever [enters] agrees. */
    private inline fun eachTriangle(enters: (Int) -> Boolean, visit: (Int) -> Unit) {
        val stack = IntArray(STACK)
        var depth = if (nodes == 0) 0 else 1
        while (depth > 0) {
            val node = stack[--depth]
            if (!enters(node)) continue
            if (counts[node] == 0) {
                stack[depth++] = links[node]
                stack[depth++] = node + 1
            }
            for (i in links[node] until links[node] + counts[node]) visit(order[i])
        }
    }

    private fun distanceSquared(node: Int, point: Vec3): Float {
        val base = node * BOX
        val dx = maxOf(boxes[base] - point.x, point.x - boxes[base + VECTOR], 0f)
        val dy = maxOf(boxes[base + 1] - point.y, point.y - boxes[base + VECTOR + 1], 0f)
        val dz = maxOf(boxes[base + 2] - point.z, point.z - boxes[base + VECTOR + 2], 0f)
        return dx * dx + dy * dy + dz * dz
    }

    private companion object {
        const val STACK = 128
        const val BOX = 6
        const val LEAF = 4
    }
}
