package com.example.domates

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Analiz geçmişi: özet, yayılma uyarısı, ay takvimi (analiz yapılan günler
 * noktayla işaretli), seçilen günün analizleri, sonuç süzgeci, ayrıntı ekranı
 * (not ekleme, silme) ve CSV olarak dışa aktarma.
 *
 * Tüm analizler bir arada listelenmez: kullanıcı takvimden bir gün seçer, yalnız o
 * günün analizleri açılır. İlk açılışta en son analiz yapılan gün seçili gelir.
 */
class HistoryFragment : Fragment(R.layout.fragment_list) {

    private lateinit var container: LinearLayout
    private lateinit var store: HistoryStore
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val tr = Locale("tr", "TR")
    private val dateTime = SimpleDateFormat("dd.MM.yyyy HH:mm", tr)
    private val timeOnly = SimpleDateFormat("HH:mm", tr)
    private val dayTitle = SimpleDateFormat("d MMMM yyyy, EEEE", tr)
    private val monthTitle = SimpleDateFormat("LLLL yyyy", tr)

    /** Sonuç süzgeci; ekran dönünce korunur. Dönem artık takvimden seçilir. */
    private var filter = HistoryFilter()

    /**
     * Kullanıcının takvimden seçtiği gün (yyyyMMdd). null ise en son analiz yapılan gün
     * gösterilir; böylece yeni bir analizden sonra sekmeye dönünce o gün açılır.
     */
    private var selectedDay: Int? = null

    /** Takvimde gösterilen ay (yıl * 12 + ay); null ise seçili günün ayı. */
    private var shownMonth: Int? = null

    /** Ekrandaki (süzülmüş) kayıtlar: dışa aktarma bunları kullanır. */
    private var shown: List<HistoryEntry> = emptyList()

    /** Ay değiştirirken veritabanını yeniden okumadan çizmek için son veri. */
    private var lastData: ScreenData? = null
    private var lastThumbs: Map<Long, Bitmap?> = emptyMap()

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        container = view.findViewById(R.id.listContainer)
        store = HistoryStore(requireContext())
        savedInstanceState?.let {
            filter = HistoryFilter(
                disease = it.getString(KEY_DISEASE),
                onlySick = it.getBoolean(KEY_SICK)
            )
            selectedDay = it.getInt(KEY_DAY, 0).takeIf { d -> d > 0 }
            shownMonth = it.getInt(KEY_MONTH, -1).takeIf { m -> m >= 0 }
        }
        refresh()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_DISEASE, filter.disease)
        outState.putBoolean(KEY_SICK, filter.onlySick)
        outState.putInt(KEY_DAY, selectedDay ?: 0)
        outState.putInt(KEY_MONTH, shownMonth ?: -1)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && view != null) refresh()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }

    /** Veritabanından okuyup ekranı yeniden çizer (okuma arka planda yapılır). */
    fun refresh() {
        if (executor.isShutdown) return
        val f = filter
        val wantedDay = selectedDay
        executor.execute {
            val data = runCatching {
                val total = store.load()
                // Takvim noktaları: gün -> o gün hastalıklı sonuç var mı
                val days = HashMap<Int, Boolean>()
                total.forEach { e ->
                    val k = dayKey(e.time)
                    days[k] = (days[k] ?: false) || !e.isHealthy
                }
                val latestDay = total.maxByOrNull { it.time }?.let { dayKey(it.time) }
                val day = wantedDay ?: latestDay ?: dayKey(System.currentTimeMillis())
                val filtered = if (f == HistoryFilter()) total else store.load(f)
                ScreenData(
                    totalCount = total.size,
                    day = day,
                    latestDay = latestDay,
                    days = days,
                    dayTotal = total.count { dayKey(it.time) == day },
                    entries = filtered.filter { dayKey(it.time) == day },
                    last30 = store.countsSince(30),
                    last14 = store.countsSince(14),
                    allDiseases = total.map { it.rawDisease }.filter { it != "Saglikli" }.distinct(),
                    unsynced = store.unsyncedCount()
                )
            }.onFailure { Log.e(TAG, "Geçmiş okunamadı", it) }.getOrNull()
            val thumbs = data?.entries?.associate { e ->
                e.id to store.imageFile(e)?.let { file ->
                    runCatching {
                        BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = 4 })
                    }.getOrNull()
                }
            }.orEmpty()
            main.post {
                if (!isAdded || view == null) return@post
                render(data, thumbs)
            }
        }
    }

    private class ScreenData(
        val totalCount: Int,
        /** Ekranda listelenen gün (yyyyMMdd). */
        val day: Int,
        /** En son analiz yapılan gün; geçmiş boşsa null. */
        val latestDay: Int?,
        /** Analiz yapılan günler -> o gün hastalıklı sonuç çıktı mı. */
        val days: Map<Int, Boolean>,
        /** Seçili gündeki analiz sayısı (sonuç süzgecinden önce). */
        val dayTotal: Int,
        /** Seçili günün, sonuç süzgecine uyan analizleri. */
        val entries: List<HistoryEntry>,
        val last30: Map<String, Int>,
        val last14: Map<String, Int>,
        val allDiseases: List<String>,
        val unsynced: Int
    )

    private fun render(data: ScreenData?, thumbs: Map<Long, Bitmap?>) {
        lastData = data
        lastThumbs = thumbs
        val ctx = requireContext()
        container.removeAllViews()
        container.addView(Ui.text(ctx, "Analiz Geçmişi", 20f, GREEN_DARK, bold = true))
        // Tek satır: kayıtların hesaba yüklenip yüklenmediği
        val waiting = data?.unsynced ?: 0
        container.addView(
            Ui.text(
                ctx,
                if (waiting == 0) "Analizleriniz hesabınıza kaydedildi."
                else "$waiting analiz internet gelince hesabınıza yüklenecek.",
                12f, if (waiting == 0) GREY else "#E65100"
            )
        )

        if (data == null) {
            val (card, inner) = Ui.card(ctx, background = "#FFEBEE")
            inner.addView(Ui.text(ctx, "Geçmiş okunamadı. Uygulamayı kapatıp yeniden açın.", 15f))
            container.addView(card)
            return
        }
        if (data.totalCount == 0) {
            val (card, inner) = Ui.card(ctx)
            inner.addView(Ui.text(ctx, "Henüz analiz yok. Analiz sekmesinden bir yaprak fotoğrafı çekin.", 15f))
            container.addView(card)
            return
        }

        addSummary(data)
        addCalendar(data)
        addFilters(data)

        shown = data.entries
        addListHeader(data.day, data.entries.size)

        if (data.entries.isEmpty()) {
            val (card, inner) = Ui.card(ctx, topMarginDp = 8)
            inner.addView(
                Ui.text(
                    ctx,
                    if (data.dayTotal == 0) "Bu gün analiz yapılmamış. Takvimde noktalı günlerden birini seçin."
                    else "Bu gün ${data.dayTotal} analiz var ama seçili sonuç süzgecine uyan yok.",
                    15f
                )
            )
            container.addView(card)
            return
        }

        data.entries.forEach { e -> container.addView(row(e, thumbs[e.id])) }
    }

    /** Ay değiştirmek veritabanını okumayı gerektirmez: elde olan veriyle yeniden çizer. */
    private fun redraw() {
        if (!isAdded || view == null) return
        render(lastData, lastThumbs)
    }

    /**
     * Son 30 günün özeti tek satırda (dokununca hastalıklara göre dökümü açılır) ve
     * aynı hastalık tekrar ediyorsa tek satırlık yayılma uyarısı.
     */
    private fun addSummary(data: ScreenData) {
        val ctx = requireContext()
        val total30 = data.last30.values.sum()
        val healthy30 = data.last30["Saglikli"] ?: 0
        val sick30 = data.last30.filterKeys { it != "Saglikli" }

        val (card, inner) = Ui.card(ctx, topMarginDp = 8)
        compact(inner)
        inner.addView(
            Ui.text(
                ctx,
                "Son 30 gün: $total30 analiz · ${sick30.values.sum()} hastalıklı · $healthy30 sağlıklı",
                14f, "#263238", bold = true
            )
        )
        if (sick30.isNotEmpty()) {
            inner.addView(Ui.text(ctx, "Hastalıklara göre dökümü için dokunun", 12f, GREY))
            card.setOnClickListener {
                AlertDialog.Builder(ctx)
                    .setTitle("Son 30 gün")
                    .setMessage(sick30.entries.joinToString("\n") { (raw, n) -> "• ${DiseaseNames.display(raw)}: $n kez" })
                    .setPositiveButton("Tamam", null)
                    .show()
            }
        }
        container.addView(card)

        // Aynı hastalık son 14 günde 2+ kez görüldüyse uyar
        data.last14.filter { it.key != "Saglikli" && it.value >= 2 }.forEach { (raw, n) ->
            val (warn, w) = Ui.card(ctx, background = "#FFF3E0", topMarginDp = 8)
            compact(w)
            w.addView(
                Ui.text(
                    ctx,
                    "⚠ ${DiseaseNames.display(raw)} son 14 günde $n kez görüldü, yayılıyor olabilir. " +
                        "Ne yapmalı? Dokunun.",
                    13f, "#BF360C"
                )
            )
            warn.setOnClickListener { DiseaseDialogs.showFull(ctx, raw) }
            container.addView(warn)
        }
    }

    /**
     * Ay takvimi: analiz yapılan günlerin altında nokta (kırmızı = o gün hastalık
     * çıktı, yeşil = hepsi sağlıklı). Bir güne dokununca o günün analizleri açılır.
     * Kütüphane kullanılmaz; 7 sütunlu satırlar kodla kurulur.
     */
    private fun addCalendar(data: ScreenData) {
        val ctx = requireContext()
        val month = shownMonth ?: monthOf(data.day)
        val year = month / 12
        val monthIndex = month % 12
        val todayKey = dayKey(System.currentTimeMillis())
        val thisMonth = monthOf(todayKey)

        val (card, inner) = Ui.card(ctx, topMarginDp = 8)
        val p = Ui.dp(ctx, 10)
        inner.setPadding(p, Ui.dp(ctx, 6), p, p)

        // Başlık: ‹  Aralık 2026  ›
        val header = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(navButton("‹", "Önceki ay", enabled = true) {
            shownMonth = month - 1
            redraw()
        })
        val first = Calendar.getInstance().apply {
            clear()
            set(year, monthIndex, 1)
        }
        header.addView(
            Ui.text(ctx, monthTitle.format(first.time).replaceFirstChar { it.titlecase(tr) }, 16f, "#263238", bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
        )
        header.addView(navButton("›", "Sonraki ay", enabled = month < thisMonth) {
            shownMonth = month + 1
            redraw()
        })
        inner.addView(header)

        // Hafta günleri (Pazartesi ile başlar)
        val names = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Pzt", "Sal", "Çar", "Per", "Cum", "Cmt", "Paz").forEach { n ->
            names.addView(Ui.text(ctx, n, 11f, GREY, bold = true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            })
        }
        inner.addView(names)

        // Ayın ilk günü haftanın kaçıncı günü (Pzt = 0)
        val lead = (first.get(Calendar.DAY_OF_WEEK) + 5) % 7
        val daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH)
        var day = 1 - lead
        while (day <= daysInMonth) {
            val week = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = Ui.dp(ctx, 2) }
            }
            repeat(7) {
                if (day in 1..daysInMonth) {
                    val key = year * 10000 + (monthIndex + 1) * 100 + day
                    week.addView(dayCell(day, key, data, todayKey))
                } else {
                    week.addView(View(ctx).apply {
                        layoutParams = LinearLayout.LayoutParams(0, Ui.dp(ctx, 44), 1f)
                    })
                }
                day++
            }
            inner.addView(week)
        }

        // Alt satır: renk açıklaması + en son analiz gününe kısayol
        val foot = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 6) }
        }
        foot.addView(dot(RED))
        foot.addView(Ui.text(ctx, "Hastalık", 12f, GREY).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = Ui.dp(ctx, 4); marginEnd = Ui.dp(ctx, 12) }
        })
        foot.addView(dot(GREEN_DOT))
        foot.addView(Ui.text(ctx, "Sağlıklı", 12f, GREY).apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                .apply { marginStart = Ui.dp(ctx, 4) }
        })
        val latest = data.latestDay
        if (latest != null && (latest != data.day || monthOf(latest) != month)) {
            foot.addView(
                MaterialButton(ctx, null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
                    text = "Son analiz günü"
                    isAllCaps = false
                    minHeight = 0
                    minimumHeight = 0
                    setTextColor(Color.parseColor(GREEN))
                    setOnClickListener { selectDay(latest) }
                }
            )
        }
        inner.addView(foot)
        container.addView(card)
    }

    private fun dayCell(day: Int, key: Int, data: ScreenData, todayKey: Int): View {
        val ctx = requireContext()
        val selected = key == data.day
        val sick = data.days[key]
        val future = key > todayKey
        val cell = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(0, Ui.dp(ctx, 44), 1f)
        }
        val size = Ui.dp(ctx, 32)
        cell.addView(TextView(ctx).apply {
            text = day.toString()
            textSize = 14f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(size, size)
            when {
                selected -> {
                    setTextColor(Color.WHITE)
                    setTypeface(typeface, Typeface.BOLD)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.parseColor(GREEN))
                    }
                }
                key == todayKey -> {
                    setTextColor(Color.parseColor(GREEN))
                    setTypeface(typeface, Typeface.BOLD)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setStroke(Ui.dp(ctx, 1), Color.parseColor(GREEN))
                    }
                }
                future -> setTextColor(Color.parseColor("#CFD8DC"))
                sick != null -> {
                    setTextColor(Color.parseColor("#263238"))
                    setTypeface(typeface, Typeface.BOLD)
                }
                else -> setTextColor(Color.parseColor("#90A4AE"))
            }
        })
        // Analiz olan günün altında renkli nokta; olmayan günde boşluk (hizalama bozulmasın)
        cell.addView(if (sick != null) dot(if (sick) RED else GREEN_DOT) else View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 6), Ui.dp(ctx, 6))
        })
        if (!future) {
            cell.isClickable = true
            cell.contentDescription = "$day" + if (sick != null) ", analiz var" else ""
            cell.setOnClickListener { if (!selected) selectDay(key) }
        }
        return cell
    }

    private fun dot(color: String) = View(requireContext()).apply {
        val s = Ui.dp(context, 6)
        layoutParams = LinearLayout.LayoutParams(s, s).apply { topMargin = Ui.dp(context, 1) }
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.parseColor(color))
        }
    }

    private fun navButton(label: String, description: String, enabled: Boolean, onClick: () -> Unit) =
        MaterialButton(requireContext(), null, androidx.appcompat.R.attr.borderlessButtonStyle).apply {
            text = label
            textSize = 22f
            contentDescription = description
            isEnabled = enabled
            minWidth = Ui.dp(context, 48)
            minimumWidth = Ui.dp(context, 48)
            setTextColor(Color.parseColor(if (enabled) GREEN else "#CFD8DC"))
            setOnClickListener { onClick() }
        }

    private fun selectDay(key: Int) {
        selectedDay = key
        shownMonth = monthOf(key)
        refresh()
    }

    /** Kartın iç boşluğunu azaltır: aynı ekrana daha çok satır sığar. */
    private fun compact(inner: LinearLayout) {
        val h = Ui.dp(inner.context, 12)
        val v = Ui.dp(inner.context, 10)
        inner.setPadding(h, v, h, v)
    }

    /** Sonuç süzgeci: seçili günün analizlerine uygulanır. */
    private fun addFilters(data: ScreenData) {
        val result = chipGroup()
        result.addView(chip("Tüm sonuçlar", filter.disease == null && !filter.onlySick) {
            filter = filter.copy(disease = null, onlySick = false)
        })
        result.addView(chip("Yalnız hastalıklı", filter.disease == null && filter.onlySick) {
            filter = filter.copy(disease = null, onlySick = true)
        })
        result.addView(chip("Sağlıklı", filter.disease == "Saglikli") {
            filter = filter.copy(disease = "Saglikli", onlySick = false)
        })
        // Yalnızca geçmişte gerçekten görülen hastalıklar seçenek olarak çıkar
        DiseaseNames.diseases.filter { it in data.allDiseases }.forEach { raw ->
            result.addView(chip(DiseaseNames.display(raw), filter.disease == raw) {
                filter = filter.copy(disease = raw, onlySick = false)
            })
        }
        container.addView(scrollRow(result, topMarginDp = 8))
    }

    /** Süzgeç çipleri alt alta satırlara yayılmak yerine yana kaydırılan tek satırda durur. */
    private fun scrollRow(group: ChipGroup, topMarginDp: Int) = HorizontalScrollView(requireContext()).apply {
        isHorizontalScrollBarEnabled = false
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = Ui.dp(context, topMarginDp) }
        addView(group)
    }

    private fun chipGroup() = ChipGroup(requireContext()).apply {
        isSingleLine = true
        chipSpacingHorizontal = Ui.dp(context, 8)
        layoutParams = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    private fun chip(label: String, selected: Boolean, onSelect: () -> Unit) = Chip(requireContext()).apply {
        text = label
        isCheckable = false
        chipBackgroundColor = ColorStateList.valueOf(Color.parseColor(if (selected) GREEN else "#FFFFFF"))
        chipStrokeColor = ColorStateList.valueOf(Color.parseColor(if (selected) GREEN else "#B0BEC5"))
        chipStrokeWidth = Ui.dp(context, 1).toFloat()
        setTextColor(Color.parseColor(if (selected) "#FFFFFF" else "#37474F"))
        setOnClickListener {
            if (!selected) {
                onSelect()
                refresh()
            }
        }
    }

    /** "16 Aralık 2026, Çarşamba · 3 analiz" başlığı ve dışa aktarma düğmesi. */
    private fun addListHeader(day: Int, count: Int) {
        val ctx = requireContext()
        val bar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 8) }
        }
        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(Ui.text(ctx, dayLabel(day), 15f, "#263238", bold = true))
        texts.addView(Ui.text(ctx, "$count analiz", 12f, GREY))
        bar.addView(texts)
        if (count > 0) {
            bar.addView(
                MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = "Dışa aktar (CSV)"
                    isAllCaps = false
                    setOnClickListener { exportShown() }
                }
            )
        }
        container.addView(bar)
    }

    private fun row(e: HistoryEntry, thumb: Bitmap?): View {
        val ctx = requireContext()
        val (card, inner) = Ui.card(ctx, topMarginDp = 8)
        compact(inner)
        inner.orientation = LinearLayout.HORIZONTAL
        inner.gravity = Gravity.CENTER_VERTICAL

        // Sol kenarda sonuca göre renkli şerit
        inner.addView(View(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(Ui.dp(ctx, 4), Ui.dp(ctx, 56)).apply {
                marginEnd = Ui.dp(ctx, 10)
            }
            setBackgroundColor(Color.parseColor(if (e.isHealthy) "#43A047" else "#E53935"))
        })

        val size = Ui.dp(ctx, 56)
        inner.addView(ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(ctx, 12) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#E8EFEA"))
            if (thumb != null) setImageBitmap(thumb)
        })

        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        texts.addView(
            Ui.text(ctx, DiseaseNames.display(e.rawDisease), 16f, if (e.isHealthy) "#2E7D32" else "#263238", bold = true)
        )
        val line2 = listOfNotNull(
            timeOnly.format(Date(e.time)),
            e.probability?.let { "İhtimal: ${it.level}" },
            e.temperatureC?.let { e.temperatureText },
            e.humidityPercent?.let { "Nem ${e.humidityText}" }
        ).joinToString(" · ")
        texts.addView(Ui.text(ctx, line2, 13f, "#546E7A", topMarginDp = 2))
        e.note?.let { texts.addView(Ui.text(ctx, "Not: $it", 12f, "#6D4C41", topMarginDp = 2)) }
        inner.addView(texts)

        card.setOnClickListener { showDetail(e) }
        return card
    }

    private fun showDetail(e: HistoryEntry) {
        val ctx = requireContext()
        val pad = Ui.dp(ctx, 20)
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, Ui.dp(ctx, 8), pad, 0)
        }

        store.imageFile(e)?.let { file ->
            runCatching { BitmapFactory.decodeFile(file.path) }.getOrNull()?.let { bmp ->
                body.addView(ImageView(ctx).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 200)
                    ).apply { bottomMargin = Ui.dp(ctx, 12) }
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(bmp)
                })
            }
        }

        fun field(label: String, value: String) {
            body.addView(Ui.text(ctx, label.uppercase(tr), 11f, GREY, bold = true, topMarginDp = 8))
            body.addView(Ui.text(ctx, value, 15f, topMarginDp = 2))
        }
        field("Tarih", dateTime.format(Date(e.time)))
        e.probability?.let { field("İhtimal", "${it.level} (%${it.lower} – %${it.upper})") }
        field("Hava (analiz anında)", "Sıcaklık ${e.temperatureText} · Nem ${e.humidityText}")
        if (e.lat != null && e.lon != null) {
            field("Konum", String.format(Locale.US, "%.4f, %.4f", e.lat, e.lon))
        }
        field("Öneri", e.recommendation)
        field("Notunuz", e.note ?: "Not eklenmedi.")
        body.addView(Ui.text(ctx, "Kayıt no: ${e.id}", 11f, "#90A4AE", topMarginDp = 12))

        val scroll = ScrollView(ctx).apply {
            addView(body, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val builder = AlertDialog.Builder(ctx)
            .setTitle(DiseaseNames.display(e.rawDisease))
            .setView(scroll)
            .setPositiveButton("Kapat", null)
            .setNegativeButton("Sil") { _, _ -> confirmDelete(e) }
            .setNeutralButton(if (e.note == null) "Not ekle" else "Notu düzenle") { _, _ -> editNote(e) }
        val dialog = builder.create()
        if (!e.isHealthy && DiseaseInfoRepository.get(e.rawDisease) != null) {
            body.addView(
                MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
                    text = "Hastalık bilgisi ve ne yapmalı"
                    isAllCaps = false
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { topMargin = Ui.dp(ctx, 12) }
                    setOnClickListener { DiseaseDialogs.showFull(ctx, e.rawDisease) }
                },
                body.childCount - 1
            )
        }
        dialog.show()
    }

    private fun editNote(e: HistoryEntry) {
        val ctx = requireContext()
        val input = EditText(ctx).apply {
            setText(e.note.orEmpty())
            hint = "Ör. 3. sera, kuzey tarafı; ilaçlama yapıldı"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE
            maxLines = 4
        }
        val box = FrameLayout(ctx).apply {
            val p = Ui.dp(ctx, 20)
            setPadding(p, Ui.dp(ctx, 8), p, 0)
            addView(input)
        }
        AlertDialog.Builder(ctx)
            .setTitle("Analize not")
            .setView(box)
            .setPositiveButton("Kaydet") { _, _ ->
                val text = input.text.toString().take(300)
                executor.execute {
                    store.updateNote(e.id, text)
                    main.post { if (isAdded) refresh() }
                }
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    private fun confirmDelete(e: HistoryEntry) {
        AlertDialog.Builder(requireContext())
            .setMessage("Bu analiz geçmişten silinsin mi?")
            .setPositiveButton("Sil") { _, _ ->
                executor.execute {
                    store.delete(e.id)
                    main.post { if (isAdded) refresh() }
                }
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    /** Ekrandaki (seçili günün) kayıtları CSV olarak paylaşır (e-posta, Drive, WhatsApp...). */
    private fun exportShown() {
        val ctx = requireContext().applicationContext
        val entries = shown
        executor.execute {
            val file = runCatching { store.exportCsv(entries) }
                .onFailure { Log.e(TAG, "CSV yazılamadı", it) }.getOrNull()
            main.post {
                if (!isAdded) return@post
                if (file == null) {
                    Toast.makeText(ctx, "Dosya oluşturulamadı", Toast.LENGTH_SHORT).show()
                    return@post
                }
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, "Analiz geçmişi (${entries.size} kayıt)")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(send, "Analiz geçmişini paylaş"))
            }
        }
    }

    /** Zamanı gün anahtarına çevirir: 16 Aralık 2026 -> 20261216 (telefonun saat diliminde). */
    private fun dayKey(time: Long): Int {
        val c = Calendar.getInstance().apply { timeInMillis = time }
        return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH)
    }

    /** Gün anahtarının ayı: yıl * 12 + ay (0-11). */
    private fun monthOf(key: Int): Int = (key / 10000) * 12 + (key / 100 % 100 - 1)

    private fun dayLabel(key: Int): String {
        val today = dayKey(System.currentTimeMillis())
        val yesterday = dayKey(System.currentTimeMillis() - 24 * 60 * 60 * 1000L)
        val c = Calendar.getInstance().apply {
            clear()
            set(key / 10000, key / 100 % 100 - 1, key % 100)
        }
        val full = dayTitle.format(c.time)
        return when (key) {
            today -> "Bugün · $full"
            yesterday -> "Dün · $full"
            else -> full
        }
    }

    private companion object {
        const val TAG = "Gecmis"
        const val KEY_DISEASE = "filtre_hastalik"
        const val KEY_SICK = "filtre_hasta"
        const val KEY_DAY = "secili_gun"
        const val KEY_MONTH = "gosterilen_ay"
        const val GREEN = "#2E7D32"
        const val GREEN_DARK = "#1B5E20"
        const val GREEN_DOT = "#43A047"
        const val RED = "#E53935"
        const val GREY = "#78909C"
    }
}
