package com.felo.minesolver

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityService.GestureResultCallback
import android.accessibilityservice.AccessibilityService.ScreenshotResult
import android.accessibilityservice.AccessibilityService.TakeScreenshotCallback
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.PointF
import android.os.Handler
import android.os.Looper
import android.view.Display
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class Mark(val x: Float, val y: Float, val kind: Int, val label: String)

class HintView(ctx: Context) : View(ctx) {
    var marks: List<Mark> = emptyList()
    var radius = 22f
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        for (m in marks) {
            p.style = Paint.Style.FILL
            p.color = when (m.kind) {
                0 -> Color.argb(210, 0, 190, 80)
                1 -> Color.argb(210, 230, 30, 30)
                3 -> Color.argb(200, 70, 70, 90)
                4 -> Color.argb(150, 130, 130, 150)
                else -> Color.argb(230, 255, 150, 0)
            }
            c.drawCircle(m.x, m.y, radius, p)
            p.color = Color.WHITE
            p.textSize = radius * 0.8f
            p.textAlign = Paint.Align.CENTER
            c.drawText(m.label, m.x, m.y + radius * 0.28f, p)
        }
    }
}

class TapService : AccessibilityService() {
    companion object {
        @Volatile var instance: TapService? = null
    }

    private lateinit var wm: WindowManager
    private val ui = Handler(Looper.getMainLooper())
    private var bubble: View? = null
    private var hintView: HintView? = null
    private var calib: View? = null
    @Volatile private var busy = false
    @Volatile private var stopFlag = false

    override fun onServiceConnected() {
        instance = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (Prefs.sp(this).getBoolean("bubble", true)) setBubble(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        stopFlag = true
        ui.post { removeAll() }
        return super.onUnbind(intent)
    }

    private fun removeAll() {
        try { bubble?.let { wm.removeView(it) } } catch (e: Exception) {}
        try { calib?.let { wm.removeView(it) } } catch (e: Exception) {}
        try { hintView?.let { wm.removeView(it) } } catch (e: Exception) {}
        bubble = null; calib = null; hintView = null
    }

    fun bubbleShown(): Boolean = bubble != null

    /** Show or hide the floating bubble (remembered). */
    fun setBubble(on: Boolean) {
        Prefs.sp(this).edit().putBoolean("bubble", on).apply()
        ui.post {
            if (on) {
                if (bubble == null) addBubble()
            } else {
                stopFlag = true
                removeAll()
            }
        }
    }

    // ---------- tapping ----------
    /** Call from a background thread only. */
    fun tap(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 100))
            .build()
        val latch = CountDownLatch(1)
        var ok = false
        val sent = dispatchGesture(g, object : GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok = true; latch.countDown() }
            override fun onCancelled(d: GestureDescription?) { latch.countDown() }
        }, null)
        if (!sent) return false
        latch.await(2, TimeUnit.SECONDS)
        return ok
    }

    // ---------- screenshot (no screen-sharing prompt) ----------
    private fun capture(): Bitmap? {
        for (attempt in 0 until 5) {
            val latch = CountDownLatch(1)
            var out: Bitmap? = null
            takeScreenshot(Display.DEFAULT_DISPLAY, mainExecutor, object : TakeScreenshotCallback {
                override fun onSuccess(r: ScreenshotResult) {
                    try {
                        val hb = r.hardwareBuffer
                        val hw = Bitmap.wrapHardwareBuffer(hb, r.colorSpace)
                        out = hw?.copy(Bitmap.Config.ARGB_8888, false)
                        hw?.recycle()
                        hb.close()
                    } catch (e: Exception) {}
                    latch.countDown()
                }
                override fun onFailure(errorCode: Int) { latch.countDown() }
            })
            latch.await(3, TimeUnit.SECONDS)
            val b = out
            if (b != null) return b
            Thread.sleep(500)
        }
        return null
    }

    private fun toast(s: String) { ui.post { Toast.makeText(this, s, Toast.LENGTH_LONG).show() } }

    private fun overlayParams(touchable: Boolean): WindowManager.LayoutParams {
        val b = wm.currentWindowMetrics.bounds
        var flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        if (!touchable) flags = flags or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        val lp = WindowManager.LayoutParams(
            b.width(), b.height(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        return lp
    }

    // ---------- bubble ----------
    private fun addBubble() {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.setBackgroundColor(Color.argb(190, 30, 30, 45))
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = 0
        lp.y = 400

        fun mk(t: String, click: (() -> Unit)?): TextView {
            val tv = TextView(this)
            tv.text = t
            tv.textSize = 18f
            tv.setTextColor(Color.WHITE)
            tv.gravity = Gravity.CENTER
            tv.setPadding(30, 22, 30, 22)
            if (click != null) tv.setOnClickListener { click() }
            return tv
        }

        val handle = mk("≡", null)
        var startX = 0
        var startY = 0
        var tx = 0f
        var ty = 0f
        handle.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { startX = lp.x; startY = lp.y; tx = e.rawX; ty = e.rawY }
                MotionEvent.ACTION_MOVE -> {
                    lp.x = startX + (e.rawX - tx).toInt()
                    lp.y = startY + (e.rawY - ty).toInt()
                    wm.updateViewLayout(box, lp)
                }
            }
            true
        }
        box.addView(handle)
        box.addView(mk("GO") { solveClick() })
        box.addView(mk("CAL") { startCalibration() })
        box.addView(mk("OFF") {
            setBubble(false)
            toast("Bubble hidden. Bring it back from the Quick Settings tile or the app.")
        })
        bubble = box
        wm.addView(box, lp)
    }

    // ---------- calibration: tap centre of first and last box ----------
    private fun startCalibration() {
        if (calib != null) return
        hideHints()
        val v = object : View(this) {
            val pts = ArrayList<PointF>()
            val p = Paint(Paint.ANTI_ALIAS_FLAG)
            override fun onDraw(c: Canvas) {
                c.drawColor(Color.argb(70, 0, 0, 0))
                p.style = Paint.Style.FILL
                p.color = Color.WHITE
                p.textSize = 42f
                val msg = if (pts.isEmpty()) "Tap the CENTER of the TOP-LEFT box" else "Now tap the CENTER of the BOTTOM-RIGHT box"
                c.drawText(msg, 24f, 220f, p)
                p.color = Color.RED
                for (q in pts) c.drawCircle(q.x, q.y, 14f, p)
            }

            override fun onTouchEvent(e: MotionEvent): Boolean {
                if (e.action == MotionEvent.ACTION_UP) {
                    pts.add(PointF(e.rawX, e.rawY))
                    invalidate()
                    if (pts.size == 2) {
                        val a = pts[0]
                        val b = pts[1]
                        if (b.x > a.x + 50 && b.y > a.y + 50) {
                            Prefs.sp(this@TapService).edit()
                                .putFloat("x1", a.x).putFloat("y1", a.y)
                                .putFloat("x2", b.x).putFloat("y2", b.y).apply()
                            toast("Board saved. Tap GO.")
                        } else {
                            toast("Wrong order. Tap CAL and try again.")
                        }
                        val me = this
                        ui.post { try { wm.removeView(me) } catch (ex: Exception) {}; calib = null }
                    }
                }
                return true
            }
        }
        calib = v
        wm.addView(v, overlayParams(true))
    }

    // ---------- hints ----------
    private fun hideHints() {
        val h = hintView ?: return
        hintView = null
        ui.post { try { wm.removeView(h) } catch (e: Exception) {} }
    }

    private fun showMarks(marks: List<Mark>, radius: Float) {
        ui.post {
            hintView?.let { try { wm.removeView(it) } catch (e: Exception) {} }
            val hv = HintView(this)
            hv.marks = marks
            hv.radius = radius
            hintView = hv
            wm.addView(hv, overlayParams(false))
            ui.postDelayed({
                if (hintView === hv) { hintView = null; try { wm.removeView(hv) } catch (e: Exception) {} }
            }, 25000)
        }
    }

    // ---------- solve ----------
    private fun solveClick() {
        if (busy) { stopFlag = true; toast("Stopping..."); return }
        val sp = Prefs.sp(this)
        busy = true
        stopFlag = false
        Thread {
            try { loop(sp) } catch (e: Exception) { toast("Error: ${e.message}") } finally { busy = false }
        }.start()
    }

    private fun captureClean(): Bitmap? {
        ui.post { bubble?.visibility = View.INVISIBLE }
        Thread.sleep(250)
        val b = capture()
        ui.post { bubble?.visibility = View.VISIBLE }
        return b
    }

    private fun loop(sp: SharedPreferences) {
        val n = sp.getInt("n", 8)
        val bombs = sp.getInt("bombs", 10)
        val auto = sp.getBoolean("auto", true)
        var grid: GridFinder.Grid? = null

        hideHints()
        Thread.sleep(350)

        for (round in 0 until 100) {
            if (stopFlag) return
            val bmp = captureClean()
            if (bmp == null) { toast("Couldn't take a screenshot, try again"); return }

            val gr: GridFinder.Grid
            val cached = grid
            if (cached != null) {
                gr = cached
            } else {
                val manual = if (sp.contains("x1"))
                    GridFinder.Grid(sp.getFloat("x1", 0f), sp.getFloat("y1", 0f), sp.getFloat("x2", 0f), sp.getFloat("y2", 0f))
                else null
                val f = GridFinder.find(bmp, n) ?: manual
                if (f == null) {
                    toast("Couldn't find a $n x $n board on screen. Check the grid size in the app, or use CAL.")
                    return
                }
                grid = f
                gr = f
            }
            val sx = (gr.x2 - gr.x1) / (n - 1)
            val sy = (gr.y2 - gr.y1) / (n - 1)
            val rad = minOf(sx, sy) * 0.3f
            fun cx(i: Int) = gr.x1 + sx * (i % n)
            fun cy(i: Int) = gr.y1 + sy * (i / n)

            val g = BoardReader.read(bmp, n, gr.x1, gr.y1, gr.x2, gr.y2)
            if (g.all { it < 0 }) {
                toast("Board is still closed. Open 2 or 3 boxes yourself first, then tap GO.")
                return
            }
            if (round == 0) {
                val dbg = ArrayList<Mark>()
                for (i in g.indices) {
                    if (g[i] >= 0) dbg.add(Mark(cx(i), cy(i), 3, g[i].toString()))
                    else dbg.add(Mark(cx(i), cy(i), 4, "?"))
                }
                showMarks(dbg, rad)
                toast("Dark circles = numbers I read, light ? = closed boxes. Check them against the game.")
                Thread.sleep(3500)
                hideHints()
                Thread.sleep(300)
            }
            val res = Solver.solve(n, g, bombs)
            if (!res.ok) {
                toast("Can't make sense of the board. Check grid size/bombs.")
                return
            }
            if (round == 0) toast("Closed: ${res.unknownLeft}, sure-safe: ${res.safe.size}, sure-bombs: ${res.mines.size}")
            if (res.unknownLeft == 0) { toast("Board finished!"); return }
            if (res.safe.isEmpty() && res.guess < 0) {
                toast("Only bombs left. You cleared it!")
                showMarks(res.mines.map { Mark(cx(it), cy(it), 1, "B") }, rad)
                return
            }
            if (res.safe.isNotEmpty()) {
                if (auto) {
                    toast("Tapping ${minOf(8, res.safe.size)} safe box(es)")
                    for (i in res.safe.take(8)) {
                        if (stopFlag) return
                        if (!tap(cx(i), cy(i))) { toast("Tap didn't go through. Is Accessibility still ON?"); return }
                        Thread.sleep(160)
                    }
                    Thread.sleep(600)
                    continue
                }
                val marks = ArrayList<Mark>()
                res.safe.forEach { marks.add(Mark(cx(it), cy(it), 0, "OK")) }
                res.mines.forEach { marks.add(Mark(cx(it), cy(it), 1, "B")) }
                showMarks(marks, rad)
                return
            }
            val marks = ArrayList<Mark>()
            res.mines.forEach { marks.add(Mark(cx(it), cy(it), 1, "B")) }
            val pct = Math.round(res.guessRisk * 100).toInt()
            marks.add(Mark(cx(res.guess), cy(res.guess), 2, "$pct%"))
            showMarks(marks, rad)
            toast("No sure move. Best guess (orange) has about $pct% bomb risk. Your call.")
            return
        }
    }
}
