package com.example.maqam

import org.json.JSONObject
import kotlin.math.*

/** Must stay identical to train.py. */
fun pitch(x: FloatArray, s: Int): Double? {
    val w = 1024
    var e = 0.0
    for (i in 0 until w) e += x[s + i] * x[s + i]
    if (sqrt(e / w) < 0.01) return null
    val n = DoubleArray(247) { 1.0 }
    var sum = 0.0
    for (t in 1..246) {
        var d = 0.0
        for (i in 0 until w) { val v = (x[s + i] - x[s + i + t]).toDouble(); d += v * v }
        sum += d
        n[t] = d * t / max(sum, 1e-9)
    }
    var t = 26
    while (t < 246 && n[t] >= 0.15) t++
    if (t >= 246) return null
    while (t + 1 < 246 && n[t + 1] < n[t]) t++
    val den = n[t - 1] - 2 * n[t] + n[t + 1]
    return 16000 / (t + if (den != 0.0) 0.5 * (n[t - 1] - n[t + 1]) / den else 0.0)
}

/** Rolling features for live use: same as detect(), with old frames fading over about 6 s. */
class Live(private val model: Model) {
    private val hist = DoubleArray(120)
    private val moves = DoubleArray(41)
    private var prev: Double? = null
    private var weight = 0.0
    fun push(f: Double?) {
        for (i in hist.indices) hist[i] *= 0.995
        for (i in moves.indices) moves[i] *= 0.995
        weight *= 0.995
        val c = f?.let { 1200 * log2(it / 55) }
        if (c != null) {
            hist[Math.floorMod(floor(c / 10 + 0.5).toInt(), 120)] += 1.0
            weight += 1.0
            val p = prev
            if (p != null && abs(c - p) <= 1000) moves[floor((c - p) / 50 + 0.5).toInt() + 20] += 1.0
        }
        prev = c
    }
    fun result() = model.classify(hist, moves, weight)
}

class Model(json: String) {
    private val o = JSONObject(json)

    /** All maqamat with confidence 0..1, or empty if too little voice. */
    fun detect(x: FloatArray): List<Pair<String, Double>> {
        val hist = DoubleArray(120)
        val moves = DoubleArray(41)
        var prev: Double? = null
        var count = 0
        var s = 0
        while (s < x.size - 1270) {
            val c = pitch(x, s)?.let { 1200 * log2(it / 55) }
            if (c != null) {
                hist[Math.floorMod(floor(c / 10 + 0.5).toInt(), 120)]++
                count++
                val p = prev
                if (p != null && abs(c - p) <= 1000) moves[floor((c - p) / 50 + 0.5).toInt() + 20]++
            }
            prev = c
            s += 512
        }
        return classify(hist, moves, count.toDouble())
    }

    fun classify(hist: DoubleArray, moves: DoubleArray, count: Double): List<Pair<String, Double>> {
        if (count < 30) return emptyList()
        val h = DoubleArray(120) { i ->
            sqrt((-2..2).sumOf { (3 - abs(it)) * hist[Math.floorMod(i - it, 120)] })
        }
        val peak = h.indices.maxByOrNull { h[it] }!!
        val hn = sqrt(h.sumOf { it * it })
        val m = DoubleArray(41) { sqrt(moves[it]) }
        val mn = max(sqrt(m.sumOf { it * it }), 1e-9)
        val f = DoubleArray(161) { if (it < 120) h[(it + peak) % 120] / hn else m[it - 120] / mn }
        val names = o.getJSONArray("classes")
        val w = o.getJSONArray("w")
        val b = o.getJSONArray("b")
        val z = DoubleArray(names.length()) { k ->
            val row = w.getJSONArray(k)
            b.getDouble(k) + f.indices.sumOf { f[it] * row.getDouble(it) }
        }
        val top = z.maxOrNull()!!
        val p = z.map { exp(it - top) }
        return p.indices.map { names.getString(it) to p[it] / p.sum() }
            .sortedByDescending { it.second }.take(8)
    }
}
