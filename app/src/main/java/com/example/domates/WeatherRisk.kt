package com.example.domates

import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.util.Locale

/** Bir günün hava tahmini. */
data class DayForecast(
    val date: String,          // 2026-12-08
    val weatherCode: Int?,
    val tMax: Double?,
    val tMin: Double?,
    val tMean: Double?,
    val rainMm: Double?,
    val rainProbability: Int?,
    val humidityMean: Double?,
    val wetHours: Int          // nemin %90 ve üzeri olduğu saat sayısı (yaprak ıslaklığı için yaklaşık ölçü)
)

/** level: 1 = orta, 2 = yüksek */
data class DiseaseRisk(val rawDisease: String, val level: Int, val reason: String)

object WeatherService {

    /** Open-Meteo'dan 7 günlük tahmin alır. Engelleyici çağrı: arka planda çalıştırın. */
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
            .addQueryParameter("forecast_days", "7")
            .addQueryParameter("timezone", "auto")
            .build()
        val body = AnalysisApi.client.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw IOException("Hava durumu alınamadı (kod ${it.code})")
            it.body?.string() ?: throw IOException("Hava durumu boş geldi")
        }
        return parse(JSONObject(body))
    }

    fun parse(json: JSONObject): List<DayForecast> {
        val daily = json.getJSONObject("daily")
        val days = daily.getJSONArray("time")

        // Saatlik nemi günlere böl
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
                wetHours = hum.count { it >= 90.0 }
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

/**
 * Hava koşullarına göre basit hastalık riski kuralları.
 * Eşikler, uygulamadaki hastalık bilgi metinlerindeki koşullarla uyumludur.
 * Bunlar tahmini uyarılardır; sera içi koşullar dışarıdan farklı olabilir.
 */
object WeatherRisk {

    private fun Double?.inRange(lo: Double, hi: Double) = this != null && this >= lo && this <= hi

    fun risksFor(d: DayForecast): List<DiseaseRisk> {
        val risks = mutableListOf<DiseaseRisk>()
        val rain = d.rainMm ?: 0.0
        val rh = d.humidityMean
        val t = d.tMean

        // Geç yanıklık: serin ve çok nemli/ıslak
        if (t.inRange(10.0, 25.0)) {
            if (d.wetHours >= 10 || (rain >= 2.0 && rh != null && rh >= 80)) {
                risks += DiseaseRisk("Gec_Yaniklik", 2, "Serin ve çok nemli hava, yapraklar uzun süre ıslak kalabilir")
            } else if (rh != null && rh >= 80) {
                risks += DiseaseRisk("Gec_Yaniklik", 1, "Serin ve nemli hava")
            }
        }
        // Erken yanıklık: sıcak ve nemli / yağışlı
        if (t.inRange(20.0, 30.0)) {
            if (d.wetHours >= 6 || rain >= 2.0) {
                risks += DiseaseRisk("Erken_Yaniklik", 2, "Ilık-sıcak hava ve yağış/çiy")
            } else if (rh != null && rh >= 70) {
                risks += DiseaseRisk("Erken_Yaniklik", 1, "Ilık ve nemli hava")
            }
        }
        // Bakteriyel leke: ılık ve yağışlı
        if (t.inRange(22.0, 32.0)) {
            if (t.inRange(24.0, 30.0) && rain >= 5.0) {
                risks += DiseaseRisk("Bakteriyel_Leke", 2, "Ilık hava ve kuvvetli yağış (su sıçraması)")
            } else if (rain >= 1.0) {
                risks += DiseaseRisk("Bakteriyel_Leke", 1, "Ilık ve yağışlı hava")
            }
        }
        // Septorya: ılık ve nemli
        if (t.inRange(18.0, 27.0)) {
            if (rain >= 2.0 && rh != null && rh >= 80) {
                risks += DiseaseRisk("Septorya_Yaprak_Lekesi", 2, "Ilık, yağışlı ve nemli hava")
            } else if (rain >= 2.0 || (rh != null && rh >= 85)) {
                risks += DiseaseRisk("Septorya_Yaprak_Lekesi", 1, "Ilık ve nemli hava")
            }
        }
        // Yaprak küfü: çok yüksek nem (özellikle sera)
        if (rh != null && t.inRange(18.0, 27.0)) {
            if (rh >= 85) {
                risks += DiseaseRisk("Yaprak_Kufu", 2, "Nem %85'in üzerinde (seralarda daha da yüksek olabilir)")
            } else if (rh >= 80) {
                risks += DiseaseRisk("Yaprak_Kufu", 1, "Yüksek nem")
            }
        }
        return risks.sortedByDescending { it.level }
    }
}
