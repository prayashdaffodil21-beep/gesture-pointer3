package com.gesture.pointer

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Matrix
import android.graphics.PixelFormat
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
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.handlandmarker.HandLandmarker
import java.util.concurrent.Executors
import kotlin.math.max

class CameraService : LifecycleService() {
    private lateinit var wm: WindowManager
    private lateinit var overlay: OverlayView
    private lateinit var landmarker: HandLandmarker
    private lateinit var engine: Engine
    private lateinit var cfg: Cfg
    private val exec = Executors.newSingleThreadExecutor()
    private var lastProc = 0L
    private var lastTs = 0L

    override fun onCreate() {
        super.onCreate()
        cfg = Cfg(this)
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel("g", "Gesture Pointer", NotificationManager.IMPORTANCE_LOW))
        val n = Notification.Builder(this, "g").setContentTitle("Gesture Pointer is running")
            .setSmallIcon(android.R.drawable.ic_menu_camera).build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)
        else startForeground(1, n)

        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION") wm.defaultDisplay.getRealMetrics(dm)
        overlay = OverlayView(this)
        engine = Engine(this, overlay, dm.widthPixels.toFloat(), dm.heightPixels.toFloat(), resources.displayMetrics.density)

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
            .setRunningMode(RunningMode.VIDEO)
            .setNumHands(2)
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
            val now = SystemClock.uptimeMillis()
            if (cfg.b("battery") && engine.idle && now - lastProc < 400) return
            lastProc = now
            val raw = img.toBitmap()
            val m = Matrix()
            m.postRotate(img.imageInfo.rotationDegrees.toFloat())
            m.postScale(-1f, 1f)
            val bmp = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true)
            val showPv = cfg.b("preview")
            overlay.preview = if (showPv)
                Bitmap.createScaledBitmap(bmp, 160, (160f * bmp.height / bmp.width).toInt(), false)
            else null
            val ts = max(now, lastTs + 1)
            lastTs = ts
            val res = landmarker.detectForVideo(BitmapImageBuilder(bmp).build(), ts)
            val all = res.landmarks()
            if (all.isEmpty()) {
                engine.lost()
            } else {
                val labels = res.handednesses().map { it.firstOrNull()?.categoryName() ?: "Right" }
                engine.process(all, labels)
            }
            if (showPv) overlay.postInvalidate()
        } catch (e: Exception) {
        } finally {
            img.close()
        }
    }

    override fun onDestroy() {
        try { wm.removeView(overlay) } catch (e: Exception) {}
        try { landmarker.close() } catch (e: Exception) {}
        exec.shutdown()
        super.onDestroy()
    }
}
