package com.example.domates

import android.Manifest
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import com.google.android.material.button.MaterialButton
import java.util.concurrent.Executors

/** Alt menüdeki "İlaçlama" sekmesi: kurulan ilaçlama takvimleri. */
class SprayFragment : Fragment(R.layout.fragment_list) {

    private lateinit var container: LinearLayout
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // Hava tahmini sekme açıldıkça değil, en fazla yarım saatte bir alınır
    private var weather: Map<String, SprayDayWeather>? = null
    private var weatherTriedAt = 0L
    private var weatherLoading = false

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { refresh() }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        container = view.findViewById(R.id.listContainer)
        refresh()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden) refresh()
    }

    override fun onResume() {
        super.onResume()
        // Bildirimden ya da telefon ayarlarından dönünce güncel durumu göster
        if (!isHidden) refresh()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    fun refresh() {
        val ctx = context ?: return
        if (view == null) return
        container.removeAllViews()
        container.addView(Ui.text(ctx, "İlaçlama Takvimi", 20f, "#1B5E20", bold = true))
        container.addView(
            Ui.text(
                ctx,
                "Teşhisten sonra kurduğunuz ilaçlama hatırlatıcıları. İlaçlama günü seçtiğiniz saatte telefonunuza bildirim gelir.",
                13f, "#78909C"
            )
        )

        if (!SprayNotifier.canNotify(ctx)) container.addView(notificationWarning(ctx))

        val today = SprayDates.today()
        val plans = SprayStore.all(ctx).sortedWith(
            compareBy<SprayPlan> { it.finished }.thenBy { it.next?.date ?: it.lastDone ?: today }
        )
        if (plans.isEmpty()) {
            val (card, inner) = Ui.card(ctx)
            inner.addView(Ui.text(ctx, "Henüz ilaçlama takviminiz yok.", 16f, bold = true))
            inner.addView(
                Ui.text(
                    ctx,
                    "Analiz sonucunda hastalık çıkarsa \"Ne yapmalı\" bölümündeki \"İlaçlama hatırlatıcısı kur\" " +
                        "düğmesine dokunun. İlaçlama günlerini birlikte planlarız, zamanı gelince hatırlatırız.",
                    14f, "#455A64", topMarginDp = 6
                )
            )
            container.addView(card)
        } else {
            plans.forEach { container.addView(planCard(ctx, it)) }
        }

        val (tips, tipsInner) = Ui.card(ctx, background = "#F1F8E9")
        tipsInner.addView(Ui.text(ctx, "İLAÇLARKEN", 11f, "#558B2F", bold = true))
        tipsInner.addView(
            Ui.text(
                ctx,
                "•  Rüzgârsız havada, sabah erken ya da akşamüstü ilaçlayın.\n" +
                    "•  İlaçtan sonra birkaç saat yağmur yağmamalı.\n" +
                    "•  Aynı etken maddeyi art arda kullanmayın, değiştirerek kullanın.\n" +
                    "•  Eldiven, maske ve koruyucu giysi kullanın.\n" +
                    "•  Etiketteki doza, uygulama aralığına ve hasat öncesi bekleme süresine uyun.",
                14f, "#33691E", topMarginDp = 4
            )
        )
        container.addView(tips)
        container.addView(Ui.text(ctx, DiseaseDialogs.DISCLAIMER, 12f, "#78909C", topMarginDp = 16))

        loadWeatherIfNeeded(plans)
    }

    private fun notificationWarning(ctx: Context): View {
        val (card, inner) = Ui.card(ctx, background = "#FFF3E0")
        inner.addView(Ui.text(ctx, "Bildirimler kapalı", 16f, "#E65100", bold = true))
        inner.addView(
            Ui.text(
                ctx,
                "Hatırlatmaların telefonunuza gelmesi için bildirim izni verin. İzin vermezseniz takviminizi yalnızca bu sekmeden görebilirsiniz.",
                14f, "#5D4037", topMarginDp = 4
            )
        )
        inner.addView(Button(ctx).apply {
            text = "Bildirimlere izin ver"
            isAllCaps = false
            setOnClickListener {
                if (Build.VERSION.SDK_INT >= 33 && !AppSettings.wasNotificationAsked(ctx)) {
                    AppSettings.setNotificationAsked(ctx)
                    notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    openNotificationSettings(ctx)
                }
            }
        })
        return card
    }

    private fun openNotificationSettings(ctx: Context) {
        val intent = if (Build.VERSION.SDK_INT >= 26) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
        }
        runCatching { startActivity(intent) }
    }

    private fun planCard(ctx: Context, plan: SprayPlan): View {
        val (card, inner) = Ui.card(ctx)
        inner.addView(Ui.text(ctx, DiseaseNames.display(plan.disease), 17f, bold = true))

        val next = plan.next
        if (next == null) {
            inner.addView(
                Ui.text(ctx, "✓  Takvim tamamlandı (${plan.doneCount}/${plan.doses.size} ilaçlama yapıldı)", 15f, "#2E7D32", bold = true, topMarginDp = 4)
            )
        } else {
            val days = SprayDates.fromToday(next.date)
            val color = when {
                days < 0 -> "#C62828"
                days == 0 -> "#E65100"
                else -> "#2E7D32"
            }
            inner.addView(
                Ui.text(ctx, "Sıradaki: ${plan.nextIndex + 1}. ilaçlama (toplam ${plan.doses.size})", 13f, "#78909C", topMarginDp = 4)
            )
            inner.addView(
                Ui.text(ctx, "${SprayDates.pretty(next.date)}  ·  ${SprayDates.relative(next.date)}", 16f, color, bold = true, topMarginDp = 2)
            )
            weatherLine(ctx, next.date)?.let { inner.addView(it) }
        }

        // Hasat bekleme süresi
        plan.harvestDate()?.let { harvest ->
            val left = SprayDates.fromToday(harvest)
            val txt = if (left > 0) {
                "Son ilaçlamaya göre en erken hasat: ${SprayDates.pretty(harvest)} (${plan.waitDays} günlük bekleme)"
            } else {
                "Hasat bekleme süresi doldu (son ilaçlama ${SprayDates.short(plan.lastDone!!)})."
            }
            inner.addView(Ui.text(ctx, txt, 13f, if (left > 0) "#6D4C41" else "#2E7D32", topMarginDp = 6))
        }

        // Tüm ilaçlama günleri
        val list = plan.doses.mapIndexed { i, d ->
            if (d.doneOn != null) "✓  ${i + 1}. ilaçlama: ${SprayDates.short(d.doneOn)} yapıldı"
            else "○  ${i + 1}. ilaçlama: ${SprayDates.short(d.date)}"
        }.joinToString("\n")
        inner.addView(Ui.text(ctx, list, 14f, "#455A64", topMarginDp = 8))
        inner.addView(
            Ui.text(ctx, "${plan.intervalDays} günde bir  ·  hatırlatma saati ${plan.timeText}", 12f, "#90A4AE", topMarginDp = 4)
        )

        // Düğmeler
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = Ui.dp(ctx, 8) }
        }
        fun weighted(v: View) = v.apply {
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = Ui.dp(ctx, 6)
            }
        }
        if (next != null) {
            row.addView(weighted(MaterialButton(ctx).apply {
                text = "İlaçladım"
                isAllCaps = false
                setBackgroundColor(Color.parseColor("#2E7D32"))
                setTextColor(Color.WHITE)
                setOnClickListener { markDone(plan) }
            }))
            row.addView(weighted(Button(ctx).apply {
                text = "1 gün ertele"
                isAllCaps = false
                setOnClickListener { postpone(plan) }
            }))
        }
        row.addView(weighted(Button(ctx).apply {
            text = "Sil"
            isAllCaps = false
            setTextColor(Color.parseColor("#C62828"))
            setOnClickListener { confirmDelete(plan) }
        }))
        inner.addView(row)
        return card
    }

    private fun weatherLine(ctx: Context, day: String): View? {
        val w = weather?.get(day) ?: return null
        val warning = w.warning()
        return if (warning != null) {
            Ui.text(ctx, "⚠  $warning", 13f, "#BF360C", topMarginDp = 6)
        } else {
            Ui.text(ctx, "Hava ilaçlamaya uygun görünüyor (${w.summary()}).", 13f, "#2E7D32", topMarginDp = 6)
        }
    }

    private fun markDone(plan: SprayPlan) {
        val ctx = requireContext()
        val updated = SprayPlanner.markDone(plan)
        SprayStore.save(ctx, updated)
        SprayScheduler.cancel(ctx, plan)
        SprayScheduler.schedule(ctx, updated)
        val next = updated.next
        val msg = if (next != null) {
            "Kaydedildi. Sonraki ilaçlama: ${SprayDates.pretty(next.date)}"
        } else {
            "Kaydedildi. Takvimdeki tüm ilaçlamalar tamamlandı."
        }
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show()
        refresh()
    }

    private fun postpone(plan: SprayPlan) {
        val ctx = requireContext()
        val updated = SprayPlanner.postpone(plan)
        SprayStore.save(ctx, updated)
        SprayScheduler.cancel(ctx, plan)
        SprayScheduler.schedule(ctx, updated)
        updated.next?.let {
            Toast.makeText(ctx, "Ertelendi: ${SprayDates.pretty(it.date)}", Toast.LENGTH_SHORT).show()
        }
        refresh()
    }

    private fun confirmDelete(plan: SprayPlan) {
        val ctx = requireContext()
        AlertDialog.Builder(ctx)
            .setMessage("${DiseaseNames.display(plan.disease)} ilaçlama takvimi ve hatırlatmaları silinsin mi?")
            .setPositiveButton("Sil") { _, _ ->
                SprayScheduler.cancel(ctx, plan)
                SprayStore.delete(ctx, plan.id)
                refresh()
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    /** Sıradaki ilaçlama 7 gün içindeyse o günün yağmur ve rüzgâr tahminini getirir. */
    private fun loadWeatherIfNeeded(plans: List<SprayPlan>) {
        val ctx = context ?: return
        val soon = plans.mapNotNull { it.next }.any { SprayDates.fromToday(it.date) in -3..6 }
        if (!soon || weatherLoading) return
        if (System.currentTimeMillis() - weatherTriedAt < 30 * 60 * 1000L) return
        weatherLoading = true
        weatherTriedAt = System.currentTimeMillis()
        LocationHelper.fetch(ctx) { location ->
            if (!isAdded) { weatherLoading = false; return@fetch }
            executor.execute {
                val place = location?.let { it.latitude to it.longitude } ?: SprayWeather.lastPlace(ctx)
                val result = place?.let { (lat, lon) -> runCatching { SprayWeather.fetch(lat, lon) }.getOrNull() }
                main.post {
                    weatherLoading = false
                    if (result != null && isAdded) {
                        weather = result
                        refresh()
                    }
                }
            }
        }
    }
}

/** Analiz sonucundan açılan "İlaçlama takvimi oluştur" penceresi. */
object SprayPlanDialog {

    /**
     * @param uncertain teşhis ihtimali düşükse uyarı gösterilir
     * @param onSaved takvim kaydedilip alarm kurulduktan sonra çağrılır
     */
    fun show(ctx: Context, disease: String, uncertain: Boolean, onSaved: (SprayPlan) -> Unit) {
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui.dp(ctx, 20)
            setPadding(p, Ui.dp(ctx, 8), p, 0)
        }
        box.addView(
            Ui.text(
                ctx,
                "${DiseaseNames.display(disease)} için ilaçlama günlerinizi planlayalım. " +
                    "Her ilaçlama günü seçtiğiniz saatte telefonunuza hatırlatma gelir.",
                14f, "#455A64"
            )
        )
        if (uncertain) {
            box.addView(
                Ui.text(
                    ctx,
                    "Teşhis kesin değil. İlaçlamadan önce bir ziraat mühendisine danışmanız önerilir.",
                    13f, "#C62828", bold = true, topMarginDp = 8
                )
            )
        }
        SprayStore.activeFor(ctx, disease)?.let {
            box.addView(
                Ui.text(
                    ctx,
                    "Bu hastalık için devam eden bir takviminiz var. Kaydederseniz yenisiyle değiştirilir.",
                    13f, "#E65100", topMarginDp = 8
                )
            )
        }

        box.addView(label(ctx, "İLK İLAÇLAMA"))
        val start = choices(ctx, listOf("Bugün", "Yarın"), 0)
        box.addView(start.first)

        box.addView(label(ctx, "KAÇ GÜNDE BİR?"))
        val intervals = listOf(7, 10, 14)
        val interval = choices(
            ctx, intervals.map { "$it gün" },
            intervals.indexOf(SprayPlanner.defaultInterval(disease)).coerceAtLeast(0)
        )
        box.addView(interval.first)

        box.addView(label(ctx, "KAÇ KEZ?"))
        val counts = listOf(2, 3, 4)
        val count = choices(ctx, counts.map { "$it kez" }, 1)
        box.addView(count.first)

        box.addView(label(ctx, "HATIRLATMA SAATİ"))
        var hour = 8
        var minute = 0
        val timeButton = Button(ctx).apply { isAllCaps = false }
        fun showTime() {
            timeButton.text = String.format(java.util.Locale.US, "%02d:%02d  (değiştirmek için dokunun)", hour, minute)
        }
        showTime()
        timeButton.setOnClickListener {
            TimePickerDialog(ctx, { _, h, m -> hour = h; minute = m; showTime() }, hour, minute, true).show()
        }
        box.addView(timeButton)

        box.addView(label(ctx, "HASAT ÖNCESİ BEKLEME SÜRESİ (İSTEĞE BAĞLI)"))
        val wait = EditText(ctx).apply {
            hint = "İlacın etiketindeki gün sayısı, örn. 3"
            inputType = InputType.TYPE_CLASS_NUMBER
            setSingleLine()
        }
        box.addView(wait)

        val preview = Ui.text(ctx, "", 14f, "#1B5E20", bold = true, topMarginDp = 12)
        box.addView(preview)
        box.addView(
            Ui.text(
                ctx,
                "Aralığı kullandığınız ilacın etiketine göre seçin; etiketteki aralık ve doz her zaman önceliklidir.",
                12f, "#78909C", topMarginDp = 4
            )
        )

        fun startDay() = SprayDates.add(SprayDates.today(), start.second())
        fun update() {
            val days = (0 until counts[count.second()]).map {
                SprayDates.short(SprayDates.add(startDay(), it * intervals[interval.second()]))
            }
            preview.text = "Takvim: " + days.joinToString("  ·  ")
        }
        update()
        listOf(start.first, interval.first, count.first).forEach { group ->
            group.setOnCheckedChangeListener { _, _ -> update() }
        }

        AlertDialog.Builder(ctx)
            .setTitle("İlaçlama takvimi oluştur")
            .setView(ScrollView(ctx).apply { addView(box) })
            .setPositiveButton("Hatırlatıcıyı kur") { _, _ ->
                val waitDays = wait.text.toString().trim().toIntOrNull()?.takeIf { it in 1..120 }
                val plan = SprayPlanner.create(
                    disease = disease,
                    startDay = startDay(),
                    intervalDays = intervals[interval.second()],
                    count = counts[count.second()],
                    hour = hour,
                    minute = minute,
                    waitDays = waitDays
                )
                // Aynı hastalığın eski (devam eden) takvimi yenisiyle değiştirilir
                SprayStore.all(ctx).filter { it.disease == disease && !it.finished }.forEach {
                    SprayScheduler.cancel(ctx, it)
                    SprayStore.delete(ctx, it.id)
                }
                SprayStore.save(ctx, plan)
                SprayScheduler.schedule(ctx, plan)
                onSaved(plan)
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    private fun label(ctx: Context, text: String) =
        Ui.text(ctx, text, 11f, "#78909C", bold = true, topMarginDp = 14)

    /** Yatay seçenek düğmeleri. Dönen fonksiyon seçili sıranın numarasını verir. */
    private fun choices(ctx: Context, labels: List<String>, selected: Int): Pair<RadioGroup, () -> Int> {
        val group = RadioGroup(ctx).apply { orientation = RadioGroup.HORIZONTAL }
        val ids = labels.mapIndexed { i, text ->
            val button = RadioButton(ctx).apply {
                id = View.generateViewId()
                this.text = text
                textSize = 15f
                setPadding(paddingLeft, paddingTop, Ui.dp(ctx, 12), paddingBottom)
            }
            group.addView(button)
            if (i == selected) group.check(button.id)
            button.id
        }
        return group to { ids.indexOf(group.checkedRadioButtonId).coerceAtLeast(0) }
    }
}
