package com.example.domates

import org.json.JSONObject

/** Sunucudan gelen analiz sonucu. */
data class AnalysisResult(
    val rawDisease: String,
    val scoreRaw: String,
    val temperature: String,
    val humidity: String,
    val recommendation: String,
    val locationText: String?,
    /** Cihazdaki modelin en olası 3 sonucu (sınıf, kalibre olasılık 0-1). Büyükten küçüğe. */
    val topPredictions: List<Pair<String, Double>> = emptyList()
) {
    companion object {
        fun fromJson(json: JSONObject): AnalysisResult {
            val cevre = json.optJSONObject("Cevresel_Veri")
            return AnalysisResult(
                rawDisease = json.optString("AI_Tahmini", "-"),
                scoreRaw = json.optString("Guven_Skoru", "-"),
                temperature = cevre?.optString("Sicaklik", "-") ?: "-",
                humidity = cevre?.optString("Nem", "-") ?: "-",
                recommendation = json.optString("Karar_Destek_Onerisi", "-"),
                locationText = formatLocation(json)
            )
        }

        /** Sunucunun "Konum" alanını (metin ya da nesne olabilir) okunur hale getirir. */
        private fun formatLocation(json: JSONObject): String? {
            if (!json.has("Konum") || json.isNull("Konum")) return null
            val obj = json.optJSONObject("Konum")
            if (obj == null) return json.optString("Konum").takeIf { it.isNotBlank() }
            val parts = mutableListOf<String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.opt(k)?.toString()?.takeIf { it.isNotBlank() && it != "null" } ?: continue
                parts += "$k: $v"
            }
            return parts.joinToString(" · ").takeIf { it.isNotBlank() }
        }
    }
}

/** Güven skorunu tahlil sonucu gibi seviye ve aralığa çevirir. */
data class Probability(val percent: Double, val level: String, val lower: Int, val upper: Int) {
    companion object {
        /** "0.87", "87", "%87", "87.3 %" gibi değerleri okur. */
        fun parse(raw: String): Probability? {
            val cleaned = raw.replace("%", "").replace(",", ".").trim()
            val value = cleaned.toDoubleOrNull() ?: return null
            return fromPercent(if (value <= 1.0) value * 100 else value)
        }

        /** 0-100 arası yüzdeden seviye ve aralık üretir. */
        fun fromPercent(value: Double): Probability {
            val percent = value.coerceIn(0.0, 100.0)
            val level = when {
                percent >= 90 -> "Çok yüksek"
                percent >= 75 -> "Yüksek"
                percent >= 50 -> "Orta"
                else -> "Düşük"
            }
            val lower = (percent.toInt() / 10 * 10).coerceAtMost(90)
            return Probability(percent, level, lower, lower + 10)
        }
    }
}
