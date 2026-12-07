package com.gesture.pointer

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val l = LinearLayout(this)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(48, 96, 48, 48)
        val t = TextView(this)
        t.text = "Gesture Pointer\n\nDo steps 1-3 once, then press START. A blue hand scan appears over every app.\n\nIndex finger = pointer\nThumb + index pinch = tap / open\nIndex + middle fingers, move = scroll / swipe\n"
        t.textSize = 16f
        l.addView(t)
        fun btn(s: String, a: () -> Unit) {
            val x = Button(this)
            x.text = s
            x.setOnClickListener { a() }
            l.addView(x)
        }
        btn("1. Allow camera") {
            val p = mutableListOf(Manifest.permission.CAMERA)
            if (Build.VERSION.SDK_INT >= 33) p.add("android.permission.POST_NOTIFICATIONS")
            requestPermissions(p.toTypedArray(), 1)
        }
        btn("2. Allow display over other apps") {
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
        }
        btn("3. Turn on accessibility service") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        btn("START") {
            when {
                checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED ->
                    Toast.makeText(this, "Do step 1 first", Toast.LENGTH_LONG).show()
                !Settings.canDrawOverlays(this) ->
                    Toast.makeText(this, "Do step 2 first", Toast.LENGTH_LONG).show()
                GestureAccess.instance == null ->
                    Toast.makeText(this, "Do step 3 first", Toast.LENGTH_LONG).show()
                else -> {
                    startForegroundService(Intent(this, CameraService::class.java))
                    moveTaskToBack(true)
                }
            }
        }
        btn("STOP") { stopService(Intent(this, CameraService::class.java)) }
        setContentView(l)
    }
}
