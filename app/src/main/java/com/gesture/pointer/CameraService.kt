package com.gesture.pointer

import android.accessibilityservice.AccessibilityService
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PixelFormat
import android.graphics.PointF
import android.os.Build
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.Size
import android.view.View
import android.view.WindowManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max

class CameraService : LifecycleService() {
    private lateinit var wm: WindowManager
    private lateinit var overlay: OverlayView
    private lateinit var landmarker: HandLandmarker
    private val exec = Executors.newSingleThreadExecutor()
    private var sw = 1080f
    private var sh = 2400f
    private var dn = 3f
    private var px = 0f
    private var py = 0f
    private var bx = 0f
    private var by = 0f
    private var kx = 0f
    private var ky = 0f
    private var br = 0f
    private var pinched = false
    private var pinchStart = 0L
    private var pinchPos: PointF? = null
    private var tripleSince = 0L
    private var shotDone = false
    private var lastShot = 0L
    private var lastTap = 0L
    private var lastSwipe = 0L
    private var firstSeen = 0L
    private var inTwo = false
    private var ax = 0f
    private var ay = 0f
    private var at = 0L
    private var missing = 0
    private val hist = ArrayDeque<PointF>()

    override fun onCreate() {
        super.onCreate()
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("g", "Gesture Pointer", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "g").setContentTitle("Gesture Pointer is running")
            .setSmallIcon(android.R.drawable.ic_menu_camera).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        else startForeground(1, n)

        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
        sw = dm.widthPixels.toFloat(); sh = dm.heightPixels.toFloat()
        dn = resources.displayMetrics.density
        px = sw / 2; py = sh / 2
        bx = sw - 34f * dn; by = sh * 0.42f
        kx = bx; ky = by + 62f * dn
        br = 24f * dn

        overlay = OverlayView(this)
        overlay.bx = bx; overlay.by = by
        overlay.kx = kx; overlay.ky = ky
        overlay.br = br
        overlay.buildKeys(sw, sh)
        val lp = WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT)
        if (Build.VERSION.SDK_INT >= 28)
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        wm.addView(overlay, lp)

        val opts = HandLandmarker.HandLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("hand_landmarker.task").build())
            .setRunningMode(RunningMode.IMAGE)
            .setNumHands(1)
            .setMinHandDetectionConfidence(0.5f)
            .setMinHandPresenceConfidence(0.5f)
            .setMinTrackingConfidence(0.5f)
            .build()
        landmarker = HandLandmarker.createFromOptions(this, opts)

        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            val provider = f.get()
            val analysis = ImageAnalysis.Builder()
                .setTargetResolution(Size(480, 640))
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analysis.setAnalyzer(exec) { analyze(it) }
            provider.unbindAll()
            provider.bindToLifecycle(this, CameraSelector.DEFAULT_FRONT_CAMERA, analysis)
        }, ContextCompat.getMainExecutor(this))
    }

    private fun analyze(img: ImageProxy) {
        try {
            val raw = img.toBitmap()
            val m = Matrix()
            m.postRotate(img.imageInfo.rotationDegrees.toFloat())
            m.postScale(-1f, 1f)
            val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            val res = landmarker.detect(BitmapImageBuilder(bmp).build())
            val all = res.landmarks()
            if (all.isEmpty()) lost() else handle(all[0])
        } catch (e: Exception) {
        } finally {
            img.close()
        }
    }

    private fun mapX(x: Float) = ((x - 0.25f) / 0.5f).coerceIn(0f, 1f) * sw
    private fun mapY(y: Float) = ((y - 0.2f) / 0.45f).coerceIn(0f, 1f) * sh

    private fun lost() {
        missing++
        if (missing == 8) {
            inTwo = false; pinched = false; pinchPos = null
            overlay.post { overlay.set(null, px, py, "", false) }
        }
    }

    private fun doTap(pos: PointF, now: Long) {
        px = pos.x; py = pos.y
        hist.clear()
        overlay.flash = now
        val g = GestureAccess.instance
        if (hypot(px - bx, py - by) < br * 1.4f) {
            closeApp()
        } else if (hypot(px - kx, py - ky) < br * 1.4f) {
            overlay.post { overlay.kbOpen = !overlay.kbOpen }
        } else {
            val key = if (overlay.kbOpen) overlay.keyAt(px, py) else null
            if (key != null) g?.typeKey(key) else g?.stroke(px, py, px, py, 60)
        }
    }

    private fun closeApp() {
        val g = GestureAccess.instance ?: return
        g.performGlobalAction(AccessibilityService.GLOBAL_ACTION_RECENTS)
        overlay.postDelayed({
            GestureAccess.instance?.stroke(sw / 2, sh * 0.55f, sw / 2, sh * 0.08f, 200)
        }, 900)
    }

    private fun screenshot() {
        overlay.post { overlay.visibility = View.INVISIBLE }
        overlay.postDelayed({
            GestureAccess.instance?.performGlobalAction(AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
        }, 300)
        overlay.postDelayed({ overlay.visibility = View.VISIBLE }, 1500)
    }

    private fun handle(l: List<NormalizedLandmark>) {
        missing = 0
        fun d(a: Int, b: Int) = hypot(l[a].x() - l[b].x(), l[a].y() - l[b].y())
        fun ext(t: Int, p: Int) = d(t, 0) > d(p, 0) * 1.15f
        val size = max(d(0, 9), 0.01f)
        val ratio = d(4, 8) / size
        val ratioM = d(4, 12) / size
        val gapIM = d(8, 12) / size
        val two = ext(8, 6) && ext(12, 10) && !ext(16, 14) && !ext(20, 18) && ratio > 0.5f
        val now = SystemClock.uptimeMillis()
        if (firstSeen == 0L) firstSeen = now
        var mode = "POINT"

        if (two) {
            mode = "SCROLL"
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
        } else {
            inTwo = false
            val pinching = if (pinched) ratio < 0.5f else ratio < 0.33f
            if (!pinched && pinching) {
                pinchStart = now
                pinchPos = hist.firstOrNull() ?: PointF(px, py)
                tripleSince = 0L
                shotDone = false
            }
            if (pinching) {
                mode = "CLICK"
                if (ratioM < 0.25f && gapIM < 0.3f) {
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
                val gap = if (overlay.kbOpen) 250 else 350
                if (!shotDone && pos != null && now - pinchStart < 900 && now - lastTap > gap) {
                    doTap(pos, now)
                    lastTap = now
                }
                pinchPos = null
            }
            pinched = pinching
            if (!pinching) {
                val ddx = mapX(l[8].x()) - px
                val ddy = mapY(l[8].y()) - py
                val dist = hypot(ddx, ddy) / dn
                val a = (0.12f + dist / 150f).coerceAtMost(0.75f)
                px += ddx * a
                py += ddy * a
                hist.addLast(PointF(px, py))
                if (hist.size > 6) hist.removeFirst()
            }
        }
        val pts = FloatArray(42) { if (it % 2 == 0) mapX(l[it / 2].x()) else mapY(l[it / 2].y()) }
        val fx = px; val fy = py; val fm = mode
        val showLines = now - firstSeen < 3000
        overlay.post { overlay.set(pts, fx, fy, fm, showLines) }
    }

    private fun swipe(dx: Float, dy: Float) {
        val g = GestureAccess.instance ?: return
        if (abs(dx) > abs(dy)) {
            val s = if (dx > 0) 1 else -1
            val y = py.coerceIn(sh * 0.15f, sh * 0.85f)
            g.stroke(sw / 2 - s * sw * 0.3f, y, sw / 2 + s * sw * 0.3f, y, 220)
        } else {
            val s = if (dy > 0) 1 else -1
            val x = px.coerceIn(sw * 0.1f, sw * 0.9f)
            g.stroke(x, sh / 2 - s * sh * 0.18f, x, sh / 2 + s * sh * 0.18f, 250)
        }
    }

    override fun onDestroy() {
        try { wm.removeView(overlay) } catch (e: Exception) {}
        try { landmarker.close() } catch (e: Exception) {}
        exec.shutdown()
        super.onDestroy()
    }
}
