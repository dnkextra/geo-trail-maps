package org.geotrailmaps.geo

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.hypot

/**
 * Trails joined into a network, for distances along trails. Lines are joined where
 * they cross, and where one ends within [JOIN_METERS] of another (a junction drawn or
 * recorded slightly apart).
 */
class TrailNetwork(/** What it was built from. */ val lines: List<List<LatLon>>) {
    private val proj = LocalProjection(lines.firstOrNull { it.isNotEmpty() }?.first() ?: LatLon(0.0, 0.0))

    // Nodes in metres (local projection); edges between them, with each node's edges.
    private val xs = ArrayList<Double>()
    private val ys = ArrayList<Double>()
    private val edgeA: IntArray
    private val edgeB: IntArray
    private val edgeLength: DoubleArray
    private val nodeEdges: Array<IntArray>
    /** The box around all of it. */
    private val left: Double
    private val right: Double
    private val bottom: Double
    private val top: Double
    /** Edges by where they are, to find those near a point quickly. */
    private val edgeGrid: Grid

    val isEmpty: Boolean get() = edgeA.isEmpty()

    init {
        // Segments of the lines, as node pairs.
        val segA = ArrayList<Int>()
        val segB = ArrayList<Int>()
        val segLine = ArrayList<Int>()
        val ends = ArrayList<Int>() // each line's first and last node
        val endLine = ArrayList<Int>()
        val along = ArrayList<Double>() // distance from its line's start, per vertex node
        for ((li, line) in lines.withIndex()) {
            var first = -1
            var prev = -1
            var walked = 0.0
            for (p in line) {
                val q = proj.forward(p)
                if (prev >= 0) {
                    val d = hypot(q.x - xs[prev], q.y - ys[prev])
                    if (d < 1e-6) continue
                    walked += d
                }
                val n = addNode(q.x, q.y)
                along += walked
                if (prev >= 0) { segA += prev; segB += n; segLine += li } else first = n
                prev = n
            }
            if (prev != first) { ends += first; ends += prev; endLine += li; endLine += li }
        }

        val grid = Grid(segA.size, forPairs = true) { s -> doubleArrayOf(xs[segA[s]], ys[segA[s]], xs[segB[s]], ys[segB[s]]) }
        val splits = Array(segA.size) { ArrayList<Pair<Double, Int>>() }
        val extraA = ArrayList<Int>()
        val extraB = ArrayList<Int>()

        // The end of segment s at parameter t, if t is at one; else -1.
        fun endAt(s: Int, t: Double) = if (t <= EPS) segA[s] else if (t >= 1 - EPS) segB[s] else -1

        // Crossings.
        grid.pairs { i, j ->
            val a = segA[i]; val b = segB[i]; val c = segA[j]; val d = segB[j]
            if (a == c || a == d || b == c || b == d) return@pairs
            val rx = xs[b] - xs[a]; val ry = ys[b] - ys[a]
            val sx = xs[d] - xs[c]; val sy = ys[d] - ys[c]
            val den = rx * sy - ry * sx
            if (den == 0.0) return@pairs // parallel
            val qx = xs[c] - xs[a]; val qy = ys[c] - ys[a]
            val t = (qx * sy - qy * sx) / den
            val u = (qx * ry - qy * rx) / den
            if (t < -EPS || t > 1 + EPS || u < -EPS || u > 1 + EPS) return@pairs
            val endI = endAt(i, t)
            val endJ = endAt(j, u)
            when {
                endI >= 0 && endJ >= 0 -> { extraA += endI; extraB += endJ } // vertices drawn at the same spot
                endI >= 0 -> splits[j] += u to endI
                endJ >= 0 -> splits[i] += t to endJ
                else -> addNode(xs[a] + t * rx, ys[a] + t * ry).let { n -> splits[i] += t to n; splits[j] += u to n }
            }
        }

        // Line ends close to other lines (or to a far part of their own, e.g. a loop), joined
        // to the nearest place on each: ends drawn around a junction all meet.
        for ((k, e) in ends.withIndex()) {
            val ex = xs[e]; val ey = ys[e]
            val nearest = HashMap<Int, Triple<Int, Double, Double>>() // line -> segment, t, distance
            grid.near(ex, ey, JOIN_METERS) { s ->
                val a = segA[s]; val b = segB[s]
                if (a == e || b == e) return@near
                if (segLine[s] == endLine[k] && minOf(abs(along[a] - along[e]), abs(along[b] - along[e])) < 3 * JOIN_METERS) return@near
                val (t, d) = closest(ex, ey, a, b)
                if (d < JOIN_METERS && d < (nearest[segLine[s]]?.third ?: Double.MAX_VALUE)) nearest[segLine[s]] = Triple(s, t, d)
            }
            for ((s, t) in nearest.values) {
                val a = segA[s]; val b = segB[s]
                val n = endAt(s, t).takeIf { it >= 0 }
                    ?: addNode(xs[a] + t * (xs[b] - xs[a]), ys[a] + t * (ys[b] - ys[a])).also { splits[s] += t to it }
                extraA += e; extraB += n
            }
        }

        // Edges: each segment cut at its splits, plus the joins.
        val ea = ArrayList<Int>()
        val eb = ArrayList<Int>()
        for (s in segA.indices) {
            var prev = segA[s]
            for ((_, n) in splits[s].sortedBy { it.first }) {
                if (n != prev) { ea += prev; eb += n; prev = n }
            }
            if (segB[s] != prev) { ea += prev; eb += segB[s] }
        }
        ea += extraA; eb += extraB
        edgeA = ea.toIntArray()
        edgeB = eb.toIntArray()
        edgeLength = DoubleArray(edgeA.size) { hypot(xs[edgeB[it]] - xs[edgeA[it]], ys[edgeB[it]] - ys[edgeA[it]]) }
        val lists = Array(xs.size) { ArrayList<Int>(2) }
        for (k in edgeA.indices) { lists[edgeA[k]] += k; lists[edgeB[k]] += k }
        nodeEdges = Array(xs.size) { lists[it].toIntArray() }
        left = xs.minOrNull() ?: 0.0
        right = xs.maxOrNull() ?: 0.0
        bottom = ys.minOrNull() ?: 0.0
        top = ys.maxOrNull() ?: 0.0
        edgeGrid = Grid(edgeA.size) { k -> doubleArrayOf(xs[edgeA[k]], ys[edgeA[k]], xs[edgeB[k]], ys[edgeB[k]]) }
    }

    private fun addNode(x: Double, y: Double): Int {
        xs += x; ys += y
        return xs.size - 1
    }

    /** Parameter along a–b of the point closest to (x, y), and its distance. */
    private fun closest(x: Double, y: Double, a: Int, b: Int): Pair<Double, Double> {
        val t = closestOnSegment(x, y, xs[a], ys[a], xs[b], ys[b])
        return t to hypot(xs[a] + t * (xs[b] - xs[a]) - x, ys[a] + t * (ys[b] - ys[a]) - y)
    }

    /** A position on the network: [point], [distance] metres from where it was asked for. */
    class Snap internal constructor(internal val edge: Int, internal val t: Double, val point: LatLon, val distance: Double)

    /** Roughly how far [p] is from the network: from the box around it, 0 inside. Quick, unlike [snap] from far away. */
    fun distanceFrom(p: LatLon): Double {
        val q = proj.forward(p)
        return hypot(maxOf(left - q.x, q.x - right, 0.0), maxOf(bottom - q.y, q.y - top, 0.0))
    }

    /** The closest position on the network to [p]; null if there's none [within] that many metres (quick if that's not far). */
    fun snap(p: LatLon, within: Double = Double.MAX_VALUE): Snap? {
        val q = proj.forward(p)
        var best = -1; var bestT = 0.0; var bestD = Double.MAX_VALUE
        fun consider(k: Int) {
            val (t, d) = closest(q.x, q.y, edgeA[k], edgeB[k])
            if (d < bestD) { best = k; bestT = t; bestD = d }
        }
        // The cells around it, wider until an edge is found within reach (a closer one would
        // be in them); every edge once that's more cells than edges.
        var r = minOf(CELL, within)
        while (true) {
            if (edgeGrid.cellsNear(r) > edgeA.size) { edgeA.indices.forEach(::consider); break }
            edgeGrid.near(q.x, q.y, r, ::consider)
            // Found within the radius searched: nothing closer can be outside it.
            if (best >= 0 && bestD <= r || r >= within) break
            r = minOf(r * 2, within)
        }
        if (best < 0 || bestD > within) return null
        return Snap(best, bestT, at(best, bestT), bestD)
    }

    /** The closest line end or junction to [p], where new trails most likely join; null if none. */
    fun nearestEnd(p: LatLon): LatLon? {
        val q = proj.forward(p)
        var best = -1; var bestD = Double.MAX_VALUE
        for (n in nodeEdges.indices) {
            if (nodeEdges[n].size == 2 || nodeEdges[n].isEmpty()) continue // the middle of a line
            val d = hypot(xs[n] - q.x, ys[n] - q.y)
            if (d < bestD) { best = n; bestD = d }
        }
        return if (best < 0) null else proj.inverse(PagePoint(xs[best], ys[best]))
    }

    private fun at(edge: Int, t: Double): LatLon {
        val a = edgeA[edge]; val b = edgeB[edge]
        return proj.inverse(PagePoint(xs[a] + t * (xs[b] - xs[a]), ys[a] + t * (ys[b] - ys[a])))
    }

    /** The network searched: chains of nodes with two edges each merged into one edge between junctions. */
    private val junctions = Junctions(xs, ys, edgeA, edgeB, edgeLength, nodeEdges)

    /** The shortest way along the network from [from] to [to]; null if they aren't connected. */
    fun path(from: Snap, to: Snap): List<LatLon>? {
        val g = junctions
        val fe = g.chainOf[from.edge]; val fp = g.along(from.edge, from.t)
        val te = g.chainOf[to.edge]; val tp = g.along(to.edge, to.t)
        // How far each junction is, and how it was reached: by a chain, or from the start (-1 at A's end of its chain, -2 at B's).
        val dist = DoubleArray(g.count) { Double.MAX_VALUE }
        val via = IntArray(g.count) { NONE }
        val queue = Heap()
        fun reach(n: Int, d: Double, by: Int) {
            if (d < dist[n]) { dist[n] = d; via[n] = by; queue.push(d, n) }
        }
        reach(g.chainA[fe], fp, FROM_A)
        reach(g.chainB[fe], g.chainLength[fe] - fp, FROM_B)

        val tl = g.chainLength[te]
        var best = if (fe == te) abs(fp - tp) else Double.MAX_VALUE
        var bestEnd = -1 // -1: straight along the shared chain
        var bestAtA = false
        while (queue.size > 0) {
            val d = queue.minKey
            val n = queue.pop()
            if (d > dist[n]) continue
            if (d >= best) break
            if (n == g.chainA[te] && d + tp < best) { best = d + tp; bestEnd = n; bestAtA = true }
            if (n == g.chainB[te] && d + (tl - tp) < best) { best = d + (tl - tp); bestEnd = n; bestAtA = false }
            for (k in g.chains[n]) reach(if (g.chainA[k] == n) g.chainB[k] else g.chainA[k], d + g.chainLength[k], k)
        }
        if (best == Double.MAX_VALUE) return null

        val nodes = ArrayList<Int>()
        if (bestEnd < 0) {
            nodes += g.between(from.edge, fp, to.edge, tp)
        } else {
            // Back from the last junction to the first, then forwards.
            val chains = ArrayList<Int>()
            var n = bestEnd
            while (via[n] >= 0) { chains += via[n]; n = if (g.chainA[via[n]] == n) g.chainB[via[n]] else g.chainA[via[n]] }
            nodes += g.toEnd(from.edge, atA = via[n] == FROM_A)
            for (k in chains.asReversed()) {
                val forward = g.chainA[k] == n
                val chain = g.chainNodes[k]
                for (i in 1 until chain.size) nodes += chain[if (forward) i else chain.size - 1 - i]
                n = if (forward) g.chainB[k] else g.chainA[k]
            }
            nodes += g.toEnd(to.edge, atA = bestAtA).asReversed().drop(1)
        }
        return listOf(from.point) + nodes.map { proj.inverse(PagePoint(xs[it], ys[it])) } + to.point
    }

    /** How far it is along the network to [to] from any position on it, all found at once; infinite where they aren't connected. */
    fun distancesTo(to: Snap): (Snap) -> Double {
        val g = junctions
        val te = g.chainOf[to.edge]; val tp = g.along(to.edge, to.t)
        val dist = DoubleArray(g.count) { Double.POSITIVE_INFINITY }
        val queue = Heap()
        fun reach(n: Int, d: Double) {
            if (d < dist[n]) { dist[n] = d; queue.push(d, n) }
        }
        reach(g.chainA[te], tp)
        reach(g.chainB[te], g.chainLength[te] - tp)
        while (queue.size > 0) {
            val d = queue.minKey
            val n = queue.pop()
            if (d > dist[n]) continue
            for (k in g.chains[n]) reach(if (g.chainA[k] == n) g.chainB[k] else g.chainA[k], d + g.chainLength[k])
        }
        return { from ->
            val fe = g.chainOf[from.edge]; val fp = g.along(from.edge, from.t)
            val byEnds = minOf(dist[g.chainA[fe]] + fp, dist[g.chainB[fe]] + g.chainLength[fe] - fp)
            if (fe == te) minOf(abs(fp - tp), byEnds) else byEnds
        }
    }

    /** Segments bucketed into square cells, to find the ones near each other quickly. */
    private class Grid(count: Int, forPairs: Boolean = false, bounds: (Int) -> DoubleArray) {
        private val cells = HashMap<Long, ArrayList<Int>>()
        /** Each segment's cells, for [pairs] only. */
        private var segCells: Array<LongArray?>? = if (forPairs) arrayOfNulls(count) else null

        init {
            val keys = HashSet<Long>()
            for (s in 0 until count) {
                // In pieces no longer than a cell, so a long diagonal takes the cells along it,
                // not every cell of its bounding box.
                val (ax, ay, bx, by) = bounds(s).toList()
                val pieces = maxOf(1, ceil(hypot(bx - ax, by - ay) / CELL).toInt())
                keys.clear()
                for (i in 0 until pieces) {
                    val t0 = i.toDouble() / pieces
                    val t1 = (i + 1).toDouble() / pieces
                    val x0 = ax + t0 * (bx - ax); val x1 = ax + t1 * (bx - ax)
                    val y0 = ay + t0 * (by - ay); val y1 = ay + t1 * (by - ay)
                    forCells(minOf(x0, x1), minOf(y0, y1), maxOf(x0, x1), maxOf(y0, y1)) { keys += it }
                }
                for (key in keys) cells.getOrPut(key) { ArrayList() } += s
                segCells?.set(s, keys.toLongArray())
            }
        }

        private inline fun forCells(x0: Double, y0: Double, x1: Double, y1: Double, f: (Long) -> Unit) {
            for (cx in cell(x0)..cell(x1)) for (cy in cell(y0)..cell(y1)) f((cx.toLong() shl 32) or (cy.toLong() and 0xFFFFFFFFL))
        }

        private fun cell(v: Double) = floor(v / CELL).toInt()

        /** Calls [f] once for each pair of segments sharing a cell. Only once: it frees what it needs. */
        fun pairs(f: (Int, Int) -> Unit) {
            val segCells = segCells ?: error("Not made for pairs, or pairs() already called")
            this.segCells = null
            // Each segment's later neighbours, marked as found so one sharing several cells
            // comes once (a set of all pairs runs out of memory on a large map).
            val pairedWith = IntArray(segCells.size) { -1 }
            for (i in segCells.indices) for (key in segCells[i]!!) for (j in cells.getValue(key)) {
                if (j > i && pairedWith[j] != i) { pairedWith[j] = i; f(i, j) }
            }
        }

        /** How many cells [near] looks in for [r]. */
        fun cellsNear(r: Double): Long = (2 * r / CELL).toLong().plus(2).let { it * it }

        /** Calls [f] for each segment in the cells within [r] of (x, y) (some more than once). */
        fun near(x: Double, y: Double, r: Double, f: (Int) -> Unit) {
            forCells(x - r, y - r, x + r, y + r) { key -> cells[key]?.forEach(f) }
        }
    }

    companion object {
        /** Line ends this close to another line are joined to it. */
        const val JOIN_METERS = 10.0
        private const val CELL = 50.0
        private const val EPS = 1e-9
        // How a junction was reached, when not by a chain: not yet, or from the start at its chain's A or B end.
        private const val NONE = -3
        private const val FROM_A = -1
        private const val FROM_B = -2
    }
}

/**
 * A network's junctions (nodes with other than two edges: ends and forks), and the chains of
 * edges between them, each searched as one edge of its whole length. A loop with no junction
 * on it gets one, where it starts.
 */
private class Junctions(xs: List<Double>, ys: List<Double>, edgeA: IntArray, edgeB: IntArray, edgeLength: DoubleArray, nodeEdges: Array<IntArray>) {
    /** The network node each junction is. */
    private val node: IntArray
    val count: Int get() = node.size
    /** Each chain's ends (junctions), length, and network nodes from its A end to its B end. */
    val chainA: IntArray
    val chainB: IntArray
    val chainLength: DoubleArray
    val chainNodes: Array<IntArray>
    /** Each junction's chains. */
    val chains: Array<IntArray>
    /** Each network edge's chain, where it is in it (it joins nodes [index] and [index] + 1), and whether it runs the chain's way. */
    val chainOf = IntArray(edgeA.size)
    private val index = IntArray(edgeA.size)
    private val forward = BooleanArray(edgeA.size)
    /** How far along its chain each edge starts. */
    private val offset = DoubleArray(edgeA.size)
    private val edgeLength = edgeLength

    init {
        val junction = IntArray(xs.size) { -1 }
        val nodes = ArrayList<Int>()
        fun junctionAt(n: Int): Int {
            if (junction[n] < 0) { junction[n] = nodes.size; nodes += n }
            return junction[n]
        }
        val isJunction = BooleanArray(xs.size) { nodeEdges[it].size != 2 }
        val done = BooleanArray(edgeA.size)
        val a = ArrayList<Int>(); val b = ArrayList<Int>(); val length = ArrayList<Double>(); val chainNodes = ArrayList<IntArray>()
        // Along the chain from junction [start] by edge [first], to the next junction.
        fun walk(start: Int, first: Int) {
            val id = a.size
            val walked = arrayListOf(start)
            var n = start; var e = first; var d = 0.0
            while (true) {
                done[e] = true
                chainOf[e] = id; index[e] = walked.size - 1; forward[e] = edgeA[e] == n; offset[e] = d
                d += edgeLength[e]
                n = if (edgeA[e] == n) edgeB[e] else edgeA[e]
                walked += n
                if (isJunction[n] || n == start) break
                e = nodeEdges[n].first { it != e }
            }
            a += junctionAt(start); b += junctionAt(n); length += d; chainNodes += walked.toIntArray()
        }
        for (n in xs.indices) if (isJunction[n]) for (e in nodeEdges[n]) if (!done[e]) walk(n, e)
        for (e in edgeA.indices) if (!done[e]) { isJunction[edgeA[e]] = true; walk(edgeA[e], e) }
        node = nodes.toIntArray()
        chainA = a.toIntArray(); chainB = b.toIntArray(); chainLength = length.toDoubleArray()
        this.chainNodes = chainNodes.toTypedArray()
        val lists = Array(node.size) { ArrayList<Int>(3) }
        for (k in chainA.indices) {
            lists[chainA[k]] += k
            if (chainB[k] != chainA[k]) lists[chainB[k]] += k
        }
        chains = Array(node.size) { lists[it].toIntArray() }
    }

    /** How far along its chain the place [t] of the way along [edge] is. */
    fun along(edge: Int, t: Double) = offset[edge] + (if (forward[edge]) t else 1 - t) * edgeLength[edge]

    /** The network nodes from a place on [edge] to its chain's A end (if [atA]) or B end, in that order. */
    fun toEnd(edge: Int, atA: Boolean): List<Int> {
        val chain = chainNodes[chainOf[edge]]
        val i = index[edge]
        return if (atA) (i downTo 0).map { chain[it] } else (i + 1 until chain.size).map { chain[it] }
    }

    /** The network nodes passed going along one chain from [fromAlong] (on [fromEdge]) to [toAlong] (on [toEdge]). */
    fun between(fromEdge: Int, fromAlong: Double, toEdge: Int, toAlong: Double): List<Int> {
        val chain = chainNodes[chainOf[fromEdge]]
        val i = index[fromEdge]; val j = index[toEdge]
        return if (fromAlong <= toAlong) (i + 1..j).map { chain[it] } else (i downTo j + 1).map { chain[it] }
    }
}

/** A queue of nodes by distance, lowest first, without boxing each entry. */
private class Heap {
    private var keys = DoubleArray(64)
    private var values = IntArray(64)
    var size = 0
        private set
    val minKey: Double get() = keys[0]

    fun push(key: Double, value: Int) {
        if (size == keys.size) { keys = keys.copyOf(size * 2); values = values.copyOf(size * 2) }
        var i = size++
        while (i > 0) {
            val parent = (i - 1) / 2
            if (keys[parent] <= key) break
            keys[i] = keys[parent]; values[i] = values[parent]; i = parent
        }
        keys[i] = key; values[i] = value
    }

    fun pop(): Int {
        val top = values[0]
        val key = keys[--size]; val value = values[size]
        var i = 0
        while (true) {
            var c = 2 * i + 1
            if (c >= size) break
            if (c + 1 < size && keys[c + 1] < keys[c]) c++
            if (keys[c] >= key) break
            keys[i] = keys[c]; values[i] = values[c]; i = c
        }
        keys[i] = key; values[i] = value
        return top
    }
}

/**
 * A measured route: along trails where it can be, straight where there's no trail.
 * [legEnds] is how many of [pieces] there are by the end of each leg.
 */
class TrailRoute(val pieces: List<Piece>, val legEnds: List<Int>) {
    class Piece(val points: List<LatLon>, val onTrail: Boolean) {
        /** Measured once, as a piece can be in many routes (the ways compared when adding a Stop). */
        val length: Double = Geodesy.pathLength(points)
    }

    val length: Double = pieces.sumOf { it.length }
    val offTrail: Double = pieces.filter { !it.onTrail }.sumOf { it.length }

    /** How far along the route each point it goes through is. */
    val stops: List<Double> = run {
        val upTo = pieces.runningFold(0.0) { d, p -> d + p.length }
        listOf(0.0) + legEnds.map { upTo[it] }
    }

    /** The whole route as one line. */
    val points: List<LatLon>
        get() = pieces.flatMap { it.points }.fold(ArrayList()) { out, p -> out.apply { if (lastOrNull() != p) add(p) } }
}

/**
 * The route through [points] in order. Each leg goes from its point straight to the nearest
 * trail, along the trails, and straight on to the next point; it's straight all the way
 * when the trails don't connect, or when reaching them is longer than the leg itself.
 */
fun TrailNetwork.route(points: List<LatLon>): TrailRoute {
    val snaps = points.map { snap(it) }
    val pieces = ArrayList<TrailRoute.Piece>()
    val legEnds = ArrayList<Int>()
    for (i in 0 until points.size - 1) {
        val a = points[i]
        val b = points[i + 1]
        val sa = snaps[i]
        val sb = snaps[i + 1]
        val path = if (sa != null && sb != null && Geodesy.distance(a, b) > sa.distance + sb.distance) path(sa, sb) else null
        if (path == null) {
            pieces += TrailRoute.Piece(listOf(a, b), onTrail = false)
            legEnds += pieces.size
            continue
        }
        if (sa!!.distance >= 1) pieces += TrailRoute.Piece(listOf(a, sa.point), onTrail = false)
        pieces += TrailRoute.Piece(path, onTrail = true)
        if (sb!!.distance >= 1) pieces += TrailRoute.Piece(listOf(sb.point, b), onTrail = false)
        legEnds += pieces.size
    }
    return TrailRoute(pieces, legEnds)
}

/** The route through [points] in order, straight from each to the next. */
fun straightRoute(points: List<LatLon>): TrailRoute =
    TrailRoute(points.zipWithNext().map { (a, b) -> TrailRoute.Piece(listOf(a, b), onTrail = false) }, (1 until points.size).toList())
