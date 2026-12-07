package com.gesture.pointer

import android.content.Context

class Cfg(c: Context) {
    private val p = c.getSharedPreferences("cfg", Context.MODE_PRIVATE)
    private val off = setOf("left", "preview", "auto")

    fun i(k: String): Int = p.getInt(k, 50)
    fun b(k: String): Boolean = p.getBoolean(k, k !in off)
    fun setI(k: String, v: Int) { p.edit().putInt(k, v).apply() }
    fun setB(k: String, v: Boolean) { p.edit().putBoolean(k, v).apply() }
}
