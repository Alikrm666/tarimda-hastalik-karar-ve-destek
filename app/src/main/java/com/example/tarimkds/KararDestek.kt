package com.example.tarimkds

import kotlin.math.roundToInt

object KararDestek {
    const val DUSUK_GUVEN_ESIGI = 0.60
    const val YUKSEK_NEM = 85.0
    const val SUREKLI_NEM_SAAT = 18
    const val SEPTORYA_ISLAK_SAAT = 48

    private fun arasinda(deger: Double?, alt: Double, ust: Double): Boolean =
        deger != null && alt <= deger && deger <= ust

    fun surekliNem(gecmis: NemGecmisi?): Boolean = gecmis != null && gecmis.islakSaat >= SUREKLI_NEM_SAAT

    fun oneri(disease: String, temp: Double?, humidity: Double?, gecmis: NemGecmisi? = null): String {
        val nemYuksek = humidity != null && humidity > YUKSEK_NEM
        val nemli = nemYuksek || surekliNem(gecmis)
        val gecYaniklikSicakligi = arasinda(temp, 10.0, 27.0)

        if (disease == "Saglikli") {
            if (nemli && gecYaniklikSicakligi) {
                return "KORUYUCU UYARI: Bitki sağlıklı ancak hava geç yanıklık için uygun (en az 10 °C ve uzun süre " +
                    "%90 üstü nem). Havalandırmayı artırın, yaprakları ıslatmayın ve bitkileri sık kontrol edin."
            }
            if (nemli) {
                return "KORUYUCU UYARI: Bitki sağlıklı ancak nem yüksek, mantar hastalıkları için risk var. " +
                    "Havalandırmayı artırın ve sulamayı sabah saatlerinde yapın."
            }
            return "Bitki sağlıklı, rutin bakıma devam edebilirsiniz."
        }

        if (disease == "Gec_Yaniklik") {
            if (nemli && gecYaniklikSicakligi) {
                return "ACİL: Sıcaklık ve uzun süreli yüksek nem hastalığın hızla yayılmasına uygun! 24 saat içinde " +
                    "sistemik fungisit uygulayın, yağmurlama sulamayı durdurun, hastalıklı yaprakları " +
                    "imha edin ve çevre bitkileri kontrol edin."
            }
            if (nemli) {
                return "YÜKSEK RİSK: Nem çok yüksek. Sistemik fungisit uygulayın, sulamayı azaltın ve " +
                    "hastalıklı yaprakları bahçeden uzaklaştırın."
            }
            return "ORTA RİSK: Koruyucu ilaçlama yapın, hastalıklı yaprakları toplayın ve yeni lekeleri " +
                "2-3 gün arayla gözlemleyin."
        }

        if (disease == "Erken_Yaniklik") {
            val islak = (humidity != null && humidity >= NemGecmisi.ISLAK_NEM) || surekliNem(gecmis)
            if (arasinda(temp, 18.0, 29.0) && islak) {
                return "YÜKSEK RİSK: Ilık hava ve uzun süreli yaprak ıslaklığı erken yanıklığın yayılmasına uygun. " +
                    "Koruyucu fungisit uygulayın, alt yaprakları budayın ve yaprakları ıslatmadan dipten sulayın."
            }
            return "ORTA RİSK: Lekeli alt yaprakları temizleyin, toprağı malçla örtün ve dengeli gübreleme " +
                "yapın. Leke artarsa koruyucu fungisit uygulayın."
        }

        if (disease == "Bakteriyel_Leke") {
            if (arasinda(temp, 24.0, 30.0) && nemli) {
                return "YÜKSEK RİSK: Sıcak ve nemli hava bakterinin yayılmasına uygun. Bakır içerikli " +
                    "preparat uygulayın, yağmurlama sulamadan kaçının, bitkiler ıslakken çalışmayın ve " +
                    "aletleri dezenfekte edin."
            }
            return "ORTA RİSK: Hastalıklı yaprakları uzaklaştırın, damla sulama kullanın ve bitkiler " +
                "ıslakken dokunmayın. Gerekirse bakır içerikli preparat uygulayın."
        }

        if (disease == "Yaprak_Kufu") {
            if (nemli && (temp == null || arasinda(temp, 10.0, 32.0))) {
                return "YÜKSEK RİSK: Nem %85'in üzerinde, yaprak küfü bu koşulda hızla yayılır. Sera/ortam " +
                    "havalandırmasını hemen artırın, bitki sıklığını azaltın ve fungisit uygulayın."
            }
            return "ORTA RİSK: Havalandırmayı artırın, alt yaprakları budayarak hava akışını sağlayın ve " +
                "hastalıklı yaprakları uzaklaştırın."
        }

        if (disease == "Septorya_Yaprak_Lekesi") {
            val uzunIslaklik = gecmis != null && gecmis.islakSaat >= SEPTORYA_ISLAK_SAAT
            if (arasinda(temp, 20.0, 25.0) && (nemYuksek || uzunIslaklik)) {
                return "YÜKSEK RİSK: Ilık ve nemli hava septoryanın yayılmasına uygun. Hastalıklı alt " +
                    "yaprakları hemen toplayın, fungisit uygulayın ve yaprakları ıslatmadan sulayın."
            }
            return "ORTA RİSK: Lekeli alt yaprakları toplayıp imha edin, bitki artıklarını temizleyin ve " +
                "yağmurlama sulamadan kaçının."
        }

        return "$disease tespit edildi. İlgili hastalık için yerel tarım protokolüne göre müdahale edin."
    }

    fun gecmisMetni(gecmis: NemGecmisi): String {
        val gun = (gecmis.saat / 24.0).roundToInt()
        val ek = if (surekliNem(gecmis)) " Nem uzun süre yüksek kaldığı için risk buna göre değerlendirildi." else ""
        return "Son $gun gün: ortalama nem %${gecmis.ortalama.roundToInt()}, nemin %90'ı aştığı süre " +
            "${gecmis.islakSaat} saat.$ek"
    }

    fun sonMetin(
        disease: String,
        confidence: Double,
        temp: Double?,
        humidity: Double?,
        gecmis: NemGecmisi? = null
    ): String {
        var action = oneri(disease, temp, humidity, gecmis)
        if (confidence < DUSUK_GUVEN_ESIGI) {
            action = "DİKKAT: Model bu tahminden emin değil. Yaprağı daha net, yakından ve iyi ışıkta " +
                "tekrar çekin. " + action
        }
        if (temp == null) {
            action += " (Hava durumu verisine ulaşılamadı; öneri yalnızca görüntüye dayanıyor.)"
        } else if (gecmis != null) {
            action += " " + gecmisMetni(gecmis)
        }
        return action
    }
}
