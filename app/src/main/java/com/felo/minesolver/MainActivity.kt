package com.felo.minesolver

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var nEdit: EditText
    private lateinit var bEdit: EditText
    private lateinit var autoSw: Switch
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val sp = Prefs.sp(this)
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(40, 70, 40, 40)

        fun text(t: String, size: Float = 16f): TextView {
            val tv = TextView(this); tv.text = t; tv.textSize = size; tv.setPadding(0, 16, 0, 8); return tv
        }
        fun button(t: String, click: () -> Unit): Button {
            val b = Button(this); b.text = t; b.setOnClickListener { click() }; return b
        }

        root.addView(text("Minesweeper Solver", 26f))
        status = text("")
        root.addView(status)

        root.addView(text("Grid size (boxes per side)"))
        nEdit = EditText(this); nEdit.inputType = InputType.TYPE_CLASS_NUMBER
        nEdit.setText(sp.getInt("n", 8).toString()); root.addView(nEdit)
        root.addView(text("Number of bombs"))
        bEdit = EditText(this); bEdit.inputType = InputType.TYPE_CLASS_NUMBER
        bEdit.setText(sp.getInt("bombs", 10).toString()); root.addView(bEdit)
        autoSw = Switch(this)
        autoSw.text = "Auto-tap the safe boxes"
        autoSw.isChecked = sp.getBoolean("auto", true)
        root.addView(autoSw)
        root.addView(button("Save settings") { save(); toast("Saved") })

        root.addView(text("Setup (once)"))
        root.addView(button("1. Open Accessibility settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        root.addView(text("Find Minesweeper Solver, turn it ON. If it is greyed out: Settings > Apps > Minesweeper Solver > three dots > Allow restricted settings."))

        root.addView(text("Bubble"))
        root.addView(button("Show bubble") { bubble(true) })
        root.addView(button("Hide bubble (OFF)") { bubble(false) })
        root.addView(text("You can also add the 'Solver bubble' tile to your Quick Settings panel to switch it on/off from anywhere.\n\nHow to play: open the game, open 2 or 3 boxes yourself, then tap GO on the bubble. It finds the board by itself. CAL is only a backup if it says it can't find the board."))

        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        val on = TapService.instance != null
        status.text = if (on) "Accessibility: ON" else "Accessibility: OFF (do step 1)"
    }

    private fun save() {
        val n = (nEdit.text.toString().toIntOrNull() ?: 8).coerceIn(3, 30)
        val b = (bEdit.text.toString().toIntOrNull() ?: 10).coerceAtLeast(1)
        Prefs.sp(this).edit().putInt("n", n).putInt("bombs", b).putBoolean("auto", autoSw.isChecked).apply()
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    private fun bubble(on: Boolean) {
        save()
        val s = TapService.instance
        if (s == null) { toast("Turn on Accessibility first (step 1)"); return }
        s.setBubble(on)
        if (on) moveTaskToBack(true)
    }
}
