package com.gesture.pointer

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Toast

class GestureAccess : AccessibilityService() {
    companion object { @Volatile var instance: GestureAccess? = null }

    private val main = Handler(Looper.getMainLooper())

    override fun onServiceConnected() {
        instance = this
        if (Cfg(this).b("auto")) {
            try {
                startForegroundService(Intent(this, CameraService::class.java))
            } catch (e: Exception) {
            }
        }
    }

    override fun onUnbind(intent: Intent?): Boolean { instance = null; return super.onUnbind(intent) }
    override fun onAccessibilityEvent(e: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private fun toast(s: String) {
        main.post { Toast.makeText(this, s, Toast.LENGTH_SHORT).show() }
    }

    fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, dur: Long, retry: Boolean = true) {
        val p = Path()
        p.moveTo(x1, y1)
        if (x1 != x2 || y1 != y2) p.lineTo(x2, y2) else p.lineTo(x1 + 1f, y1)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, dur)).build()
        val cb = object : AccessibilityService.GestureResultCallback() {
            override fun onCancelled(gd: GestureDescription?) {
                if (retry) main.postDelayed({ stroke(x1, y1, x2, y2, dur, false) }, 60)
            }
        }
        val ok = dispatchGesture(g, cb, null)
        if (!ok && retry) main.postDelayed({ stroke(x1, y1, x2, y2, dur, false) }, 60)
    }

    fun pinch(cx: Float, cy: Float, r1: Float, r2: Float) {
        val p1 = Path()
        p1.moveTo(cx - r1, cy); p1.lineTo(cx - r2, cy)
        val p2 = Path()
        p2.moveTo(cx + r1, cy); p2.lineTo(cx + r2, cy)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p1, 0, 300))
            .addStroke(GestureDescription.StrokeDescription(p2, 0, 300)).build()
        dispatchGesture(g, null, null)
    }

    private fun editable(n: AccessibilityNodeInfo?): AccessibilityNodeInfo? {
        if (n == null) return null
        if (n.isEditable && n.isFocused) return n
        for (i in 0 until n.childCount) {
            val r = editable(n.getChild(i))
            if (r != null) return r
        }
        return null
    }

    fun typeKey(k: String) {
        var node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (node == null) node = rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (node == null) node = editable(rootInActiveWindow)
        if (node == null) {
            toast("No text box found - tap one first")
            return
        }
        if (k == "GO") {
            if (Build.VERSION.SDK_INT >= 30)
                node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
            return
        }
        var t = if (node.isShowingHintText) "" else (node.text?.toString() ?: "")
        t = when (k) {
            "DEL" -> t.dropLast(1)
            "SPACE" -> "$t "
            else -> t + k
        }
        val b = Bundle()
        b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, t)
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
        if (!ok) toast("This text box does not allow typing")
    }
}
