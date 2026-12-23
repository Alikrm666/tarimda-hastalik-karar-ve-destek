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
            return "Bitki sağlıklı, her zamanki bakıma devam edin."
        }

        if (disease == "Gec_Yaniklik") {
            if (nemli && gecYaniklikSicakligi) {
                return "ACİL: Sıcaklık ve uzun süren yüksek nem hastalığın hızla yayılmasına uygun. 24 saat içinde " +
                    "bitkinin içine işleyen (sistemik) mantar ilacı uygulayın, yağmurlama sulamayı durdurun, hastalıklı yaprakları " +
                    "imha edin ve çevre bitkileri kontrol edin."
            }
            if (nemli) {
                return "YÜKSEK RİSK: Nem çok yüksek. Bitkinin içine işleyen (sistemik) mantar ilacı uygulayın, sulamayı azaltın ve " +
                    "hastalıklı yaprakları bahçeden uzaklaştırın."
            }
            return "ORTA RİSK: Koruyucu ilaçlama yapın, hastalıklı yaprakları toplayın ve yeni lekeleri " +
                "2-3 gün arayla gözlemleyin."
        }

        if (disease == "Erken_Yaniklik") {
            val islak = (humidity != null && humidity >= NemGecmisi.ISLAK_NEM) || surekliNem(gecmis)
            if (arasinda(temp, 18.0, 29.0) && islak) {
                return "YÜKSEK RİSK: Ilık hava ve uzun süre ıslak kalan yapraklar erken yanıklığın yayılmasına uygun. " +
                    "Koruyucu mantar ilacı uygulayın, alt yaprakları budayın ve yaprakları ıslatmadan dipten sulayın."
            }
            return "ORTA RİSK: Lekeli alt yaprakları temizleyin, toprağı malçla örtün ve dengeli gübreleme " +
                "yapın. Leke artarsa koruyucu mantar ilacı uygulayın."
        }

        if (disease == "Bakteriyel_Leke") {
            if (arasinda(temp, 24.0, 30.0) && nemli) {
                return "YÜKSEK RİSK: Sıcak ve nemli hava bakterinin yayılmasına uygun. Bakırlı " +
                    "ilaç uygulayın, yağmurlama sulamadan kaçının, bitkiler ıslakken çalışmayın ve " +
                    "aletleri dezenfekte edin."
            }
            return "ORTA RİSK: Hastalıklı yaprakları uzaklaştırın, damla sulama kullanın ve bitkiler " +
                "ıslakken dokunmayın. Gerekirse bakırlı ilaç uygulayın."
        }

        if (disease == "Yaprak_Kufu") {
            if (nemli && (temp == null || arasinda(temp, 10.0, 32.0))) {
                return "YÜKSEK RİSK: Nem yüksek, yaprak küfü bu havada hızla yayılır. Serayı ya da bitkilerin " +
                    "bulunduğu yeri hemen havalandırın, bitki sıklığını azaltın ve mantar ilacı uygulayın."
            }
            return "ORTA RİSK: Havalandırmayı artırın, alt yaprakları budayarak hava akışını sağlayın ve " +
                "hastalıklı yaprakları uzaklaştırın."
        }

        if (disease == "Septorya_Yaprak_Lekesi") {
            val uzunIslaklik = gecmis != null && gecmis.islakSaat >= SEPTORYA_ISLAK_SAAT
            if (arasinda(temp, 20.0, 25.0) && (nemYuksek || uzunIslaklik)) {
                return "YÜKSEK RİSK: Ilık ve nemli hava septoryanın yayılmasına uygun. Hastalıklı alt " +
                    "yaprakları hemen toplayın, mantar ilacı uygulayın ve yaprakları ıslatmadan sulayın."
            }
            return "ORTA RİSK: Lekeli alt yaprakları toplayıp imha edin, bitki artıklarını temizleyin ve " +
                "yağmurlama sulamadan kaçının."
        }

        return "$disease bulundu. Ne yapmanız gerektiğini ilçe tarım müdürlüğüne ya da bir ziraat mühendisine danışın."
    }

    fun gecmisMetni(gecmis: NemGecmisi): String {
        val gun = (gecmis.saat / 24.0).roundToInt()
        val ek = if (surekliNem(gecmis)) " Nem uzun süre yüksek kaldığı için öneride bu da hesaba katıldı." else ""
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
            action += " (Hava durumu alınamadı. Öneri yalnızca fotoğrafa göre verildi.)"
        } else if (gecmis != null) {
            action += " " + gecmisMetni(gecmis)
        }
        return action
    }
}
