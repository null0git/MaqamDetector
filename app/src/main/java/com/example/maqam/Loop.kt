package com.example.maqam

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.graphics.*
import android.media.*
import android.view.View
import android.widget.*
import kotlin.concurrent.thread
import kotlin.math.*

/** Null when the sound is fine. */
fun soundWarning(x: FloatArray): String? {
    val levels = (0 until x.size / 512).map { f ->
        var e = 0.0
        for (i in f * 512 until f * 512 + 512) e += x[i] * x[i]
        sqrt(e / 512)
    }.sorted()
    if (levels.isEmpty()) return null
    val voice = levels[levels.size * 9 / 10]
    return when {
        voice < 0.03 -> tr("Too quiet: move closer to the microphone.")
        levels[levels.size / 10] > voice / 4 -> tr("Too noisy: try a quieter place.")
        else -> null
    }
}

/** Pitch in semitones around its own median, so different voice ranges compare. */
private fun contour(x: FloatArray): List<Float?> {
    val raw = (0 until max(0, x.size - 1270) step 512).map { s ->
        pitch(x, s)?.let { (12 * log2(it / 440)).toFloat() }
    }
    val sorted = raw.filterNotNull().sorted()
    if (sorted.isEmpty()) return raw
    return raw.map { it?.minus(sorted[sorted.size / 2]) }
}

private class Compare(c: Context) : View(c) {
    var ref = listOf<Float?>()
    var mine = listOf<Float?>()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    override fun onDraw(c: Canvas) {
        p.strokeWidth = 7f
        val n = max(ref.size, 2)
        for ((line, color) in listOf(ref to 0xFF8A9BB8.toInt(), mine to 0xFFE8B75A.toInt())) {
            p.color = color
            line.forEachIndexed { i, v ->
                if (v != null) c.drawCircle(i * width / n.toFloat(),
                    height / 2f - v.coerceIn(-12f, 12f) * height / 26, 4f, p)
            }
        }
    }
}

@android.annotation.SuppressLint("MissingPermission")
fun showLoop(a: Activity, part: FloatArray): AlertDialog {
    val view = Compare(a)
    val status = TextView(a).apply { setPadding(32, 16, 32, 16) }
    val listen = Button(a).apply { text = tr("Listen (loop)") }
    val imitate = Button(a).apply { text = tr("Imitate"); isEnabled = false }
    var track: AudioTrack? = null
    val open = java.util.concurrent.atomic.AtomicBoolean(true)
    var recording = false
    fun stop() { track?.release(); track = null }
    thread {
        val c = contour(part)
        a.runOnUiThread { view.ref = c; view.invalidate(); imitate.isEnabled = true }
    }
    listen.setOnClickListener {
        if (recording) return@setOnClickListener
        if (track != null) { stop(); return@setOnClickListener }
        val pcm = ShortArray(part.size) { (part[it] * 32767).toInt().coerceIn(-32768, 32767).toShort() }
        track = AudioTrack(AudioManager.STREAM_MUSIC, 16000, AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT, pcm.size * 2, AudioTrack.MODE_STATIC).apply {
            write(pcm, 0, pcm.size)
            setLoopPoints(0, pcm.size, -1)
            play()
        }
    }
    imitate.setOnClickListener {
        if (a.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) != 0) {
            a.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 1)
            return@setOnClickListener
        }
        stop()
        recording = true
        imitate.isEnabled = false
        status.text = tr("Recite now")
        thread {
            val result = runCatching {
                val x = FloatArray(part.size)
                val buf = ShortArray(1600)
                var n = 0
                val rec = AudioRecord(MediaRecorder.AudioSource.MIC, 16000,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 64000)
                try {
                    rec.startRecording()
                    while (open.get() && n < x.size) {
                        val r = rec.read(buf, 0, min(buf.size, x.size - n))
                        check(r > 0)
                        for (i in 0 until r) x[n++] = buf[i] / 32768f
                    }
                } finally { rec.release() }
                x to contour(x)
            }
            a.runOnUiThread {
                recording = false
                imitate.isEnabled = true
                result.onSuccess { (x, mine) ->
                    view.mine = mine
                    view.invalidate()
                    val pairs = view.ref.zip(mine).filter { it.first != null }
                    val close = pairs.count { (r, m) -> m != null && abs(r!! - m) <= 1 }
                    status.text = soundWarning(x)
                        ?: "${tr("Pitch match")} ${if (pairs.isEmpty()) 0 else close * 100 / pairs.size}%"
                }.onFailure { status.text = tr("Could not record") }
            }
        }
    }
    val box = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        addView(view, -1, (220 * a.resources.displayMetrics.density).toInt())
        addView(status)
        addView(listen)
        addView(imitate)
    }
    return AlertDialog.Builder(a).setTitle(tr("Loop and imitate")).setView(box)
        .setPositiveButton(tr("Close"), null)
        .setOnDismissListener { open.set(false); stop() }.show()
}
