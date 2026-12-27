package com.hemel.joymacro

import android.content.Context
import android.graphics.*
import android.view.View

class JoyView(c: Context, private var style: Int) : View(c) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var kx = 0f; var ky = 0f
    fun knob(x: Float, y: Float) { kx = x; ky = y; invalidate() }
    fun style(s: Int) { style = s; invalidate() }

    override fun onDraw(c: Canvas) {
        val r = width / 2f
        val base = intArrayOf(0x55FFFFFF, 0xCC15181D.toInt(), 0x33001A22, 0x00000000)[style]
        val edge = intArrayOf(0xCCFFFFFF.toInt(), 0xFF555C66.toInt(), 0xFF00E5FF.toInt(), 0xFFFFFFFF.toInt())[style]
        val top = intArrayOf(0xEEFFFFFF.toInt(), 0xFF8A929E.toInt(), 0xFF00E5FF.toInt(), 0x99FFFFFF.toInt())[style]
        p.style = Paint.Style.FILL; p.color = base; c.drawCircle(r, r, r - 4, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = r * .04f; p.color = edge; c.drawCircle(r, r, r - 4, p)
        p.style = Paint.Style.FILL; p.color = top; c.drawCircle(r + kx, r + ky, r * .38f, p)
    }
}
