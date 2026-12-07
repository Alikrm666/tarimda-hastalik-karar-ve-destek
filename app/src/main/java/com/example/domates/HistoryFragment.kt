package com.example.domates

import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.Fragment
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

class HistoryFragment : Fragment(R.layout.fragment_list) {

    private lateinit var container: LinearLayout
    private lateinit var store: HistoryStore
    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val dateFormat = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale("tr", "TR"))

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        container = view.findViewById(R.id.listContainer)
        store = HistoryStore(requireContext())
        refresh()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        if (!hidden && view != null) refresh()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }

    fun refresh() {
        executor.execute {
            // Projeden çıkarılan hastalıklarla eski kayıtlar varsa gösterme
            val entries = store.load().filter { DiseaseNames.isSupported(it.rawDisease) }
            val thumbs = entries.associate { e ->
                e.id to store.imageFile(e)?.let { f ->
                    runCatching {
                        BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = 2 })
                    }.getOrNull()
                }
            }
            main.post {
                if (!isAdded || view == null) return@post
                render(entries, thumbs)
            }
        }
    }

    private fun render(entries: List<HistoryEntry>, thumbs: Map<Long, android.graphics.Bitmap?>) {
        val ctx = requireContext()
        container.removeAllViews()
        container.addView(Ui.text(ctx, "Analiz Geçmişi", 20f, "#1B5E20", bold = true))
        container.addView(Ui.text(ctx, "Yaptığınız analizler bu telefonda saklanır.", 13f, "#78909C"))

        if (entries.isEmpty()) {
            val (card, inner) = Ui.card(ctx)
            inner.addView(Ui.text(ctx, "Henüz analiz yok. Analiz sekmesinden bir yaprak fotoğrafı çekin.", 15f))
            container.addView(card)
            return
        }

        addSummary(entries)

        container.addView(Ui.text(ctx, "TÜM ANALİZLER", 11f, "#78909C", bold = true, topMarginDp = 18))
        entries.forEach { e -> container.addView(row(e, thumbs[e.id])) }
    }

    /** Son 30 günün özeti ve aynı hastalık tekrar ediyorsa yayılma uyarısı. */
    private fun addSummary(entries: List<HistoryEntry>) {
        val ctx = requireContext()
        val now = System.currentTimeMillis()
        val day = 24 * 60 * 60 * 1000L
        val last30 = entries.filter { now - it.time <= 30 * day }
        val sick30 = last30.filter { it.rawDisease != "Saglikli" }

        val (card, inner) = Ui.card(ctx)
        inner.addView(Ui.text(ctx, "SON 30 GÜN", 11f, "#78909C", bold = true))
        inner.addView(
            Ui.text(ctx, "${last30.size} analiz · ${sick30.size} hastalık tespiti", 16f, bold = true, topMarginDp = 4)
        )
        sick30.groupingBy { it.rawDisease }.eachCount().entries.sortedByDescending { it.value }.forEach { (raw, n) ->
            inner.addView(Ui.text(ctx, "• ${DiseaseNames.display(raw)}: $n kez", 14f, topMarginDp = 2))
        }
        container.addView(card)

        // Aynı hastalık son 14 günde 2+ kez görüldüyse uyar
        val repeated = entries.filter { now - it.time <= 14 * day && it.rawDisease != "Saglikli" }
            .groupingBy { it.rawDisease }.eachCount().filter { it.value >= 2 }
        repeated.forEach { (raw, n) ->
            val (warn, w) = Ui.card(ctx, background = "#FFF3E0")
            w.addView(Ui.text(ctx, "YAYILMA UYARISI", 11f, "#E65100", bold = true))
            w.addView(
                Ui.text(
                    ctx,
                    "${DiseaseNames.display(raw)} son 14 günde $n kez görüldü. Hastalık yayılıyor olabilir; " +
                        "tarlanın farklı yerlerini kontrol edin ve önerileri uygulayın.",
                    14f, topMarginDp = 4
                )
            )
            warn.setOnClickListener { DiseaseDialogs.showFull(ctx, raw) }
            container.addView(warn)
        }
    }

    private fun row(e: HistoryEntry, thumb: android.graphics.Bitmap?): View {
        val ctx = requireContext()
        val (card, inner) = Ui.card(ctx, topMarginDp = 8)
        inner.orientation = LinearLayout.HORIZONTAL
        inner.gravity = Gravity.CENTER_VERTICAL

        val size = Ui.dp(ctx, 64)
        val img = ImageView(ctx).apply {
            layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(ctx, 12) }
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.parseColor("#E8EFEA"))
            if (thumb != null) setImageBitmap(thumb)
        }
        inner.addView(img)

        val texts = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val healthy = e.rawDisease == "Saglikli"
        texts.addView(
            Ui.text(ctx, DiseaseNames.display(e.rawDisease), 16f, if (healthy) "#2E7D32" else "#263238", bold = true)
        )
        texts.addView(Ui.text(ctx, dateFormat.format(Date(e.time)), 13f, "#546E7A", topMarginDp = 2))
        val p = Probability.parse(e.scoreRaw)
        val extra = listOfNotNull(
            p?.let { "İhtimal: ${it.level}" },
            e.locationText?.let { "Konum: $it" }
        ).joinToString(" · ")
        if (extra.isNotEmpty()) texts.addView(Ui.text(ctx, extra, 12f, "#78909C", topMarginDp = 2))
        inner.addView(texts)

        card.setOnClickListener { showDetail(e) }
        return card
    }

    private fun showDetail(e: HistoryEntry) {
        val ctx = requireContext()
        val p = Probability.parse(e.scoreRaw)
        val msg = buildString {
            append("Tarih: ").append(dateFormat.format(Date(e.time))).append("\n")
            if (p != null) append("İhtimal: ${p.level} (%${p.lower} – %${p.upper})\n")
            append("Sıcaklık: ${e.temperature}   Nem: ${e.humidity}\n")
            e.locationText?.let { append("Konum: $it\n") }
            append("\n").append(e.recommendation)
        }
        val builder = AlertDialog.Builder(ctx)
            .setTitle(DiseaseNames.display(e.rawDisease))
            .setMessage(msg)
            .setPositiveButton("Tamam", null)
            .setNegativeButton("Sil") { _, _ -> confirmDelete(e) }
        if (DiseaseInfoRepository.get(e.rawDisease) != null && e.rawDisease != "Saglikli") {
            builder.setNeutralButton("Hastalık bilgisi") { _, _ -> DiseaseDialogs.showFull(ctx, e.rawDisease) }
        }
        builder.show()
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
}
