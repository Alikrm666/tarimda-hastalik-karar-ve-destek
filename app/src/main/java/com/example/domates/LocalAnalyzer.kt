package com.example.domates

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

/**
 * Yaprak teşhisini telefonda, internetsiz yapar (TFLite / LiteRT).
 *
 * Sunucudaki main.py `predict_image` + `analyze_leaf` ile aynı adımlar:
 *  1) Uygulamanın sunucuya göndereceği JPEG baytları çözülür (sunucu da bunu alıyordu).
 *  2) Pillow BICUBIC ile 224x224'e küçültülür ([PillowResize], piksel piksel aynı).
 *  3) Pikseller /255 ile 0-1 aralığına çevrilir (modelin içindeki katman -1..1'e taşır).
 *  4) Model olasılıkları sıcaklık ölçekleme (T, kalibrasyon dosyasından) ile kalibre edilir.
 *  5) En yüksek sınıf + güven; güven < 0,60 ise uyarı, hava verisi yoksa not eklenir.
 * Hava durumu (Open-Meteo) yalnızca internet varsa alınır; yoksa öneri yalnızca görüntüye dayanır.
 */
object LocalAnalyzer {

    private const val TAG = "CihazdaAnaliz"
    /**
     * Modeller yeniden eskiye: assets içinde ilk bulunan çift kullanılır.
     * v5 dosyaları eklenince uygulama onu alır; silinirse v4'e döner.
     */
    private val MODEL_CANDIDATES = listOf(
        "domates_v5.tflite" to "domates_v5_kalibrasyon.json",
        "domates_v4.tflite" to "domates_v4_kalibrasyon.json"
    )

    /** Kullanılan model dosyasının adı (yüklendikten sonra), ör. "domates_v5.tflite". */
    var modelName: String? = null
        private set
    private const val SIZE = 224

    // Konum gönderilmezse kullanılan varsayılan (Antalya), main.py ile aynı
    private const val DEFAULT_LAT = 36.89
    private const val DEFAULT_LON = 30.71

    /** Kalibrasyon dosyası okunamazsa kullanılan sınıf sırası (main.py class_names). */
    private val DEFAULT_CLASSES = listOf(
        "Saglikli", "Bakteriyel_Leke", "Erken_Yaniklik",
        "Gec_Yaniklik", "Yaprak_Kufu", "Septorya_Yaprak_Lekesi"
    )

    private var interpreter: Interpreter? = null
    private var classes: List<String> = DEFAULT_CLASSES
    private var temperature = 1.0f

    /** Modeli bir kez yükler (~10 MB). Arka plan iş parçacığında çağrılır. */
    @Synchronized
    private fun ensureLoaded(context: Context): Interpreter {
        interpreter?.let { return it }
        val assets = context.applicationContext.assets
        val present = assets.list("")?.toSet().orEmpty()
        val (modelAsset, calibrationAsset) = MODEL_CANDIDATES.firstOrNull { (m, c) -> m in present && c in present }
            ?: MODEL_CANDIDATES.last()
        runCatching {
            val json = JSONObject(assets.open(calibrationAsset).bufferedReader().use { it.readText() })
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

    /** Uygulama açılışında modeli arka planda hazırlamak için (ilk analiz beklemesin). */
    fun warmUp(context: Context) {
        runCatching { ensureLoaded(context) }.onFailure { Log.w(TAG, "Model önceden yüklenemedi", it) }
    }

    /** Görüntü -> modele giren [1,224,224,3] float dizisi (main.py predict_image ile aynı). */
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
            // Python: np.array(image) / 255.0 (float64) sonra float32
            input.putFloat((((p shr 16) and 0xFF) / 255.0).toFloat())
            input.putFloat((((p shr 8) and 0xFF) / 255.0).toFloat())
            input.putFloat(((p and 0xFF) / 255.0).toFloat())
        }
        input.rewind()
        return input
    }

    /** Sıcaklık ölçekleme: softmax(log(p) / T). main.py ile aynı (float32). */
    internal fun calibrate(probs: FloatArray, t: Float): FloatArray {
        if (t == 1.0f) return probs
        val z = FloatArray(probs.size) { ln(probs[it].coerceIn(1e-7f, 1.0f)) / t }
        val max = z.max()
        for (i in z.indices) z[i] = exp(z[i] - max)
        val sum = z.sum()
        for (i in z.indices) z[i] /= sum
        return z
    }

    /** Open-Meteo'dan anlık sıcaklık (°C) ve nem (%). İnternet yoksa (null, null). */
    private fun weather(lat: Double, lon: Double): Pair<Double?, Double?> = try {
        val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
            .addQueryParameter("latitude", lat.toString())
            .addQueryParameter("longitude", lon.toString())
            .addQueryParameter("current", "temperature_2m,relative_humidity_2m")
            .addQueryParameter("timezone", "auto")
            .build()
        val client = AnalysisApi.client.newBuilder()
            .connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).build()
        client.newCall(Request.Builder().url(url).build()).execute().use { resp ->
            val current = JSONObject(resp.body!!.string()).getJSONObject("current")
            current.getDouble("temperature_2m") to current.getDouble("relative_humidity_2m")
        }
    } catch (e: Exception) {
        Log.i(TAG, "Hava durumu alınamadı (internet yok olabilir): ${e.message}")
        null to null
    }

    /** Python'daki f"%{humidity:g}" gibi: 85.0 -> "85", 85.5 -> "85.5". */
    private fun formatG(v: Double): String =
        if (v == Math.floor(v) && !v.isInfinite()) v.toLong().toString() else v.toString()

    /**
     * Engelleyici çağrı: arka plan iş parçacığında çalıştırın.
     * Sonuç, sunucunun döndürdüğü JSON ile aynı biçimde kurulur ve ilk 3 tahmin eklenir.
     */
    fun analyze(context: Context, imageBytes: ByteArray, lat: Double?, lon: Double?): AnalysisResult {
        val model = try {
            ensureLoaded(context)
        } catch (e: Exception) {
            Log.e(TAG, "Model yüklenemedi", e)
            throw AnalysisException("Teşhis modeli açılamadı. Uygulamayı kapatıp yeniden açın.")
        }
        val input = preprocess(imageBytes)
        val output = Array(1) { FloatArray(classes.size) }
        synchronized(this) { model.run(input, output) }
        val probs = calibrate(output[0], temperature)

        val order = probs.indices.sortedByDescending { probs[it] }
        val index = order.first()
        val disease = classes[index]
        val confidence = probs[index].toDouble()

        // Sunucu konumu "%.5f" metni olarak alıyordu; aynı yuvarlama
        val hasLocation = lat != null && lon != null
        val enlem = if (hasLocation) String.format(Locale.US, "%.5f", lat).toDouble() else DEFAULT_LAT
        val boylam = if (hasLocation) String.format(Locale.US, "%.5f", lon).toDouble() else DEFAULT_LON
        val (temp, humidity) = weather(enlem, boylam)

        val json = JSONObject()
            .put("AI_Tahmini", disease)
            .put("Guven_Skoru", "%" + ((confidence * 100 * 100).roundToLong() / 100.0).toString())
            .put(
                "Cevresel_Veri", JSONObject()
                    .put("Sicaklik", if (temp == null) "-" else "$temp °C")
                    .put("Nem", if (humidity == null) "-" else "%" + formatG(humidity))
            )
            .put("Karar_Destek_Onerisi", KararDestek.sonMetin(disease, confidence, temp, humidity))
            .put(
                "Konum", JSONObject()
                    .put("Enlem", enlem).put("Boylam", boylam).put("Varsayilan", !hasLocation)
            )
        val top3 = order.take(3).map { classes[it] to probs[it].toDouble() }
        return AnalysisResult.fromJson(json).copy(topPredictions = top3)
    }
}
