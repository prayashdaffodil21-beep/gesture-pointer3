package com.gesture.pointer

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
    private var px = 0f
    private var py = 0f
    private var pinched = false
    private var lastTap = 0L
    private var lastSwipe = 0L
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
        px = sw / 2; py = sh / 2

        overlay = OverlayView(this)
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

    private fun mapX(x: Float) = ((x - 0.15f) / 0.7f).coerceIn(0f, 1f) * sw
    private fun mapY(y: Float) = ((y - 0.15f) / 0.6f).coerceIn(0f, 1f) * sh

    private fun lost() {
        missing++
        if (missing == 8) {
            inTwo = false; pinched = false
            overlay.post { overlay.set(null, px, py, "") }
        }
    }

    private fun handle(l: List<NormalizedLandmark>) {
        missing = 0
        fun d(a: Int, b: Int) = hypot(l[a].x() - l[b].x(), l[a].y() - l[b].y())
        fun ext(t: Int, p: Int) = d(t, 0) > d(p, 0) * 1.15f
        val size = max(d(0, 9), 0.01f)
        val ratio = d(4, 8) / size
        val two = ext(8, 6) && ext(12, 10) && !ext(16, 14) && !ext(20, 18) && ratio > 0.5f
        val now = SystemClock.uptimeMillis()
        var mode = "POINT"

        if (two) {
            mode = "SCROLL"
            val cx = (l[8].x() + l[12].x()) / 2
            val cy = (l[8].y() + l[12].y()) / 2
            if (!inTwo) { inTwo = true; ax = cx; ay = cy; at = now }
            val dx = cx - ax
            val dy = cy - ay
            if (now - lastSwipe > 700 && max(abs(dx), abs(dy)) > 0.1f) {
                swipe(dx, dy)
                lastSwipe = now; ax = cx; ay = cy; at = now
            } else if (now - at > 800) {
                ax = cx; ay = cy; at = now
            }
            pinched = false
        } else {
            inTwo = false
            val pinching = if (pinched) ratio < 0.45f else ratio < 0.3f
            if (!pinched && pinching && now - lastTap > 600) {
                val pos = hist.firstOrNull() ?: PointF(px, py)
                px = pos.x; py = pos.y
                GestureAccess.instance?.stroke(px, py, px, py, 40)
                lastTap = now
                overlay.flash = now
                hist.clear()
            }
            pinched = pinching
            if (pinching) {
                mode = "CLICK"
            } else {
                px += (mapX(l[8].x()) - px) * 0.4f
                py += (mapY(l[8].y()) - py) * 0.4f
                hist.addLast(PointF(px, py))
                if (hist.size > 6) hist.removeFirst()
            }
        }
        val pts = FloatArray(42) { if (it % 2 == 0) mapX(l[it / 2].x()) else mapY(l[it / 2].y()) }
        val fx = px; val fy = py; val fm = mode
        overlay.post { overlay.set(pts, fx, fy, fm) }
    }

    private fun swipe(dx: Float, dy: Float) {
        val g = GestureAccess.instance ?: return
        val cx = sw / 2
        val cy = sh / 2
        if (abs(dx) > abs(dy)) {
            val s = if (dx > 0) 1 else -1
            g.stroke(cx - s * sw * 0.3f, cy, cx + s * sw * 0.3f, cy, 220)
        } else {
            val s = if (dy > 0) 1 else -1
            g.stroke(cx, cy - s * sh * 0.2f, cx, cy + s * sh * 0.2f, 250)
        }
    }

    override fun onDestroy() {
        try { wm.removeView(overlay) } catch (e: Exception) {}
        try { landmarker.close() } catch (e: Exception) {}
        exec.shutdown()
        super.onDestroy()
    }
}
