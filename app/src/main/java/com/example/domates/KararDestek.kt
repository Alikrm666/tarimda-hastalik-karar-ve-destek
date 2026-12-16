package com.example.domates

/**
 * Sunucudaki main.py `karar_destek` ve `analyze_leaf` metin kurallarının birebir Kotlin karşılığı.
 * Teşhis artık telefonda yapıldığı için öneri de telefonda üretilir. Kurallar değişirse
 * sunucudaki main.py ile birlikte güncelleyin.
 */
object KararDestek {

    /** Güven skoru bunun altındaysa kullanıcı uyarılır (main.py DUSUK_GUVEN_ESIGI). */
    const val DUSUK_GUVEN_ESIGI = 0.60

    private fun arasinda(deger: Double?, alt: Double, ust: Double): Boolean =
        deger != null && alt <= deger && deger <= ust

    /** Hastalık + hava koşullarına göre kural tabanlı öneri (main.py karar_destek). */
    fun oneri(disease: String, temp: Double?, humidity: Double?): String {
        val nemYuksek = humidity != null && humidity > 85

        if (disease == "Saglikli") {
            if (nemYuksek && arasinda(temp, 10.0, 24.0)) {
                return "KORUYUCU UYARI: Bitki sağlıklı ancak serin ve çok nemli hava geç yanıklık için " +
                    "uygun. Havalandırmayı artırın, yaprakları ıslatmayın ve bitkileri sık kontrol edin."
            }
            if (nemYuksek) {
                return "KORUYUCU UYARI: Bitki sağlıklı ancak nem yüksek, mantar hastalıkları için risk var. " +
                    "Havalandırmayı artırın ve sulamayı sabah saatlerinde yapın."
            }
            return "Bitki sağlıklı, rutin bakıma devam edebilirsiniz."
        }

        if (disease == "Gec_Yaniklik") {
            if (nemYuksek && arasinda(temp, 10.0, 24.0)) {
                return "ACİL: Serin ve çok nemli hava hastalığın hızla yayılmasına uygun! 24 saat içinde " +
                    "sistemik fungisit uygulayın, yağmurlama sulamayı durdurun, hastalıklı yaprakları " +
                    "imha edin ve çevre bitkileri kontrol edin."
            }
            if (nemYuksek) {
                return "YÜKSEK RİSK: Nem çok yüksek. Sistemik fungisit uygulayın, sulamayı azaltın ve " +
                    "hastalıklı yaprakları bahçeden uzaklaştırın."
            }
            return "ORTA RİSK: Koruyucu ilaçlama yapın, hastalıklı yaprakları toplayın ve yeni lekeleri " +
                "2-3 gün arayla gözlemleyin."
        }

        if (disease == "Erken_Yaniklik") {
            if (arasinda(temp, 24.0, 29.0) && humidity != null && humidity > 80) {
                return "YÜKSEK RİSK: Sıcak ve nemli hava erken yanıklığın yayılmasına uygun. Koruyucu " +
                    "fungisit uygulayın, alt yaprakları budayın ve yaprakları ıslatmadan dipten sulayın."
            }
            return "ORTA RİSK: Lekeli alt yaprakları temizleyin, toprağı malçla örtün ve dengeli gübreleme " +
                "yapın. Leke artarsa koruyucu fungisit uygulayın."
        }

        if (disease == "Bakteriyel_Leke") {
            if (arasinda(temp, 24.0, 30.0) && nemYuksek) {
                return "YÜKSEK RİSK: Sıcak ve nemli hava bakterinin yayılmasına uygun. Bakır içerikli " +
                    "preparat uygulayın, yağmurlama sulamadan kaçının, bitkiler ıslakken çalışmayın ve " +
                    "aletleri dezenfekte edin."
            }
            return "ORTA RİSK: Hastalıklı yaprakları uzaklaştırın, damla sulama kullanın ve bitkiler " +
                "ıslakken dokunmayın. Gerekirse bakır içerikli preparat uygulayın."
        }

        if (disease == "Yaprak_Kufu") {
            if (nemYuksek) {
                return "YÜKSEK RİSK: Nem %85'in üzerinde, yaprak küfü bu koşulda hızla yayılır. Sera/ortam " +
                    "havalandırmasını hemen artırın, bitki sıklığını azaltın ve fungisit uygulayın."
            }
            return "ORTA RİSK: Havalandırmayı artırın, alt yaprakları budayarak hava akışını sağlayın ve " +
                "hastalıklı yaprakları uzaklaştırın."
        }

        if (disease == "Septorya_Yaprak_Lekesi") {
            if (arasinda(temp, 20.0, 25.0) && nemYuksek) {
                return "YÜKSEK RİSK: Ilık ve nemli hava septoryanın yayılmasına uygun. Hastalıklı alt " +
                    "yaprakları hemen toplayın, fungisit uygulayın ve yaprakları ıslatmadan sulayın."
            }
            return "ORTA RİSK: Lekeli alt yaprakları toplayıp imha edin, bitki artıklarını temizleyin ve " +
                "yağmurlama sulamadan kaçının."
        }

        return "$disease tespit edildi. İlgili hastalık için yerel tarım protokolüne göre müdahale edin."
    }

    /** main.py analyze_leaf: düşük güven uyarısı ve hava verisi yok notu eklenmiş son metin. */
    fun sonMetin(disease: String, confidence: Double, temp: Double?, humidity: Double?): String {
        var action = oneri(disease, temp, humidity)
        if (confidence < DUSUK_GUVEN_ESIGI) {
            action = "DİKKAT: Model bu tahminden emin değil. Yaprağı daha net, yakından ve iyi ışıkta " +
                "tekrar çekin. " + action
        }
        if (temp == null) {
            action += " (Hava durumu verisine ulaşılamadı; öneri yalnızca görüntüye dayanıyor.)"
        }
        return action
    }
}
