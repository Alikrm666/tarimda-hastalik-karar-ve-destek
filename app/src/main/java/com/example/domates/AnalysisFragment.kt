package com.example.domates

import android.Manifest
import android.os.Build
import android.widget.Toast
import android.content.ActivityNotFoundException
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.tabs.TabLayout
import java.io.File

class AnalysisFragment : Fragment(R.layout.fragment_analysis) {

    private lateinit var vm: AnalysisViewModel

    private lateinit var scrollRoot: ScrollView
    private lateinit var imgLeaf: ImageView
    private lateinit var emptyPhoto: View
    private lateinit var cardPhoto: View
    private lateinit var btnCamera: MaterialButton
    private lateinit var btnSelect: MaterialButton
    private lateinit var btnAnalyze: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var txtStatus: TextView
    private lateinit var cardStatus: MaterialCardView
    private lateinit var imgStatus: ImageView
    private lateinit var btnRetry: Button
    private lateinit var resultScroll: ScrollView
    private lateinit var imgResult: ImageView
    private lateinit var cardTabs: View
    private lateinit var tabs: TabLayout
    private lateinit var panelSteps: View
    private lateinit var panelAbout: View
    private lateinit var panelAnimation: View
    private lateinit var steps: List<TextView>
    private lateinit var resultContainer: LinearLayout
    private lateinit var txtDisease: TextView
    private lateinit var btnDiseaseInfo: ImageButton
    private lateinit var txtConfidence: TextView
    private lateinit var progressProbability: ProgressBar
    private lateinit var txtProbabilityRange: TextView
    private lateinit var txtAlternatives: TextView
    private lateinit var txtTemp: TextView
    private lateinit var txtHumidity: TextView
    private lateinit var txtLocation: TextView
    private lateinit var cardRecommendation: MaterialCardView
    private lateinit var txtRecommendationTitle: TextView
    private lateinit var txtRecommendation: TextView
    private lateinit var txtAdviceAbout: TextView
    private lateinit var txtAdviceSteps: TextView
    private lateinit var txtAdviceChemicalTitle: TextView
    private lateinit var txtAdviceChemical: TextView
    private lateinit var btnSprayReminder: MaterialButton
    private lateinit var diseaseAnimation: DiseaseAnimationView
    private lateinit var txtAnimationCaption: TextView

    // Sekmeler her sonuç için bir kez kurulur (her ekran güncellemesinde baştan kurulmasın)
    private var tabsResult: AnalysisResult? = null

    // Sonuçta gösterilecek sekmeler: (başlık, panel). Sağlıklı sonuçta bazıları olmayabilir.
    private var panels: List<Pair<String, View>> = emptyList()
    private var buildingTabs = false

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) vm.loadImage(uri)
    }

    // TakePicture tam çözünürlüklü fotoğrafı verdiğimiz dosyaya yazar
    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = vm.pendingCameraUri
        if (success && uri != null) vm.loadImage(uri)
    }

    // Konum izni sorulduktan sonra (verilse de verilmese de) analize devam edilir
    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> startAnalysis() }

    // İlaçlama hatırlatıcısı kurulunca bildirim izni (Android 13+) istenir
    private val notificationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            context?.let {
                Toast.makeText(
                    it,
                    "Bildirim izni verilmedi. Takviminizi alt menüdeki İlaçlama sekmesinden takip edebilirsiniz.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm = ViewModelProvider(this)[AnalysisViewModel::class.java]
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        scrollRoot = view.findViewById(R.id.scrollRoot)
        imgLeaf = view.findViewById(R.id.imgLeaf)
        emptyPhoto = view.findViewById(R.id.emptyPhoto)
        cardPhoto = view.findViewById(R.id.cardPhoto)
        btnCamera = view.findViewById(R.id.btnCamera)
        btnSelect = view.findViewById(R.id.btnSelect)
        btnAnalyze = view.findViewById(R.id.btnAnalyze)
        progressBar = view.findViewById(R.id.progressBar)
        txtStatus = view.findViewById(R.id.txtStatus)
        cardStatus = view.findViewById(R.id.cardStatus)
        imgStatus = view.findViewById(R.id.imgStatus)
        btnRetry = view.findViewById(R.id.btnRetry)
        resultScroll = view.findViewById(R.id.resultScroll)
        imgResult = view.findViewById(R.id.imgResult)
        cardTabs = view.findViewById(R.id.cardTabs)
        tabs = view.findViewById(R.id.tabs)
        panelSteps = view.findViewById(R.id.panelSteps)
        panelAbout = view.findViewById(R.id.panelAbout)
        panelAnimation = view.findViewById(R.id.panelAnimation)
        steps = listOf(
            view.findViewById(R.id.step1),
            view.findViewById(R.id.step2),
            view.findViewById(R.id.step3)
        )
        resultContainer = view.findViewById(R.id.resultContainer)
        txtDisease = view.findViewById(R.id.txtDisease)
        btnDiseaseInfo = view.findViewById(R.id.btnDiseaseInfo)
        txtConfidence = view.findViewById(R.id.txtConfidence)
        progressProbability = view.findViewById(R.id.progressProbability)
        txtProbabilityRange = view.findViewById(R.id.txtProbabilityRange)
        txtAlternatives = view.findViewById(R.id.txtAlternatives)
        txtTemp = view.findViewById(R.id.txtTemp)
        txtHumidity = view.findViewById(R.id.txtHumidity)
        txtLocation = view.findViewById(R.id.txtLocation)
        cardRecommendation = view.findViewById(R.id.cardRecommendation)
        txtRecommendationTitle = view.findViewById(R.id.txtRecommendationTitle)
        txtRecommendation = view.findViewById(R.id.txtRecommendation)
        txtAdviceAbout = view.findViewById(R.id.txtAdviceAbout)
        txtAdviceSteps = view.findViewById(R.id.txtAdviceSteps)
        txtAdviceChemicalTitle = view.findViewById(R.id.txtAdviceChemicalTitle)
        txtAdviceChemical = view.findViewById(R.id.txtAdviceChemical)
        btnSprayReminder = view.findViewById(R.id.btnSprayReminder)
        btnSprayReminder.setOnClickListener { openSprayPlan() }
        diseaseAnimation = view.findViewById(R.id.diseaseAnimation)
        txtAnimationCaption = view.findViewById(R.id.txtAnimationCaption)
        diseaseAnimation.onPhaseChanged = { txtAnimationCaption.text = it }
        view.findViewById<TextView>(R.id.btnReplayAnimation).setOnClickListener { diseaseAnimation.replay() }
        tabsResult = null
        panels = emptyList()
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                if (buildingTabs) return
                vm.resultTab = tab.position
                showPanel(tab.position)
            }

            override fun onTabUnselected(tab: TabLayout.Tab) {}
            override fun onTabReselected(tab: TabLayout.Tab) {}
        })
        view.findViewById<View>(R.id.btnTips).setOnClickListener { showTips() }
        view.findViewById<View>(R.id.btnMoreInfo).setOnClickListener {
            vm.state.value?.result?.rawDisease?.let { DiseaseDialogs.showInfo(requireContext(), it) }
        }
        view.findViewById<View>(R.id.btnNewAnalysis).setOnClickListener { vm.reset() }
        // Ekran boyutu değişince (ör. telefon döndürülünce) fotoğraf alanı yeniden boyutlanır
        scrollRoot.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) fitPhotoCard()
        }

        btnCamera.setOnClickListener { launchCamera() }
        btnSelect.setOnClickListener { pickImage.launch("image/*") }
        // Boş fotoğraf alanına dokunmak da kamerayı açar (büyük dokunma hedefi)
        cardPhoto.setOnClickListener { launchCamera() }

        val openInfo = View.OnClickListener {
            vm.state.value?.result?.rawDisease?.let { DiseaseDialogs.showInfo(requireContext(), it) }
        }
        btnDiseaseInfo.setOnClickListener(openInfo)
        txtDisease.setOnClickListener(openInfo)

        btnAnalyze.setOnClickListener { onAnalyzeClicked() }
        btnRetry.setOnClickListener { onAnalyzeClicked() }

        vm.state.observe(viewLifecycleOwner) { render(it) }
    }

    /** Konum izni ilk seferde sorulur, sonra analiz başlar. "Tekrar Dene" de buraya gelir. */
    private fun onAnalyzeClicked() {
        val ctx = requireContext()
        if (!LocationHelper.hasPermission(ctx) && !AppSettings.wasLocationAsked(ctx)) {
            // İzni yalnızca bir kez soruyoruz; reddedilirse konum gönderilmez
            AppSettings.setLocationAsked(ctx)
            locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        } else {
            startAnalysis()
        }
    }

    private fun launchCamera() {
        val ctx = requireContext()
        val dir = File(ctx.cacheDir, "camera").apply { mkdirs() }
        val file = File(dir, "yaprak_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        vm.pendingCameraUri = uri
        try {
            takePhoto.launch(uri)
        } catch (e: ActivityNotFoundException) {
            vm.setStatus(
                "Cihazda kamera uygulaması bulunamadı. \"Galeriden Seç\" ile devam edebilirsiniz.",
                busy = false,
                kind = StatusKind.ERROR
            )
        }
    }

    private fun startAnalysis() {
        if (vm.state.value?.imageBytes == null) return
        val ctx = context ?: return
        if (LocationHelper.hasPermission(ctx)) vm.setStatus("Konum alınıyor...", busy = true)
        LocationHelper.fetch(ctx) { location ->
            if (!isAdded) return@fetch
            vm.analyze(location)
        }
    }

    // ---------- Ekranı durumdan çiz ----------

    /** Düğme metinleri durumu anlatır; işlem sürerken fotoğraf düğmeleri kilitlenir. */
    private fun renderButtons(s: AnalysisState) {
        val hasPhoto = s.imageBytes != null
        btnCamera.isEnabled = !s.busy
        btnSelect.isEnabled = !s.busy
        btnCamera.text = if (hasPhoto) "Yeniden Çek" else "Fotoğraf Çek"
        btnSelect.text = if (hasPhoto) "Başkasını Seç" else "Galeriden Seç"
        btnAnalyze.isEnabled = hasPhoto && !s.busy
        btnAnalyze.text = when {
            s.busy && hasPhoto -> "Analiz ediliyor..."
            !hasPhoto -> "Önce fotoğraf çekin veya seçin"
            s.result != null -> "Tekrar Analiz Et"
            else -> "Yaprağı Analiz Et"
        }
    }

    /** Durum kartı: tür (bilgi / bekleme / başarı / hata) renk, simge ve metinle birlikte verilir. */
    private fun renderStatus(s: AnalysisState) {
        val text = s.status
        if (text == null) {
            cardStatus.visibility = View.GONE
            return
        }
        cardStatus.visibility = View.VISIBLE
        txtStatus.text = text
        val kind = if (s.busy) StatusKind.BUSY else s.statusKind
        val (bg, stroke, icon, tint) = when (kind) {
            StatusKind.BUSY -> StatusStyle("#FFFFFF", "#A5C9AA", null, "#2E7D32")
            StatusKind.SUCCESS -> StatusStyle("#E8F5E9", "#A5D6A7", R.drawable.ic_check_circle, "#2E7D32")
            StatusKind.ERROR -> StatusStyle("#FFEBEE", "#EF9A9A", R.drawable.ic_alert, "#C62828")
            StatusKind.INFO -> StatusStyle("#FFFFFF", "#CFD8DC", R.drawable.ic_info, "#2E7D32")
        }
        cardStatus.setCardBackgroundColor(Color.parseColor(bg))
        cardStatus.strokeColor = Color.parseColor(stroke)
        progressBar.visibility = if (kind == StatusKind.BUSY) View.VISIBLE else View.GONE
        imgStatus.visibility = if (icon != null) View.VISIBLE else View.GONE
        if (icon != null) {
            imgStatus.setImageResource(icon)
            imgStatus.imageTintList = ColorStateList.valueOf(Color.parseColor(tint))
        }
        txtStatus.setTextColor(Color.parseColor(if (kind == StatusKind.ERROR) "#B71C1C" else "#263238"))
        // Hata sonrası fotoğraf hâlâ duruyorsa tek dokunuşla yeniden denenebilir
        btnRetry.visibility =
            if (kind == StatusKind.ERROR && s.imageBytes != null) View.VISIBLE else View.GONE
    }

    private data class StatusStyle(val bg: String, val stroke: String, val icon: Int?, val tint: String)

    /** 1 Fotoğraf → 2 Analiz → 3 Sonuç: tamamlanan adım ✓, şu anki adım vurgulu. */
    private fun renderSteps(s: AnalysisState) {
        val current = when {
            s.result != null -> 3
            s.imageBytes != null -> 2
            else -> 1
        }
        val labels = listOf("Fotoğraf", "Analiz", "Sonuç")
        steps.forEachIndexed { i, tv ->
            val n = i + 1
            val done = n < current
            val active = n == current
            tv.text = if (done) "✓  ${labels[i]}" else "$n  ${labels[i]}"
            tv.setBackgroundResource(if (active || done) R.drawable.bg_step_active else R.drawable.bg_step_inactive)
            tv.setTextColor(Color.parseColor(if (active || done) "#1B5E20" else "#546E7A"))
            tv.setTypeface(null, if (active) android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
            tv.contentDescription = "Adım $n, ${labels[i]}" + when {
                done -> ", tamamlandı"
                active -> ", şu anki adım"
                else -> ""
            }
        }
    }

    /**
     * Fotoğraf alanını ekranda kalan boşluğa göre boyutlar: ekranın tamamı kaydırmadan
     * görünür. Çok küçük ekranda alan en az 150dp kalır ve ekran kaydırılabilir olur.
     */
    private fun fitPhotoCard() {
        scrollRoot.post {
            if (view == null) return@post
            val content = scrollRoot.getChildAt(0) as? LinearLayout ?: return@post
            val viewport = scrollRoot.height
            if (viewport <= 0) return@post
            var others = content.paddingTop + content.paddingBottom
            for (i in 0 until content.childCount) {
                val child = content.getChildAt(i)
                if (child.visibility == View.GONE) continue
                val lp = child.layoutParams as LinearLayout.LayoutParams
                others += lp.topMargin + lp.bottomMargin
                if (child !== cardPhoto) others += child.height
            }
            val ctx = scrollRoot.context
            val target = (viewport - others).coerceIn(Ui.dp(ctx, 150), Ui.dp(ctx, 460))
            if (kotlin.math.abs(cardPhoto.height - target) > 1) {
                cardPhoto.layoutParams = cardPhoto.layoutParams.apply { height = target }
            }
        }
    }

    private fun showTips() {
        AlertDialog.Builder(requireContext())
            .setTitle("Doğru sonuç için")
            .setMessage(
                "•  Tek bir yaprağı yakından çekin, yaprak ekranı doldursun.\n\n" +
                    "•  Gün ışığında, gölgesiz ve flaşsız çekin.\n\n" +
                    "•  Lekeli kısım net görünsün, telefonu sabit tutun."
            )
            .setPositiveButton("Anladım", null)
            .show()
    }

    private fun render(s: AnalysisState) {
        if (s.bitmap != null) imgLeaf.setImageBitmap(s.bitmap) else imgLeaf.setImageDrawable(null)
        emptyPhoto.visibility = if (s.bitmap == null) View.VISIBLE else View.GONE
        // Fotoğraf varken alana yanlışlıkla dokunmak fotoğrafı değiştirmesin
        cardPhoto.isClickable = s.bitmap == null && !s.busy
        cardPhoto.isFocusable = cardPhoto.isClickable
        renderButtons(s)
        renderStatus(s)
        renderSteps(s)

        val r = s.result
        if (r == null) {
            // Fotoğraf ekranı
            scrollRoot.visibility = View.VISIBLE
            resultScroll.visibility = View.GONE
            diseaseAnimation.stop()
            tabsResult = null
            fitPhotoCard()
            return
        }
        // Sonuç ekranı: fotoğraf küçük resme iner, ayrıntılar sekmelerde
        scrollRoot.visibility = View.GONE
        resultScroll.visibility = View.VISIBLE
        if (s.bitmap != null) imgResult.setImageBitmap(s.bitmap) else imgResult.setImageDrawable(null)
        txtTemp.text = r.temperature
        txtHumidity.text = r.humidity
        if (!DiseaseNames.isSupported(r.rawDisease)) {
            showUnsupported()
            return
        }
        txtDisease.text = DiseaseNames.display(r.rawDisease)
        btnDiseaseInfo.visibility =
            if (DiseaseInfoRepository.get(r.rawDisease) != null) View.VISIBLE else View.GONE
        cardRecommendation.visibility = View.VISIBLE
        txtRecommendation.text = r.recommendation
        txtLocation.visibility = if (r.locationText != null) View.VISIBLE else View.GONE
        txtLocation.text = "Hava verisinin alındığı konum: ${r.locationText}"
        showProbability(r.rawDisease, r.scoreRaw)
        showAlternatives(r)
        styleRecommendationCard(r.rawDisease, r.recommendation)
        if (tabsResult !== r) {
            tabsResult = r
            resultScroll.scrollTo(0, 0)
            buildTabs(r)
        }
    }

    /**
     * Model, uygulamada desteklenmeyen bir sınıf döndürürse (ör. projeden çıkarılan hastalıklar)
     * çökmeden "belirlenemedi" gösterilir; hastalık adı, öneri ve sekmeler gösterilmez.
     */
    private fun showUnsupported() {
        txtDisease.text = "Sonuç belirlenemedi"
        btnDiseaseInfo.visibility = View.GONE
        txtConfidence.text = "Güvenilir bir sonuç bulunamadı."
        progressProbability.progress = 0
        txtProbabilityRange.text = "Hastalıklı görünen yaprağı yakından ve gün ışığında yeniden çekip tekrar deneyin."
        txtAlternatives.visibility = View.GONE
        cardRecommendation.visibility = View.GONE
        cardTabs.visibility = View.GONE
        diseaseAnimation.stop()
        tabsResult = null
    }

    /** Sonuca göre sekmeleri kurar: yalnızca içeriği olan sekmeler gösterilir. */
    private fun buildTabs(r: AnalysisResult) {
        val advice = DiseaseAdviceRepository.get(r.rawDisease)
        val list = mutableListOf<Pair<String, View>>()
        if (advice != null) {
            txtAdviceAbout.text = advice.about
            txtAdviceSteps.text = advice.steps.joinToString("\n") { "• $it" }
            val hasChemical = advice.chemical != null
            txtAdviceChemicalTitle.visibility = if (hasChemical) View.VISIBLE else View.GONE
            txtAdviceChemical.visibility = if (hasChemical) View.VISIBLE else View.GONE
            txtAdviceChemical.text = advice.chemical ?: ""
            // Sağlıklı sonuçta ilaçlama yok: hatırlatıcı düğmesi yalnızca hastalıkta görünür
            btnSprayReminder.visibility = if (hasChemical) View.VISIBLE else View.GONE
            updateSprayButton(r.rawDisease)
            list += "Ne yapmalı" to panelSteps
            list += "Hastalık bilgisi" to panelAbout
        }
        if (diseaseAnimation.hasAnimation(r.rawDisease)) list += "Nasıl ilerler" to panelAnimation
        panels = list

        listOf(panelSteps, panelAbout, panelAnimation).forEach { it.visibility = View.GONE }
        cardTabs.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        // Tek sekme varsa sekme çubuğuna gerek yok
        tabs.visibility = if (list.size > 1) View.VISIBLE else View.GONE
        buildingTabs = true
        tabs.removeAllTabs()
        list.forEach { (title, _) -> tabs.addTab(tabs.newTab().setText(title), false) }
        buildingTabs = false
        if (list.isEmpty()) return
        val index = vm.resultTab.coerceIn(0, list.size - 1)
        buildingTabs = true
        tabs.getTabAt(index)?.select()
        buildingTabs = false
        showPanel(index)
    }

    private fun updateSprayButton(rawDisease: String) {
        val ctx = context ?: return
        btnSprayReminder.text = if (SprayStore.activeFor(ctx, rawDisease) != null) {
            "İlaçlama takvimini yenile"
        } else {
            "İlaçlama hatırlatıcısı kur"
        }
    }

    /** Teşhis edilen hastalık için ilaçlama takvimi penceresini açar. */
    private fun openSprayPlan() {
        val r = vm.state.value?.result ?: return
        val ctx = requireContext()
        val p = Probability.parse(r.scoreRaw)
        val uncertain = p == null || p.percent < 50
        SprayPlanDialog.show(ctx, r.rawDisease, uncertain) { plan ->
            updateSprayButton(r.rawDisease)
            val first = plan.next?.let { SprayDates.pretty(it.date) } ?: ""
            Toast.makeText(
                ctx,
                "Hatırlatıcı kuruldu. İlk ilaçlama: $first. Takvimi alt menüdeki İlaçlama sekmesinden takip edebilirsiniz.",
                Toast.LENGTH_LONG
            ).show()
            if (Build.VERSION.SDK_INT >= 33 && !SprayNotifier.canNotify(ctx) && !AppSettings.wasNotificationAsked(ctx)) {
                AppSettings.setNotificationAsked(ctx)
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    /** Seçilen sekmenin panelini gösterir; animasyon yalnızca kendi sekmesi açıkken oynar. */
    private fun showPanel(index: Int) {
        val selected = panels.getOrNull(index)?.second
        panels.forEach { (_, panel) -> panel.visibility = if (panel === selected) View.VISIBLE else View.GONE }
        val raw = vm.state.value?.result?.rawDisease
        if (selected === panelAnimation && raw != null) diseaseAnimation.play(raw) else diseaseAnimation.stop()
    }

    private fun styleRecommendationCard(disease: String, action: String) {
        val (bg, fg, title) = when {
            action.contains("ACİL", ignoreCase = true) ->
                Triple("#FFEBEE", "#C62828", "ACİL MÜDAHALE GEREKLİ")
            action.contains("RİSK", ignoreCase = true) || action.contains("UYARI", ignoreCase = true) ->
                Triple("#FFF3E0", "#E65100", "DİKKAT: HASTALIK RİSKİ VAR")
            disease == "Saglikli" ->
                Triple("#E8F5E9", "#2E7D32", "BİTKİNİZ SAĞLIKLI GÖRÜNÜYOR")
            else ->
                Triple("#FFF8E1", "#F57F17", "DURUM DEĞERLENDİRMESİ")
        }
        cardRecommendation.setCardBackgroundColor(Color.parseColor(bg))
        txtRecommendationTitle.setTextColor(Color.parseColor(fg))
        txtRecommendationTitle.text = title
    }

    /** Plantix'teki gibi: ana sonucun altında diğer 2 olası sonuç ve ihtimalleri. */
    private fun showAlternatives(r: AnalysisResult) {
        val others = r.topPredictions.drop(1).filter { DiseaseNames.isSupported(it.first) }
        if (others.isEmpty()) {
            txtAlternatives.visibility = View.GONE
            return
        }
        txtAlternatives.visibility = View.VISIBLE
        txtAlternatives.text = "Diğer olasılıklar:\n" + others.joinToString("\n") { (raw, p) ->
            val percent = Math.round(p * 100)
            "•  ${DiseaseNames.display(raw)}: " + if (percent < 1) "%1'den az" else "%$percent"
        }
    }

    private fun showProbability(rawDisease: String, rawScore: String) {
        val healthy = rawDisease == "Saglikli"
        val label = if (healthy) "Sağlıklı olma ihtimali" else "Hastalık ihtimali"
        val p = Probability.parse(rawScore)
        if (p == null) {
            txtConfidence.text = "$label: belirlenemedi"
            progressProbability.progress = 0
            txtProbabilityRange.text = "Fotoğrafı yeniden çekip tekrar deneyin."
            return
        }
        // Sağlıklıda yüksek ihtimal iyi haber (yeşil), hastalıkta kötü haber (kırmızı)
        val color = when {
            p.percent < 50 -> "#90A4AE"
            healthy -> "#2E7D32"
            p.percent >= 75 -> "#C62828"
            else -> "#EF6C00"
        }
        txtConfidence.text = "$label: ${p.level}"
        progressProbability.progress = p.percent.toInt()
        progressProbability.progressTintList = ColorStateList.valueOf(Color.parseColor(color))
        val note = if (p.percent < 50) {
            "\nSonuç kesin değil. Yaprağı yakından ve gün ışığında yeniden çekin."
        } else ""
        txtProbabilityRange.text = "Sonuç aralığı: %${p.lower} – %${p.upper}$note"
    }
}
