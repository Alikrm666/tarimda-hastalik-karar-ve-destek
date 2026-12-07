package com.example.domates

/** Analiz sonucundaki ⓘ simgesine dokununca gösterilen hastalık bilgileri. */
data class DiseaseInfo(
    val title: String,
    val cause: String,
    val symptoms: List<String>,
    val spread: String,
    val note: String? = null
)

object DiseaseInfoRepository {

    private val info = mapOf(
        "Saglikli" to DiseaseInfo(
            title = "Sağlıklı Yaprak",
            cause = "Yaprakta hastalık belirtisi bulunmadı.",
            symptoms = listOf(
                "Renk düzgün ve canlı yeşildir.",
                "Leke, sararma veya küf yoktur."
            ),
            spread = "Hastalıklar çoğunlukla alt yapraklardan başlar. Belirti fark ederseniz yeniden fotoğraf çekip kontrol edin."
        ),
        "Bakteriyel_Leke" to DiseaseInfo(
            title = "Bakteriyel Leke",
            cause = "Xanthomonas cinsi bakteriler.",
            symptoms = listOf(
                "Yapraklarda 1-3 mm boyutunda, koyu kahverengi-siyah, yağlı görünümlü lekeler",
                "Lekelerin çevresinde sarı hale",
                "Lekeler birleşince yaprak yanmış gibi kurur",
                "Meyvede kabarık, kabuklu küçük lekeler"
            ),
            spread = "Ilık (yaklaşık 24-30°C) ve yağışlı havada artar. Yağmur, yağmurlama sulama ve rüzgârla sıçrayan suyla, " +
                "ayrıca bulaşık tohum ve fide ile yayılır."
        ),
        "Erken_Yaniklik" to DiseaseInfo(
            title = "Erken Yanıklık",
            cause = "Alternaria solani adlı mantar.",
            symptoms = listOf(
                "Önce yaşlı alt yapraklarda başlar",
                "Kahverengi lekelerin içinde iç içe halkalar (hedef tahtası görünümü)",
                "Lekelerin çevresinde sararma, ardından yaprak dökülmesi",
                "Gövdede ve meyvenin sap tarafında koyu çökük lekeler"
            ),
            spread = "Sıcak (yaklaşık 24-29°C) ve nemli, çiyli havada hızlanır. Mantar toprakta ve bitki artıklarında kışı geçirir; " +
                "yağmur sıçraması ve rüzgârla yayılır. Zayıf ve yaşlı bitkilerde daha şiddetlidir."
        ),
        "Gec_Yaniklik" to DiseaseInfo(
            title = "Geç Yanıklık (Mildiyö)",
            cause = "Phytophthora infestans adlı mantar benzeri bir organizma (oomiset).",
            symptoms = listOf(
                "Yapraklarda su emmiş gibi, düzensiz şekilli, hızla büyüyen koyu lekeler",
                "Nemli havada yaprak altında beyaz küf tabakası",
                "Gövdede kahverengi-siyah lekeler",
                "Meyvede sert, yağlı görünümlü kahverengi çürüklük"
            ),
            spread = "Serin (yaklaşık 10-25°C) ve çok nemli havada, yapraklar uzun süre ıslak kaldığında patlama yapar. " +
                "Sporları rüzgârla kilometrelerce taşınır; patatesten domatese de geçer.",
            note = "Birkaç gün içinde tüm tarlayı kurutabilir. 1840'lardaki İrlanda patates kıtlığına bu hastalık yol açmıştır."
        ),
        "Yaprak_Kufu" to DiseaseInfo(
            title = "Yaprak Küfü",
            cause = "Passalora fulva (eski adı Fulvia fulva) adlı mantar.",
            symptoms = listOf(
                "Yaprağın üst yüzünde soluk yeşil-sarı lekeler",
                "Aynı yerin alt yüzünde zeytin yeşili-kahverengi, kadife gibi küf",
                "Yapraklar kıvrılıp kurur ve dökülür"
            ),
            spread = "Özellikle seralarda, nem %85'in üzerine çıktığında ve sıcaklık 20-25°C civarında olduğunda yayılır. " +
                "Sporlar hava akımı, el, alet ve giysiyle taşınır."
        ),
        "Septorya_Yaprak_Lekesi" to DiseaseInfo(
            title = "Septorya Yaprak Lekesi",
            cause = "Septoria lycopersici adlı mantar.",
            symptoms = listOf(
                "2-3 mm boyutunda çok sayıda yuvarlak leke",
                "Lekelerin ortası gri-beyaz, kenarı koyu kahverengi",
                "Lekelerin ortasında iğne ucu gibi siyah noktalar",
                "Alt yapraklardan başlayıp yukarı çıkar, yapraklar sararıp dökülür"
            ),
            spread = "Ilık (yaklaşık 20-25°C) ve nemli havada artar. Yağmur sıçraması, sulama suyu ve aletlerle yayılır; " +
                "bitki artıklarında ve patlıcangil yabani otlarda yaşar."
        )
    )

    fun get(rawName: String): DiseaseInfo? = info[rawName]
}

/** Sunucudaki sınıf adlarını ekranda gösterilecek adlara çevirir. */
object DiseaseNames {
    /** Hastalıklar sekmesindeki sıra (sağlıklı hariç). */
    val diseases = listOf(
        "Gec_Yaniklik",
        "Erken_Yaniklik",
        "Bakteriyel_Leke",
        "Septorya_Yaprak_Lekesi",
        "Yaprak_Kufu"
    )

    /** Uygulamanın tanıdığı sonuçlar. Model başka bir sınıf döndürürse "belirlenemedi" gösterilir. */
    fun isSupported(raw: String): Boolean = raw == "Saglikli" || raw in diseases

    fun display(raw: String): String = when (raw) {
        "Saglikli" -> "Sağlıklı Yaprak"
        "Bakteriyel_Leke" -> "Bakteriyel Leke"
        "Erken_Yaniklik" -> "Erken Yanıklık"
        "Gec_Yaniklik" -> "Geç Yanıklık"
        "Yaprak_Kufu" -> "Yaprak Küfü"
        "Septorya_Yaprak_Lekesi" -> "Septorya Yaprak Lekesi"
        else -> "Sonuç belirlenemedi"
    }
}
