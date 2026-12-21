package com.example.maqam

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

var INK = -1
var ARABIC = false

private val AR = mapOf(
    "Loop selected part" to "كرّر المقطع المحدد", "Loop and imitate" to "كرّر وقلّد",
    "Listen (loop)" to "استمع (تكرار)", "Imitate" to "قلّد", "Recite now" to "اقرأ الآن",
    "Pitch match" to "تطابق الطبقة", "Could not record" to "تعذّر التسجيل",
    "Too quiet: move closer to the microphone." to "الصوت منخفض: اقترب من الميكروفون.",
    "Too noisy: try a quieter place." to "ضجيج كثير: جرّب مكانًا أهدأ.",
    "Ajam" to "عجم", "Bayati" to "بياتي", "Hijaz" to "حجاز", "Kurd" to "كرد", "Nahawand" to "نهاوند",
    "Rast" to "رست", "Saba" to "صبا", "Sikah" to "سيكاه", "Maqam" to "المقامات",
    "Not listening" to "لا يستمع", "Listening" to "يستمع", "Recording" to "يسجّل", "Analysing" to "يحلّل",
    "Unsure" to "غير متأكد", "No voice" to "لا صوت", "Stop" to "إيقاف", "Pitch" to "طبقة الصوت",
    "Use microphone" to "استخدم الميكروفون", "Record, then break it down" to "سجّل ثم حلّل",
    "Analyse a recitation" to "حلّل تلاوة", "Practice a maqam" to "تدرّب على مقام",
    "Saved sessions" to "التسجيلات", "Maqam guide" to "دليل المقامات", "Progress" to "التقدم",
    "Timeline (tap a block)" to "الخط الزمني", "History" to "السجل", "Share last result" to "مشاركة النتيجة",
    "Clear history" to "مسح السجل", "About" to "حول", "Light / dark" to "فاتح / داكن",
    "Play" to "تشغيل", "Delete" to "حذف", "Close" to "إغلاق", "Matching" to "مطابق",
    "Getting closer" to "تقترب", "Not yet" to "ليس بعد",
    "Play any recitation, or use your microphone." to "شغّل تلاوة أو استخدم الميكروفون.")

fun tr(s: String) = if (ARABIC) AR[s] ?: s else s

val GUIDE = listOf(
    "Ajam: C D E F G A B C. Bright, joyful.",
    "Bayati: D E½♭ F G A B♭ C D. Warm, gentle.",
    "Hijaz: D E♭ F♯ G A B♭ C D. Longing.",
    "Kurd: D E♭ F G A B♭ C D. Soft, intimate.",
    "Nahawand: C D E♭ F G A♭ B♭ C. Reflective.",
    "Rast: C D E½♭ F G A B½♭ C. Dignified, balanced.",
    "Saba: D E½♭ F G♭ A B♭ C D. Sorrowful.",
    "Sikah: E½♭ F G A B½♭ C D E½♭. Tender.")

class Stats(val range: String, val tonic: String, val steady: Int)

fun stats(x: FloatArray): Stats {
    val names = arrayOf("C","C♯","D","E♭","E","F","F♯","G","A♭","A","B♭","B")
    fun name(m: Int) = names[Math.floorMod(m, 12)] + (m / 12 - 1)
    val all = mutableListOf<Double>()
    val ends = mutableListOf<Int>()
    var last: Double? = null
    var silent = 0
    var pairs = 0
    var smooth = 0
    var prev: Double? = null
    var s = 0
    while (s < x.size - 1270) {
        val m = pitch(x, s)?.let { 69 + 12 * log2(it / 440) }
        if (m != null) {
            all += m
            prev?.let { pairs++; if (abs(m - it) < 0.5) smooth++ }
            last = m
            silent = 0
        } else if (++silent == 5) last?.let { ends += it.roundToInt() }
        prev = m
        s += 512
    }
    if (silent < 5) last?.let { ends += it.roundToInt() }
    if (all.isEmpty()) return Stats("–", "–", 0)
    all.sort()
    val tonic = ends.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
    return Stats(name(all[all.size / 20].roundToInt()) + " – " + name(all[all.size * 19 / 20].roundToInt()),
        tonic?.let { name(it) } ?: "–", if (pairs == 0) 0 else smooth * 100 / pairs)
}

fun saveWav(f: File, x: FloatArray) {
    val b = ByteBuffer.allocate(44 + x.size * 2).order(ByteOrder.LITTLE_ENDIAN)
    b.put("RIFF".toByteArray()).putInt(36 + x.size * 2).put("WAVEfmt ".toByteArray())
    b.putInt(16).putShort(1).putShort(1).putInt(16000).putInt(32000).putShort(2).putShort(16)
    b.put("data".toByteArray()).putInt(x.size * 2)
    for (v in x) b.putShort((v * 32767).toInt().coerceIn(-32768, 32767).toShort())
    f.writeBytes(b.array())
}

fun readWav(f: File): FloatArray {
    val b = ByteBuffer.wrap(f.readBytes()).order(ByteOrder.LITTLE_ENDIAN)
    b.position(44)
    return FloatArray((b.limit() - 44) / 2) { b.short / 32768f }
}
