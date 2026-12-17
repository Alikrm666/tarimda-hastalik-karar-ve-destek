package com.example.tarimkds

import org.json.JSONObject

data class AnalysisResult(
    val rawDisease: String,
    val scoreRaw: String,
    val temperature: String,
    val humidity: String,
    val recommendation: String,
    val locationText: String?,
    val topPredictions: List<Pair<String, Double>> = emptyList(),
    val photoCount: Int = 1,
    val bestPhotoIndex: Int = 0,
    val note: String? = null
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

data class Probability(val percent: Double, val level: String, val lower: Int, val upper: Int) {
    companion object {
        fun parse(raw: String): Probability? {
            val cleaned = raw.replace("%", "").replace(",", ".").trim()
            val value = cleaned.toDoubleOrNull() ?: return null
            return fromPercent(if (value <= 1.0) value * 100 else value)
        }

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
