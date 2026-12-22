package com.example.maqam

import android.media.*
import kotlin.math.*

// Notes of each maqam in semitones above its tonic, same order as NAMES.
// Approximate: quarter tones use .5.
val SCALES = arrayOf(
    floatArrayOf(0f, 2f, 4f, 5f, 7f, 9f, 11f, 12f),
    floatArrayOf(0f, 1.5f, 3f, 5f, 7f, 8f, 10f, 12f),
    floatArrayOf(0f, 1f, 4f, 5f, 7f, 8f, 10f, 12f),
    floatArrayOf(0f, 1f, 3f, 5f, 7f, 8f, 10f, 12f),
    floatArrayOf(0f, 2f, 3f, 5f, 7f, 8f, 10f, 12f),
    floatArrayOf(0f, 2f, 3.5f, 5f, 7f, 9f, 10.5f, 12f),
    floatArrayOf(0f, 1.5f, 3f, 4f, 7f, 8f, 10f, 11f),
    floatArrayOf(0f, 1.5f, 3.5f, 5.5f, 7f, 8.5f, 10.5f, 12f))

fun midiOf(hz: Double) = (69 + 12 * log2(hz / 440)).toFloat()

/** Soft sine notes, 0.9 s each, to hum along with. */
fun playScale(tonicHz: Double, steps: List<Float>): AudioTrack {
    val per = 14400
    val pcm = ShortArray(per * steps.size)
    steps.forEachIndexed { k, o ->
        val f = tonicHz * 2.0.pow(o / 12.0)
        for (i in 0 until per) {
            val env = min(1.0, min(i / 800.0, (per - i) / 1600.0))
            val v = sin(2 * PI * f * i / 16000) + 0.3 * sin(4 * PI * f * i / 16000)
            pcm[k * per + i] = (v * env * 9000).toInt().toShort()
        }
    }
    return AudioTrack(AudioManager.STREAM_MUSIC, 16000, AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT, pcm.size * 2, AudioTrack.MODE_STATIC).apply {
        write(pcm, 0, pcm.size); play()
    }
}
