package com.example.tarimkds

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.concurrent.Executors

class WeatherFragment : Fragment(R.layout.fragment_list) {
    private lateinit var container: LinearLayout
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var loadedOnce = false
    private var loading = false

    private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) load() else showNoLocation(denied = true)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        container = view.findViewById(R.id.listContainer)
        if (!isHidden) load()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && view != null && !loadedOnce) load()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }

    private fun header() {
        val ctx = requireContext()
        container.removeAllViews()
        container.addView(Ui.text(ctx, "Hava ve Hastalık Riski", 20f, "#1B5E20", bold = true))
    }

    private fun load() {
        if (loading) return
        val ctx = context ?: return
        loading = true
        header()
        container.addView(Ui.text(ctx, "Konum alınıyor...", 15f, topMarginDp = 16))

        LocationHelper.fetch(ctx) { location ->
            if (!isAdded) { loading = false; return@fetch }
            if (location != null) {
                fetchWeather(location.latitude, location.longitude, "Telefonunuzun konumu")
                return@fetch
            }
            executor.execute {
                val last = HistoryStore(ctx).lastLocation()
                main.post {
                    if (!isAdded) { loading = false; return@post }
                    if (last != null) {
                        fetchWeather(last.first, last.second, "Son analizin yapıldığı konum")
                    } else {
                        loading = false
                        showNoLocation(denied = false)
                    }
                }
            }
        }
    }

    private fun showNoLocation(denied: Boolean) {
        val ctx = context ?: return
        header()
        val (card, inner) = Ui.card(ctx)
        val hasPermission = LocationHelper.hasPermission(ctx)
        val msg = when {
            hasPermission -> "Konum alınamadı. Telefonun konum servisinin açık olduğundan emin olup tekrar deneyin."
            denied -> "Konum izni verilmedi. Hava tahmini için telefon ayarlarından uygulamaya konum izni verebilirsiniz."
            else -> "Bölgenizin hava tahminini gösterebilmek için konum izni gerekiyor."
        }
        inner.addView(Ui.text(ctx, msg, 15f))
        val button = Button(ctx).apply {
            text = when {
                hasPermission -> "Tekrar dene"
                denied -> "Telefon ayarlarını aç"
                else -> "Konumumu kullan"
            }
            isAllCaps = false
            setOnClickListener {
                when {
                    hasPermission -> load()
                    denied -> startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    )
                    else -> permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }
            }
        }
        inner.addView(button)
        container.addView(card)
    }

    private fun fetchWeather(lat: Double, lon: Double, source: String) {
        executor.execute {
            val result = runCatching { WeatherService.fetch(lat, lon) }
            main.post {
                loading = false
                if (!isAdded || view == null) return@post
                result.onSuccess {
                    loadedOnce = true
                    render(it, source, lat, lon)
                }.onFailure { e ->
                    val ctx = requireContext()
                    header()
                    val (card, inner) = Ui.card(ctx)
                    inner.addView(Ui.text(ctx, "Hava tahmini alınamadı. İnternet bağlantınızı kontrol edin.", 15f))
                    inner.addView(Ui.text(ctx, "(${e.localizedMessage})", 12f, "#90A4AE", topMarginDp = 4))
                    inner.addView(Button(ctx).apply {
                        text = "Tekrar dene"
                        isAllCaps = false
                        setOnClickListener { load() }
                    })
                    container.addView(card)
                }
            }
        }
    }

    private fun levelText(level: Int) = if (level >= 2) "Yüksek" else "Orta"

    private var selectedDay = 0

    private fun render(days: List<DayForecast>, source: String, lat: Double, lon: Double) {
        val ctx = requireContext()
        header()

        val tr = Locale("tr", "TR")
        val parse = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val longFmt = SimpleDateFormat("EEEE d MMMM", tr)
        val shortFmt = SimpleDateFormat("EEE d", tr)
        val nameFmt = SimpleDateFormat("EEE", tr)
        val numFmt = SimpleDateFormat("d", tr)
        fun fmt(f: SimpleDateFormat, date: String) = runCatching { f.format(parse.parse(date)!!) }.getOrDefault(date)

        val perDay = days.withIndex().filter { !it.value.isPast }.map { (i, d) ->
            d to WeatherRisk.risksFor(d, days.subList(maxOf(0, i - WeatherService.PAST_DAYS), i))
        }
        val worst = mutableMapOf<String, Pair<Int, MutableList<String>>>()
        perDay.forEach { (d, risks) ->
            risks.forEach { r ->
                val cur = worst[r.rawDisease]
                if (cur == null || r.level > cur.first) {
                    worst[r.rawDisease] = r.level to mutableListOf(fmt(shortFmt, d.date))
                } else if (r.level == cur.first) {
                    cur.second += fmt(shortFmt, d.date)
                }
            }
        }

        val highAny = worst.values.any { it.first >= 2 }
        val (sum, s) = Ui.card(
            ctx, background = if (highAny) "#FFEBEE" else if (worst.isEmpty()) "#E8F5E9" else "#FFF8E1", topMarginDp = 8
        )
        s.addView(Ui.text(ctx, "ÖNÜMÜZDEKİ 7 GÜN", 11f, "#78909C", bold = true))
        if (worst.isEmpty()) {
            s.addView(Ui.text(ctx, "Hava koşulları hastalıklar için belirgin bir risk oluşturmuyor.", 15f, topMarginDp = 4))
        } else {
            worst.entries.sortedByDescending { it.value.first }.forEach { (raw, v) ->
                val color = if (v.first >= 2) "#C62828" else "#EF6C00"
                val line = Ui.text(
                    ctx, "${DiseaseNames.display(raw)}: ${levelText(v.first)} risk", 15f, color, bold = true, topMarginDp = 6
                )
                line.setOnClickListener { DiseaseDialogs.showFull(ctx, raw) }
                s.addView(line)
                s.addView(Ui.text(ctx, v.second.joinToString(", "), 13f, "#546E7A"))
            }
            s.addView(
                Ui.text(ctx, "Riskli günlerden önce koruyucu önlem alın. Ayrıntı için hastalığa dokunun.", 12f, "#78909C", topMarginDp = 6)
            )
        }
        container.addView(sum)

        val past = days.filter { it.isPast }
        val pastHum = past.mapNotNull { it.humidityMean }
        if (pastHum.isNotEmpty()) {
            val (pc, pi) = Ui.card(ctx, topMarginDp = 8)
            pi.addView(Ui.text(ctx, "SON ${past.size} GÜN", 11f, "#78909C", bold = true))
            val wet = past.sumOf { it.wetHours }
            pi.addView(
                Ui.text(
                    ctx, "Ortalama nem %${pastHum.average().toInt()}, nemin %90'ı aştığı süre $wet saat. " +
                        "Riskler hesaplanırken bu günler de dikkate alınır.", 14f, "#455A64", topMarginDp = 4
                )
            )
            container.addView(pc)
        }

        container.addView(Ui.text(ctx, "GÜNLÜK TAHMİN (güne dokunun)", 11f, "#78909C", bold = true, topMarginDp = 14))
        val strip = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        val detail = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        if (selectedDay !in perDay.indices) selectedDay = 0

        fun showDetail() {
            detail.removeAllViews()
            val (d, risks) = perDay.getOrNull(selectedDay) ?: return
            val (card, inner) = Ui.card(ctx, topMarginDp = 8)
            inner.addView(Ui.text(ctx, fmt(longFmt, d.date), 16f, bold = true))
            val weather = buildString {
                append(WeatherService.describe(d.weatherCode))
                if (d.tMin != null && d.tMax != null) append(" · ${d.tMin.toInt()}° / ${d.tMax.toInt()}°")
                d.rainMm?.let { append(" · Yağış ${String.format(tr, "%.1f", it)} mm") }
                d.rainProbability?.let { append(" (%$it)") }
                d.humidityMean?.let { append(" · Nem %${it.toInt()}") }
            }
            inner.addView(Ui.text(ctx, weather, 14f, "#455A64", topMarginDp = 2))
            if (risks.isEmpty()) {
                inner.addView(Ui.text(ctx, "Belirgin risk yok", 14f, "#2E7D32", topMarginDp = 6))
            } else {
                risks.forEach { r ->
                    val color = if (r.level >= 2) "#C62828" else "#EF6C00"
                    val line = Ui.text(
                        ctx, "${levelText(r.level)} risk: ${DiseaseNames.display(r.rawDisease)} (${r.reason})",
                        14f, color, topMarginDp = 6
                    )
                    line.setOnClickListener { DiseaseDialogs.showFull(ctx, r.rawDisease) }
                    inner.addView(line)
                }
            }
            detail.addView(card)
        }

        fun drawStrip() {
            strip.removeAllViews()
            perDay.forEachIndexed { i, (d, risks) ->
                val level = risks.maxOfOrNull { it.level } ?: 0
                val selected = i == selectedDay
                val bg = when {
                    level >= 2 -> "#FFEBEE"
                    level == 1 -> "#FFF8E1"
                    else -> "#FFFFFF"
                }
                val (card, inner) = Ui.card(ctx, background = bg, topMarginDp = 6)
                card.layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 62), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = Ui.dp(ctx, 6)
                    bottomMargin = Ui.dp(ctx, 4)
                    marginEnd = Ui.dp(ctx, 6)
                }
                card.cardElevation = 0f
                card.strokeWidth = Ui.dp(ctx, if (selected) 2 else 1)
                card.strokeColor = Color.parseColor(if (selected) "#2E7D32" else "#CFD8DC")
                val p = Ui.dp(ctx, 6)
                inner.setPadding(p, Ui.dp(ctx, 8), p, Ui.dp(ctx, 8))
                inner.gravity = Gravity.CENTER_HORIZONTAL
                inner.addView(
                    Ui.text(ctx, if (i == 0) "Bugün" else fmt(nameFmt, d.date), 12f, "#546E7A", bold = selected)
                        .apply { gravity = Gravity.CENTER }
                )
                inner.addView(Ui.text(ctx, fmt(numFmt, d.date), 17f, "#263238", bold = true).apply { gravity = Gravity.CENTER })
                if (d.tMax != null) {
                    inner.addView(Ui.text(ctx, "${d.tMax.toInt()}°", 12f, "#455A64").apply { gravity = Gravity.CENTER })
                }
                val (label, color) = when {
                    level >= 2 -> "Yüksek" to "#C62828"
                    level == 1 -> "Orta" to "#EF6C00"
                    else -> "Risk yok" to "#2E7D32"
                }
                inner.addView(Ui.text(ctx, label, 11f, color, bold = true).apply { gravity = Gravity.CENTER })
                card.contentDescription = "${fmt(longFmt, d.date)}, risk: $label"
                card.setOnClickListener {
                    selectedDay = i
                    drawStrip()
                    showDetail()
                }
                strip.addView(card)
            }
        }
        drawStrip()
        showDetail()
        container.addView(HorizontalScrollView(ctx).apply {
            isHorizontalScrollBarEnabled = false
            addView(strip)
        })
        container.addView(detail)

        container.addView(Button(ctx).apply {
            text = "Yenile"
            isAllCaps = false
            setOnClickListener { load() }
        })
        container.addView(
            Ui.text(
                ctx,
                "$source (${String.format(Locale.US, "%.2f", lat)}, ${String.format(Locale.US, "%.2f", lon)}). " +
                    "Riskler hava tahminine göre hesaplanan tahmini uyarılardır; sera içindeki koşullar farklı " +
                    "olabilir. Hava verisi: Open-Meteo.",
                12f, "#78909C", topMarginDp = 4
            )
        )
    }
}
