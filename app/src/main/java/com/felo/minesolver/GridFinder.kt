package com.felo.minesolver

import android.graphics.Bitmap

/**
 * Finds the N x N board in a screenshot with no calibration.
 * The boxes sit on a white board and are separated by white gaps, so every box
 * is its own non-white blob. We collect the square blobs of equal size and
 * take the centres of the outer ones.
 */
object GridFinder {
    class Grid(val x1: Float, val y1: Float, val x2: Float, val y2: Float)

    private class Blob(val cx: Float, val cy: Float, val w: Int, val h: Int)

    private fun isGap(p: Int): Boolean =
        ((p shr 16) and 255) >= 250 && ((p shr 8) and 255) >= 250 && (p and 255) >= 250

    fun find(bmp: Bitmap, n: Int): Grid? {
        val w = bmp.width
        val h = bmp.height
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        val seen = BooleanArray(w * h)
        val stack = IntArray(w * h)
        val blobs = ArrayList<Blob>()

        for (start in 0 until w * h) {
            if (seen[start] || isGap(px[start])) continue
            var sp = 0
            stack[sp++] = start
            seen[start] = true
            var minX = w
            var maxX = -1
            var minY = h
            var maxY = -1
            var area = 0
            while (sp > 0) {
                val cur = stack[--sp]
                val x = cur % w
                val y = cur / w
                area++
                if (x < minX) minX = x
                if (x > maxX) maxX = x
                if (y < minY) minY = y
                if (y > maxY) maxY = y
                if (x > 0) { val q = cur - 1; if (!seen[q] && !isGap(px[q])) { seen[q] = true; stack[sp++] = q } }
                if (x < w - 1) { val q = cur + 1; if (!seen[q] && !isGap(px[q])) { seen[q] = true; stack[sp++] = q } }
                if (y > 0) { val q = cur - w; if (!seen[q] && !isGap(px[q])) { seen[q] = true; stack[sp++] = q } }
                if (y < h - 1) { val q = cur + w; if (!seen[q] && !isGap(px[q])) { seen[q] = true; stack[sp++] = q } }
            }
            val bw = maxX - minX + 1
            val bh = maxY - minY + 1
            if (bw in 20..600 && bh in 20..600 &&
                bw * 1.25f >= bh && bh * 1.25f >= bw &&
                area > 0.55f * bw * bh
            ) {
                blobs.add(Blob((minX + maxX) / 2f, (minY + maxY) / 2f, bw, bh))
            }
        }

        if (blobs.size < 4) return null
        val medW = blobs.map { it.w }.sorted().let { it[it.size / 2] }
        val medH = blobs.map { it.h }.sorted().let { it[it.size / 2] }
        val same = blobs.filter {
            Math.abs(it.w - medW) <= medW * 0.2f && Math.abs(it.h - medH) <= medH * 0.2f
        }
        if (same.size < 4) return null

        // keep the biggest cluster of neighbouring same-size blobs (the board)
        val m = same.size
        val parent = IntArray(m) { it }
        fun find(a: Int): Int {
            var x = a
            while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }
            return x
        }
        val reach = maxOf(medW, medH) * 1.7f
        for (i in 0 until m) for (j in i + 1 until m) {
            val dx = same[i].cx - same[j].cx
            val dy = same[i].cy - same[j].cy
            if (dx * dx + dy * dy <= reach * reach) parent[find(i)] = find(j)
        }
        val best = (0 until m).groupBy { find(it) }.values.maxByOrNull { it.size } ?: return null
        if (best.size < n * n / 2) return null

        val cxs = best.map { same[it].cx }
        val cys = best.map { same[it].cy }
        val x1 = cxs.min()
        val x2 = cxs.max()
        val y1 = cys.min()
        val y2 = cys.max()
        val pitchX = (x2 - x1) / (n - 1)
        val pitchY = (y2 - y1) / (n - 1)
        if (pitchX < medW * 0.95f || pitchX > medW * 1.6f) return null
        if (pitchY < medH * 0.95f || pitchY > medH * 1.6f) return null
        return Grid(x1, y1, x2, y2)
    }
}
