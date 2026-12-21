package com.example.maqam

import android.content.Context
import android.media.*
import android.net.Uri
import java.nio.ByteOrder

/** Any audio file to 16 kHz mono, first 10 minutes. */
fun decode(c: Context, uri: Uri): FloatArray {
    val ex = MediaExtractor()
    ex.setDataSource(c, uri, null)
    val track = (0 until ex.trackCount).first {
        ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)!!.startsWith("audio/")
    }
    ex.selectTrack(track)
    var fmt = ex.getTrackFormat(track)
    val codec = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
    val out = FloatArray(16000 * 600)
    var n = 0
    var sum = 0f
    var count = 0
    var phase = 0
    try {
        codec.configure(fmt, null, null, 0)
        codec.start()
        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var done = false
        while (!done && n < out.size) {
            if (!inputDone) {
                val i = codec.dequeueInputBuffer(10000)
                if (i >= 0) {
                    val size = ex.readSampleData(codec.getInputBuffer(i)!!, 0)
                    if (size < 0) {
                        codec.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                        inputDone = true
                    } else {
                        codec.queueInputBuffer(i, 0, size, ex.sampleTime, 0)
                        ex.advance()
                    }
                }
            }
            val o = codec.dequeueOutputBuffer(info, 10000)
            if (o == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) fmt = codec.outputFormat
            if (o >= 0) {
                val channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                val rate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                val pcm = codec.getOutputBuffer(o)!!.order(ByteOrder.nativeOrder()).asShortBuffer()
                while (pcm.remaining() >= channels && n < out.size) {
                    var v = 0f
                    repeat(channels) { v += pcm.get() / 32768f }
                    sum += v / channels
                    count++
                    phase += 16000
                    if (phase >= rate) {
                        while (phase >= rate && n < out.size) { out[n++] = sum / count; phase -= rate }
                        sum = 0f
                        count = 0
                    }
                }
                codec.releaseOutputBuffer(o, false)
                done = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
            }
        }
    } finally {
        codec.release()
        ex.release()
    }
    return out.copyOf(n)
}
