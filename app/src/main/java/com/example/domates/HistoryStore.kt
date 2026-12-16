package com.example.domates

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

/** Geçmişteki tek bir analiz (ekranların kullandığı hali). */
data class HistoryEntry(
    val id: Long,
    val time: Long,
    val rawDisease: String,
    /** Güven skoru, 0-100 arası yüzde. */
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

/** Geçmiş listesinin süzgeci. */
data class HistoryFilter(
    /** Yalnızca bu sınıf (ör. "Gec_Yaniklik"); hepsi için null. */
    val disease: String? = null,
    /** Sağlıklı sonuçları gizle. */
    val onlySick: Boolean = false,
    /** Son kaç gün; hepsi için null. */
    val lastDays: Int? = null
)

object HistoryFormat {
    /** 24.0 -> "24", 24.5 -> "24.5" */
    fun number(v: Double): String =
        if (v == Math.floor(v)) v.toLong().toString() else String.format(Locale.US, "%.1f", v)

    /** "24.5 °C", "%60", "%87.3" gibi metinlerden sayıyı alır. */
    fun parseNumber(raw: String?): Double? =
        raw?.let { Regex("-?\\d+(?:[.,]\\d+)?").find(it)?.value?.replace(",", ".")?.toDoubleOrNull() }
}

/**
 * Analiz geçmişinin tek giriş kapısı (repository). Kayıtlar Room veritabanında
 * ("analizler" tablosu), küçük fotoğraflar uygulamanın kendi klasöründe tutulur.
 * Her değişiklikten sonra kullanıcının hesabıyla eşitleme istenir (HistorySync);
 * yani Room, sunucudaki hesabın telefondaki önbelleğidir.
 *
 * Eski sürüm geçmişi gecmis.json dosyasında tutuyordu; ilk açılışta o kayıtlar
 * veritabanına taşınır ve dosya "gecmis_eski.json" olarak saklanır.
 *
 * Veritabanı işlemleri ana iş parçacığında çalıştırılamaz; bütün metotlar
 * arka plandan çağrılmalıdır.
 */
class HistoryStore(context: Context) {

    private val appContext = context.applicationContext
    private val dir = File(appContext.filesDir, "gecmis").apply { mkdirs() }
    private val dao: AnalysisDao get() = AppDatabase.get(appContext).analysisDao()

    fun load(filter: HistoryFilter = HistoryFilter()): List<HistoryEntry> {
        migrateLegacyIfNeeded()
        val since = filter.lastDays?.let { System.currentTimeMillis() - it * DAY_MS } ?: 0L
        return dao.filter(since, filter.disease, filter.onlySick)
            // Projeden çıkarılan hastalıklarla eski kayıtlar varsa gösterme
            .filter { DiseaseNames.isSupported(it.hastalik) }
            .map { it.toEntry() }
    }

    fun get(id: Long): HistoryEntry? {
        migrateLegacyIfNeeded()
        return dao.getById(id)?.toEntry()
    }

    /** Son [days] günde her sınıfın kaç kez görüldüğü: sınıf adı -> adet. */
    fun countsSince(days: Int): Map<String, Int> {
        migrateLegacyIfNeeded()
        return dao.countsSince(System.currentTimeMillis() - days * DAY_MS)
            .filter { DiseaseNames.isSupported(it.hastalik) }
            .associate { it.hastalik to it.adet }
    }

    fun add(result: AnalysisResult, imageBytes: ByteArray?, lat: Double?, lon: Double?): Long {
        migrateLegacyIfNeeded()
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
            // Bütün cihazlarda aynı kalan kimlik; kayıt hesaba bu kimlikle yüklenir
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

    /** Kaydı telefondan siler; hesaptan silinmesi için de sıraya koyar. */
    fun delete(id: Long) {
        val record = dao.getById(id) ?: return
        record.bulutKimligi?.let { Account.addPendingDelete(appContext, it) }
        deleteLocal(record)
        HistorySync.request(appContext)
    }

    /** Bütün geçmişi telefondan ve (bağlantı gelince) hesaptan siler. */
    fun clear() {
        clearLocal()
        if (Account.isLoggedIn(appContext)) Account.setClearPending(appContext, true)
        HistorySync.request(appContext)
    }

    // ---------- Eşitlemenin kullandığı yardımcılar (hesaba dokunmazlar) ----------

    /** Yalnızca telefondaki kopyayı siler (ör. kayıt başka cihazda silinmişse). */
    fun deleteLocal(record: AnalysisRecord) {
        record.fotoDosya?.let { File(dir, it).delete() }
        dao.deleteById(record.id)
    }

    /** Telefondaki bütün kayıtları siler; hesaptakiler durur (çıkış yapılırken kullanılır). */
    fun clearLocal() {
        dao.deleteAll()
        dir.listFiles()?.forEach { if (it.name.startsWith("foto_")) it.delete() }
    }

    fun unsyncedCount(): Int {
        migrateLegacyIfNeeded()
        return dao.unsyncedCount()
    }

    fun photoFile(name: String?): File? = name?.let { File(dir, it) }?.takeIf { it.exists() }

    /** Hesaptan indirilen fotoğrafı kaydeder ve dosya adını döner. */
    fun savePhotoBytes(cloudId: String, bytes: ByteArray): String {
        val name = "foto_$cloudId.jpg"
        FileOutputStream(File(dir, name)).use { it.write(bytes) }
        return name
    }

    fun imageFile(entry: HistoryEntry): File? =
        entry.imageFile?.let { File(dir, it) }?.takeIf { it.exists() }

    /** En son konumlu analiz (hava tahmini için yedek konum). */
    fun lastLocation(): Pair<Double, Double>? {
        migrateLegacyIfNeeded()
        val r = dao.lastWithLocation() ?: return null
        val lat = r.enlem ?: return null
        val lon = r.boylam ?: return null
        return lat to lon
    }

    /**
     * Verilen kayıtları Excel'in açabildiği bir CSV dosyasına yazar ve dosyayı döner.
     * Dosya önbellek klasöründedir; FileProvider ile paylaşılır.
     */
    fun exportCsv(entries: List<HistoryEntry>): File {
        val outDir = File(appContext.cacheDir, "disa-aktar").apply { mkdirs() }
        outDir.listFiles()?.forEach { it.delete() }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val file = File(outDir, "analiz_gecmisi_$stamp.csv")
        val date = SimpleDateFormat("dd.MM.yyyy", Locale.US)
        val time = SimpleDateFormat("HH:mm", Locale.US)
        // Türkçe Excel ayırıcı olarak noktalı virgül, ondalık için virgül bekler
        fun num(v: Double?) = v?.let { String.format(Locale.US, "%.2f", it).replace('.', ',') } ?: ""
        fun coord(v: Double?) = v?.let { String.format(Locale.US, "%.5f", it).replace('.', ',') } ?: ""
        fun cell(v: String?): String {
            val t = (v ?: "").replace("\r", " ").replace("\n", " ")
            return "\"" + t.replace("\"", "\"\"") + "\""
        }
        file.bufferedWriter(Charsets.UTF_8).use { w ->
            w.write("﻿") // Excel Türkçe karakterleri doğru okusun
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

    /** Eski gecmis.json kayıtlarını bir kereliğine veritabanına taşır. */
    private fun migrateLegacyIfNeeded() {
        if (migrationChecked) return
        synchronized(lock) {
            if (migrationChecked) return
            val legacy = File(dir, "gecmis.json")
            if (legacy.exists()) {
                try {
                    val arr = JSONArray(legacy.readText())
                    val records = (0 until arr.length()).mapNotNull { i ->
                        runCatching { legacyRecord(arr.getJSONObject(i)) }.getOrNull()
                    }
                    // Tek işlem: ya hepsi taşınır ya hiçbiri (yarım taşıma olmaz)
                    val db = AppDatabase.get(appContext)
                    db.runInTransaction { db.analysisDao().insertAll(records) }
                    if (!legacy.renameTo(File(dir, "gecmis_eski.json"))) legacy.delete()
                    Log.i(TAG, "${records.size} eski kayıt veritabanına taşındı")
                } catch (e: Exception) {
                    // Dosya bozuksa bir daha denenmesin diye kenara al
                    Log.e(TAG, "Eski geçmiş taşınamadı", e)
                    legacy.renameTo(File(dir, "gecmis_bozuk.json"))
                }
            }
            migrationChecked = true
        }
    }

    private fun legacyRecord(o: JSONObject): AnalysisRecord {
        fun str(key: String): String? = if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotEmpty() }
        fun dbl(key: String): Double? = if (o.isNull(key)) null else o.optDouble(key).takeIf { !it.isNaN() }
        return AnalysisRecord().apply {
            tarih = o.getLong("id") // eski sürümde kimlik = kayıt zamanı
            hastalik = o.optString("hastalik", "-")
            guvenYuzde = Probability.parse(o.optString("skor", "-"))?.percent
            sicaklikC = HistoryFormat.parseNumber(str("sicaklik"))
            nemYuzde = HistoryFormat.parseNumber(str("nem"))
            oneri = o.optString("oneri", "-")
            konumMetni = str("konum")
            enlem = dbl("lat")
            boylam = dbl("lon")
            fotoDosya = str("foto")
        }
    }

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
        private const val TAG = "Gecmis"
        private const val THUMB_SIDE = 480
        private const val DAY_MS = 24 * 60 * 60 * 1000L
        private val lock = Any()

        @Volatile
        private var migrationChecked = false
    }
}
