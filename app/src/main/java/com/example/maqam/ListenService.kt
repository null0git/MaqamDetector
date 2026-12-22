package com.example.maqam

import android.annotation.SuppressLint
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.*
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.*
import android.view.*
import android.widget.*
import kotlin.concurrent.thread

/** Floating window that listens to other apps' audio and names the maqam live. */
class ListenService : Service() {
    @Volatile private var run = false
    private var projection: MediaProjection? = null
    private var overlay: View? = null
    private val ui = Handler(Looper.getMainLooper())

    override fun onBind(i: Intent?): IBinder? = null
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    @SuppressLint("MissingPermission")
    override fun onStartCommand(i: Intent?, f: Int, id: Int): Int {
        if (i == null || run) return START_NOT_STICKY
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("listen", "Listening", NotificationManager.IMPORTANCE_LOW))
        startForeground(1, Notification.Builder(this, "listen").setContentTitle("Maqam is listening")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now).build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        @Suppress("DEPRECATION")
        val data = i.getParcelableExtra<Intent>("data")!!
        val mp = getSystemService(MediaProjectionManager::class.java).getMediaProjection(i.getIntExtra("code", 0), data)
        mp.registerCallback(object : MediaProjection.Callback() { override fun onStop() { stopSelf() } }, ui)
        projection = mp
        val model = Model(assets.open("model.json").bufferedReader().use { it.readText() })

        val head = TextView(this).apply { text = "Play a recitation"; textSize = 20f; setTextColor(-1); setTypeface(null, 1) }
        val sub = TextView(this).apply { textSize = 13f; setTextColor(0xFFB8C2BE.toInt()) }
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 1000 }
        val graph = PitchView(this).apply { compact = true }
        val close = TextView(this).apply { text = "✕"; textSize = 18f; setTextColor(-1); setPadding(dp(12), 0, 0, 0)
            setOnClickListener { stopSelf() } }
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(10), dp(14), dp(12))
            background = GradientDrawable().apply { setColor(0xCC10181A.toInt()); cornerRadius = dp(24).toFloat(); setStroke(dp(1), 0x44FFFFFF) }
            addView(LinearLayout(context).apply { addView(head, LinearLayout.LayoutParams(0, -2, 1f)); addView(close) })
            addView(sub)
            addView(bar, LinearLayout.LayoutParams(-1, dp(6)))
            addView(graph, LinearLayout.LayoutParams(-1, dp(120)))
        }
        val lp = WindowManager.LayoutParams(dp(300), -2, WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE, PixelFormat.TRANSLUCENT).apply {
            gravity = Gravity.TOP or Gravity.START; x = dp(16); y = dp(120) }
        val wm = getSystemService(WindowManager::class.java)
        var sx = 0f; var sy = 0f; var ox = 0; var oy = 0
        card.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY; ox = lp.x; oy = lp.y }
                MotionEvent.ACTION_MOVE -> { lp.x = ox + (e.rawX - sx).toInt(); lp.y = oy + (e.rawY - sy).toInt(); wm.updateViewLayout(card, lp) }
            }
            true
        }
        wm.addView(card, lp)
        overlay = card

        val cfg = AudioPlaybackCaptureConfiguration.Builder(mp)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA).addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN).build()
        val rec = AudioRecord.Builder().setAudioPlaybackCaptureConfig(cfg)
            .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).build())
            .setBufferSizeInBytes(64000).build()
        run = true
        thread {
            val live = Live(model)
            val all = FloatArray(64000)
            val buf = ShortArray(800)
            var n = 0; var pos = 0; var fresh = 0; var quiet = 0; var heard = false
            try {
                rec.startRecording()
                while (run) {
                    val r = rec.read(buf, 0, buf.size)
                    if (r <= 0) break
                    if (n + r > all.size) { val drop = n + r - all.size; System.arraycopy(all, drop, all, 0, n - drop); n -= drop; pos -= drop }
                    var peak = 0
                    for (k in 0 until r) { all[n++] = buf[k] / 32768f; peak = maxOf(peak, Math.abs(buf[k].toInt())) }
                    quiet = if (peak == 0) quiet + r else 0
                    while (pos + 1270 <= n) {
                        val hz = pitch(all, pos)
                        live.push(hz)
                        ui.post { graph.push(hz) }
                        pos += 512
                    }
                    fresh += r
                    if (fresh >= 8000) {
                        fresh = 0
                        val top = live.result()
                        ui.post {
                            if (top.isNotEmpty()) {
                                heard = true
                                head.text = "${tr(top[0].first)} ${(top[0].second * 100).toInt()}%"
                                head.setTextColor(colorOf(top[0].first))
                                bar.progress = (top[0].second * 1000).toInt()
                                bar.progressTintList = ColorStateList.valueOf(colorOf(top[0].first))
                                sub.text = top.drop(1).take(2).joinToString("   ") { "${tr(it.first)} ${(it.second * 100).toInt()}%" }
                            } else if (!heard && quiet > 80000) {
                                head.text = "No sound captured"
                                sub.text = "The app may block capture, or nothing is playing."
                            }
                        }
                    }
                }
            } finally { rec.release() }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        run = false
        overlay?.let { getSystemService(WindowManager::class.java).removeView(it) }
        projection?.stop()
        super.onDestroy()
    }
}
