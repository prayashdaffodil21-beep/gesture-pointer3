package com.gesture.pointer

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View

class OverlayView(c: Context) : View(c) {
    var pts: FloatArray? = null
    var px = 0f
    var py = 0f
    var mode = ""
    var lines = false
    var scanned = false
    var bx = 0f
    var by = 0f
    var br = 0f
    @Volatile var flash = 0L
    private val dn = c.resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2979FF.toInt(); strokeWidth = 5f * dn; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E5FF.toInt() }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 16f * dn; textAlign = Paint.Align.CENTER; setShadowLayer(6f, 0f, 0f, Color.BLACK) }
    private val btn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCE53935.toInt() }
    private val btnTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 20f * dn; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2f * dn }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E676.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f * dn }
    private val arrow = Path().apply {
        moveTo(0f, 0f); lineTo(0f, 38f); lineTo(9f, 29f); lineTo(16f, 44f)
        lineTo(23f, 41f); lineTo(16f, 27f); lineTo(28f, 27f); close()
    }
    private val conn = intArrayOf(0,1,1,2,2,3,3,4,0,5,5,6,6,7,7,8,5,9,9,10,10,11,11,12,9,13,13,14,14,15,15,16,13,17,17,18,18,19,19,20,0,17)

    fun set(p: FloatArray?, x: Float, y: Float, m: String, l: Boolean) {
        pts = p; px = x; py = y; mode = m; lines = l
        if (p != null) scanned = true
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val p = pts
        if (p == null) {
            if (!scanned) c.drawText("Scanning hand... show your open palm", width / 2f, 120f * dn, txt)
            return
        }
        if (lines) {
            var i = 0
            while (i < conn.size) {
                val a = conn[i] * 2; val b = conn[i + 1] * 2
                c.drawLine(p[a], p[a + 1], p[b], p[b + 1], line)
                i += 2
            }
            for (k in 0 until 21) c.drawCircle(p[k * 2], p[k * 2 + 1], 5f * dn, dot)
        }
        c.drawCircle(bx, by, br, btn)
        c.drawText("X", bx, by + 7f * dn, btnTxt)
        if (SystemClock.uptimeMillis() - flash < 300) c.drawCircle(px, py, 20f * dn, ring)
        c.save()
        c.translate(px, py)
        c.scale(dn * 0.7f, dn * 0.7f)
        c.drawPath(arrow, fill)
        c.drawPath(arrow, edge)
        c.restore()
        if (mode == "SCROLL") c.drawText("SCROLL", px, py - 28f * dn, txt)
    }
}
