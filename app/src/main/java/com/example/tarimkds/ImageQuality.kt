package com.example.tarimkds

import android.graphics.Bitmap

data class QualityReport(
    val brightness: Double,
    val sharpness: Double,
    val problems: List<String>
) {
    val ok: Boolean get() = problems.isEmpty()
}

object ImageQuality {
    private const val SIDE = 256
    private const val MIN_BRIGHTNESS = 45.0
    private const val MAX_BRIGHTNESS = 235.0
    private const val MIN_SHARPNESS = 30.0

    fun check(source: Bitmap): QualityReport {
        val longest = maxOf(source.width, source.height)
        val scale = if (longest > SIDE) SIDE.toFloat() / longest else 1f
        val w = (source.width * scale).toInt().coerceAtLeast(3)
        val h = (source.height * scale).toInt().coerceAtLeast(3)
        val small = if (scale < 1f) Bitmap.createScaledBitmap(source, w, h, true) else source
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        if (small !== source) small.recycle()

        val gray = DoubleArray(pixels.size)
        var sum = 0.0
        for (i in pixels.indices) {
            val p = pixels[i]
            val y = 0.299 * ((p shr 16) and 0xFF) + 0.587 * ((p shr 8) and 0xFF) + 0.114 * (p and 0xFF)
            gray[i] = y
            sum += y
        }
        val brightness = sum / pixels.size

        var lapSum = 0.0
        var lapSq = 0.0
        var n = 0
        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val v = gray[i - 1] + gray[i + 1] + gray[i - w] + gray[i + w] - 4 * gray[i]
                lapSum += v
                lapSq += v * v
                n++
            }
        }
        val mean = if (n > 0) lapSum / n else 0.0
        val sharpness = if (n > 0) lapSq / n - mean * mean else 0.0

        val problems = mutableListOf<String>()
        when {
            brightness < MIN_BRIGHTNESS -> problems += "Fotoğraf çok karanlık."
            brightness > MAX_BRIGHTNESS -> problems += "Fotoğraf aşırı parlak, yaprak seçilemiyor."
        }
        if (sharpness < MIN_SHARPNESS) problems += "Fotoğraf bulanık, yaprak net görünmüyor."
        return QualityReport(brightness, sharpness, problems)
    }
}
