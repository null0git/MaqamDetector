package com.example.maqam

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

/** Scrolling pitch ribbon with the current note and its offset in cents. */
class PitchView(c: Context) : View(c) {
    private val notes = arrayOf("C","C♯","D","E♭","E","F","F♯","G","A♭","A","B♭","B")
    private val trace = ArrayDeque<Float?>()
    private var hz: Double? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)

    fun push(f: Double?) {
        hz = f
        trace.addLast(f?.let { (69 + 12 * log2(it / 440)).toFloat() })
        if (trace.size > 90) trace.removeFirst()
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat()
        val top = 110 * d
        val mid = trace.lastOrNull { it != null } ?: 57f
        val step = (height - top) / 12f
        fun y(m: Float) = top + (height - top) / 2 - (m - mid) * step
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.color = INK
        p.textSize = 56 * d
        val m = hz?.let { 69 + 12 * log2(it / 440) }
        val n = m?.roundToInt()
        c.drawText(if (n == null) "–" else notes[Math.floorMod(n, 12)] + (n / 12 - 1), w / 2, 60 * d, p)
        p.textSize = 15 * d
        p.color = if (m != null && abs(m - n!!) < 0.15) 0xFF6FE0C2.toInt() else 0xFF8E9894.toInt()
        c.drawText(if (m == null) "Recite to see your pitch"
            else "%.1f Hz   %+d cents".format(hz, ((m - n!!) * 100).roundToInt()), w / 2, 90 * d, p)
        c.save()
        c.clipRect(0f, top, w, height.toFloat())
        p.strokeWidth = d
        p.textSize = 11 * d
        for (k in mid.toInt() - 7..mid.toInt() + 7) {
            p.color = INK and 0x22FFFFFF
            c.drawLine(28 * d, y(k.toFloat()), w, y(k.toFloat()), p)
            p.color = INK and 0x88FFFFFF.toInt()
            c.drawText(notes[Math.floorMod(k, 12)], 14 * d, y(k.toFloat()) + 4 * d, p)
        }
        p.color = 0xFFE8B75A.toInt()
        p.strokeWidth = 4 * d
        p.strokeCap = Paint.Cap.ROUND
        val list = trace.toList()
        val dx = (w - 32 * d) / 90
        for (i in 1 until list.size) {
            val a = list[i - 1]
            val b = list[i]
            if (a != null && b != null && abs(a - b) < 3)
                c.drawLine(32 * d + (i - 1) * dx, y(a), 32 * d + i * dx, y(b), p)
        }
        c.restore()
    }
}
