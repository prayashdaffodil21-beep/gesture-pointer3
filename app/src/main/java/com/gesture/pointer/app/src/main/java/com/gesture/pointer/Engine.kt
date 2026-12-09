package com.gesture.pointer

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.PointF
import android.media.AudioManager
import android.os.SystemClock
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

class Engine(ctx: Context, private val overlay: OverlayView, private val sw: Float, private val sh: Float, private val dn: Float) {
    private val cfg = Cfg(ctx)
    private val audio = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val since = HashMap<String, Long>()
    private val hist = ArrayDeque<PointF>()
    private var px = sw / 2
    private var py = sh / 2
    private val bx = sw - 34f * dn
    private val by = sh * 0.42f
    private val br = 24f * dn
    private var spX = 0.5f
    private var spY = 0.45f
    var lastHand = SystemClock.uptimeMillis()
    private var paused = false
    private var pinched = false
    private var tapped = false
    private var pinchStart = 0L
    private var pinchPos: PointF? = null
    private var tripleSince = 0L
    private var shotDone = false
    private var lastShot = 0L
    private var lastTap = 0L
    private var lastSwipe = 0L
    private var lastVol = 0L
    private var lastZoom = 0L
    private var zoomRef = 0f
    private var firstSeen = 0L
    private var inTwo = false
    private var locked = false
    private var dwellSince = 0L
    private var ax = 0f
    private var ay = 0f
    private var at = 0L
    private var missing = 0

    init {
        overlay.bx = bx
        overlay.by = by
        overlay.br = br
    }

    val idle: Boolean get() = SystemClock.uptimeMillis() - lastHand > 3000

    private fun mapX(x: Float) = ((x - (0.5f - spX / 2)) / spX).coerceIn(0f, 1f) * sw
    private fun mapY(y: Float) = ((y - (0.425f - spY / 2)) / spY).coerceIn(0f, 1f) * sh

    private fun act(a: Int) { GestureAccess.instance?.performGlobalAction(a) }

    private fun off(): IntArray {
        val a = IntArray(2)
        overlay.getLocationOnScreen(a)
        return a
    }

    private fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, dur: Long) {
        val o = off()
        GestureAccess.instance?.stroke(x1 + o[0], y1 + o[1], x2 + o[0], y2 + o[1], dur)
    }

    private fun held(k: String, cond: Boolean, ms: Long, now: Long): Boolean {
        if (!cond) { since.remove(k); return false }
        val s = since[k]
        if (s == null) { since[k] = now; return false }
        if (s < 0) return false
        if (now - s >= ms) { since[k] = -1L; return true }
        return false
    }

    private fun pr(h: List<NormalizedLandmark>): Float {
        val a = hypot(h[4].x() - h[8].x(), h[4].y() - h[8].y())
        val b = max(hypot(h[0].x() - h[9].x(), h[0].y() - h[9].y()), 0.01f)
        return a / b
    }

    private fun show(l: List<NormalizedLandmark>, mode: String, now: Long) {
        val pts = FloatArray(42) { if (it % 2 == 0) mapX(l[it / 2].x()) else mapY(l[it / 2].y()) }
        val fx = px
        val fy = py
        val lines = now - firstSeen < 3000
        overlay.locked = locked
        overlay.post { overlay.set(pts, fx, fy, mode, lines) }
    }

    fun lost() {
        missing++
        val now = SystemClock.uptimeMillis()
        if (missing == 3 && pinched) {
            val pos = pinchPos
            if (!tapped && !shotDone && pos != null && now - pinchStart < 1500 && now - lastTap > 250) {
                doTap(pos, now)
                lastTap = now
            }
            pinched = false
            pinchPos = null
        }
        if (missing == 8) {
            inTwo = false; pinched = false; pinchPos = null; zoomRef = 0f
            since.clear()
            overlay.post { overlay.set(null, px, py, "", false) }
        }
    }

    private fun doTap(pos: PointF, now: Long) {
        px = pos.x; py = pos.y
        hist.clear()
        overlay.flash = now
        if (cfg.b("hlock")) { locked = true; dwellSince = 0L }
        if (hypot(px - bx, py - by) < br * 1.4f) closeApp()
        else stroke(px, py, px, py, 80)
    }

    private fun closeApp() {
        act(AccessibilityService.GLOBAL_ACTION_RECENTS)
        overlay.postDelayed({
            stroke(sw / 2, sh * 0.55f, sw / 2, sh * 0.08f, 200)
        }, 900)
    }

    private fun screenshot() {
        overlay.post { overlay.visibility = android.view.View.INVISIBLE }
        overlay.postDelayed({
            act(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
        }, 300)
        overlay.postDelayed({ overlay.visibility = android.view.View.VISIBLE }, 1500)
    }

    private fun zoom(zin: Boolean) {
        val a = sw * 0.06f
        val b = sw * 0.30f
        val o = off()
        GestureAccess.instance?.pinch(sw / 2 + o[0], sh / 2 + o[1], if (zin) a else b, if (zin) b else a)
    }

    private fun swipe(dx: Float, dy: Float) {
        if (abs(dx) <= abs(dy) && dy > 0 && cfg.b("notif") && py < sh * 0.12f) {
            act(if (px < sw / 2) AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS else AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
            return
        }
        if (abs(dx) > abs(dy)) {
            val s = if (dx > 0) 1 else -1
            val y = py.coerceIn(sh * 0.15f, sh * 0.85f)
            stroke(sw / 2 - s * sw * 0.3f, y, sw / 2 + s * sw * 0.3f, y, 220)
        } else {
            val s = if (dy > 0) 1 else -1
            val x = px.coerceIn(sw * 0.1f, sw * 0.9f)
            stroke(x, sh / 2 - s * sh * 0.18f, x, sh / 2 + s * sh * 0.18f, 250)
        }
    }

    fun process(all: List<List<NormalizedLandmark>>, labels: List<String>) {
        missing = 0
        val now = SystemClock.uptimeMillis()
        lastHand = now
        if (firstSeen == 0L) firstSeen = now
        val s = cfg.i("sens") / 100f
        spX = 0.75f - 0.5f * s
        spY = 0.7f - 0.5f * s

        val pref = if (cfg.b("left")) "Left" else "Right"
        var mi = labels.indexOf(pref)
        if (mi < 0) mi = 0
        val l = all[mi]
        val other = if (all.size > 1) all[1 - mi] else null

        fun d(a: Int, b: Int) = hypot(l[a].x() - l[b].x(), l[a].y() - l[b].y())
        fun ext(t: Int, p: Int) = d(t, 0) > d(p, 0) * 1.15f
        fun curled(t: Int, p: Int) = d(t, 0) < d(p, 0) * 0.9f
        val size = max(d(0, 9), 0.01f)
        val ratio = d(4, 8) / size
        val ratioM = d(4, 12) / size
        val gapIM = d(8, 12) / size
        val e1 = ext(8, 6)
        val e2 = ext(12, 10)
        val e3 = ext(16, 14)
        val e4 = ext(20, 18)
        val c1 = curled(8, 6)
        val c2 = curled(12, 10)
        val c3 = curled(16, 14)
        val c4 = curled(20, 18)
        val thumbOut = d(4, 5) / size > 0.75f
        val calm = ratio > 0.4f
        val allCurled = c1 && c2 && c3 && c4 && calm
        val fist = allCurled && !thumbOut
        val thumbUp = allCurled && thumbOut && l[4].y() < l[2].y() - 0.15f * size
        val thumbDown = allCurled && thumbOut && l[4].y() > l[2].y() + 0.15f * size
        val palm = e1 && e2 && e3 && e4 && d(4, 17) / size > 0.8f && calm
        val pinky = e4 && c1 && c2 && c3 && !thumbOut && calm
        val three = e1 && e2 && e3 && !e4 && ratio > 0.5f
        val two = e1 && e2 && !e3 && !e4 && ratio > 0.5f

        if (!cfg.b("pause")) paused = false
        else if (held("pause", three, 1000, now)) paused = !paused
        if (paused) {
            pinched = false; pinchPos = null; inTwo = false
            show(l, "PAUSED", now)
            return
        }

        if (cfg.b("zoom") && other != null && pr(l) < 0.4f && pr(other) < 0.4f) {
            val dd = hypot(l[8].x() - other[8].x(), l[8].y() - other[8].y())
            if (zoomRef == 0f) { zoomRef = dd; lastZoom = now }
            if (now - lastZoom > 500) {
                val r = dd / zoomRef
                if (r > 1.2f) { zoom(true); zoomRef = dd; lastZoom = now }
                else if (r < 0.8f) { zoom(false); zoomRef = dd; lastZoom = now }
            }
            pinched = false; pinchPos = null; inTwo = false
            show(l, "ZOOM", now)
            return
        }
        zoomRef = 0f

        if (cfg.b("back") && held("back", fist, 700, now)) act(AccessibilityService.GLOBAL_ACTION_BACK)
        if (cfg.b("home") && now - firstSeen > 4000 && held("home", palm, 1500, now)) act(AccessibilityService.GLOBAL_ACTION_HOME)
        if (cfg.b("lock") && held("lock", pinky, 1200, now)) act(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
        val vol = cfg.b("vol") && (thumbUp || thumbDown)
        if (vol) {
            val vs = since["vol"]
            if (vs == null) {
                since["vol"] = now
            } else if (now - vs > 300 && now - lastVol > 450) {
                lastVol = now
                audio.adjustStreamVolume(
                    AudioManager.STREAM_MUSIC,
                    if (thumbUp) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER,
                    AudioManager.FLAG_SHOW_UI)
            }
        } else {
            since.remove("vol")
        }
        val pose = when {
            cfg.b("back") && fist -> "BACK"
            cfg.b("home") && palm && now - firstSeen > 4000 -> "HOME"
            cfg.b("lock") && pinky -> "LOCK"
            vol -> if (thumbUp) "VOL+" else "VOL-"
            else -> ""
        }
        if (pose != "") {
            pinched = false; pinchPos = null; inTwo = false
            show(l, pose, now)
            return
        }

        if (two) {
            val cx = (l[8].x() + l[12].x()) / 2
            val cy = (l[8].y() + l[12].y()) / 2
            if (!inTwo) { inTwo = true; ax = cx; ay = cy; at = now }
            val dx = cx - ax
            val dy = cy - ay
            if (now - lastSwipe > 450 && max(abs(dx), abs(dy)) > 0.06f) {
                swipe(dx, dy)
                lastSwipe = now; ax = cx; ay = cy; at = now
            } else if (now - at > 700) {
                ax = cx; ay = cy; at = now
            }
            pinched = false
            pinchPos = null
            show(l, "SCROLL", now)
            return
        }
        inTwo = false

        val stab = cfg.b("stab")
        val pinching = if (pinched) ratio < 0.6f else ratio < 0.4f
        if (!pinched && pinching) {
            pinchStart = now
            val p0 = if (stab) PointF(px, py) else (hist.firstOrNull() ?: PointF(px, py))
            pinchPos = p0
            tripleSince = 0L
            shotDone = false
            tapped = false
            val tripleLike = cfg.b("shot") && ratioM < 0.32f && gapIM < 0.38f
            if (!tripleLike && now - lastTap > 250) {
                doTap(p0, now)
                lastTap = now
                tapped = true
            }
        }
        var mode = "POINT"
        if (pinching) {
            mode = "CLICK"
            if (cfg.b("shot") && ratioM < 0.25f && gapIM < 0.3f) {
                if (tripleSince == 0L) tripleSince = now
                else if (!shotDone && now - tripleSince > 300 && now - lastShot > 2500) {
                    shotDone = true
                    lastShot = now
                    screenshot()
                }
            } else {
                tripleSince = 0L
            }
        }
        if (pinched && !pinching) {
            val pos = pinchPos
            if (!tapped && !shotDone && pos != null && now - pinchStart < 1500 && now - lastTap > 250) {
                doTap(pos, now)
                lastTap = now
            }
            pinchPos = null
        }
        pinched = pinching

        val freeze = pinching || (stab && ratio < 0.55f)
        if (!freeze) {
            val tx = mapX(l[8].x())
            val ty = mapY(l[8].y())
            if (cfg.b("hlock")) {
                val away = hypot(tx - px, ty - py)
                if (locked) {
                    if (away > 28f * dn) { locked = false; dwellSince = 0L }
                } else if (away < 12f * dn) {
                    if (dwellSince == 0L) dwellSince = now
                    else if (now - dwellSince > 250) locked = true
                } else {
                    dwellSince = 0L
                }
            } else {
                locked = false
            }
            if (!locked) {
                val a0 = 0.06f + (100 - cfg.i("smooth")) * 0.003f
                val ddx = tx - px
                val ddy = ty - py
                val dist = hypot(ddx, ddy) / dn
                val a = (a0 + dist / 90f).coerceAtMost(0.9f)
                px += ddx * a
                py += ddy * a
                hist.addLast(PointF(px, py))
                if (hist.size > 6) hist.removeFirst()
            }
        }
        show(l, mode, now)
    }
}
