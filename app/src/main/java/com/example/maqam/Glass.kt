package com.example.maqam

import android.content.Context
import android.graphics.*
import android.view.View

/** Dark or light base with soft colour glows. The glow follows the detected maqam. */
class GlassBackground(c: Context, private val dark: Boolean) : View(c) {
    private var tint = 0xFF2DD4BF.toInt()
    private var goal = tint
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun setTint(c: Int) { goal = if (c == 0) 0xFF2DD4BF.toInt() else c; invalidate() }

    private fun mix(a: Int, b: Int): Int {
        fun ch(s: Int) = (((a shr s) and 255) * 0.92 + ((b shr s) and 255) * 0.08).toInt()
        return 0xFF shl 24 or (ch(16) shl 16) or (ch(8) shl 8) or ch(0)
    }

    override fun onDraw(c: Canvas) {
        c.drawColor(if (dark) 0xFF070B0D.toInt() else 0xFFDDE7E4.toInt())
        val w = width.toFloat()
        val h = height.toFloat()
        val a = if (dark) 0x66 else 0x55
        for ((x, y, r) in listOf(Triple(0.1f, 0.08f, 0.7f), Triple(1f, 0.45f, 0.6f), Triple(0.2f, 0.95f, 0.7f))) {
            p.shader = RadialGradient(x * w, y * h, r * w, (tint and 0xFFFFFF) or (a shl 24), 0, Shader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, p)
        }
        if (tint != goal) { val n = mix(tint, goal); tint = if (n == tint) goal else n; postInvalidateOnAnimation() }
    }
}
