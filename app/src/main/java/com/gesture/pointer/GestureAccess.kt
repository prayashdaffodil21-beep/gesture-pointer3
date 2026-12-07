package com.gesture.pointer

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Build
import android.os.Bundle
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class GestureAccess : AccessibilityService() {
    companion object { @Volatile var instance: GestureAccess? = null }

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

    fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, dur: Long) {
        val p = Path()
        p.moveTo(x1, y1)
        if (x1 != x2 || y1 != y2) p.lineTo(x2, y2)
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, dur)).build()
        dispatchGesture(g, null, null)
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

    fun typeKey(k: String) {
        val node = findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return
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
        node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b)
    }
}
