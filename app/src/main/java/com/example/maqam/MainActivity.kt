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
import android.view.Gravity
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : Activity() {
    private val green = 0xFF2FD39B.toInt()
    private var dark = true
    private var target: String? = null
    private var audioData = FloatArray(0)
    private var selected = -1
    private var dialog: AlertDialog? = null
    private var player: android.media.MediaPlayer? = null
    private val handler = android.os.Handler(android.os.Looper.getMainLooper())
    @Volatile private var mode = 0 // 0 idle, 1 live, 2 record
    private var working = false
    private val busy = AtomicBoolean(false)
    private lateinit var model: Model
    private lateinit var pitchView: PitchView
    private lateinit var result: ResultView
    private lateinit var timeline: TimelineView
    private lateinit var heading: TextView
    private lateinit var info: TextView
    private val buttons = mutableListOf<Button>()
    private var parts = listOf<List<Pair<String, Double>>>()
    private var summary = ""

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun text(s: String, size: Float, color: Int = INK) =
        TextView(this).apply { text = tr(s); textSize = size; setTextColor(color); setPadding(0, dp(6), 0, dp(6)) }
    private fun shape(c: Int, r: Int) = GradientDrawable().apply { setColor(c); cornerRadius = dp(r).toFloat(); if ((c ushr 24) in 1..254) setStroke(dp(1), INK and 0x33FFFFFF) }
    private fun button(s: String, fill: Int, fg: Int, run: () -> Unit) = Button(this).apply {
        text = tr(s); isAllCaps = false; textSize = 17f; setTextColor(fg); background = shape(fill, 28)
        setOnClickListener { run() }
    }
    private fun LinearLayout.add(v: android.view.View, h: Int = -2, top: Int = 8) =
        addView(v, LinearLayout.LayoutParams(-1, h).apply { topMargin = dp(top) })

    override fun onCreate(state: Bundle?) {
        val set = getSharedPreferences("s", MODE_PRIVATE)
        dark = set.getBoolean("dark", true)
        ARABIC = set.getBoolean("ar", false)
        INK = if (dark) -1 else 0xFF14201C.toInt()
        if (!dark) setTheme(android.R.style.Theme_Material_Light_NoActionBar)
        super.onCreate(state)
        val page = if (dark) 0xFF000000.toInt() else 0xFFE9EEEC.toInt()
        val card = if (dark) 0x1AFFFFFF else 0xAAFFFFFF.toInt()
        val soft = if (dark) 0x26FFFFFF else 0x80FFFFFF.toInt()
        window.decorView.layoutDirection = if (ARABIC) 1 else 0
        window.statusBarColor = page
        val bg = GlassBackground(this, dark)
        if (!dark) window.decorView.systemUiVisibility = 8192
        model = Model(assets.open("model.json").bufferedReader().use { it.readText() })
        pitchView = PitchView(this)
        result = ResultView(this).apply { onTop = { bg.setTint(it) } }
        timeline = TimelineView(this) { i ->
            selected = i
            result.set(parts[i])
            info.text = "${time(i)}  ${label(parts[i])}"
        }
        heading = text("Not listening", 30f).apply { setTypeface(null, 1) }
        info = text("Play any recitation, or use your microphone.", 15f, 0xFF8E9894.toInt())
        buttons += button("Use microphone", green, 0xFF06281C.toInt()) { toggle(1) }
        buttons += button("Record, then break it down", soft, INK) { toggle(2) }
        buttons += button("Analyse a recitation", soft, INK) {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE).setType("audio/*"), 2)
        }
        buttons += button("Practice a maqam", soft, INK) { practice() }
        buttons += button("Saved sessions", soft, INK) { sessions() }
        buttons += button("Maqam guide", soft, INK) { guide() }
        buttons += button("Progress", soft, INK) { progress() }
        buttons += button("Loop selected part", soft, INK) { loop() }
        buttons += button("Floating mode", soft, INK) { floating() }
        buttons += button("Hum guide", soft, INK) { hum() }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(20), dp(20), dp(20))
            background = shape(card, 28)
            add(heading); add(info)
            add(result)
            add(text("Pitch", 17f, 0xFF8E9894.toInt()))
            add(pitchView, dp(300))
            add(text("Timeline (tap a block)", 17f, 0xFF8E9894.toInt()))
            add(timeline, dp(44))
            buttons.take(3).forEach { add(it, dp(56), 12) }
            buttons.drop(3).chunked(2).forEach { row ->
                add(LinearLayout(this@MainActivity).apply {
                    row.forEach { addView(it, LinearLayout.LayoutParams(0, dp(52), 1f).apply { setMargins(dp(4), 0, dp(4), 0) }) }
                }, dp(52), 10)
            }
        }
        val bar = FrameLayout(this).apply {
            addView(text("Maqam", 22f).apply { gravity = Gravity.CENTER }, -1, dp(56))
            addView(button("\u2699", 0, INK) { menu() }, FrameLayout.LayoutParams(dp(64), dp(56), Gravity.END))
        }
        setContentView(FrameLayout(this).apply { addView(bg, -1, -1); addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            add(bar, dp(56), 0)
            add(ScrollView(this@MainActivity).apply { setPadding(dp(8), 0, dp(8), 0); addView(body) }, -1, 0)
        }) })
    }

    private fun time(i: Int) = "%d:%02d".format(i / 6, i % 6 * 10)
    private fun label(r: List<Pair<String, Double>>) = when {
        r.isEmpty() -> "No voice"
        r[0].second < 0.45 -> "Unsure"
        else -> r[0].first
    }

    private fun toggle(m: Int) {
        if (mode != 0) { mode = 0; return }
        stopPlayer()
        if (working) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != 0) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        mode = m
        working = true
        val pressed = buttons[m - 1]
        val old = pressed.text
        buttons.forEach { it.isEnabled = it == pressed }
        pressed.text = tr("Stop")
        heading.text = tr(if (m == 1) "Listening" else "Recording")
        info.text = if (m == 1) "Results update every few seconds." else "Press Stop to analyse (up to 10 minutes)."
        parts = listOf(); timeline.set(listOf()); result.set(listOf()); audioData = FloatArray(0); selected = -1
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        thread {
            val audio = runCatching { record(m) }
            runOnUiThread {
                mode = 0
                pressed.text = old
                val goal = target
                target = null
                pitchView.setScale(null, 0)
                pitchView.push(null)
                window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                if (m == 1 && audio.isSuccess) { done(if (goal == null) "Not listening" else goal) }
                else analyse(true) { audio.getOrThrow() }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun record(m: Int): FloatArray {
        val all = FloatArray(16000 * if (m == 1) 4 else 600)
        val live = Live(model)
        var pos = 0
        val buf = ShortArray(800)
        var n = 0
        var fresh = 0
        val rec = AudioRecord(MediaRecorder.AudioSource.MIC, 16000,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, 64000)
        try {
            rec.startRecording()
            while (mode == m && (m == 1 || n < all.size)) {
                val r = rec.read(buf, 0, buf.size)
                check(r > 0) { "microphone read failed" }
                if (m == 1 && n + r > all.size) {
                    val drop = n + r - all.size
                    System.arraycopy(all, drop, all, 0, n - drop)
                    n -= drop
                    pos -= drop
                }
                var i = 0
                while (i < r && n < all.size) all[n++] = buf[i++] / 32768f
                while (pos + 1270 <= n) {
                    val f = pitch(all, pos)
                    live.push(f)
                    runOnUiThread { pitchView.push(f) }
                    pos += 512
                }
                fresh += r
                if (m == 1 && fresh >= 8000) {
                    fresh = 0
                    val top = live.result()
                    val warn = soundWarning(all.copyOf(n))
                    runOnUiThread {
                        if (mode == 1 && top.isNotEmpty()) {
                            result.set(top); summary = share(top)
                            val g = target
                            if (g == null) heading.text = tr(label(top)) else {
                                val v = top.first { it.first == g }.second
                                val hit = top[0].first == g && v >= 0.45
                                heading.text = "${tr(g)} ${(v * 100).toInt()}%"
                                info.text = tr(if (hit) "Matching" else if (v >= 0.2) "Getting closer" else "Not yet")
                                if (hit) pitchView.performHapticFeedback(android.view.HapticFeedbackConstants.CLOCK_TICK)
                            }
                        }
                        if (mode == 1 && target == null) info.text = warn ?: tr("Live: updates twice a second")
                    }
                }
            }
        } finally { rec.release() }
        return all.copyOf(n)
    }

    override fun onActivityResult(code: Int, status: Int, data: Intent?) {
        if (code == 3 && status == RESULT_OK && data != null) {
            startForegroundService(Intent(this, ListenService::class.java).putExtra("code", status).putExtra("data", data))
            moveTaskToBack(true)
            return
        }
        val uri = data?.data ?: return
        if (code != 2 || working || status != RESULT_OK) return
        working = true
        buttons.forEach { it.isEnabled = false }
        analyse(true) { decode(this, uri) }
    }

    private fun analyse(save: Boolean, play: java.io.File? = null, load: () -> FloatArray) {
        heading.text = tr("Analysing")
        parts = listOf(); timeline.set(listOf()); audioData = FloatArray(0); selected = -1
        thread {
            val outcome = runCatching {
                val x = load()
                val total = model.detect(x)
                val list = (0 until x.size step 160000).map {
                    runOnUiThread { info.text = "Part ${it / 160000 + 1} of ${(x.size + 159999) / 160000}" }
                    model.detect(x.copyOfRange(it, minOf(it + 160000, x.size)))
                }
                if (save && total.isNotEmpty()) {
                    val dir = java.io.File(filesDir, "sessions").apply { mkdirs() }
                    saveWav(java.io.File(dir, java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", java.util.Locale.US).format(Date()) + ".wav"), x)
                }
                val warn = soundWarning(x)
                runOnUiThread { audioData = x }
                Triple(total, list, stats(x) to warn)
            }
            runOnUiThread {
                outcome.onSuccess { (total, list, extra) ->
                    val (st, warn) = extra
                    parts = list
                    result.set(total)
                    timeline.set(list.map { if (label(it) in NAMES) colorOf(label(it)) else 0xFF444444.toInt() })
                    summary = share(total) + "\n\n" +
                        list.mapIndexed { i, r -> "${time(i)} ${label(r)}" }.joinToString("\n")
                    getSharedPreferences("h", MODE_PRIVATE).let { p ->
                        val line = DateFormat.getDateTimeInstance().format(Date()) + "|" + label(total) + "|" + st.steady
                        if (save && total.isNotEmpty()) p.edit().putString("h", (line + "\n" + p.getString("h", "")).take(6000)).apply()
                    }
                    info.text = "Range ${st.range}   Tonic about ${st.tonic}   Steadiness ${st.steady}%" + (warn?.let { "\n$it" } ?: "")
                    done(label(total))
                    play?.let { start(it) }
                }.onFailure {
                    info.text = "Could not analyse: ${it.message}"
                    done("Not listening")
                }
            }
        }
    }

    private fun done(s: String) {
        working = false
        heading.text = tr(s)
        buttons.forEach { it.isEnabled = true }
    }

    private fun share(r: List<Pair<String, Double>>) =
        r.take(5).joinToString("\n") { "${it.first} ${"%.1f".format(it.second * 100)}%" }

    private fun menu() {
        val items = arrayOf("History", "Share last result", "Clear history", "About", "Light / dark", "العربية / English").map { tr(it) }.toTypedArray()
        AlertDialog.Builder(this).setItems(items) { _, i ->
            val prefs = getSharedPreferences("h", MODE_PRIVATE)
            when (i) {
                0 -> message(prefs.getString("h", null) ?: "No analyses yet.")
                1 -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND)
                    .setType("text/plain").putExtra(Intent.EXTRA_TEXT, summary), "Share"))
                2 -> prefs.edit().clear().apply()
                4, 5 -> if (!working) {
                    val s = getSharedPreferences("s", MODE_PRIVATE).edit()
                    if (i == 4) s.putBoolean("dark", !dark) else s.putBoolean("ar", !ARABIC)
                    s.apply(); recreate()
                }
                else -> message("Estimates for practice, not a ruling. Percentages are model confidence.\n\nTrained on Maqam478 (Apache 2.0) and 3869Maqam (CC BY 4.0).")
            }
        }.show()
    }

    private fun message(s: String) {
        AlertDialog.Builder(this).setMessage(s).setPositiveButton(tr("Close"), null).show()
    }

    private fun loop() {
        if (working) return
        if (selected < 0 || audioData.isEmpty()) return message("Analyse a recitation, then tap a timeline block.")
        stopPlayer()
        val from = selected * 160000
        dialog = showLoop(this, audioData.copyOfRange(from, minOf(from + 160000, audioData.size)))
    }

    override fun onStop() { mode = 0; dialog?.dismiss(); stopPlayer(); super.onStop() }

    private fun choose(title: String, items: List<String>, pick: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(tr(title))
            .setItems(items.toTypedArray()) { _, i -> pick(i) }.show()
    }

    private fun practice() {
        if (working) return
        choose("Practice a maqam", NAMES.map { tr(it) }) { target = NAMES[it]; pitchView.setScale(SCALES[it], COLORS[it], guideTonic); toggle(1) }
    }

    private fun guide() = message(GUIDE.joinToString("\n\n") +
        "\n\nApproximate scales from a common starting note. Ask a qualified teacher to check.")

    private fun progress() {
        val rows = (getSharedPreferences("h", MODE_PRIVATE).getString("h", "") ?: "")
            .lines().map { it.split("|") }.filter { it.size == 3 }
        if (rows.isEmpty()) return message("No analyses yet.")
        val counts = rows.groupingBy { it[1] }.eachCount().entries.joinToString("\n") { "${tr(it.key)}: ${it.value}" }
        message(counts + "\n\nSteadiness, newest first:\n" + rows.take(15).joinToString("\n") { "${it[0]}: ${it[2]}%" })
    }

    private fun sessions() {
        if (working) return
        val files = java.io.File(filesDir, "sessions").listFiles()?.sortedDescending() ?: listOf()
        if (files.isEmpty()) return message("No saved sessions yet.")
        choose("Saved sessions", files.map { it.nameWithoutExtension }) { i ->
            choose(files[i].nameWithoutExtension, listOf(tr("Play"), tr("Delete"))) { a ->
                stopPlayer()
                if (a == 1) files[i].delete()
                else if (!working) {
                    working = true
                    buttons.forEach { it.isEnabled = false }
                    analyse(false, files[i]) { readWav(files[i]) }
                }
            }
        }
    }

    private fun start(f: java.io.File) {
        val m = android.media.MediaPlayer().apply { setDataSource(f.path); prepare(); start() }
        player = m
        var shown = -1
        handler.post(object : Runnable {
            override fun run() {
                if (player !== m || !m.isPlaying) return
                val i = m.currentPosition / 10000
                if (i != shown && i < parts.size) {
                    shown = i
                    result.set(parts[i])
                    heading.text = tr(label(parts[i]))
                    info.text = "▶ ${time(i)}"
                }
                handler.postDelayed(this, 500)
            }
        })
    }

    private var guideTrack: android.media.AudioTrack? = null
    private var guideTonic: Float? = null

    private fun stopPlayer() {
        player?.release(); player = null
        guideTrack?.release(); guideTrack = null
        handler.removeCallbacksAndMessages(null)
    }

    private fun floating() {
        if (!android.provider.Settings.canDrawOverlays(this)) {
            startActivity(Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:$packageName")))
            return message("Allow \"Display over other apps\" for Maqam, then press Floating mode again.")
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != 0) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1); return
        }
        startActivityForResult(getSystemService(android.media.projection.MediaProjectionManager::class.java)
            .createScreenCaptureIntent(), 3)
    }

    private fun hum() {
        if (working) return
        choose("Hum guide", NAMES.map { tr(it) }) { k ->
            choose("Voice", listOf("Low", "Medium", "High")) { v ->
                stopPlayer()
                val hz = doubleArrayOf(146.83, 220.0, 293.66)[v]
                guideTonic = midiOf(hz)
                pitchView.setScale(SCALES[k], COLORS[k], guideTonic)
                val steps = SCALES[k].toList() + SCALES[k].dropLast(1).reversed()
                guideTrack = playScale(hz, steps)
                steps.forEachIndexed { i, o ->
                    handler.postDelayed({
                        pitchView.focus = o
                        heading.text = "${tr(NAMES[k])}  ${i + 1}/${steps.size}"
                        info.text = "Hum along with each note"
                    }, i * 900L)
                }
                handler.postDelayed({
                    pitchView.focus = null
                    heading.text = tr("Not listening")
                    info.text = "Now try Practice with the same voice."
                }, steps.size * 900L)
            }
        }
    }
}
