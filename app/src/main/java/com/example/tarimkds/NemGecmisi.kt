package com.example.tarimkds

import org.json.JSONObject

data class NemGecmisi(val saat: Int, val ortalama: Double, val islakSaat: Int) {
    companion object {
        const val ISLAK_NEM = 90.0
        const val PENCERE_SAAT = 72

        fun from(hourly: JSONObject?, simdi: String?): NemGecmisi? {
            val times = hourly?.optJSONArray("time") ?: return null
            val values = hourly.optJSONArray("relative_humidity_2m") ?: return null
            val list = mutableListOf<Double>()
            for (i in 0 until minOf(times.length(), values.length())) {
                if (values.isNull(i)) continue
                if (!simdi.isNullOrBlank() && times.getString(i) > simdi) continue
                list += values.getDouble(i)
            }
            return of(list.takeLast(PENCERE_SAAT))
        }

        fun of(saatlikNem: List<Double>): NemGecmisi? {
            if (saatlikNem.size < 24) return null
            return NemGecmisi(saatlikNem.size, saatlikNem.average(), saatlikNem.count { it >= ISLAK_NEM })
        }
    }
}
