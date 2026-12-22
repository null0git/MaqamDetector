package com.example.maqam

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

val NAMES = listOf("Ajam","Bayati","Hijaz","Kurd","Nahawand","Rast","Saba","Sikah")
val COLORS = intArrayOf(0xFFF2B84B.toInt(), 0xFF3B82F6.toInt(), 0xFFE4572E.toInt(), 0xFF8A9BB8.toInt(),
    0xFF2DD4BF.toInt(), 0xFF4ADE80.toInt(), 0xFF8B5CF6.toInt(), 0xFFEC6AA8.toInt())
fun colorOf(n: String) = COLORS[NAMES.indexOf(n).coerceAtLeast(0)]

/** Animated radar shape and top 5 bars. */
class ResultView(c: Context) : View(c) {
    private val goal = FloatArray(8)
    private val now = FloatArray(8)
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val d = resources.displayMetrics.density

    fun set(r: List<Pair<String, Double>>) {
        goal.fill(0f)
        for ((n, v) in r) NAMES.indexOf(n).let { if (it >= 0) goal[it] = v.toFloat() }
        onTop?.invoke(r.maxByOrNull { it.second }?.let { colorOf(it.first) } ?: 0)
        invalidate()
    }
    var onTop: ((Int) -> Unit)? = null

    override fun onMeasure(w: Int, h: Int) =
        setMeasuredDimension(MeasureSpec.getSize(w), (500 * d).toInt())

    override fun onDraw(c: Canvas) {
        var moving = false
        for (i in 0 until 8) {
            now[i] += (goal[i] - now[i]) * 0.15f
            if (abs(goal[i] - now[i]) > 0.002f) moving = true
        }
        val w = width.toFloat()
        val cx = w / 2
        val cy = 140 * d
        val radius = 110 * d
        fun px(i: Int, r: Float) = cx + r * sin(i * PI / 4).toFloat()
        fun py(i: Int, r: Float) = cy - r * cos(i * PI / 4).toFloat()
        p.style = Paint.Style.STROKE
        p.strokeWidth = d
        p.color = 0x66888888
        c.drawCircle(cx, cy, radius, p)
        val pts = List(8) { val r = radius * (0.25f + 0.7f * sqrt(now[it])); PointF(px(it, r), py(it, r)) }
        val path = Path().apply {
            moveTo(pts[0].x, pts[0].y)
            for (i in 0 until 8) {
                val a = pts[(i + 7) % 8]; val b = pts[i]; val e = pts[(i + 1) % 8]; val f = pts[(i + 2) % 8]
                cubicTo(b.x + (e.x - a.x) / 6, b.y + (e.y - a.y) / 6,
                    e.x - (f.x - b.x) / 6, e.y - (f.y - b.y) / 6, e.x, e.y)
            }
        }
        val best = now.indices.maxByOrNull { now[it] }!!
        val tint = if (now[best] > 0.01f) COLORS[best] else INK
        p.style = Paint.Style.FILL
        p.color = tint and 0x33FFFFFF
        c.drawPath(path, p)
        p.style = Paint.Style.STROKE
        p.strokeWidth = 4 * d
        p.color = tint
        c.drawPath(path, p)
        p.style = Paint.Style.FILL
        p.textSize = 11 * d
        p.textAlign = Paint.Align.CENTER
        for (i in 0 until 8) {
            p.color = COLORS[i]
            c.drawCircle(px(i, radius), py(i, radius), 6 * d, p)
            c.drawText(tr(NAMES[i]), px(i, radius + 30 * d), py(i, radius + 18 * d) + 4 * d, p)
        }
        p.textSize = 15 * d
        p.strokeCap = Paint.Cap.ROUND
        p.strokeWidth = 9 * d
        now.indices.sortedByDescending { now[it] }.take(5).forEachIndexed { row, i ->
            val y = (310 + row * 38) * d
            p.textAlign = Paint.Align.LEFT
            p.color = INK
            p.textAlign = Paint.Align.LEFT
            c.drawText(tr(NAMES[i]), 0f, y + 5 * d, p)
            p.textAlign = Paint.Align.RIGHT
            c.drawText("${(now[i] * 100).roundToInt()}%", w, y + 5 * d, p)
            val from = 90 * d
            val to = w - 56 * d
            p.color = 0x33888888
            c.drawLine(from, y, to, y, p)
            p.color = COLORS[i]
            c.drawLine(from, y, from + (to - from) * now[i], y, p)
        }
        if (moving) postInvalidateOnAnimation()
    }
}

/** Colour strip, one block per 10 s. Tap a block to inspect it. */
class TimelineView(c: Context, val pick: (Int) -> Unit) : View(c) {
    private var colors = listOf<Int>()
    private val p = Paint()
    fun set(list: List<Int>) { colors = list; invalidate() }
    override fun onDraw(c: Canvas) {
        c.drawColor(0x33888888)
        val step = width.toFloat() / max(colors.size, 1)
        colors.forEachIndexed { i, col ->
            p.color = col
            c.drawRect(i * step, 0f, (i + 1) * step - 2, height.toFloat(), p)
        }
    }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP && colors.isNotEmpty())
            pick((e.x / width * colors.size).toInt().coerceIn(0, colors.size - 1))
        return true
    }
}
