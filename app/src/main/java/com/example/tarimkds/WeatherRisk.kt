package com.example.tarimkds

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

data class DayForecast(
    val date: String,
    val weatherCode: Int?,
    val tMax: Double?,
    val tMin: Double?,
    val tMean: Double?,
    val rainMm: Double?,
    val rainProbability: Int?,
    val humidityMean: Double?,
    val wetHours: Int,
    val isPast: Boolean = false
)

data class DiseaseRisk(val rawDisease: String, val level: Int, val reason: String)

object WeatherService {
    const val PAST_DAYS = 3

    fun fetch(lat: Double, lon: Double): List<DayForecast> {
        val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
            .addQueryParameter("latitude", String.format(Locale.US, "%.4f", lat))
            .addQueryParameter("longitude", String.format(Locale.US, "%.4f", lon))
            .addQueryParameter(
                "daily",
                "weather_code,temperature_2m_max,temperature_2m_min,temperature_2m_mean," +
                    "precipitation_sum,precipitation_probability_max"
            )
            .addQueryParameter("hourly", "relative_humidity_2m")
            .addQueryParameter("past_days", PAST_DAYS.toString())
            .addQueryParameter("forecast_days", "7")
            .addQueryParameter("timezone", "auto")
            .build()
        val body = AnalysisApi.client.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw IOException("Hava durumu alınamadı (kod ${it.code})")
            it.body?.string() ?: throw IOException("Hava durumu boş geldi")
        }
        return parse(JSONObject(body), PAST_DAYS)
    }

    fun parse(json: JSONObject, pastDays: Int = 0): List<DayForecast> {
        val daily = json.getJSONObject("daily")
        val days = daily.getJSONArray("time")

        val humidityByDay = mutableMapOf<String, MutableList<Double>>()
        json.optJSONObject("hourly")?.let { hourly ->
            val times = hourly.optJSONArray("time")
            val values = hourly.optJSONArray("relative_humidity_2m")
            if (times != null && values != null) {
                for (i in 0 until minOf(times.length(), values.length())) {
                    if (values.isNull(i)) continue
                    val day = times.getString(i).take(10)
                    humidityByDay.getOrPut(day) { mutableListOf() }.add(values.getDouble(i))
                }
            }
        }

        fun num(key: String, i: Int): Double? {
            val arr = daily.optJSONArray(key) ?: return null
            return if (i >= arr.length() || arr.isNull(i)) null else arr.getDouble(i)
        }

        return (0 until days.length()).map { i ->
            val date = days.getString(i)
            val hum = humidityByDay[date].orEmpty()
            val tMax = num("temperature_2m_max", i)
            val tMin = num("temperature_2m_min", i)
            DayForecast(
                date = date,
                weatherCode = num("weather_code", i)?.toInt(),
                tMax = tMax,
                tMin = tMin,
                tMean = num("temperature_2m_mean", i)
                    ?: if (tMax != null && tMin != null) (tMax + tMin) / 2 else null,
                rainMm = num("precipitation_sum", i),
                rainProbability = num("precipitation_probability_max", i)?.toInt(),
                humidityMean = if (hum.isEmpty()) null else hum.average(),
                wetHours = hum.count { it >= NemGecmisi.ISLAK_NEM },
                isPast = i < pastDays
            )
        }
    }

    fun describe(code: Int?): String = when (code) {
        null -> "-"
        0 -> "Açık"
        1, 2 -> "Az bulutlu"
        3 -> "Kapalı"
        45, 48 -> "Sisli"
        in 51..57 -> "Çisenti"
        in 61..67 -> "Yağmurlu"
        in 71..77 -> "Karlı"
        in 80..82 -> "Sağanak"
        in 85..86 -> "Kar sağanağı"
        in 95..99 -> "Gök gürültülü fırtına"
        else -> "-"
    }
}

object WeatherRisk {
    private fun Double?.inRange(lo: Double, hi: Double) = this != null && this >= lo && this <= hi

    fun huttonDay(d: DayForecast): Boolean = d.tMin != null && d.tMin >= 10.0 && d.wetHours >= 6

    fun dsv(d: DayForecast): Int {
        val t = d.tMean ?: return 0
        val w = d.wetHours
        return when {
            t >= 13.0 && t < 18.0 -> when {
                w >= 21 -> 3
                w >= 16 -> 2
                w >= 7 -> 1
                else -> 0
            }
            (t >= 18.0 && t < 21.0) || (t >= 26.0 && t < 30.0) -> when {
                w >= 23 -> 4
                w >= 16 -> 3
                w >= 9 -> 2
                w >= 4 -> 1
                else -> 0
            }
            t >= 21.0 && t < 26.0 -> when {
                w >= 21 -> 4
                w >= 13 -> 3
                w >= 6 -> 2
                w >= 3 -> 1
                else -> 0
            }
            else -> 0
        }
    }

    fun risksFor(d: DayForecast, previous: List<DayForecast> = emptyList()): List<DiseaseRisk> {
        val risks = mutableListOf<DiseaseRisk>()
        val rain = d.rainMm ?: 0.0
        val rh = d.humidityMean
        val t = d.tMean
        val window = previous.takeLast(WeatherService.PAST_DAYS) + d
        val dsvToday = dsv(d)
        val dsvSum = window.sumOf { dsv(it) }
        val wetSum = window.sumOf { it.wetHours }

        if (huttonDay(d)) {
            if (previous.lastOrNull()?.let { huttonDay(it) } == true) {
                risks += DiseaseRisk("Gec_Yaniklik", 2, "Üst üste 2 gün en düşük sıcaklık en az 10 °C ve günde en az 6 saat %90 üstü nem")
            } else {
                risks += DiseaseRisk("Gec_Yaniklik", 1, "En düşük sıcaklık en az 10 °C ve en az 6 saat %90 üstü nem")
            }
        }
        if (dsvToday >= 1 && dsvSum >= 10) {
            risks += DiseaseRisk("Erken_Yaniklik", 2, "Son günlerde uzun yaprak ıslaklığı birikti (DSV $dsvSum)")
        } else if (dsvToday >= 1 && dsvSum >= 5) {
            risks += DiseaseRisk("Erken_Yaniklik", 1, "Ilık hava ve yaprak ıslaklığı (DSV $dsvSum)")
        }
        if (t.inRange(24.0, 30.0)) {
            if (rain >= 1.0 && d.wetHours >= 6) {
                risks += DiseaseRisk("Bakteriyel_Leke", 2, "Sıcak hava, yağış (su sıçraması) ve yüksek nem")
            } else if (rain >= 1.0 || d.wetHours >= 6) {
                risks += DiseaseRisk("Bakteriyel_Leke", 1, "Sıcak ve yağışlı ya da nemli hava")
            }
        }
        if (t.inRange(20.0, 25.0) && wetSum >= KararDestek.SEPTORYA_ISLAK_SAAT) {
            risks += DiseaseRisk("Septorya_Yaprak_Lekesi", 2, "Ilık hava ve son günlerde $wetSum saat %90 üstü nem")
        } else if (t != null && t >= 15.0 && dsvToday >= 1 && dsvSum >= 5) {
            risks += DiseaseRisk("Septorya_Yaprak_Lekesi", 1, "Ilık hava ve yaprak ıslaklığı")
        }
        if (rh != null && t.inRange(10.0, 32.0) && rh > KararDestek.YUKSEK_NEM) {
            val lastTwo = previous.takeLast(2)
            if (lastTwo.size == 2 && lastTwo.all { (it.humidityMean ?: 0.0) > KararDestek.YUKSEK_NEM }) {
                risks += DiseaseRisk("Yaprak_Kufu", 2, "Üç gündür ortalama nem %85'in üzerinde")
            } else {
                risks += DiseaseRisk("Yaprak_Kufu", 1, "Nem %85'in üzerinde")
            }
        }
        return risks.sortedByDescending { it.level }
    }
}
