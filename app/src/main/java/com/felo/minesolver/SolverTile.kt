package com.felo.minesolver

import android.app.PendingIntent
import android.content.Intent
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/** Quick Settings tile: swipe down and tap to show / hide the solver bubble. */
class SolverTile : TileService() {
    override fun onStartListening() { refresh() }

    override fun onClick() {
        val s = TapService.instance
        if (s == null) {
            Toast.makeText(this, "Turn on Minesweeper Solver in Accessibility first", Toast.LENGTH_LONG).show()
            val i = Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (android.os.Build.VERSION.SDK_INT >= 34) {
                startActivityAndCollapse(PendingIntent.getActivity(this, 0, i, PendingIntent.FLAG_IMMUTABLE))
            } else {
                @Suppress("DEPRECATION") startActivityAndCollapse(i)
            }
        } else {
            s.setBubble(!s.bubbleShown())
        }
        refresh()
    }

    private fun refresh() {
        val t = qsTile ?: return
        t.state = if (TapService.instance?.bubbleShown() == true) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.updateTile()
    }
}
