package com.example.tarimkds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class HistoryEntry(
    val id: Long,
    val time: Long,
    val rawDisease: String,
    val confidence: Double?,
    val temperatureC: Double?,
    val humidityPercent: Double?,
    val recommendation: String,
    val locationText: String?,
    val lat: Double?,
    val lon: Double?,
    val imageFile: String?,
    val note: String?
) {
    val isHealthy: Boolean get() = rawDisease == "Saglikli"
    val probability: Probability? get() = confidence?.let { Probability.fromPercent(it) }
    val temperatureText: String get() = temperatureC?.let { "${HistoryFormat.number(it)} °C" } ?: "-"
    val humidityText: String get() = humidityPercent?.let { "%${HistoryFormat.number(it)}" } ?: "-"
}

data class HistoryFilter(
    val disease: String? = null,
    val onlySick: Boolean = false,
    val lastDays: Int? = null
)

object HistoryFormat {
    fun number(v: Double): String =
        if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.1f", v)

    fun parseNumber(raw: String?): Double? =
        raw?.let { Regex("-?\\d+(?:[.,]\\d+)?").find(it)?.value?.replace(",", ".")?.toDoubleOrNull() }
}

class HistoryStore(context: Context) {
    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "gecmis").apply { mkdirs() }
    private val dao: AnalysisDao get() = AppDatabase.get(appContext).analysisDao()

    fun load(filter: HistoryFilter = HistoryFilter()): List<HistoryEntry> {
        val since = filter.lastDays?.let { System.currentTimeMillis() - it * DAY_MS } ?: 0L
        return dao.filter(since, filter.disease, filter.onlySick)
            .filter { DiseaseNames.isSupported(it.hastalik) }
            .map { it.toEntry() }
    }

    fun get(id: Long): HistoryEntry? {
        return dao.getById(id)?.toEntry()
    }

    fun countsSince(days: Int): Map<String, Int> {
        return dao.countsSince(System.currentTimeMillis() - days * DAY_MS)
            .filter { DiseaseNames.isSupported(it.hastalik) }
            .associate { it.hastalik to it.adet }
    }

    fun add(result: AnalysisResult, imageBytes: ByteArray?, lat: Double?, lon: Double?): Long {
        val now = System.currentTimeMillis()
        val record = AnalysisRecord().apply {
            tarih = now
            hastalik = result.rawDisease
            guvenYuzde = Probability.parse(result.scoreRaw)?.percent
            sicaklikC = HistoryFormat.parseNumber(result.temperature)
            nemYuzde = HistoryFormat.parseNumber(result.humidity)
            oneri = result.recommendation
            konumMetni = result.locationText
            enlem = lat
            boylam = lon
            fotoDosya = imageBytes?.let { saveThumbnail(now, it) }
            bulutKimligi = UUID.randomUUID().toString()
            esitlendi = false
        }
        val id = dao.insert(record)
        HistorySync.request(appContext)
        return id
    }

    fun updateNote(id: Long, note: String?) {
        dao.updateNote(id, note?.trim()?.takeIf { it.isNotEmpty() })
        HistorySync.request(appContext)
    }

    fun delete(id: Long) {
        val record = dao.getById(id) ?: return
        record.bulutKimligi?.let { Account.addPendingDelete(appContext, it) }
        deleteLocal(record)
        HistorySync.request(appContext)
    }

    fun clear() {
        clearLocal()
        if (Account.isLoggedIn(appContext)) Account.setClearPending(appContext, true)
        HistorySync.request(appContext)
    }

    fun deleteLocal(record: AnalysisRecord) {
        record.fotoDosya?.let { File(dir, it).delete() }
        dao.deleteById(record.id)
    }

    fun clearLocal() {
        dao.deleteAll()
        dir.listFiles()?.forEach { if (it.name.startsWith("foto_")) it.delete() }
    }

    fun unsyncedCount(): Int {
        return dao.unsyncedCount()
    }

    fun photoFile(name: String?): File? = name?.let { File(dir, it) }?.takeIf { it.exists() }

    fun savePhotoBytes(cloudId: String, bytes: ByteArray): String {
        val name = "foto_$cloudId.jpg"
        FileOutputStream(File(dir, name)).use { it.write(bytes) }
        return name
    }

    fun imageFile(entry: HistoryEntry): File? =
        entry.imageFile?.let { File(dir, it) }?.takeIf { it.exists() }

    fun lastLocation(): Pair<Double, Double>? {
        val r = dao.lastWithLocation() ?: return null
        val lat = r.enlem ?: return null
        val lon = r.boylam ?: return null
        return lat to lon
    }

    fun exportCsv(entries: List<HistoryEntry>): File {
        val outDir = File(appContext.cacheDir, "disa-aktar").apply { mkdirs() }
        outDir.listFiles()?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val file = File(outDir, "analiz_gecmisi_$stamp.csv")
        val date = SimpleDateFormat("dd.MM.yyyy", Locale.US)
        val time = SimpleDateFormat("HH:mm", Locale.US)
        fun num(v: Double?) = v?.let { String.format(Locale.US, "%.2f", it).replace('.', ',') } ?: ""
        fun coord(v: Double?) = v?.let { String.format(Locale.US, "%.5f", it).replace('.', ',') } ?: ""
        fun cell(v: String?): String {
            val t = (v ?: "").replace("\r", " ").replace("\n", " ")
            return "\"" + t.replace("\"", "\"\"") + "\""
        }
        file.bufferedWriter(Charsets.UTF_8).use { w ->
            w.write("﻿")
            w.write("Kayıt No;Tarih;Saat;Sonuç;Güven (%);İhtimal Seviyesi;Sıcaklık (°C);Nem (%);Enlem;Boylam;Not;Öneri\r\n")
            entries.forEach { e ->
                val d = Date(e.time)
                w.write(
                    listOf(
                        e.id.toString(),
                        date.format(d),
                        time.format(d),
                        cell(DiseaseNames.display(e.rawDisease)),
                        num(e.confidence),
                        cell(e.probability?.level),
                        num(e.temperatureC),
                        num(e.humidityPercent),
                        coord(e.lat),
                        coord(e.lon),
                        cell(e.note),
                        cell(e.recommendation)
                    ).joinToString(";")
                )
                w.write("\r\n")
            }
        }
        return file
    }

    private fun AnalysisRecord.toEntry() = HistoryEntry(
        id = id,
        time = tarih,
        rawDisease = hastalik,
        confidence = guvenYuzde,
        temperatureC = sicaklikC,
        humidityPercent = nemYuzde,
        recommendation = oneri,
        locationText = konumMetni,
        lat = enlem,
        lon = boylam,
        imageFile = fotoDosya,
        note = kullaniciNotu
    )

    private fun saveThumbnail(id: Long, bytes: ByteArray): String? = try {
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        val longest = maxOf(src.width, src.height)
        val scale = if (longest > THUMB_SIDE) THUMB_SIDE.toFloat() / longest else 1f
        val thumb = Bitmap.createScaledBitmap(
            src, (src.width * scale).toInt().coerceAtLeast(1), (src.height * scale).toInt().coerceAtLeast(1), true
        )
        val name = "foto_$id.jpg"
        FileOutputStream(File(dir, name)).use { thumb.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        name
    } catch (e: Exception) {
        null
    }

    companion object {
        private const val THUMB_SIDE = 480
        private const val DAY_MS = 24 * 60 * 60 * 1000L
    }
}
