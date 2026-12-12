package com.felo.minesolver

/**
 * Exact Minesweeper solver.
 * g[i] = -1 for an unrevealed box, otherwise the number (0..8).
 * Enumerates every mine layout that fits the numbers and the total bomb count,
 * then gives each box its exact bomb probability.
 */
object Solver {
    class Result(
        val ok: Boolean,
        val safe: List<Int>,
        val mines: List<Int>,
        val guess: Int,
        val guessRisk: Double,
        val unknownLeft: Int
    )

    private class Comp(val cells: IntArray, val cs: List<Pair<IntArray, Int>>) {
        var ways = DoubleArray(0)
        var cellWays: Array<DoubleArray> = emptyArray()
    }

    private fun choose(n: Int, k: Int): Double {
        if (k < 0 || k > n) return 0.0
        val kk = minOf(k, n - k)
        var r = 1.0
        for (i in 1..kk) r = r * (n - kk + i) / i
        return r
    }

    private fun conv(list: List<DoubleArray>): DoubleArray {
        var acc = doubleArrayOf(1.0)
        for (w in list) {
            val nw = DoubleArray(acc.size + w.size - 1)
            for (a in acc.indices) {
                if (acc[a] == 0.0) continue
                for (b in w.indices) nw[a + b] += acc[a] * w[b]
            }
            acc = nw
        }
        return acc
    }

    private fun enumerate(c: Comp): Boolean {
        val m = c.cells.size
        val idx = HashMap<Int, Int>()
        c.cells.forEachIndexed { i, v -> idx[v] = i }
        val csCells = c.cs.map { cc -> cc.first.map { idx[it]!! }.toIntArray() }
        val need = c.cs.map { it.second }.toIntArray()
        val cellCons = Array(m) { ArrayList<Int>() }
        csCells.forEachIndexed { ci, arr -> arr.forEach { cellCons[it].add(ci) } }
        val mines = IntArray(c.cs.size)
        val left = IntArray(c.cs.size) { csCells[it].size }
        val assign = BooleanArray(m)
        val ways = DoubleArray(m + 1)
        val cellWays = Array(m + 1) { DoubleArray(m) }
        var nodes = 0L
        var aborted = false

        fun rec(i: Int, k: Int) {
            if (aborted) return
            if (++nodes > 4_000_000L) { aborted = true; return }
            if (i == m) {
                ways[k] += 1.0
                for (j in 0 until m) if (assign[j]) cellWays[k][j] += 1.0
                return
            }
            for (v in 0..1) {
                for (ci in cellCons[i]) { left[ci]--; mines[ci] += v }
                var ok = true
                for (ci in cellCons[i]) {
                    if (mines[ci] > need[ci] || mines[ci] + left[ci] < need[ci]) { ok = false; break }
                }
                if (ok) { assign[i] = (v == 1); rec(i + 1, k + v) }
                for (ci in cellCons[i]) { left[ci]++; mines[ci] -= v }
            }
            assign[i] = false
        }
        rec(0, 0)
        c.ways = ways
        c.cellWays = cellWays
        return !aborted
    }

    fun solve(n: Int, g: IntArray, total: Int): Result {
        val size = n * n
        val fail = Result(false, emptyList(), emptyList(), -1, 1.0, 0)

        fun nbrs(i: Int): List<Int> {
            val r = i / n
            val c = i % n
            val out = ArrayList<Int>(8)
            for (dr in -1..1) for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val rr = r + dr
                val cc = c + dc
                if (rr in 0 until n && cc in 0 until n) out.add(rr * n + cc)
            }
            return out
        }

        val unknown = (0 until size).filter { g[it] < 0 }
        if (unknown.isEmpty()) return Result(true, emptyList(), emptyList(), -1, 0.0, 0)

        val cons = ArrayList<Pair<IntArray, Int>>()
        for (i in 0 until size) {
            if (g[i] < 0) continue
            val u = nbrs(i).filter { g[it] < 0 }
            if (u.isNotEmpty()) cons.add(Pair(u.toIntArray(), g[i]))
        }
        val frontier = cons.flatMap { it.first.toList() }.distinct().sorted()
        val fSet = frontier.toHashSet()

        val parent = IntArray(size) { it }
        fun find(x: Int): Int {
            var a = x
            while (parent[a] != a) { parent[a] = parent[parent[a]]; a = parent[a] }
            return a
        }
        for (c in cons) for (k in 1 until c.first.size) parent[find(c.first[k])] = find(c.first[0])

        val comps = ArrayList<Comp>()
        for (cells in frontier.groupBy { find(it) }.values) {
            val set = cells.toHashSet()
            comps.add(Comp(cells.toIntArray(), cons.filter { set.contains(it.first[0]) }))
        }
        for (c in comps) if (!enumerate(c)) return fail

        val r = unknown.size - frontier.size
        val waysList = comps.map { it.ways }
        val all = conv(waysList)
        var totalW = 0.0
        for (f in all.indices) totalW += all[f] * choose(r, total - f)
        if (totalW <= 0.0) return fail

        val prob = DoubleArray(size) { -1.0 }
        for ((ci, comp) in comps.withIndex()) {
            val others = conv(waysList.filterIndexed { i, _ -> i != ci })
            for (j in comp.cells.indices) {
                var num = 0.0
                for (k in comp.ways.indices) {
                    val cw = comp.cellWays[k][j]
                    if (cw == 0.0) continue
                    for (f in others.indices) num += cw * others[f] * choose(r, total - k - f)
                }
                prob[comp.cells[j]] = num / totalW
            }
        }
        if (r > 0) {
            var exp = 0.0
            for (f in all.indices) exp += all[f] * choose(r, total - f) * (total - f)
            val p = exp / totalW / r
            for (i in unknown) if (!fSet.contains(i)) prob[i] = p
        }

        val eps = 1e-9
        val safe = unknown.filter { prob[it] < eps }
        val mines = unknown.filter { prob[it] > 1 - eps }
        var guess = -1
        var risk = 1.0
        if (safe.isEmpty()) {
            for (i in unknown) {
                if (prob[i] > 1 - eps) continue
                val p = prob[i]
                val better = guess < 0 || p < risk - 1e-12 ||
                    (Math.abs(p - risk) <= 1e-12 && fSet.contains(i) && !fSet.contains(guess))
                if (better) { guess = i; risk = p }
            }
        }
        return Result(true, safe, mines, guess, risk, unknown.size)
    }
}
