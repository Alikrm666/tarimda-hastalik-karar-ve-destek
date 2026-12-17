package com.example.tarimkds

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

    private lateinit var photoStrip: View
    private lateinit var photoThumbs: LinearLayout
    private var rejectDialog: AlertDialog? = null

    private var tabsResult: AnalysisResult? = null

    private var panels: List<Pair<String, View>> = emptyList()
    private var buildingTabs = false

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) vm.loadImages(uris)
    }

    private val takePhoto = registerForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = vm.pendingCameraUri
        if (success && uri != null) vm.loadImage(uri)
    }

    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { _ -> startAnalysis() }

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
        photoStrip = view.findViewById(R.id.photoStrip)
        photoThumbs = view.findViewById(R.id.photoThumbs)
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
        scrollRoot.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) fitPhotoCard()
        }

        btnCamera.setOnClickListener { launchCamera() }
        btnSelect.setOnClickListener { if (checkRoom()) pickImage.launch("image/*") }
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

    private fun onAnalyzeClicked() {
        val ctx = requireContext()
        if (!LocationHelper.hasPermission(ctx) && !AppSettings.wasLocationAsked(ctx)) {
            AppSettings.setLocationAsked(ctx)
            locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
        } else {
            startAnalysis()
        }
    }

    private fun checkRoom(): Boolean {
        val s = vm.state.value ?: return true
        if (s.canAddMore) return true
        vm.setStatus(
            "En fazla ${AnalysisState.MAX_PHOTOS} fotoğraf eklenebilir. Yeni eklemek için küçük resimlerdeki ✕ ile birini kaldırın.",
            busy = false,
            kind = StatusKind.ERROR
        )
        return false
    }

    private fun launchCamera() {
        if (!checkRoom()) return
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

    private fun renderButtons(s: AnalysisState) {
        val hasPhoto = s.imageBytes != null
        btnCamera.isEnabled = !s.busy
        btnSelect.isEnabled = !s.busy
        btnCamera.text = if (hasPhoto) "Fotoğraf Ekle" else "Fotoğraf Çek"
        btnSelect.text = if (hasPhoto) "Galeriden Ekle" else "Galeriden Seç"
        btnAnalyze.isEnabled = hasPhoto && !s.busy
        btnAnalyze.text = when {
            s.busy && hasPhoto -> "Lütfen bekleyin..."
            !hasPhoto -> "Önce fotoğraf çekin veya seçin"
            s.result != null -> "Tekrar Analiz Et"
            s.photos.size > 1 -> "${s.photos.size} Fotoğrafı Analiz Et"
            else -> "Yaprağı Analiz Et"
        }
    }

    private fun renderThumbs(s: AnalysisState) {
        photoStrip.visibility = if (s.photos.size > 1) View.VISIBLE else View.GONE
        photoThumbs.removeAllViews()
        if (s.photos.size <= 1) return
        val ctx = requireContext()
        val size = Ui.dp(ctx, 68)
        s.photos.forEachIndexed { i, photo ->
            val card = MaterialCardView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(size, size).apply { marginEnd = Ui.dp(ctx, 8) }
                radius = Ui.dp(ctx, 10).toFloat()
                cardElevation = 0f
                strokeWidth = Ui.dp(ctx, if (i == s.selected) 3 else 1)
                strokeColor = Color.parseColor(if (i == s.selected) "#2E7D32" else "#B0BEC5")
                contentDescription = "Fotoğraf ${i + 1}" + if (i == s.selected) ", seçili" else ""
                setOnClickListener { vm.selectPhoto(i) }
            }
            val frame = android.widget.FrameLayout(ctx)
            frame.addView(
                ImageView(ctx).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setImageBitmap(photo.bitmap)
                    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                },
                android.widget.FrameLayout.LayoutParams(size, size)
            )
            val close = Ui.dp(ctx, 24)
            frame.addView(
                TextView(ctx).apply {
                    text = "✕"
                    gravity = android.view.Gravity.CENTER
                    setTextColor(Color.WHITE)
                    textSize = 12f
                    background = android.graphics.drawable.GradientDrawable().apply {
                        shape = android.graphics.drawable.GradientDrawable.OVAL
                        setColor(Color.parseColor("#99000000"))
                    }
                    contentDescription = "Fotoğraf ${i + 1} kaldır"
                    isEnabled = !s.busy
                    setOnClickListener { vm.removePhoto(i) }
                },
                android.widget.FrameLayout.LayoutParams(close, close, android.view.Gravity.TOP or android.view.Gravity.END)
                    .apply { setMargins(0, Ui.dp(ctx, 3), Ui.dp(ctx, 3), 0) }
            )
            card.addView(frame)
            photoThumbs.addView(card)
        }
        photoThumbs.addView(TextView(ctx).apply {
            text = "${s.photos.size}/${AnalysisState.MAX_PHOTOS}"
            setTextColor(Color.parseColor("#546E7A"))
            textSize = 14f
            setPadding(Ui.dp(ctx, 4), 0, Ui.dp(ctx, 4), 0)
        })
    }

    private fun renderRejected(s: AnalysisState) {
        val item = s.rejected.firstOrNull()
        if (item == null || s.busy) {
            rejectDialog?.dismiss()
            rejectDialog = null
            return
        }
        if (rejectDialog?.isShowing == true) return
        val ctx = requireContext()
        val image = ImageView(ctx).apply {
            setImageBitmap(item.photo.bitmap)
            scaleType = ImageView.ScaleType.CENTER_CROP
            adjustViewBounds = true
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(ctx, 160))
        }
        val body = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(Ui.dp(ctx, 24), Ui.dp(ctx, 8), Ui.dp(ctx, 24), 0)
            addView(image)
            addView(TextView(ctx).apply {
                text = item.problems.joinToString("\n") { "•  $it" } +
                    "\n\nYaprağı yakından, gün ışığında ve telefonu sabit tutarak yeniden çekin."
                setTextColor(Color.parseColor("#263238"))
                textSize = 15f
                setPadding(0, Ui.dp(ctx, 12), 0, 0)
            })
        }
        val builder = AlertDialog.Builder(ctx)
            .setTitle(if (item.canOverride) "Fotoğraf uygun değil" else "Domates yaprağı bulunamadı")
            .setView(body)
            .setCancelable(false)
            .setPositiveButton(if (item.canOverride) "Bu fotoğrafı kullanma" else "Tamam") { _, _ ->
                rejectDialog = null
                vm.dropRejected()
            }
        if (item.canOverride) {
            builder.setNegativeButton("Yine de ekle") { _, _ ->
                rejectDialog = null
                vm.acceptRejected()
            }
        }
        rejectDialog = builder.show()
    }

    override fun onDestroyView() {
        rejectDialog?.dismiss()
        rejectDialog = null
        super.onDestroyView()
    }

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
        btnRetry.visibility =
            if (kind == StatusKind.ERROR && s.imageBytes != null) View.VISIBLE else View.GONE
    }

    private data class StatusStyle(val bg: String, val stroke: String, val icon: Int?, val tint: String)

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
        cardPhoto.isClickable = s.bitmap == null && !s.busy
        cardPhoto.isFocusable = cardPhoto.isClickable
        renderButtons(s)
        renderThumbs(s)
        renderStatus(s)
        renderSteps(s)
        renderRejected(s)

        val r = s.result
        if (r == null) {
            scrollRoot.visibility = View.VISIBLE
            resultScroll.visibility = View.GONE
            diseaseAnimation.stop()
            tabsResult = null
            fitPhotoCard()
            return
        }
        scrollRoot.visibility = View.GONE
        resultScroll.visibility = View.VISIBLE
        if (s.bitmap != null) imgResult.setImageBitmap(s.bitmap) else imgResult.setImageDrawable(null)
        txtTemp.text = r.temperature
        txtHumidity.text = r.humidity
        if (!DiseaseNames.isSupported(r.rawDisease)) {
            showUnsupported(r)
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
        r.note?.let { txtProbabilityRange.append("\n$it") }
        showAlternatives(r)
        styleRecommendationCard(r.rawDisease, r.recommendation)
        if (tabsResult !== r) {
            tabsResult = r
            resultScroll.scrollTo(0, 0)
            buildTabs(r)
        }
    }

    private fun showUnsupported(r: AnalysisResult) {
        txtDisease.text = "Sonuç belirlenemedi"
        btnDiseaseInfo.visibility = View.GONE
        txtConfidence.text = "Güvenilir bir sonuç bulunamadı."
        progressProbability.progress = 0
        txtLocation.visibility = View.GONE
        txtProbabilityRange.text = (r.note?.let { "$it\n\n" } ?: "") +
            "Hastalıklı görünen domates yaprağını yakından ve gün ışığında yeniden çekip tekrar deneyin."
        txtAlternatives.visibility = View.GONE
        cardRecommendation.visibility = View.GONE
        cardTabs.visibility = View.GONE
        diseaseAnimation.stop()
        tabsResult = null
    }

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
            btnSprayReminder.visibility = if (hasChemical) View.VISIBLE else View.GONE
            updateSprayButton(r.rawDisease)
            list += "Ne yapmalı" to panelSteps
            list += "Hastalık bilgisi" to panelAbout
        }
        if (diseaseAnimation.hasAnimation(r.rawDisease)) list += "Nasıl ilerler" to panelAnimation
        panels = list

        listOf(panelSteps, panelAbout, panelAnimation).forEach { it.visibility = View.GONE }
        cardTabs.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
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
