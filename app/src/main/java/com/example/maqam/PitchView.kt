package com.example.maqam

import android.content.Context
import android.graphics.*
import android.view.View
import kotlin.math.*

/** Scrolling pitch trace. With a scale set, shows that maqam's notes as lanes. */
class PitchView(c: Context) : View(c) {
    private val notes = arrayOf("C","C♯","D","E♭","E","F","F♯","G","A♭","A","B♭","B")
    private val trace = ArrayDeque<Float?>()
    private var hz: Double? = null
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    var compact = false
    var focus: Float? = null
    private var scale: FloatArray? = null
    private var accent = 0
    private var tonic: Float? = null
    private val seed = ArrayList<Float>()
    private var hit = 0
    private var total = 0

    fun setScale(s: FloatArray?, color: Int, t: Float? = null) {
        scale = s; accent = color; tonic = t; seed.clear(); hit = 0; total = 0; focus = null; invalidate()
    }

    private fun gap(m: Float): Float {
        val t = tonic ?: return 99f
        return scale!!.minOf { val d = ((m - t - it) % 12 + 12) % 12; min(d, 12 - d) }
    }

    fun push(f: Double?) {
        hz = f
        val m = f?.let { (69 + 12 * log2(it / 440)).toFloat() }
        trace.addLast(m)
        if (trace.size > 120) trace.removeFirst()
        if (m != null && scale != null) {
            if (tonic == null) { seed += m; if (seed.size >= 40) tonic = seed.sorted()[seed.size / 2] }
            else { total++; if (gap(m) < 0.4f) hit++ }
        }
        invalidate()
    }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val ink = if (compact) -1 else INK
        val w = width.toFloat()
        val top = (if (compact) 34 else 110) * d
        val mid = trace.lastOrNull { it != null } ?: tonic?.plus(6f) ?: 57f
        val step = (height - top) / 14f
        fun y(m: Float) = top + (height - top) / 2 - (m - mid) * step
        val m = hz?.let { 69 + 12 * log2(it / 440) }
        val n = m?.roundToInt()
        p.style = Paint.Style.FILL
        p.textAlign = Paint.Align.CENTER
        p.color = ink
        p.textSize = (if (compact) 22 else 56) * d
        c.drawText(if (n == null) "–" else notes[Math.floorMod(n, 12)] + (n / 12 - 1), w / 2, (if (compact) 26 else 60) * d, p)
        if (!compact) {
            p.textSize = 15 * d
            p.color = if (m != null && abs(m - n!!) < 0.15) 0xFF6FE0C2.toInt() else 0xFF8E9894.toInt()
            val extra = when {
                scale == null -> ""
                tonic == null -> "   Hold your starting note"
                total > 20 -> "   On scale ${hit * 100 / total}%"
                else -> ""
            }
            c.drawText((if (m == null) "Recite to see your pitch"
                else "%.1f Hz   %+d cents".format(hz, ((m - n!!) * 100).roundToInt())) + extra, w / 2, 90 * d, p)
        }
        c.save()
        c.clipRect(0f, top, w, height.toFloat())
        p.textSize = 11 * d
        p.strokeWidth = d
        val sc = scale
        val t = tonic
        if (sc != null && t != null) {
            for (oct in -5..5) sc.forEachIndexed { idx, o ->
                val v = t + o + 12 * oct
                if (v < mid - 8 || v > mid + 8) return@forEachIndexed
                val on = m != null && abs(m - v) < 0.4f
                val big = focus == o
                p.color = accent and 0xFFFFFF or ((if (on || big) 0xDD else 0x55) shl 24)
                p.strokeWidth = (if (on || big) 3f else 1.5f) * d
                c.drawLine(30 * d, y(v), w, y(v), p)
                p.textAlign = Paint.Align.LEFT
                c.drawText("${idx % 7 + 1}", 8 * d, y(v) + 4 * d, p)
            }
        } else {
            for (k in mid.toInt() - 8..mid.toInt() + 8) {
                p.color = ink and 0x22FFFFFF
                c.drawLine(30 * d, y(k.toFloat()), w, y(k.toFloat()), p)
                p.color = ink and 0x88FFFFFF.toInt()
                p.textAlign = Paint.Align.LEFT
                c.drawText(notes[Math.floorMod(k, 12)], 6 * d, y(k.toFloat()) + 4 * d, p)
            }
        }
        p.strokeCap = Paint.Cap.ROUND
        val line = if (accent != 0) accent else 0xFFE8B75A.toInt()
        val list = trace.toList()
        val dx = (w - 36 * d) / 120
        for (i in 1 until list.size) {
            val a = list[i - 1]
            val b = list[i]
            if (a == null || b == null || abs(a - b) > 3) continue
            val fade = 40 + 215 * i / list.size
            for ((wd, al) in listOf(14f to fade / 5, 4f to fade)) {
                p.strokeWidth = wd * d
                p.color = (line and 0xFFFFFF) or (al shl 24)
                c.drawLine(34 * d + (i - 1) * dx, y(a), 34 * d + i * dx, y(b), p)
            }
        }
        c.restore()
    }
}
