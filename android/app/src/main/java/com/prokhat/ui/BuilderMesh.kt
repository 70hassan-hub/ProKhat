// SPDX-License-Identifier: MIT OR Apache-2.0
package com.prokhat.ui

import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.*

internal data class Vertex(val x: Float, val y: Float)
internal data class ShapeLayer(val color: Int, val cells: Set<Int> = emptySet(),
                               val visible: Boolean = true, val symmetry: Int = 1)
/** What a region takes in a set of them, about. */
internal const val CELL_BYTES = 48L
internal enum class Combine { ADD, SUBTRACT, INTERSECT, XOR;
    fun apply(a: Set<Int>, b: Set<Int>): Set<Int> = when (this) {
        ADD -> a + b
        SUBTRACT -> a - b
        INTERSECT -> a.intersect(b)
        XOR -> (a - b) + (b - a)
    }
}

internal class BuilderMesh(val points: List<Vertex>, val edges: List<IntArray>,
                           val faces: List<List<IntArray>>) {
    /** The memory it takes, about. */
    val bytes = points.size * 24L + edges.size * 28L + faces.sumOf { rings -> rings.sumOf { it.size * 4L + 24 } }
    private val bounds = faces.map { rings ->
        val ids = rings.first()
        floatArrayOf(ids.minOf { points[it].x }, ids.minOf { points[it].y },
            ids.maxOf { points[it].x }, ids.maxOf { points[it].y })
    }
    private fun contains(rings: List<IntArray>, x: Float, y: Float): Boolean {
        var inside = false
        for (ring in rings) {
            var a = points[ring.last()]
            for (id in ring) {
                val b = points[id]
                if ((a.y > y) != (b.y > y) && x < (b.x-a.x)*(y-a.y)/(b.y-a.y)+a.x) inside = !inside
                a = b
            }
        }
        return inside
    }
    fun hit(p: Vertex): Int = bounds.indices.firstOrNull { i ->
        val b = bounds[i]
        p.x >= b[0] && p.y >= b[1] && p.x <= b[2] && p.y <= b[3] && contains(faces[i], p.x, p.y)
    } ?: -1

    // Test the open intervals between successive boundary crossings, including
    // skinny cells that lie entirely between two historical stylus samples.
    fun sweep(from: Vertex, to: Vertex, add: (Int) -> Unit) {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val ts = arrayListOf(0f, 1f)
        val left = min(from.x, to.x)
        val top = min(from.y, to.y)
        val right = max(from.x, to.x)
        val bottom = max(from.y, to.y)
        for (e in edges) {
            val a = points[e[0]]
            val b = points[e[1]]
            if (max(a.x,b.x)<left || min(a.x,b.x)>right || max(a.y,b.y)<top || min(a.y,b.y)>bottom) continue
            val ux = b.x-a.x
            val uy = b.y-a.y
            val det = dx*uy - dy*ux
            if (abs(det) < 1e-8f) continue
            val x = a.x-from.x
            val y = a.y-from.y
            val t = (x*uy-y*ux)/det
            val u = (x*dy-y*dx)/det
            if (t>0 && t<1 && u in 0f..1f) ts.add(t)
        }
        ts.sort()
        for (i in 1 until ts.size) {
            if (ts[i]-ts[i-1] < 1e-6f) continue
            val t = (ts[i]+ts[i-1])*0.5f
            val id = hit(Vertex(from.x+t*dx,from.y+t*dy))
            if (id >= 0) add(id)
        }
    }

    /**
     * Places spread over each region, to tell how much of it the pen has covered: x, y, x, y. Too thin
     * for the net to catch, a region is known by its edge. No more than 64, one bit each.
     */
    private val places by lazy {
        faces.mapIndexed { i,rings ->
            val b = bounds[i]
            val inside = mutableListOf<Float>()
            for (row in 0 until 7) for (col in 0 until 7) {
                val x = b[0]+(b[2]-b[0])*(col+.5f)/7
                val y = b[1]+(b[3]-b[1])*(row+.5f)/7
                if (contains(rings,x,y)) { inside.add(x);inside.add(y) }
            }
            if (inside.size < 12) {
                inside.clear()
                val ring = rings.first()
                for (k in ring.indices step (ring.size+31)/32) {
                    val p = points[ring[k]]
                    val q = points[ring[(k+1)%ring.size]]
                    inside.add(p.x);inside.add(p.y)
                    inside.add((p.x+q.x)/2);inside.add((p.y+q.y)/2)
                }
            }
            inside.toFloatArray()
        }
    }
    /** What a stroke has covered so far, for [cover]. */
    fun uncovered() = LongArray(faces.size)

    /**
     * Regions at least half under a round tip of [radius], counting all the stroke's pieces told to
     * the same [covered]. The pen's own path only crosses some of a dense grid's regions, and would
     * leave notches beside it.
     */
    fun cover(from: Vertex, to: Vertex, radius: Float, covered: LongArray, add: (Int) -> Unit) {
        val dx = to.x - from.x
        val dy = to.y - from.y
        val l = dx*dx + dy*dy
        val left = min(from.x,to.x)-radius
        val top = min(from.y,to.y)-radius
        val right = max(from.x,to.x)+radius
        val bottom = max(from.y,to.y)+radius
        for (i in faces.indices) {
            val b = bounds[i]
            if (b[0]>right || b[2]<left || b[1]>bottom || b[3]<top) continue
            val at = places[i]
            for (k in 0 until at.size/2) {
                val x = at[2*k]-from.x
                val y = at[2*k+1]-from.y
                val t = if (l > 0f) ((x*dx+y*dy)/l).coerceIn(0f,1f) else 0f
                if (hypot(x-t*dx,y-t*dy) <= radius) covered[i] = covered[i] or (1L shl k)
            }
            if (covered[i].countOneBits()*4 >= at.size) add(i)
        }
    }

    // Opposite half edges cancel, so the SVG contains the union boundary,
    // not an overlapping stack of individually painted grid cells.
    fun contours(selected: Set<Int>): List<IntArray> {
        val outgoing = linkedMapOf<Int,MutableSet<Int>>()
        for (id in selected) for (ring in faces[id]) {
            var a = ring.last()
            for (b in ring) {
                val reverse = outgoing[b]
                if (reverse != null && reverse.remove(a)) {
                    if (reverse.isEmpty()) outgoing.remove(b)
                } else outgoing.getOrPut(a) { linkedSetOf() }.add(b)
                a = b
            }
        }
        val paths = mutableListOf<IntArray>()
        while (outgoing.isNotEmpty()) {
            val start = outgoing.keys.first()
            var a = start
            val loop = mutableListOf<Int>()
            do {
                loop.add(a)
                val next = outgoing.getValue(a)
                val b = next.first()
                next.remove(b)
                if (next.isEmpty()) outgoing.remove(a)
                a = b
            } while (a != start)
            if (loop.size >= 3) paths.add(loop.toIntArray())
        }
        return paths
    }

    fun moved(index: Int, to: Vertex) =
        BuilderMesh(points.toMutableList().also { it[index] = to }, edges, faces)

    fun encode(): JSONObject {
        fun ints(a: IntArray) = JSONArray().apply { for (v in a) put(v) }
        return JSONObject()
            .put("points", JSONArray().apply { points.forEach { put(JSONArray().put(it.x.toDouble()).put(it.y.toDouble())) } })
            .put("edges", JSONArray().apply { edges.forEach { put(ints(it)) } })
            .put("faces", JSONArray().apply { faces.forEach { rings ->
                put(JSONArray().apply { rings.forEach { put(ints(it)) } })
            } })
    }

    companion object {
        fun read(data: JSONObject): BuilderMesh {
            fun <T> JSONArray.mapArrays(block: (JSONArray) -> T) = List(length()) { block(getJSONArray(it)) }
            val points = data.getJSONArray("points").mapArrays {
                Vertex(it.getDouble(0).toFloat(), it.getDouble(1).toFloat())
            }
            fun indices(a: JSONArray) = IntArray(a.length()) { a.getInt(it).also { i -> require(i in points.indices) } }
            val edges = data.getJSONArray("edges").mapArrays { indices(it).also { ids -> require(ids.size == 2) } }
            val faces = data.getJSONArray("faces").mapArrays { face ->
                face.mapArrays { indices(it).also { ids -> require(ids.size >= 3) } }.also { require(it.isNotEmpty()) }
            }
            // read off the main thread: worked out here, the first stroke doesn't wait for it
            return BuilderMesh(points,edges,faces).also { it.places }
        }
    }
}

internal data class Design(val mesh: BuilderMesh, val layers: List<ShapeLayer>, val active: Int = 0,
                           val extra: List<List<Float>> = emptyList(), val nodesEdited: Boolean = false) {
    val layer get() = layers[active]
    fun change(next: ShapeLayer) = copy(layers = layers.toMutableList().also { it[active] = next })
    fun combineBelow(op: Combine): Design {
        if (active == 0) return this
        val target = layers[active-1]
        return copy(layers = layers.toMutableList().also {
            it[active-1] = target.copy(cells = op.apply(target.cells,layer.cells), visible = true)
            it.removeAt(active)
        },active = active-1)
    }

    /**
     * On [next], the arrangement of this design's own edges with a mark's among them: a cell the mark
     * cut keeps its colour in all its pieces, and the mark is a layer above, filled where [mark] says.
     * [at] is a point in each face. Its nodes count as edited, for no construction would make it again.
     */
    fun withMark(next: BuilderMesh, at: List<Vertex>, mark: List<Boolean>, ink: Int): Design {
        val from = at.map { mesh.hit(it) }
        val kept = layers.map { l -> l.copy(cells = from.indices.filter { from[it] in l.cells }.toSet()) }
        return copy(mesh = next, layers = kept + ShapeLayer(ink,mark.indices.filter { mark[it] }.toSet()),
            active = kept.size, nodesEdited = true)
    }
}
