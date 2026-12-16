package com.example.domates

import kotlin.math.ceil

/**
 * Sunucudaki Python kodunun kullandığı Pillow `Image.resize((224, 224))` (BICUBIC) işleminin
 * birebir Kotlin karşılığı (Pillow 12.3.0, src/libImaging/Resample.c).
 *
 * Neden: Android'in Bitmap.createScaledBitmap'i farklı (bilinear) küçültür. Model sunucuda
 * Pillow ile küçültülmüş görüntülerle değerlendirildi; tarla test fotoğraflarında bilinear
 * küçültme tahminlerin ~%13'ünü değiştirdi. Bu sınıf aynı katsayıları, aynı sabit noktalı
 * (22 bit) aritmetiği ve aynı yuvarlamayı kullanır; çıktı Pillow ile piksel piksel aynıdır.
 *
 * Android'e bağımlı değildir (saf Kotlin), bilgisayarda Pillow ile karşılaştırılarak test edildi.
 */
object PillowResize {

    private const val PRECISION_BITS = 32 - 8 - 2
    private const val BICUBIC_SUPPORT = 2.0

    private fun bicubic(value: Double): Double {
        val a = -0.5
        val x = if (value < 0.0) -value else value
        if (x < 1.0) return ((a + 2.0) * x - (a + 3.0)) * x * x + 1
        if (x < 2.0) return (((x - 5) * x + 8) * x - 4) * a
        return 0.0
    }

    private class Coeffs(val ksize: Int, val bounds: IntArray, val kk: IntArray)

    /** Pillow: precompute_coeffs + normalize_coeffs_8bpc. */
    private fun precompute(inSize: Int, outSize: Int): Coeffs {
        val in0 = 0.0
        val in1 = inSize.toDouble()
        val scale = (in1 - in0) / outSize
        val filterscale = if (scale < 1.0) 1.0 else scale
        val support = BICUBIC_SUPPORT * filterscale
        val ksize = ceil(support).toInt() * 2 + 1
        val pre = DoubleArray(outSize * ksize)
        val bounds = IntArray(outSize * 2)
        val invFilterscale = 1.0 / filterscale
        for (xx in 0 until outSize) {
            val center = in0 + (xx + 0.5) * scale
            var ww = 0.0
            var xmin = (center - support + 0.5).toInt()
            if (xmin < 0) xmin = 0
            var xmax = (center + support + 0.5).toInt()
            if (xmax > inSize) xmax = inSize
            xmax -= xmin
            val base = xx * ksize
            for (x in 0 until xmax) {
                val w = bicubic((x + xmin - center + 0.5) * invFilterscale)
                pre[base + x] = w
                ww += w
            }
            if (ww != 0.0) for (x in 0 until xmax) pre[base + x] /= ww
            bounds[xx * 2] = xmin
            bounds[xx * 2 + 1] = xmax
        }
        val one = (1 shl PRECISION_BITS).toDouble()
        val kk = IntArray(pre.size) { i ->
            val v = pre[i]
            if (v < 0) (-0.5 + v * one).toInt() else (0.5 + v * one).toInt()
        }
        return Coeffs(ksize, bounds, kk)
    }

    private fun clip8(v: Int): Int {
        val s = v shr PRECISION_BITS
        return if (s < 0) 0 else if (s > 255) 255 else s
    }

    /**
     * [argb] (w*h, Android Bitmap.getPixels biçimi) görüntüsünü outW x outH boyutuna küçültür.
     * Dönüş: 0xFFRRGGBB biçiminde outW*outH piksel.
     */
    fun resize(argb: IntArray, w: Int, h: Int, outW: Int, outH: Int): IntArray {
        require(argb.size >= w * h) { "Piksel dizisi kısa" }
        val needHorizontal = outW != w
        val needVertical = outH != h

        var src = argb
        var srcW = w
        var srcH = h
        var vert: Coeffs? = null
        var yboxFirst = 0

        if (needHorizontal || needVertical) vert = precompute(h, outH)

        // 1) Yatay geçiş (Pillow 12.3: her zaman önce yatay), yalnızca gereken satırlar
        if (needHorizontal) {
            val v = vert!!
            yboxFirst = v.bounds[0]
            val yboxLast = v.bounds[outH * 2 - 2] + v.bounds[outH * 2 - 1]
            if (yboxFirst != 0) for (i in 0 until outH) v.bounds[i * 2] -= yboxFirst
            val hc = precompute(w, outW)
            val rows = yboxLast - yboxFirst
            val tmp = IntArray(outW * rows)
            val half = 1 shl (PRECISION_BITS - 1)
            for (yy in 0 until rows) {
                val rowIn = (yy + yboxFirst) * w
                for (xx in 0 until outW) {
                    val xmin = hc.bounds[xx * 2]
                    val xmax = hc.bounds[xx * 2 + 1]
                    val kb = xx * hc.ksize
                    var r = half
                    var g = half
                    var b = half
                    for (x in 0 until xmax) {
                        val p = argb[rowIn + x + xmin]
                        val k = hc.kk[kb + x]
                        r += ((p shr 16) and 0xFF) * k
                        g += ((p shr 8) and 0xFF) * k
                        b += (p and 0xFF) * k
                    }
                    tmp[yy * outW + xx] =
                        (0xFF shl 24) or (clip8(r) shl 16) or (clip8(g) shl 8) or clip8(b)
                }
            }
            src = tmp
            srcW = outW
            srcH = rows
        }

        // 2) Dikey geçiş
        if (needVertical) {
            val v = vert!!
            val out = IntArray(outW * outH)
            val half = 1 shl (PRECISION_BITS - 1)
            for (yy in 0 until outH) {
                val ymin = v.bounds[yy * 2]
                val ymax = v.bounds[yy * 2 + 1]
                val kb = yy * v.ksize
                for (xx in 0 until outW) {
                    var r = half
                    var g = half
                    var b = half
                    for (y in 0 until ymax) {
                        val p = src[(y + ymin) * srcW + xx]
                        val k = v.kk[kb + y]
                        r += ((p shr 16) and 0xFF) * k
                        g += ((p shr 8) and 0xFF) * k
                        b += (p and 0xFF) * k
                    }
                    out[yy * outW + xx] =
                        (0xFF shl 24) or (clip8(r) shl 16) or (clip8(g) shl 8) or clip8(b)
                }
            }
            return out
        }
        if (needHorizontal) return src
        // Boyut zaten aynı: Pillow kopya döndürür
        return IntArray(outW * outH) { i -> argb[i] or (0xFF shl 24) }
    }
}
