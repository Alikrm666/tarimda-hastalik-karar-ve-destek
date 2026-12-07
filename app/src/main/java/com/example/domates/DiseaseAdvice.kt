package com.example.domates

/**
 * Her sınıf için çiftçinin anlayacağı dilde kısa açıklama ve öneriler.
 * Kimyasal mücadelede yalnızca etken madde adı verilir; ürün seçimi için
 * Bakanlığın ruhsatlı ürün listesine yönlendirilir.
 */
data class DiseaseAdvice(
    val about: String,
    val steps: List<String>,
    val chemical: String?
)

object DiseaseAdviceRepository {

    private val advice = mapOf(
        "Saglikli" to DiseaseAdvice(
            about = "Yaprakta hastalık belirtisi görülmedi.",
            steps = listOf(
                "Haftada bir yaprakların alt ve üst yüzünü kontrol etmeye devam edin.",
                "Mümkünse damla sulama kullanın, yaprakları ıslatmayın.",
                "Gübrelemeyi dengeli yapın; fazla azot bitkiyi hastalığa açık hale getirir.",
                "Seradaysanız havalandırmayı düzenli yapın."
            ),
            chemical = null
        ),
        "Bakteriyel_Leke" to DiseaseAdvice(
            about = "Bakterinin yaptığı bir hastalıktır. Yapraklarda küçük, koyu, yağlı görünümlü lekeler yapar; " +
                "yağmur ve yağmurlama sulamayla sıçrayan suyla yayılır.",
            steps = listOf(
                "Lekeli yaprakları toplayıp tarladan uzakta imha edin, kompost yapmayın.",
                "Yağmurlama yerine damla sulamaya geçin.",
                "Yapraklar ıslakken bitkilerle uğraşmayın; budama makası ve aletleri dezenfekte edin.",
                "Gelecek sezon sertifikalı tohum/fide kullanın, aynı yere 2-3 yıl domates dikmeyin."
            ),
            chemical = "Bakırlı ilaçlar (bakır hidroksit, bakır oksiklorür) koruyucu olarak kullanılır. " +
                "Hastalığı tedavi etmez, yayılmasını yavaşlatır; bu yüzden erken uygulama önemlidir."
        ),
        "Erken_Yaniklik" to DiseaseAdvice(
            about = "Mantar hastalığıdır. Önce alt yapraklarda iç içe halkalı, kahverengi lekeler görülür; " +
                "sıcak ve nemli havada hızla yukarı doğru ilerler.",
            steps = listOf(
                "Lekeli alt yaprakları koparıp imha edin.",
                "Toprağın yaprağa sıçramasını azaltmak için toprak yüzeyini malçla örtün.",
                "Bitkileri sık dikmeyin, hava alsınlar.",
                "Hasattan sonra bitki artıklarını tarladan temizleyin, ekim nöbeti uygulayın."
            ),
            chemical = "Etken madde örnekleri: mankozeb, klorotalonil, azoksistrobin, difenokonazol. " +
                "Aynı etken maddeyi art arda kullanmayın."
        ),
        "Gec_Yaniklik" to DiseaseAdvice(
            about = "Çok hızlı yayılan, birkaç gün içinde tarlayı kurutabilen bir hastalıktır. " +
                "Yapraklarda su emmiş gibi koyu lekeler, nemli havada yaprak altında beyaz küf görülür. " +
                "Serin ve nemli havada en tehlikelidir.",
            steps = listOf(
                "Vakit kaybetmeyin: hastalıklı bitkileri söküp torbalayarak imha edin.",
                "Çevredeki domates ve patates bitkilerini de kontrol edin.",
                "Yaprakları ıslatan sulamayı durdurun; seradaysanız hemen havalandırın.",
                "Komşu üreticileri uyarın; hastalık rüzgârla uzağa taşınabilir."
            ),
            chemical = "Etken madde örnekleri: koruyucu olarak mankozeb veya bakırlı ilaçlar; " +
                "sistemik olarak simoksanil, dimetomorf, mandipropamid, metalaksil-M içerenler. " +
                "Hastalık görüldüğünde zaman kaybetmeden uygulayın."
        ),
        "Yaprak_Kufu" to DiseaseAdvice(
            about = "Özellikle seralarda görülen mantar hastalığıdır. Yaprağın üstünde soluk sarı lekeler, " +
                "altında zeytin yeşili-kahverengi kadifemsi küf olur. Yüksek nem en büyük sebeptir.",
            steps = listOf(
                "Serayı sık havalandırın, nemi düşürmeye çalışın.",
                "Alt yaprakları alın ve bitki sıklığını azaltın ki hava dolaşsın.",
                "Akşam saatlerinde sulama yapmayın.",
                "Yeni dikimde bu hastalığa dayanıklı çeşit tercih edin."
            ),
            chemical = "Etken madde örnekleri: klorotalonil, difenokonazol, bakırlı ilaçlar."
        ),
        "Septorya_Yaprak_Lekesi" to DiseaseAdvice(
            about = "Mantar hastalığıdır. Alt yapraklarda ortası açık renkli, kenarı koyu, çok sayıda küçük yuvarlak leke yapar. " +
                "Yapraklar sararıp dökülür.",
            steps = listOf(
                "Lekeli alt yaprakları toplayıp imha edin.",
                "Tarladaki yabani otları (özellikle köpek üzümü gibi patlıcangiller) temizleyin.",
                "Damla sulama kullanın, yaprakları ıslatmayın.",
                "Aynı yere en az 2 yıl domates dikmeyin."
            ),
            chemical = "Etken madde örnekleri: klorotalonil, mankozeb, bakırlı ilaçlar, azoksistrobin."
        )
    )

    fun get(rawName: String): DiseaseAdvice? = advice[rawName]
}
