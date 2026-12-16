package com.example.domates

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.Region
import android.util.AttributeSet
import android.view.View
import android.view.animation.LinearInterpolator
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Analiz sonucunda bulunan hastalığın yaprakta nasıl başlayıp ilerlediğini gösteren kısa animasyon.
 * Tamamen Canvas ile çizilir; ek kütüphane ve internet gerektirmez.
 *
 * Kullanım: [play] ile hastalık sınıf adı verilir (ör. "Erken_Yaniklik").
 * Her aşamada [onPhaseChanged] ile o aşamanın açıklama metni bildirilir.
 */
class DiseaseAnimationView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    private class Phase(val start: Float, val caption: String)

    private class Spot(
        val x: Float,
        val y: Float,
        val r: Float,
        val delay: Float,
        val shape: FloatArray,       // düzensiz leke kenarı için yarıçap çarpanları
        val fuzz: List<FloatArray>   // küf/nokta konumları (birim daire içinde dx, dy)
    )

    var onPhaseChanged: ((String) -> Unit)? = null

    var disease: String? = null
        private set

    private var t = 0f
    private var phaseIndex = -1

    private val animator = ValueAnimator.ofFloat(0f, 1f).apply {
        duration = 10_000L
        interpolator = LinearInterpolator()
        addUpdateListener {
            t = it.animatedValue as Float
            updatePhase()
            invalidate()
        }
    }

    // ---------- Geometri ----------
    private val d = resources.displayMetrics.density
    private val leafPath = Path()
    private val stemPath = Path()
    private val veinPath = Path()
    private val region = Region()
    private var leafLeft = 0f
    private var leafRight = 0f
    private var cx = 0f
    private var cy = 0f
    private var halfH = 0f
    private val spotCache = HashMap<String, List<Spot>>()

    // ---------- Boyalar ----------
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    // ---------- Açıklamalar ----------
    private val phases: Map<String, List<Phase>> = mapOf(
        "Saglikli" to listOf(
            Phase(0f, "Yaprak canlı yeşil ve düzgün renkte."),
            Phase(0.35f, "Leke, sararma veya küf görülmüyor."),
            Phase(0.7f, "Hastalıklar çoğunlukla alt yapraklarda başlar. Düzenli kontrol etmeye devam edin.")
        ),
        "Bakteriyel_Leke" to listOf(
            Phase(0f, "1. Yağmur ve sulama suyu sıçradıkça bakteriler yaprağa taşınır."),
            Phase(0.3f, "2. Yaprakta 1-3 mm boyutunda, koyu ve yağlı görünümlü lekeler belirir."),
            Phase(0.55f, "3. Lekelerin çevresinde sarı bir hale oluşur."),
            Phase(0.78f, "4. Lekeler birleşince yaprak kenarlardan yanmış gibi kurur.")
        ),
        "Erken_Yaniklik" to listOf(
            Phase(0f, "1. Mantar sporları rüzgâr ve yağmurla önce yaşlı alt yapraklara konar."),
            Phase(0.25f, "2. Kahverengi lekeler büyür; içlerinde iç içe halkalar oluşur (hedef tahtası görünümü)."),
            Phase(0.62f, "3. Lekelerin çevresi sararır."),
            Phase(0.82f, "4. Yaprak zamanla kuruyup dökülür.")
        ),
        "Gec_Yaniklik" to listOf(
            Phase(0f, "1. Serin ve çok nemli havada sporlar rüzgârla uzaklara taşınır."),
            Phase(0.25f, "2. Su emmiş gibi koyu, düzensiz lekeler hızla büyür."),
            Phase(0.6f, "3. Nemli havada lekelerin kenarında beyaz küf tabakası oluşur."),
            Phase(0.82f, "4. Birkaç gün içinde bütün yaprak kuruyabilir.")
        ),
        "Yaprak_Kufu" to listOf(
            Phase(0f, "1. Seradaki nem %85'in üzerine çıkınca mantar çoğalır."),
            Phase(0.2f, "2. Yaprağın üst yüzünde soluk sarı-yeşil lekeler belirir."),
            Phase(0.45f, "3. Yaprağın alt yüzünde aynı yerlerde kadife gibi zeytin yeşili küf vardır."),
            Phase(0.82f, "4. Yapraklar kıvrılıp kurur ve dökülür.")
        ),
        "Septorya_Yaprak_Lekesi" to listOf(
            Phase(0f, "1. Yağmur sıçraması sporları alt yapraklara taşır."),
            Phase(0.2f, "2. 2-3 mm boyutunda çok sayıda yuvarlak leke belirir."),
            Phase(0.5f, "3. Lekelerin ortası gri-beyaz, kenarı koyu kahverengidir."),
            Phase(0.66f, "4. Lekelerin ortasında iğne ucu gibi siyah noktalar görülür."),
            Phase(0.84f, "5. Yaprak sararır ve dökülür.")
        )
    )

    fun hasAnimation(rawDisease: String): Boolean = phases.containsKey(rawDisease)

    /** Hastalığın animasyonunu baştan oynatır. */
    fun play(rawDisease: String) {
        disease = rawDisease
        contentDescription = phases[rawDisease]?.joinToString(" ") { it.caption }
        animator.cancel()
        t = 0f
        phaseIndex = -1
        updatePhase()
        animator.start()
        invalidate()
    }

    fun replay() {
        disease?.let { play(it) }
    }

    fun stop() {
        animator.cancel()
    }

    override fun onDetachedFromWindow() {
        animator.cancel()
        super.onDetachedFromWindow()
    }

    private fun updatePhase() {
        val list = phases[disease] ?: return
        val idx = list.indexOfLast { t >= it.start }
        if (idx != phaseIndex && idx >= 0) {
            phaseIndex = idx
            onPhaseChanged?.invoke(list[idx].caption)
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val desired = (w * 0.55f).toInt().coerceAtMost((260 * d).toInt())
        setMeasuredDimension(w, resolveSize(desired, heightMeasureSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        leafLeft = w * 0.14f
        leafRight = w * 0.94f
        val len = leafRight - leafLeft
        cx = (leafLeft + leafRight) / 2f
        cy = h * 0.55f
        halfH = min(h * 0.36f, len * 0.27f)

        leafPath.reset()
        leafPath.moveTo(leafLeft, cy)
        leafPath.cubicTo(leafLeft + len * 0.2f, cy - halfH * 1.35f, leafLeft + len * 0.72f, cy - halfH * 1.15f, leafRight, cy)
        leafPath.cubicTo(leafLeft + len * 0.72f, cy + halfH * 1.15f, leafLeft + len * 0.2f, cy + halfH * 1.35f, leafLeft, cy)
        leafPath.close()
        region.setPath(leafPath, Region(0, 0, w, h))

        stemPath.reset()
        stemPath.moveTo(w * 0.02f, cy + halfH * 0.35f)
        stemPath.quadTo(leafLeft * 0.6f, cy + halfH * 0.05f, leafLeft + 2 * d, cy)

        veinPath.reset()
        veinPath.moveTo(leafLeft, cy)
        veinPath.quadTo(cx, cy - halfH * 0.06f, leafRight, cy)
        for (i in 1..6) {
            val x = leafLeft + len * i / 7.5f
            val reach = halfH * (1.05f - abs(i - 2.5f) * 0.1f)
            veinPath.moveTo(x, cy)
            veinPath.quadTo(x + len * 0.05f, cy - reach * 0.5f, x + len * 0.12f, cy - reach)
            veinPath.moveTo(x, cy)
            veinPath.quadTo(x + len * 0.05f, cy + reach * 0.5f, x + len * 0.12f, cy + reach)
        }
        spotCache.clear()
    }

    // ---------- Yardımcılar ----------

    /** t, [a, b] aralığında 0'dan 1'e ilerler. */
    private fun p(a: Float, b: Float): Float = ((t - a) / (b - a)).coerceIn(0f, 1f)

    private fun ease(x: Float): Float = 1f - (1f - x) * (1f - x)

    private fun inside(x: Float, y: Float, r: Float): Boolean =
        region.contains(x.toInt(), y.toInt()) &&
            region.contains((x - r).toInt(), y.toInt()) &&
            region.contains((x + r).toInt(), y.toInt()) &&
            region.contains(x.toInt(), (y - r).toInt()) &&
            region.contains(x.toInt(), (y + r).toInt())

    private fun makeSpots(count: Int, minR: Float, maxR: Float, seed: Int, gap: Float, fuzzCount: Int = 0): List<Spot> {
        val rnd = Random(seed)
        val out = ArrayList<Spot>()
        var tries = 0
        while (out.size < count && tries < 3000) {
            tries++
            val x = leafLeft + rnd.nextFloat() * (leafRight - leafLeft)
            val y = cy - halfH + rnd.nextFloat() * 2 * halfH
            val r = minR + rnd.nextFloat() * (maxR - minR)
            if (!inside(x, y, r * 0.8f)) continue
            if (out.any { hypot(it.x - x, it.y - y) < (it.r + r) * gap }) continue
            val shape = FloatArray(10) { 0.65f + rnd.nextFloat() * 0.6f }
            val fuzz = List(fuzzCount) {
                val a = rnd.nextFloat() * 2 * PI
                val dist = Math.sqrt(rnd.nextDouble())
                floatArrayOf((cos(a) * dist).toFloat(), (sin(a) * dist).toFloat())
            }
            out += Spot(x, y, r, rnd.nextFloat(), shape, fuzz)
        }
        return out
    }

    private fun spots(key: String): List<Spot> = spotCache.getOrPut(key) {
        when (key) {
            "Bakteriyel_Leke" -> makeSpots(16, halfH * 0.05f, halfH * 0.085f, 11, 1.6f)
            "Erken_Yaniklik" -> makeSpots(5, halfH * 0.17f, halfH * 0.24f, 23, 1.15f)
            "Gec_Yaniklik" -> makeSpots(3, halfH * 0.3f, halfH * 0.42f, 37, 0.8f, fuzzCount = 0)
            "Yaprak_Kufu" -> makeSpots(5, halfH * 0.14f, halfH * 0.2f, 41, 1.2f, fuzzCount = 45)
            "Septorya_Yaprak_Lekesi" -> makeSpots(20, halfH * 0.06f, halfH * 0.085f, 53, 1.5f, fuzzCount = 3)
            else -> emptyList()
        }
    }

    private fun color(hex: String, alpha: Int = 255): Int {
        val c = Color.parseColor(hex)
        return Color.argb(alpha.coerceIn(0, 255), Color.red(c), Color.green(c), Color.blue(c))
    }

    private fun circle(canvas: Canvas, x: Float, y: Float, r: Float, c: Int) {
        if (r <= 0f) return
        fill.color = c
        canvas.drawCircle(x, y, r, fill)
    }

    /** Düzensiz kenarlı leke yolu (Geç Yanıklık için). */
    private fun blobPath(s: Spot, scale: Float): Path {
        val path = Path()
        val n = s.shape.size
        val pts = Array(n) { i ->
            val a = 2 * PI * i / n
            val rr = s.r * scale * s.shape[i]
            floatArrayOf(s.x + (cos(a) * rr).toFloat(), s.y + (sin(a) * rr).toFloat())
        }
        val m0x = (pts[n - 1][0] + pts[0][0]) / 2
        val m0y = (pts[n - 1][1] + pts[0][1]) / 2
        path.moveTo(m0x, m0y)
        for (i in 0 until n) {
            val c = pts[i]
            val nx = pts[(i + 1) % n]
            path.quadTo(c[0], c[1], (c[0] + nx[0]) / 2, (c[1] + nx[1]) / 2)
        }
        path.close()
        return path
    }

    // ---------- Çizim ----------

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val key = disease ?: return
        if (width == 0 || height == 0) return

        // Yaprak Küfü: yaprak ters çevrilip alt yüzü gösterilir, sonunda kıvrılır
        var underside = false
        var scaleY = 1f
        if (key == "Yaprak_Kufu") {
            val f = p(0.45f, 0.6f)
            scaleY = max(abs(cos(f * PI)).toFloat(), 0.03f)
            underside = f > 0.5f
            scaleY *= 1f - 0.3f * ease(p(0.84f, 1f))
        }
        // Erken Yanıklık: sonunda yaprak hafifçe düşer
        var dropY = 0f
        var dropRot = 0f
        if (key == "Erken_Yaniklik") {
            val f = p(0.9f, 1f)
            dropY = f * f * halfH * 0.25f
            dropRot = f * 6f
        }

        canvas.save()
        canvas.translate(0f, dropY)
        canvas.rotate(dropRot, leafLeft, cy)
        canvas.scale(1f, scaleY, cx, cy)

        // Sap
        stroke.color = color("#558B2F")
        stroke.strokeWidth = 4 * d
        canvas.drawPath(stemPath, stroke)

        // Yaprak
        fill.color = if (underside) color("#9CCC65") else color("#43A047")
        canvas.drawPath(leafPath, fill)

        canvas.save()
        canvas.clipPath(leafPath)
        stroke.color = if (underside) color("#DCEDC8", 230) else color("#A5D6A7", 200)
        stroke.strokeWidth = 1.6f * d
        canvas.drawPath(veinPath, stroke)

        when (key) {
            "Saglikli" -> drawHealthyLeaf(canvas)
            "Bakteriyel_Leke" -> drawBacterial(canvas)
            "Erken_Yaniklik" -> drawEarlyBlight(canvas)
            "Gec_Yaniklik" -> drawLateBlight(canvas)
            "Yaprak_Kufu" -> drawLeafMold(canvas, underside)
            "Septorya_Yaprak_Lekesi" -> drawSeptoria(canvas)
        }
        canvas.restore()

        stroke.color = color("#2E7D32")
        stroke.strokeWidth = 2 * d
        canvas.drawPath(leafPath, stroke)
        canvas.restore()

        // Yaprağın dışında kalan hareketler (yağmur, spor, nem, onay işareti)
        when (key) {
            "Saglikli" -> drawCheck(canvas)
            "Bakteriyel_Leke" -> drawRain(canvas, spots(key), 0f, 0.32f)
            "Septorya_Yaprak_Lekesi" -> drawRain(canvas, spots(key).take(10), 0f, 0.22f)
            "Erken_Yaniklik" -> drawSpores(canvas, spots(key), 0f, 0.27f, "#8D6E63")
            "Gec_Yaniklik" -> {
                drawMist(canvas, 1f - p(0.7f, 0.85f))
                drawSpores(canvas, spots(key), 0.03f, 0.27f, "#78909C")
            }
            "Yaprak_Kufu" -> drawMist(canvas, 1f - p(0.4f, 0.5f))
        }
    }

    private fun yellowing(canvas: Canvas, amount: Float, maxAlpha: Int = 120) {
        if (amount <= 0f) return
        canvas.drawColor(color("#FBC02D", (amount * maxAlpha).toInt()))
    }

    private fun browningEdge(canvas: Canvas, amount: Float) {
        if (amount <= 0f) return
        stroke.color = color("#6D4C41", (amount * 220).toInt())
        stroke.strokeWidth = halfH * 0.55f * amount
        canvas.drawPath(leafPath, stroke)
    }

    private fun drawHealthyLeaf(canvas: Canvas) {
        // Yaprağın üzerinden geçen parlaklık
        val f = p(0f, 0.45f)
        if (f in 0.001f..0.999f) {
            canvas.save()
            canvas.rotate(20f, cx, cy)
            val bandW = width * 0.12f
            val x = -bandW + f * (width + 2 * bandW)
            fill.color = color("#FFFFFF", 70)
            canvas.drawRect(x, -height.toFloat(), x + bandW, height * 2f, fill)
            canvas.restore()
        }
    }

    private fun drawCheck(canvas: Canvas) {
        val f = p(0.4f, 0.65f)
        if (f <= 0f) return
        val r = 18 * d
        val x = width - r - 10 * d
        val y = r + 8 * d
        circle(canvas, x, y, r * ease(min(1f, f * 2.5f)), color("#2E7D32"))
        val check = Path().apply {
            moveTo(x - r * 0.45f, y + r * 0.02f)
            lineTo(x - r * 0.1f, y + r * 0.38f)
            lineTo(x + r * 0.5f, y - r * 0.35f)
        }
        val pm = PathMeasure(check, false)
        val part = Path()
        pm.getSegment(0f, pm.length * p(0.48f, 0.65f), part, true)
        stroke.color = Color.WHITE
        stroke.strokeWidth = 3.5f * d
        canvas.drawPath(part, stroke)
    }

    /** Gökyüzünden lekelerin yerine düşen su damlaları ve sıçrama halkası. */
    private fun drawRain(canvas: Canvas, targets: List<Spot>, a: Float, b: Float) {
        if (t > b + 0.08f) return
        val span = b - a
        for (s in targets) {
            val start = a + s.delay * span * 0.6f
            val fall = ((t - start) / (span * 0.35f))
            if (fall < 0f) continue
            if (fall < 1f) {
                val y = -10 * d + (s.y + 10 * d) * fall * fall
                fill.color = color("#4FC3F7", 220)
                canvas.drawOval(s.x - 2.5f * d, y - 6 * d, s.x + 2.5f * d, y + 2 * d, fill)
            } else {
                val after = ((fall - 1f) * 3f).coerceIn(0f, 1f)
                if (after < 1f) {
                    stroke.color = color("#B3E5FC", ((1f - after) * 230).toInt())
                    stroke.strokeWidth = 1.5f * d
                    canvas.drawCircle(s.x, s.y, (3 + 10 * after) * d, stroke)
                }
            }
        }
    }

    /** Rüzgârla soldan sürüklenip lekelerin yerine konan sporlar. */
    private fun drawSpores(canvas: Canvas, targets: List<Spot>, a: Float, b: Float, hex: String) {
        if (t > b) return
        val span = b - a
        for ((i, s) in targets.withIndex()) {
            for (k in 0 until 4) {
                val start = a + ((s.delay + k * 0.13f) % 1f) * span * 0.35f
                val f = ((t - start) / (span * 0.6f)).coerceIn(0f, 1f)
                if (f <= 0f || f >= 1f) continue
                val sx = -8 * d
                val sy = height * (0.1f + 0.15f * ((i + k) % 4))
                val x = sx + (s.x - sx) * f
                val y = sy + (s.y - sy) * f + sin((f * 6 + k) * PI).toFloat() * 8 * d
                circle(canvas, x, y, 2.2f * d, color(hex, 230))
            }
        }
    }

    /** Havadaki nemi gösteren sis ve yaprak üzerindeki çiy damlaları. */
    private fun drawMist(canvas: Canvas, amount: Float) {
        if (amount <= 0f) return
        val shift = t * width * 0.4f
        for (i in 0 until 7) {
            val x = ((i * width / 6f + shift) % (width + 60 * d)) - 30 * d
            val y = height * (0.12f + 0.11f * (i % 3))
            circle(canvas, x, y, (26 + 8 * (i % 3)) * d, color("#ECEFF1", (amount * 120).toInt()))
        }
        val dew = min(amount, p(0f, 0.15f))
        for (i in 0 until 9) {
            val x = leafLeft + (leafRight - leafLeft) * (0.12f + 0.09f * i)
            val y = cy + halfH * (if (i % 2 == 0) -0.4f else 0.35f) * (1f - abs(i - 4) * 0.12f)
            circle(canvas, x, y, 3.2f * d, color("#E1F5FE", (dew * 220).toInt()))
            circle(canvas, x - d, y - d, 1.1f * d, color("#FFFFFF", (dew * 255).toInt()))
        }
    }

    private fun drawBacterial(canvas: Canvas) {
        val list = spots("Bakteriyel_Leke")
        val grow = p(0.28f, 0.55f)
        val halo = p(0.55f, 0.75f)
        val merge = p(0.78f, 1f)
        yellowing(canvas, merge, 70)
        for (s in list) {
            val g = ((grow * 1.6f) - s.delay * 0.6f).coerceIn(0f, 1f)
            if (g <= 0f) continue
            val r = s.r * ease(g) * (1f + merge * 0.6f)
            circle(canvas, s.x, s.y, r * (1f + 1.1f * halo), color("#FFEB3B", (halo * 170).toInt()))
            circle(canvas, s.x, s.y, r, color("#2B1B17", 235))
            circle(canvas, s.x - r * 0.3f, s.y - r * 0.3f, r * 0.3f, color("#FFFFFF", 50)) // yağlı parlaklık
        }
        browningEdge(canvas, merge)
    }

    private fun drawEarlyBlight(canvas: Canvas) {
        val list = spots("Erken_Yaniklik")
        val grow = p(0.25f, 0.62f)
        val halo = p(0.62f, 0.82f)
        yellowing(canvas, p(0.75f, 1f), 130)
        for (s in list) {
            val g = ((grow * 1.4f) - s.delay * 0.4f).coerceIn(0f, 1f)
            if (g <= 0f) continue
            val r = s.r * ease(g)
            circle(canvas, s.x, s.y, r + s.r * 0.6f * halo, color("#FDD835", (halo * 180).toInt()))
            circle(canvas, s.x, s.y, r, color("#795548"))
            // İç içe halkalar (hedef tahtası)
            stroke.color = color("#3E2723", 220)
            stroke.strokeWidth = 1.3f * d
            val ringStep = s.r / 4f
            var rr = ringStep
            while (rr < r) {
                canvas.drawCircle(s.x, s.y, rr, stroke)
                rr += ringStep
            }
            circle(canvas, s.x, s.y, min(r, ringStep * 0.6f), color("#3E2723"))
        }
        browningEdge(canvas, p(0.85f, 1f) * 0.6f)
    }

    private fun drawLateBlight(canvas: Canvas) {
        val list = spots("Gec_Yaniklik")
        val grow = p(0.25f, 0.62f)
        val mold = p(0.6f, 0.8f)
        val wilt = p(0.82f, 1f)
        for (s in list) {
            val g = ((grow * 1.3f) - s.delay * 0.3f).coerceIn(0f, 1f)
            if (g <= 0f) continue
            val scale = ease(g) * (1f + wilt * 0.9f)
            // Su emmiş gibi açık kenar + koyu merkez
            fill.color = color("#6B7F4F", 210)
            canvas.drawPath(blobPath(s, scale * 1.18f), fill)
            fill.color = color("#3B2A22", 235)
            canvas.drawPath(blobPath(s, scale), fill)
            // Kenarda beyaz küf
            if (mold > 0f) {
                val n = 28
                for (i in 0 until n) {
                    if (i.toFloat() / n > mold) break
                    val a = 2 * PI * i / n
                    val k = s.shape[(i * s.shape.size / n) % s.shape.size]
                    val rr = s.r * scale * k * (1.05f + 0.12f * ((i * 7) % 3))
                    circle(canvas, s.x + (cos(a) * rr).toFloat(), s.y + (sin(a) * rr).toFloat(), 2.2f * d, color("#FAFAFA", 230))
                }
            }
        }
        if (wilt > 0f) canvas.drawColor(color("#4E342E", (wilt * 120).toInt()))
    }

    private fun drawLeafMold(canvas: Canvas, underside: Boolean) {
        val list = spots("Yaprak_Kufu")
        if (!underside) {
            val g = p(0.2f, 0.42f)
            for (s in list) {
                val gg = ((g * 1.4f) - s.delay * 0.4f).coerceIn(0f, 1f)
                circle(canvas, s.x, s.y, s.r * 1.15f * ease(gg), color("#E6EE9C", (gg * 210).toInt()))
                circle(canvas, s.x, s.y, s.r * 0.7f * ease(gg), color("#F0F4C3", (gg * 160).toInt()))
            }
        } else {
            // Alt yüz: üst yüzle ayna görüntüsü olduğu için lekeler yukarı-aşağı yansıtılır
            val g = p(0.58f, 0.8f)
            for (s in list) {
                val y = 2 * cy - s.y
                circle(canvas, s.x, y, s.r * 1.1f, color("#827717", (g * 150).toInt()))
                val count = (s.fuzz.size * g).toInt()
                for (i in 0 until count) {
                    val f = s.fuzz[i]
                    circle(canvas, s.x + f[0] * s.r * 1.2f, y + f[1] * s.r * 1.2f, 1.7f * d, color(if (i % 3 == 0) "#5D4037" else "#6B6B2E", 235))
                }
            }
        }
        browningEdge(canvas, p(0.84f, 1f) * 0.7f)
    }

    private fun drawSeptoria(canvas: Canvas) {
        val list = spots("Septorya_Yaprak_Lekesi")
        val grow = p(0.2f, 0.5f)
        val center = p(0.5f, 0.64f)
        val dots = p(0.66f, 0.8f)
        yellowing(canvas, p(0.84f, 1f), 140)
        for (s in list) {
            val g = ((grow * 1.8f) - s.delay * 0.8f).coerceIn(0f, 1f)
            if (g <= 0f) continue
            val r = s.r * ease(g)
            circle(canvas, s.x, s.y, r, color("#4E342E"))
            circle(canvas, s.x, s.y, r * 0.62f * center, color("#CFD8DC"))
            if (dots > 0f) {
                for ((i, f) in s.fuzz.withIndex()) {
                    if (i.toFloat() / s.fuzz.size >= dots) break
                    circle(canvas, s.x + f[0] * r * 0.4f, s.y + f[1] * r * 0.4f, 0.9f * d, color("#111111"))
                }
            }
        }
    }
}
