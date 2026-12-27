package com.hemel.joymacro

import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

class PadTile : TileService() {
    private fun show() {
        val t = qsTile ?: return
        t.state = if (MacroService.live && Store.prefs(this).getBoolean("on", false)) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        t.updateTile()
    }
    override fun onStartListening() = show()
    override fun onClick() {
        if (!MacroService.live) {
            Toast.makeText(this, "Turn on FlickPad in Accessibility settings", Toast.LENGTH_LONG).show()
            return
        }
        val p = Store.prefs(this)
        p.edit().putBoolean("on", !p.getBoolean("on", false)).putInt("edit", -1).apply()
        show()
    }
}
