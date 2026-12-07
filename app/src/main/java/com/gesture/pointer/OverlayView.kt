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
    @Volatile var kbOpen = false
    @Volatile var preview: Bitmap? = null
    var bx = 0f
    var by = 0f
    var kx = 0f
    var ky = 0f
    var br = 0f
    @Volatile var flash = 0L
    private var sx = -1f
    private var sy = -1f
    private val labels = ArrayList<String>()
    private val rects = ArrayList<RectF>()
    private val dn = c.resources.displayMetrics.density
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF2979FF.toInt(); strokeWidth = 5f * dn; strokeCap = Paint.Cap.ROUND }
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E5FF.toInt() }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 16f * dn; textAlign = Paint.Align.CENTER; setShadowLayer(6f, 0f, 0f, Color.BLACK) }
    private val btn = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCE53935.toInt() }
    private val btn2 = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC3949AB.toInt() }
    private val btnTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 15f * dn; textAlign = Paint.Align.CENTER; isFakeBoldText = true }
    private val panel = Paint().apply { color = 0x99000000.toInt() }
    private val keyBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xDD263238.toInt() }
    private val keyHot = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF5C6BC0.toInt() }
    private val keyTxt = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textSize = 18f * dn; textAlign = Paint.Align.CENTER }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; style = Paint.Style.STROKE; strokeWidth = 2f * dn }
    private val pvEdge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; style = Paint.Style.STROKE; strokeWidth = 2f * dn }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF00E676.toInt(); style = Paint.Style.STROKE; strokeWidth = 3f * dn }
    private val arrow = Path().apply {
        moveTo(0f, 0f); lineTo(0f, 38f); lineTo(9f, 29f); lineTo(16f, 44f)
        lineTo(23f, 41f); lineTo(16f, 27f); lineTo(28f, 27f); close()
    }
    private val conn = intArrayOf(0,1,1,2,2,3,3,4,0,5,5,6,6,7,7,8,5,9,9,10,10,11,11,12,9,13,13,14,14,15,15,16,13,17,17,18,18,19,19,20,0,17)

    fun buildKeys(sw: Float, sh: Float) {
        labels.clear()
        rects.clear()
        val rows = listOf("1234567890", "qwertyuiop", "asdfghjkl", "zxcvbnm")
        val kw = sw / 10f
        val kh = sh * 0.065f
        val y0 = sh * 0.60f
        for (r in rows.indices) {
            val row = rows[r]
            val off = (10 - row.length) * kw / 2f
            for (i in row.indices) {
                labels.add(row[i].toString())
                rects.add(RectF(off + i * kw, y0 + r * kh, off + (i + 1) * kw, y0 + (r + 1) * kh))
            }
        }
        val y = y0 + 4 * kh
        labels.add("DEL"); rects.add(RectF(0f, y, 2 * kw, y + kh))
        labels.add("SPACE"); rects.add(RectF(2 * kw, y, 7 * kw, y + kh))
        labels.add("."); rects.add(RectF(7 * kw, y, 8 * kw, y + kh))
        labels.add("GO"); rects.add(RectF(8 * kw, y, 10 * kw, y + kh))
    }

    fun keyAt(x: Float, y: Float): String? {
        for (i in rects.indices) if (rects[i].contains(x, y)) return labels[i]
        return null
    }

    fun set(p: FloatArray?, x: Float, y: Float, m: String, l: Boolean) {
        pts = p; px = x; py = y; mode = m; lines = l
        if (p != null) scanned = true
        invalidate()
    }

    private fun drawKeys(c: Canvas, hx: Float, hy: Float) {
        if (rects.isEmpty()) return
        val top = rects[0].top
        val bottom = rects[rects.size - 1].bottom
        c.drawRect(0f, top - 6f * dn, width.toFloat(), bottom + 6f * dn, panel)
        for (i in rects.indices) {
            val r = rects[i]
            val rr = RectF(r.left + 2f * dn, r.top + 2f * dn, r.right - 2f * dn, r.bottom - 2f * dn)
            c.drawRoundRect(rr, 6f * dn, 6f * dn, if (r.contains(hx, hy)) keyHot else keyBg)
            c.drawText(labels[i], rr.centerX(), rr.centerY() + 6f * dn, keyTxt)
        }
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
        sx += (px - sx) * 0.4f
        sy += (py - sy) * 0.4f
        if (lines) {
            var i = 0
            while (i < conn.size) {
                val a = conn[i] * 2; val b = conn[i + 1] * 2
                c.drawLine(p[a], p[a + 1], p[b], p[b + 1], line)
                i += 2
            }
            for (k in 0 until 21) c.drawCircle(p[k * 2], p[k * 2 + 1], 5f * dn, dot)
        }
        if (kbOpen) drawKeys(c, sx, sy)
        c.drawCircle(bx, by, br, btn)
        c.drawText("X", bx, by + 6f * dn, btnTxt)
        c.drawCircle(kx, ky, br, btn2)
        c.drawText("KB", kx, ky + 5f * dn, btnTxt)
        if (SystemClock.uptimeMillis() - flash < 300) c.drawCircle(sx, sy, 20f * dn, ring)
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
