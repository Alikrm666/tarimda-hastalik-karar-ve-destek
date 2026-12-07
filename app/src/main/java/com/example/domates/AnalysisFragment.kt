package com.example.domates

import android.Manifest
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
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.card.MaterialCardView
import java.io.File

class AnalysisFragment : Fragment(R.layout.fragment_analysis) {

    private lateinit var vm: AnalysisViewModel

    private lateinit var imgLeaf: ImageView
    private lateinit var btnAnalyze: Button
    private lateinit var progressBar: ProgressBar
    private lateinit var txtStatus: TextView
    private lateinit var resultContainer: LinearLayout
    private lateinit var txtDisease: TextView
    private lateinit var btnDiseaseInfo: ImageButton
    private lateinit var txtDiseaseInfoHint: TextView
    private lateinit var txtConfidence: TextView
    private lateinit var progressProbability: ProgressBar
    private lateinit var txtProbabilityRange: TextView
    private lateinit var txtTemp: TextView
    private lateinit var txtHumidity: TextView
    private lateinit var txtLocation: TextView
    private lateinit var cardRecommendation: MaterialCardView
    private lateinit var txtRecommendationTitle: TextView
    private lateinit var txtRecommendation: TextView
    private lateinit var cardAdvice: MaterialCardView
    private lateinit var txtAdviceAbout: TextView
    private lateinit var txtAdviceSteps: TextView
    private lateinit var txtAdviceChemicalTitle: TextView
    private lateinit var txtAdviceChemical: TextView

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

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        vm = ViewModelProvider(this)[AnalysisViewModel::class.java]
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        imgLeaf = view.findViewById(R.id.imgLeaf)
        btnAnalyze = view.findViewById(R.id.btnAnalyze)
        progressBar = view.findViewById(R.id.progressBar)
        txtStatus = view.findViewById(R.id.txtStatus)
        resultContainer = view.findViewById(R.id.resultContainer)
        txtDisease = view.findViewById(R.id.txtDisease)
        btnDiseaseInfo = view.findViewById(R.id.btnDiseaseInfo)
        txtDiseaseInfoHint = view.findViewById(R.id.txtDiseaseInfoHint)
        txtConfidence = view.findViewById(R.id.txtConfidence)
        progressProbability = view.findViewById(R.id.progressProbability)
        txtProbabilityRange = view.findViewById(R.id.txtProbabilityRange)
        txtTemp = view.findViewById(R.id.txtTemp)
        txtHumidity = view.findViewById(R.id.txtHumidity)
        txtLocation = view.findViewById(R.id.txtLocation)
        cardRecommendation = view.findViewById(R.id.cardRecommendation)
        txtRecommendationTitle = view.findViewById(R.id.txtRecommendationTitle)
        txtRecommendation = view.findViewById(R.id.txtRecommendation)
        cardAdvice = view.findViewById(R.id.cardAdvice)
        txtAdviceAbout = view.findViewById(R.id.txtAdviceAbout)
        txtAdviceSteps = view.findViewById(R.id.txtAdviceSteps)
        txtAdviceChemicalTitle = view.findViewById(R.id.txtAdviceChemicalTitle)
        txtAdviceChemical = view.findViewById(R.id.txtAdviceChemical)

        view.findViewById<Button>(R.id.btnCamera).setOnClickListener { launchCamera() }
        view.findViewById<Button>(R.id.btnSelect).setOnClickListener { pickImage.launch("image/*") }

        val openInfo = View.OnClickListener {
            vm.state.value?.result?.rawDisease?.let { DiseaseDialogs.showInfo(requireContext(), it) }
        }
        btnDiseaseInfo.setOnClickListener(openInfo)
        txtDisease.setOnClickListener(openInfo)

        btnAnalyze.setOnClickListener {
            val ctx = requireContext()
            if (!LocationHelper.hasPermission(ctx) && !AppSettings.wasLocationAsked(ctx)) {
                // İzni yalnızca bir kez soruyoruz; reddedilirse konum gönderilmez
                AppSettings.setLocationAsked(ctx)
                locationPermission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
            } else {
                startAnalysis()
            }
        }

        vm.state.observe(viewLifecycleOwner) { render(it) }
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
            vm.setStatus("Cihazda kamera uygulaması bulunamadı.", busy = false)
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

    private fun render(s: AnalysisState) {
        if (s.bitmap != null) imgLeaf.setImageBitmap(s.bitmap) else imgLeaf.setImageDrawable(null)
        btnAnalyze.isEnabled = s.imageBytes != null && !s.busy
        progressBar.visibility = if (s.busy) View.VISIBLE else View.GONE
        txtStatus.visibility = if (s.status != null) View.VISIBLE else View.GONE
        txtStatus.text = s.status ?: ""

        val r = s.result
        if (r == null) {
            resultContainer.visibility = View.GONE
            return
        }
        resultContainer.visibility = View.VISIBLE
        if (!DiseaseNames.isSupported(r.rawDisease)) {
            showUnsupported(r)
            return
        }
        txtDisease.text = DiseaseNames.display(r.rawDisease)
        val hasInfo = DiseaseInfoRepository.get(r.rawDisease) != null
        btnDiseaseInfo.visibility = if (hasInfo) View.VISIBLE else View.GONE
        txtDiseaseInfoHint.visibility = if (hasInfo) View.VISIBLE else View.GONE
        txtTemp.text = r.temperature
        txtHumidity.text = r.humidity
        cardRecommendation.visibility = View.VISIBLE
        txtRecommendation.text = r.recommendation
        txtLocation.visibility = if (r.locationText != null) View.VISIBLE else View.GONE
        txtLocation.text = "Hava verisinin alındığı konum: ${r.locationText}"
        showProbability(r.rawDisease, r.scoreRaw)
        styleRecommendationCard(r.rawDisease, r.recommendation)
        showAdvice(r.rawDisease)
    }

    /**
     * Model, uygulamada desteklenmeyen bir sınıf döndürürse (ör. projeden çıkarılan hastalıklar)
     * çökmeden "belirlenemedi" gösterilir; hastalık adı, öneri ve bilgi kutucuğu gösterilmez.
     */
    private fun showUnsupported(r: AnalysisResult) {
        txtDisease.text = "Sonuç belirlenemedi"
        btnDiseaseInfo.visibility = View.GONE
        txtDiseaseInfoHint.visibility = View.GONE
        txtConfidence.text = "Bu yaprak için güvenilir bir sonuç bulunamadı."
        progressProbability.progress = 0
        txtProbabilityRange.text = "Hastalıklı görünen yaprağı yakından ve gün ışığında yeniden çekip tekrar deneyin."
        txtTemp.text = r.temperature
        txtHumidity.text = r.humidity
        txtLocation.visibility = View.GONE
        cardRecommendation.visibility = View.GONE
        cardAdvice.visibility = View.GONE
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

    private fun showProbability(rawDisease: String, rawScore: String) {
        val healthy = rawDisease == "Saglikli"
        val label = if (healthy) "Sağlıklı olma ihtimali" else "Bu hastalığın olma ihtimali"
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
            "\nSonuç kesin değil. Hastalıklı yaprağı yakından ve gün ışığında yeniden çekin."
        } else ""
        txtProbabilityRange.text = "Sonuç aralığı: %${p.lower} – %${p.upper}$note"
    }

    private fun showAdvice(rawDisease: String) {
        val advice = DiseaseAdviceRepository.get(rawDisease)
        if (advice == null) {
            cardAdvice.visibility = View.GONE
            return
        }
        cardAdvice.visibility = View.VISIBLE
        txtAdviceAbout.text = advice.about
        txtAdviceSteps.text = advice.steps.joinToString("\n") { "• $it" }
        val hasChemical = advice.chemical != null
        txtAdviceChemicalTitle.visibility = if (hasChemical) View.VISIBLE else View.GONE
        txtAdviceChemical.visibility = if (hasChemical) View.VISIBLE else View.GONE
        txtAdviceChemical.text = advice.chemical ?: ""
    }
}
