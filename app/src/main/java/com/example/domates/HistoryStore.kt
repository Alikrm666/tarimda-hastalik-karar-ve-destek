package com.example.domates

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream

/** Geçmişteki tek bir analiz. */
data class HistoryEntry(
    val id: Long,
    val rawDisease: String,
    val scoreRaw: String,
    val temperature: String,
    val humidity: String,
    val recommendation: String,
    val locationText: String?,
    val lat: Double?,
    val lon: Double?,
    val imageFile: String?
) {
    val time: Long get() = id

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("hastalik", rawDisease)
        put("skor", scoreRaw)
        put("sicaklik", temperature)
        put("nem", humidity)
        put("oneri", recommendation)
        put("konum", locationText ?: JSONObject.NULL)
        put("lat", lat ?: JSONObject.NULL)
        put("lon", lon ?: JSONObject.NULL)
        put("foto", imageFile ?: JSONObject.NULL)
    }

    companion object {
        private fun JSONObject.optNullableString(key: String): String? =
            if (isNull(key)) null else optString(key).takeIf { it.isNotEmpty() }

        private fun JSONObject.optNullableDouble(key: String): Double? =
            if (isNull(key)) null else optDouble(key).takeIf { !it.isNaN() }

        fun fromJson(o: JSONObject) = HistoryEntry(
            id = o.getLong("id"),
            rawDisease = o.optString("hastalik", "-"),
            scoreRaw = o.optString("skor", "-"),
            temperature = o.optString("sicaklik", "-"),
            humidity = o.optString("nem", "-"),
            recommendation = o.optString("oneri", "-"),
            locationText = o.optNullableString("konum"),
            lat = o.optNullableDouble("lat"),
            lon = o.optNullableDouble("lon"),
            imageFile = o.optNullableString("foto")
        )
    }
}

/**
 * Analiz geçmişini telefonda saklar: uygulamanın kendi klasöründe bir JSON dosyası
 * ve her analiz için küçük bir fotoğraf. Uygulama silinince geçmiş de silinir.
 */
class HistoryStore(context: Context) {

    private val dir = File(context.applicationContext.filesDir, "gecmis").apply { mkdirs() }
    private val file = File(dir, "gecmis.json")

    fun load(): List<HistoryEntry> = synchronized(lock) {
        if (!file.exists()) return emptyList()
        return try {
            val arr = JSONArray(file.readText())
            (0 until arr.length()).mapNotNull { i ->
                runCatching { HistoryEntry.fromJson(arr.getJSONObject(i)) }.getOrNull()
            }.sortedByDescending { it.id }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun add(result: AnalysisResult, imageBytes: ByteArray?, lat: Double?, lon: Double?): HistoryEntry =
        synchronized(lock) {
            val id = System.currentTimeMillis()
            val imageName = imageBytes?.let { saveThumbnail(id, it) }
            val entry = HistoryEntry(
                id = id,
                rawDisease = result.rawDisease,
                scoreRaw = result.scoreRaw,
                temperature = result.temperature,
                humidity = result.humidity,
                recommendation = result.recommendation,
                locationText = result.locationText,
                lat = lat,
                lon = lon,
                imageFile = imageName
            )
            write(listOf(entry) + load())
            entry
        }

    fun delete(id: Long) = synchronized(lock) {
        val all = load()
        all.firstOrNull { it.id == id }?.imageFile?.let { File(dir, it).delete() }
        write(all.filter { it.id != id })
    }

    fun clear() = synchronized(lock) {
        dir.listFiles()?.forEach { it.delete() }
    }

    fun imageFile(entry: HistoryEntry): File? =
        entry.imageFile?.let { File(dir, it) }?.takeIf { it.exists() }

    /** En son konumlu analiz (hava tahmini için yedek konum). */
    fun lastLocation(): Pair<Double, Double>? =
        load().firstOrNull { it.lat != null && it.lon != null }?.let { it.lat!! to it.lon!! }

    private fun write(entries: List<HistoryEntry>) {
        val arr = JSONArray()
        entries.forEach { arr.put(it.toJson()) }
        val tmp = File(dir, "gecmis.json.tmp")
        tmp.writeText(arr.toString())
        if (!tmp.renameTo(file)) {
            file.writeText(arr.toString())
            tmp.delete()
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
        private const val THUMB_SIDE = 480
        private val lock = Any()
    }
}
