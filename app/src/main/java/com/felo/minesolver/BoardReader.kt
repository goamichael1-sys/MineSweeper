package com.felo.minesolver

import android.graphics.Bitmap
import android.graphics.Color

/** Reads the board from a screenshot. Returns -1 = unrevealed, 0..8 = number. */
object BoardReader {
    private fun px(b: Bitmap, x: Float, y: Float): Int {
        val xi = x.toInt().coerceIn(0, b.width - 1)
        val yi = y.toInt().coerceIn(0, b.height - 1)
        return b.getPixel(xi, yi)
    }

    fun read(bmp: Bitmap, n: Int, x1: Float, y1: Float, x2: Float, y2: Float): IntArray {
        val sx = (x2 - x1) / (n - 1)
        val sy = (y2 - y1) / (n - 1)
        val step = minOf(sx, sy)
        val bgR = IntArray(n * n)
        val bgG = IntArray(n * n)
        val bgB = IntArray(n * n)
        val lum = FloatArray(n * n)

        for (r in 0 until n) for (c in 0 until n) {
            val cx = x1 + sx * c
            val cy = y1 + sy * r
            var rr = 0; var gg = 0; var bb = 0
            for (dx in intArrayOf(-1, 1)) for (dy in intArrayOf(-1, 1)) {
                val p = px(bmp, cx + dx * 0.3f * step, cy + dy * 0.3f * step)
                rr += Color.red(p); gg += Color.green(p); bb += Color.blue(p)
            }
            val i = r * n + c
            bgR[i] = rr / 4; bgG[i] = gg / 4; bgB[i] = bb / 4
            lum[i] = (bgR[i] + bgG[i]) / 2f
        }

        // robust 2-means on brightness: hidden boxes are slightly darker/purpler than opened ones
        val sorted = lum.sorted()
        var c1 = sorted[(sorted.size * 0.1f).toInt()]
        var c2 = sorted[((sorted.size * 0.9f).toInt()).coerceAtMost(sorted.size - 1)]
        if (c2 - c1 >= 6f) {
            for (it in 0 until 12) {
                var s1 = 0f; var n1 = 0; var s2 = 0f; var n2 = 0
                for (v in lum) {
                    if (Math.abs(v - c1) <= Math.abs(v - c2)) { s1 += v; n1++ } else { s2 += v; n2++ }
                }
                if (n1 > 0) c1 = s1 / n1
                if (n2 > 0) c2 = s2 / n2
            }
        }
        val separated = (c2 - c1) >= 10f
        val thr = (c1 + c2) / 2f
        val mean = lum.average().toFloat()

        val out = IntArray(n * n) { -1 }
        if (!separated && mean < 236f) return out  // everything still hidden

        val half = (0.26f * step).toInt().coerceAtLeast(3)
        for (r in 0 until n) for (c in 0 until n) {
            val i = r * n + c
            if (separated && lum[i] <= thr) continue  // unrevealed
            val cx = x1 + sx * c
            val cy = y1 + sy * r
            var maxD = 0
            for (y in -half..half step 2) for (x in -half..half step 2) {
                val p = px(bmp, cx + x, cy + y)
                val d = Math.abs(Color.red(p) - bgR[i]) + Math.abs(Color.green(p) - bgG[i]) + Math.abs(Color.blue(p) - bgB[i])
                if (d > maxD) maxD = d
            }
            if (maxD < 110) { out[i] = 0; continue }
            val th = maxOf(100f, maxD * 0.75f)
            var sr = 0L; var sg = 0L; var sb = 0L; var cnt = 0
            for (y in -half..half step 2) for (x in -half..half step 2) {
                val p = px(bmp, cx + x, cy + y)
                val d = Math.abs(Color.red(p) - bgR[i]) + Math.abs(Color.green(p) - bgG[i]) + Math.abs(Color.blue(p) - bgB[i])
                if (d >= th) { sr += Color.red(p); sg += Color.green(p); sb += Color.blue(p); cnt++ }
            }
            if (cnt == 0) { out[i] = 0; continue }
            out[i] = digit((sr / cnt).toInt(), (sg / cnt).toInt(), (sb / cnt).toInt())
        }
        return out
    }

    /** Number from its colour: 1 blue, 2 green, 3 red, 4 dark blue/purple, 5 maroon/orange, 6 teal, 7 black, 8 grey. */
    private fun digit(r: Int, g: Int, b: Int): Int {
        val hsv = FloatArray(3)
        Color.RGBToHSV(r, g, b, hsv)
        val h = hsv[0]; val s = hsv[1]; val v = hsv[2]
        if (s < 0.25f) return if (v < 0.35f) 7 else 8
        return when {
            h >= 195f && h < 255f -> if (v > 0.75f) 1 else 4
            h >= 80f && h < 165f -> 2
            h >= 345f || h < 15f -> if (v > 0.7f) 3 else 5
            h >= 165f && h < 195f -> 6
            h >= 255f && h < 320f -> 4
            else -> 5
        }
    }
}
