package com.example.tarimkds

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import org.tensorflow.lite.Interpreter
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.roundToLong

object LocalAnalyzer {
    private const val TAG = "CihazdaAnaliz"
    private val MODEL_VERSIONS = listOf("v6")
    const val NOT_TOMATO = "Domates_Degil"

    var modelName: String? = null
        private set
    private const val SIZE = 224

    private const val DEFAULT_LAT = 36.89
    private const val DEFAULT_LON = 30.71

    private val DEFAULT_CLASSES = listOf(
        "Saglikli", "Bakteriyel_Leke", "Erken_Yaniklik",
        "Gec_Yaniklik", "Yaprak_Kufu", "Septorya_Yaprak_Lekesi"
    )

    private var interpreter: Interpreter? = null
    private var classes: List<String> = DEFAULT_CLASSES
    private var temperature = 1.0f

    @Synchronized
    private fun ensureLoaded(context: Context): Interpreter {
        interpreter?.let { return it }
        val assets = context.applicationContext.assets
        val available = assets.list("").orEmpty().toSet()
        val version = MODEL_VERSIONS.firstOrNull { "tarimkds_$it.tflite" in available } ?: MODEL_VERSIONS.last()
        val modelAsset = "tarimkds_$version.tflite"
        runCatching {
            val json = JSONObject(assets.open("tarimkds_${version}_kalibrasyon.json").bufferedReader().use { it.readText() })
            temperature = json.optDouble("sicaklik", 1.0).toFloat()
            val arr = json.optJSONArray("siniflar")
            if (arr != null && arr.length() > 0) classes = List(arr.length()) { arr.getString(it) }
        }.onFailure { Log.w(TAG, "Kalibrasyon dosyası okunamadı, T=1", it) }

        val bytes = assets.open(modelAsset).use { it.readBytes() }
        val buffer = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder())
        buffer.put(bytes).rewind()
        val options = Interpreter.Options().setNumThreads(
            Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        )
        val created = Interpreter(buffer, options)
        val outCount = created.getOutputTensor(0).shape().last()
        check(outCount == classes.size) { "Model $outCount sınıf veriyor, ${classes.size} bekleniyordu" }
        interpreter = created
        modelName = modelAsset
        Log.i(TAG, "Model yüklendi: $modelAsset, ${classes.size} sınıf, T=$temperature")
        return created
    }

    fun warmUp(context: Context) {
        runCatching { ensureLoaded(context) }.onFailure { Log.w(TAG, "Model önceden yüklenemedi", it) }
    }

    private fun preprocess(imageBytes: ByteArray): ByteBuffer {
        val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
        val bitmap = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size, opts)
            ?: throw AnalysisException("Fotoğraf okunamadı. Başka bir fotoğraf deneyin.")
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        bitmap.recycle()
        val small = PillowResize.resize(pixels, w, h, SIZE, SIZE)
        val input = ByteBuffer.allocateDirect(SIZE * SIZE * 3 * 4).order(ByteOrder.nativeOrder())
        for (p in small) {
            input.putFloat((((p shr 16) and 0xFF) / 255.0).toFloat())
            input.putFloat((((p shr 8) and 0xFF) / 255.0).toFloat())
            input.putFloat(((p and 0xFF) / 255.0).toFloat())
        }
        input.rewind()
        return input
    }

    internal fun calibrate(probs: FloatArray, t: Float): FloatArray {
        if (t == 1.0f) return probs
        val z = FloatArray(probs.size) { ln(probs[it].coerceIn(1e-7f, 1.0f)) / t }
        val max = z.max()
        for (i in z.indices) z[i] = exp(z[i] - max)
        val sum = z.sum()
        for (i in z.indices) z[i] /= sum
        return z
    }

    private data class AnlikHava(val temp: Double?, val humidity: Double?, val gecmis: NemGecmisi?)

    private fun weather(lat: Double, lon: Double): AnlikHava = try {
        val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
            .addQueryParameter("latitude", lat.toString())
            .addQueryParameter("longitude", lon.toString())
            .addQueryParameter("current", "temperature_2m,relative_humidity_2m")
            .addQueryParameter("hourly", "relative_humidity_2m")
            .addQueryParameter("past_days", "3")
            .addQueryParameter("forecast_days", "1")
            .addQueryParameter("timezone", "auto")
            .build()
        val client = AnalysisApi.client.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            val root = JSONObject(resp.body!!.string())
            val current = root.getJSONObject("current")
            AnlikHava(
                current.getDouble("temperature_2m"),
                current.getDouble("relative_humidity_2m"),
                NemGecmisi.from(root.optJSONObject("hourly"), current.optString("time"))
            )
        }
    } catch (e: Exception) {
        Log.i(TAG, "Hava durumu alınamadı (internet yok olabilir): ${e.message}")
        AnlikHava(null, null, null)
    }

    private fun formatG(v: Double): String =
        if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()

    private const val MIN_PHOTO_CERTAINTY = 0.15
    private const val MIN_CONFIDENCE = 0.45
    const val UNCERTAIN = "Belirsiz"

    private fun predict(model: Interpreter, imageBytes: ByteArray): FloatArray {
        val input = preprocess(imageBytes)
        val output = Array(1) { FloatArray(classes.size) }
        synchronized(this) { model.run(input, output) }
        return calibrate(output[0], temperature)
    }

    private fun certainty(probs: FloatArray): Double {
        var h = 0.0
        for (p in probs) if (p > 0f) h -= p * ln(p.toDouble())
        return 1.0 - h / ln(probs.size.toDouble())
    }

    private fun notTomatoIndex(): Int = classes.indexOf(NOT_TOMATO)

    fun isNotTomato(context: Context, imageBytes: ByteArray): Boolean {
        val model = runCatching { ensureLoaded(context) }.getOrNull() ?: return false
        val neg = notTomatoIndex()
        if (neg < 0) return false
        val probs = predict(model, imageBytes)
        return probs.indices.maxByOrNull { probs[it] } == neg
    }

    fun analyze(context: Context, imageBytes: ByteArray, lat: Double?, lon: Double?): AnalysisResult =
        analyzeMany(context, listOf(imageBytes), lat, lon)

    fun analyzeMany(context: Context, images: List<ByteArray>, lat: Double?, lon: Double?): AnalysisResult {
        if (images.isEmpty()) throw AnalysisException("Önce en az bir fotoğraf çekin veya seçin.")
        val model = try {
            ensureLoaded(context)
        } catch (e: Exception) {
            Log.e(TAG, "Model yüklenemedi", e)
            throw AnalysisException("Teşhis modeli açılamadı. Uygulamayı kapatıp yeniden açın.")
        }
        val perPhoto = images.map { predict(model, it) }
        val neg = notTomatoIndex()
        if (neg >= 0) {
            val rejected = perPhoto.indices.filter { i -> perPhoto[i].indices.maxByOrNull { perPhoto[i][it] } == neg }
            if (rejected.isNotEmpty()) {
                throw AnalysisException(
                    if (images.size == 1) {
                        "Bu fotoğraf bir domates yaprağı değil. Lütfen domates yaprağının fotoğrafını çekin."
                    } else {
                        rejected.joinToString(", ") { "${it + 1}." } +
                            " fotoğraf domates yaprağı değil. Bu fotoğrafları kaldırıp tekrar deneyin."
                    }
                )
            }
        }
        val weights = perPhoto.map { certainty(it) }
        val usable = perPhoto.indices.filter { weights[it] >= MIN_PHOTO_CERTAINTY }

        val probs = FloatArray(classes.size)
        if (usable.isNotEmpty()) {
            val total = usable.sumOf { weights[it] }
            for (i in usable) for (c in probs.indices) probs[c] += (perPhoto[i][c] * weights[i] / total).toFloat()
        } else {
            for (p in perPhoto) for (c in probs.indices) probs[c] += p[c] / perPhoto.size
        }

        val order = probs.indices.filter { it != neg }.sortedByDescending { probs[it] }
        val index = order.first()
        val confidence = probs[index].toDouble()
        val votes = perPhoto.map { p -> p.indices.filter { it != neg }.maxByOrNull { p[it] } ?: 0 }
        val agree = votes.count { it == index }
        val bestPhoto = perPhoto.indices.maxByOrNull { perPhoto[it][index] * weights[it] } ?: 0

        val uncertain = usable.isEmpty() || confidence < MIN_CONFIDENCE
        val disease = if (uncertain) UNCERTAIN else classes[index]

        val notes = mutableListOf<String>()
        if (images.size > 1) {
            notes += "${images.size} fotoğraf birlikte değerlendirildi; $agree tanesi aynı sonucu gösteriyor."
            val skipped = images.size - usable.size
            if (usable.isNotEmpty() && skipped > 0) {
                notes += "$skipped fotoğrafta model kararsız kaldığı için sonuca etkisi olmadı."
            }
        }
        if (uncertain) {
            notes += if (images.size > 1 && agree < images.size) {
                "Fotoğraflar birbirinden farklı sonuçlar verdi."
            } else {
                "Fotoğrafta bilinen bir domates yaprağı belirtisi bulunamadı. Fotoğraf yaprak içermiyor, bulanık ya da başka bir bitkiye ait olabilir."
            }
        }

        val hasLocation = lat != null && lon != null
        val enlem = if (hasLocation) String.format(Locale.US, "%.5f", lat).toDouble() else DEFAULT_LAT
        val boylam = if (hasLocation) String.format(Locale.US, "%.5f", lon).toDouble() else DEFAULT_LON
        val hava = if (uncertain) AnlikHava(null, null, null) else weather(enlem, boylam)
        val temp = hava.temp
        val humidity = hava.humidity

        val json = JSONObject()
            .put("AI_Tahmini", disease)
            .put("Guven_Skoru", "%" + ((confidence * 100 * 100).roundToLong() / 100.0).toString())
            .put(
                "Cevresel_Veri", JSONObject()
                    .put("Sicaklik", if (temp == null) "-" else "$temp °C")
                    .put("Nem", if (humidity == null) "-" else "%" + formatG(humidity))
            )
            .put(
                "Karar_Destek_Onerisi",
                if (uncertain) "-" else KararDestek.sonMetin(disease, confidence, temp, humidity, hava.gecmis)
            )
            .put(
                "Konum", JSONObject()
                    .put("Enlem", enlem).put("Boylam", boylam).put("Varsayilan", !hasLocation)
            )
        val top3 = order.take(3).map { classes[it] to probs[it].toDouble() }
        return AnalysisResult.fromJson(json).copy(
            topPredictions = top3,
            photoCount = images.size,
            bestPhotoIndex = bestPhoto,
            note = notes.joinToString("\n").takeIf { it.isNotBlank() }
        )
    }
}
