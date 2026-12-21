package com.example.maqam

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.media.*
import android.os.Bundle
import android.view.WindowManager
import android.widget.*
import java.text.DateFormat
import java.util.Date
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val gold = 0xFFE8B75A.toInt()
    private val ink = 0xFF17143A.toInt()
    @Volatile private var recording = false
    private lateinit var model: Model
    private lateinit var pitchView: PitchView
    private lateinit var button: Button
    private lateinit var results: LinearLayout
    private var last = ""

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun text(s: String, size: Float = 16f) =
        TextView(this).apply { text = s; textSize = size; setTextColor(-1); setPadding(0, dp(6), 0, dp(2)) }
    private fun action(s: String, run: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; textSize = 17f; setTextColor(ink)
        background = GradientDrawable().apply { setColor(gold); cornerRadius = dp(28).toFloat() }
        setOnClickListener { run() }
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        window.statusBarColor = ink
        model = Model(assets.open("model.json").bufferedReader().use { it.readText() })
        pitchView = PitchView(this)
        button = action("Start reciting") { toggle() }
        results = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
            addView(pitchView, -1, dp(320))
            addView(button, -1, dp(56))
            addView(results)
            addView(action("History") { history() }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(16) })
            addView(action("Share result") {
                startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(Intent.EXTRA_TEXT, last), "Share"))
            }, LinearLayout.LayoutParams(-1, dp(48)).apply { topMargin = dp(8) })
            addView(text("Estimates for practice, not a ruling. Trained on Maqam478 (Apache 2.0) and 3869Maqam (CC BY 4.0).", 12f))
        }
        setContentView(ScrollView(this).apply { setBackgroundColor(ink); addView(root) })
    }

    private fun toggle() {
        if (recording) { recording = false; return }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != 0) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        recording = true
        button.text = "Stop and detect"
        results.removeAllViews()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        thread {
            val outcome = runCatching {
                val audio = record()
                runOnUiThread { button.isEnabled = false; button.text = "Analysing…" }
                model.detect(audio)
            }
            runOnUiThread {
                recording = false
                button.isEnabled = true
                button.text = "Start reciting"
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                outcome.onSuccess { show(it) }
                    .onFailure { results.addView(text("Could not record: ${it.message}")) }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun record(): FloatArray {
        val all = FloatArray(16000 * 60)
        val buf = ShortArray(1600)
        var n = 0
        val rec = AudioRecord(MediaRecorder.AudioSource.MIC, 16000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 64000)
        try {
            rec.startRecording()
            while (recording && n < all.size) {
                val r = rec.read(buf, 0, minOf(buf.size, all.size - n))
                check(r > 0) { "microphone read failed" }
                for (i in 0 until r) all[n++] = buf[i] / 32768f
                if (n >= 1270) pitch(all, n - 1270).let { runOnUiThread { pitchView.push(it) } }
            }
        } finally { rec.release() }
        return all.copyOf(n)
    }

    private fun show(top: List<Pair<String, Double>>) {
        if (top.isEmpty()) { results.addView(text("Not enough voice heard. Recite for at least 10 seconds.")); return }
        if (top[0].second < 0.5) results.addView(text("Unsure. Try a longer, clearer passage."))
        for ((name, p) in top) {
            results.addView(text("$name   ${"%.1f".format(p * 100)}%", 18f))
            results.addView(ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000; progress = (p * 1000).toInt(); progressTintList = ColorStateList.valueOf(gold)
            }, -1, dp(10))
        }
        last = top.joinToString("\n") { "${it.first} ${"%.1f".format(it.second * 100)}%" }
        val prefs = getSharedPreferences("h", MODE_PRIVATE)
        val line = DateFormat.getDateTimeInstance().format(Date()) + "\n" + last.lineSequence().first()
        prefs.edit().putString("h", (line + "\n\n" + prefs.getString("h", "")).take(3000)).apply()
    }

    private fun history() {
        AlertDialog.Builder(this).setTitle("History")
            .setMessage(getSharedPreferences("h", MODE_PRIVATE).getString("h", null) ?: "No recitations yet.")
            .setPositiveButton("Close", null)
            .setNegativeButton("Clear") { _, _ -> getSharedPreferences("h", MODE_PRIVATE).edit().clear().apply() }
            .show()
    }

    override fun onStop() { recording = false; super.onStop() }
}
