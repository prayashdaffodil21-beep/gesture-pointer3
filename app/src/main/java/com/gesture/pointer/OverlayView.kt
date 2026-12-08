package com.gesture.pointer

import android.content.Context
import android.graphics.*
import android.os.SystemClock
import android.view.View
import kotlin.math.abs

class OverlayView(c: Context) : View(c) {
    var pts: FloatArray? = null
    var px = 0f
    var py = 0f
    var mode = ""
    var lines = false
    var scanned = false
    @Volatile var locked = false
    @Volatile var preview: Bitmap? = null
    var bx = 0f
    var by = 0f
    var br = 0f
    @Volatile var flash = 0L
    private var sx = -1f
    private var sy = -1f
    private val dn = c.resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2979FF.toInt(); strokeWidth = 5f * dn; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E5FF.toInt() }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 16f * dn; textAlign = Paint.Align.CENTER; setShadowLayer(6f, 0f, 0f, Color.BLACK) }
    private val btn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCE53935.toInt() }
    private val btnTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 15f * dn; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2f * dn }
    private val pvEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2f * dn }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E676.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f * dn }
    private val lockRing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2f * dn }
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
        val pv = preview
        if (pv != null) {
            val w = 90f * dn
            val h = w * pv.height / pv.width
            val dst = RectF(8f * dn, 48f * dn, 8f * dn + w, 48f * dn + h)
            c.drawBitmap(pv, null, dst, null)
            c.drawRect(dst, pvEdge)
        }
        val p = pts
        if (p == null) {
            if (!scanned) c.drawText("Scanning hand... show your open palm", width / 2f, 120f * dn, txt)
            return
        }
        if (sx < 0f) { sx = px; sy = py }
        sx += (px - sx) * 0.6f
        sy += (py - sy) * 0.6f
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
        c.drawText("X", bx, by + 6f * dn, btnTxt)
        if (SystemClock.uptimeMillis() - flash < 300) c.drawCircle(sx, sy, 20f * dn, ring)
        else if (locked) c.drawCircle(sx, sy, 16f * dn, lockRing)
        c.save()
        c.translate(sx, sy)
        c.scale(dn * 0.7f, dn * 0.7f)
        c.drawPath(arrow, fill)
        c.drawPath(arrow, edge)
        c.restore()
        if (mode.isNotEmpty() && mode != "POINT" && mode != "CLICK") c.drawText(mode, sx, sy - 28f * dn, txt)
        if (abs(px - sx) + abs(py - sy) > 1f) postInvalidateOnAnimation()
    }
}
