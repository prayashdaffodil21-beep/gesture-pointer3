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
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val cfg = Cfg(this)
        val l = LinearLayout(this)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(48, 96, 48, 48)
        val sv = ScrollView(this)
        sv.addView(l)

        fun label(s: String) {
            val t = TextView(this)
            t.text = s
            t.textSize = 15f
            t.setPadding(0, 24, 0, 0)
            l.addView(t)
        }
        fun btn(s: String, a: () -> Unit) {
            val x = Button(this)
            x.text = s
            x.setOnClickListener { a() }
            l.addView(x)
        }
        fun bar(s: String, k: String) {
            label(s)
            val sb = SeekBar(this)
            sb.max = 100
            sb.progress = cfg.i(k)
            sb.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) { if (u) cfg.setI(k, p) }
                override fun onStartTrackingTouch(s: SeekBar?) {}
                override fun onStopTrackingTouch(s: SeekBar?) {}
            })
            l.addView(sb)
        }
        fun opt(s: String, k: String) {
            val x = Switch(this)
            x.text = s
            x.isChecked = cfg.b(k)
            x.setOnCheckedChangeListener { _, v -> cfg.setB(k, v) }
            l.addView(x)
        }

        label("Gesture Pointer\n\nDo steps 1-3 once, then press START.\n\nIndex finger = pointer\nThumb + index pinch = tap\nIndex + middle, move = scroll\nFist = back, palm = home\nThumb up/down = volume\nPinky = lock, 3 fingers = pause\nThumb+index+middle = screenshot\nBoth hands pinch = zoom")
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

        label("SETTINGS (apply after pressing START again)")
        bar("Pointer sensitivity (higher = less hand movement)", "sens")
        bar("Smoothness (higher = steadier, slower)", "smooth")
        opt("Left-hand mode", "left")
        opt("Stabiliser (freeze pointer while pinching)", "stab")
        opt("Screenshot gesture", "shot")
        opt("Back gesture (fist)", "back")
        opt("Home gesture (open palm)", "home")
        opt("Notification swipe (two fingers, top edge)", "notif")
        opt("Volume gesture (thumb up/down)", "vol")
        opt("Lock gesture (pinky)", "lock")
        opt("Zoom gesture (two hands)", "zoom")
        opt("Pause gesture (3 fingers)", "pause")
        opt("Show camera preview", "preview")
        opt("Battery saver (slow down when no hand)", "battery")
        opt("Auto-start when accessibility starts", "auto")
        setContentView(sv)
    }
}
