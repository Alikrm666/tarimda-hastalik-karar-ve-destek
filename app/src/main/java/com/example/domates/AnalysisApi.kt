package com.example.domates

import android.util.Log
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.concurrent.TimeUnit

/** Sunucu hatasını kullanıcıya gösterilecek mesajla taşır. */
class AnalysisException(message: String) : Exception(message)

object AnalysisApi {

    private const val TAG = "AnalysisApi"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()

    /** Engelleyici çağrı: arka plan iş parçacığında çalıştırın. */
    fun analyze(url: HttpUrl, imageBytes: ByteArray, lat: Double?, lon: Double?): AnalysisResult {
        val builder = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("file", "leaf.jpg", imageBytes.toRequestBody("image/jpeg".toMediaTypeOrNull()))
        // Konum yoksa alanlar hiç gönderilmez, sunucu kendi varsayılanını kullanır.
        // Locale.US: Türkçe ayarda ondalık ayırıcı virgül olmasın.
        if (lat != null && lon != null) {
            builder.addFormDataPart("lat", String.format(Locale.US, "%.5f", lat))
            builder.addFormDataPart("lon", String.format(Locale.US, "%.5f", lon))
        }
        val request = Request.Builder().url(url).post(builder.build()).build()

        val (code, body) = try {
            client.newCall(request).execute().use { it.code to it.body?.string() }
        } catch (e: SocketTimeoutException) {
            Log.w(TAG, "Zaman aşımı: $url", e)
            throw AnalysisException(
                "Sunucu zamanında yanıt vermedi. İnternetiniz yavaş olabilir; biraz bekleyip tekrar deneyin."
            )
        } catch (e: IOException) {
            // Teknik ayrıntı (ör. "unexpected end of stream") sadece Logcat'e yazılır
            Log.w(TAG, "Bağlantı hatası: $url", e)
            throw AnalysisException(
                "Analiz sunucusuna ulaşılamadı. İnternet bağlantınızı kontrol edip tekrar deneyin. " +
                    "Sorun sürerse sağ üstteki ayarlardan sunucu adresini kontrol edin."
            )
        }
        if (code !in 200..299 || body == null) {
            Log.w(TAG, "Sunucu hata kodu döndürdü: $code")
            throw AnalysisException("Sunucu şu anda analiz yapamıyor. Biraz sonra tekrar deneyin.")
        }
        return try {
            AnalysisResult.fromJson(JSONObject(body))
        } catch (e: Exception) {
            throw AnalysisException("Sonuç okunamadı. Lütfen tekrar deneyin.")
        }
    }
}
