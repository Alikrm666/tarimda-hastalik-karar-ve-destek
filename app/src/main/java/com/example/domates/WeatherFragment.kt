package com.example.domates

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.View
import android.widget.Button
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
        // Sekme ilk kez açıldığında yükle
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
        container.addView(
            Ui.text(ctx, "Önümüzdeki 7 günün hava tahmini ve buna göre hastalık riskleri.", 13f, "#78909C")
        )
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
            // Telefon konumu yoksa son analizdeki konumu kullan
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

    private fun render(days: List<DayForecast>, source: String, lat: Double, lon: Double) {
        val ctx = requireContext()
        header()
        container.addView(
            Ui.text(
                ctx,
                "$source (${String.format(Locale.US, "%.2f", lat)}, ${String.format(Locale.US, "%.2f", lon)})",
                12f, "#90A4AE", topMarginDp = 4
            )
        )

        val parse = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val show = SimpleDateFormat("EEEE d MMMM", Locale("tr", "TR"))
        fun dayLabel(date: String) = runCatching { show.format(parse.parse(date)!!) }.getOrDefault(date)

        // Özet: her hastalık için en yüksek risk ve günleri
        val perDay = days.map { it to WeatherRisk.risksFor(it) }
        val worst = mutableMapOf<String, Pair<Int, MutableList<String>>>()
        perDay.forEach { (d, risks) ->
            risks.forEach { r ->
                val cur = worst[r.rawDisease]
                if (cur == null || r.level > cur.first) {
                    worst[r.rawDisease] = r.level to mutableListOf(dayLabel(d.date))
                } else if (r.level == cur.first) {
                    cur.second += dayLabel(d.date)
                }
            }
        }

        val highAny = worst.values.any { it.first >= 2 }
        val (sum, s) = Ui.card(ctx, background = if (highAny) "#FFEBEE" else if (worst.isEmpty()) "#E8F5E9" else "#FFF8E1")
        s.addView(Ui.text(ctx, "ÖNÜMÜZDEKİ 7 GÜN", 11f, "#78909C", bold = true))
        if (worst.isEmpty()) {
            s.addView(Ui.text(ctx, "Hava koşulları hastalıklar için belirgin bir risk oluşturmuyor.", 15f, topMarginDp = 4))
        } else {
            worst.entries.sortedByDescending { it.value.first }.forEach { (raw, v) ->
                val color = if (v.first >= 2) "#C62828" else "#EF6C00"
                s.addView(
                    Ui.text(ctx, "${DiseaseNames.display(raw)}: ${levelText(v.first)} risk", 15f, color, bold = true, topMarginDp = 6)
                )
                s.addView(Ui.text(ctx, v.second.joinToString(", "), 13f, "#546E7A"))
            }
            s.addView(
                Ui.text(ctx, "Risk yüksek günlerden önce koruyucu önlem alın. Ayrıntı için hastalığa dokunun.", 12f, "#78909C", topMarginDp = 8)
            )
        }
        container.addView(sum)

        container.addView(Ui.text(ctx, "GÜNLÜK TAHMİN", 11f, "#78909C", bold = true, topMarginDp = 18))
        perDay.forEach { (d, risks) ->
            val (card, inner) = Ui.card(ctx, topMarginDp = 8)
            inner.addView(Ui.text(ctx, dayLabel(d.date), 15f, bold = true))
            val weather = buildString {
                append(WeatherService.describe(d.weatherCode))
                if (d.tMin != null && d.tMax != null) append(" · ${d.tMin.toInt()}° / ${d.tMax.toInt()}°")
                d.rainMm?.let { append(" · Yağış ${String.format(Locale("tr", "TR"), "%.1f", it)} mm") }
                d.rainProbability?.let { append(" (%$it)") }
                d.humidityMean?.let { append(" · Nem %${it.toInt()}") }
            }
            inner.addView(Ui.text(ctx, weather, 14f, "#455A64", topMarginDp = 2))
            if (risks.isEmpty()) {
                inner.addView(Ui.text(ctx, "Belirgin risk yok", 13f, "#2E7D32", topMarginDp = 4))
            } else {
                risks.forEach { r ->
                    val color = if (r.level >= 2) "#C62828" else "#EF6C00"
                    val line = Ui.text(
                        ctx, "${levelText(r.level)} risk: ${DiseaseNames.display(r.rawDisease)} (${r.reason})",
                        13f, color, topMarginDp = 4
                    )
                    line.setOnClickListener { DiseaseDialogs.showFull(ctx, r.rawDisease) }
                    inner.addView(line)
                }
            }
            container.addView(card)
        }

        container.addView(Button(ctx).apply {
            text = "Yenile"
            isAllCaps = false
            setOnClickListener { load() }
        })
        container.addView(
            Ui.text(
                ctx,
                "Riskler hava tahminine göre hesaplanan tahmini uyarılardır; sera içindeki koşullar farklı olabilir. " +
                    "Hava verisi: Open-Meteo.",
                12f, "#78909C", topMarginDp = 8
            )
        )
    }
}
