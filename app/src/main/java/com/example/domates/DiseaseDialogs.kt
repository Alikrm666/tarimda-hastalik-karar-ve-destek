package com.example.domates

import android.content.Context
import android.text.TextUtils
import androidx.appcompat.app.AlertDialog
import androidx.core.text.HtmlCompat

object DiseaseDialogs {

    private fun esc(t: String) = TextUtils.htmlEncode(t)

    private fun infoHtml(info: DiseaseInfo) = buildString {
        append("<b>Nedeni</b><br>").append(esc(info.cause)).append("<br><br>")
        append("<b>Belirtileri</b><br>")
        info.symptoms.forEach { append("• ").append(esc(it)).append("<br>") }
        append("<br><b>Nasıl yayılır, ne zaman artar?</b><br>").append(esc(info.spread))
        info.note?.let { append("<br><br><b>Önemli</b><br>").append(esc(it)) }
    }

    /** Analiz sonucundaki ⓘ: yalnızca hastalık bilgisi. */
    fun showInfo(context: Context, rawDisease: String) {
        val info = DiseaseInfoRepository.get(rawDisease) ?: return
        AlertDialog.Builder(context)
            .setTitle(info.title)
            .setMessage(HtmlCompat.fromHtml(infoHtml(info), HtmlCompat.FROM_HTML_MODE_LEGACY))
            .setPositiveButton("Tamam", null)
            .show()
    }

    /** Hastalıklar sekmesi: bilgi + ne yapmalı + ilaçla mücadele. */
    fun showFull(context: Context, rawDisease: String) {
        val info = DiseaseInfoRepository.get(rawDisease)
        val advice = DiseaseAdviceRepository.get(rawDisease)
        if (info == null && advice == null) return
        val html = buildString {
            if (info != null) append(infoHtml(info))
            if (advice != null) {
                append("<br><br><b>Ne yapmalısınız?</b><br>")
                advice.steps.forEach { append("• ").append(esc(it)).append("<br>") }
                advice.chemical?.let {
                    append("<br><b>İlaçla mücadele</b><br>").append(esc(it))
                }
            }
            append("<br><br><small>").append(esc(DISCLAIMER)).append("</small>")
        }
        AlertDialog.Builder(context)
            .setTitle(info?.title ?: DiseaseNames.display(rawDisease))
            .setMessage(HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_LEGACY))
            .setPositiveButton("Tamam", null)
            .show()
    }

    const val DISCLAIMER =
        "Bu öneriler genel bilgi amaçlıdır. İlaç kullanmadan önce ilçe tarım müdürlüğüne veya bir ziraat " +
            "mühendisine danışın. Ürünün domateste ruhsatlı olduğunu Tarım ve Orman Bakanlığının Bitki Koruma " +
            "Ürünleri veri tabanından kontrol edin; etiketteki doza ve hasat öncesi bekleme süresine uyun."
}
