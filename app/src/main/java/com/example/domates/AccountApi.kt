package com.example.domates

import android.content.Context
import android.util.Log
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.Locale

/**
 * Hesap ve geçmiş isteklerindeki hata. [code] sunucunun HTTP kodudur;
 * sunucuya hiç ulaşılamadıysa [NO_CONNECTION].
 */
class ApiException(message: String, val code: Int) : Exception(message) {
    val isAuthError: Boolean get() = code == 401

    companion object {
        const val NO_CONNECTION = -1
    }
}

/** Sunucudaki bir geçmiş kaydı. */
class CloudRecord(
    val cloudId: String,
    val time: Long,
    val disease: String,
    val confidence: Double?,
    val temperatureC: Double?,
    val humidityPercent: Double?,
    val recommendation: String,
    val locationText: String?,
    val lat: Double?,
    val lon: Double?,
    val note: String?,
    val hasPhoto: Boolean
)

class LoginResult(val token: String, val name: String, val email: String)

/**
 * Sunucudaki hesap ve geçmiş uçlarıyla konuşur (sunucu\hesap.py).
 * Bütün metotlar engelleyicidir: arka plan iş parçacığında çağırın.
 */
object AccountApi {

    private const val TAG = "HesapApi"
    private val JSON = "application/json; charset=utf-8".toMediaType()
    private val JPEG = "image/jpeg".toMediaType()

    // ---------- Hesap ----------

    fun register(context: Context, name: String, email: String, password: String): LoginResult {
        val body = JSONObject().put("ad", name).put("eposta", email).put("sifre", password)
        return parseLogin(send(context, "hesap/kayit", null) { post(body.toString().toRequestBody(JSON)) })
    }

    fun login(context: Context, email: String, password: String): LoginResult {
        val body = JSONObject().put("eposta", email).put("sifre", password)
        return parseLogin(send(context, "hesap/giris", null) { post(body.toString().toRequestBody(JSON)) })
    }

    /** E-postaya 6 haneli sıfırlama kodu ister. Sunucunun bilgi mesajını döndürür. */
    fun requestResetCode(context: Context, email: String): String {
        val body = JSONObject().put("eposta", email)
        val raw = send(context, "hesap/sifre-unuttum", null) { post(body.toString().toRequestBody(JSON)) }
        return JSONObject(String(raw, Charsets.UTF_8)).optString("mesaj", "Sıfırlama kodu gönderildi.")
    }

    /** Kod doğruysa şifre değişir ve sunucu yeni bir oturum açar (girişle aynı yanıt). */
    fun resetPassword(context: Context, email: String, code: String, newPassword: String): LoginResult {
        val body = JSONObject().put("eposta", email).put("kod", code).put("yeni_sifre", newPassword)
        return parseLogin(send(context, "hesap/sifre-sifirla", null) { post(body.toString().toRequestBody(JSON)) })
    }

    fun logout(context: Context, token: String) {
        send(context, "hesap/cikis", token) { post(ByteArray(0).toRequestBody(null)) }
    }

    private fun parseLogin(raw: ByteArray): LoginResult {
        val o = JSONObject(String(raw, Charsets.UTF_8))
        val user = o.getJSONObject("kullanici")
        return LoginResult(o.getString("anahtar"), user.getString("ad"), user.getString("eposta"))
    }

    // ---------- Geçmiş ----------

    fun list(context: Context, token: String): List<CloudRecord> {
        val arr = JSONObject(String(send(context, "gecmis/", token) { get() }, Charsets.UTF_8))
            .getJSONArray("kayitlar")
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            fun dbl(key: String): Double? = if (o.isNull(key)) null else o.optDouble(key).takeIf { !it.isNaN() }
            fun str(key: String): String? = if (o.isNull(key)) null else o.optString(key).takeIf { it.isNotEmpty() }
            CloudRecord(
                cloudId = o.getString("kimlik"),
                time = o.getLong("tarih"),
                disease = o.getString("hastalik"),
                confidence = dbl("guven_yuzde"),
                temperatureC = dbl("sicaklik_c"),
                humidityPercent = dbl("nem_yuzde"),
                recommendation = o.optString("oneri", ""),
                locationText = str("konum_metni"),
                lat = dbl("enlem"),
                lon = dbl("boylam"),
                note = str("kullanici_notu"),
                hasPhoto = o.optBoolean("foto_var", false)
            )
        }
    }

    /** Kaydı hesaba yükler; aynı kimlikle daha önce yüklendiyse sunucu günceller. */
    fun upload(context: Context, token: String, r: AnalysisRecord, cloudId: String, photo: File?) {
        // Locale.US: Türkçe ayarda ondalık ayırıcı virgül olmasın
        fun num(v: Double) = String.format(Locale.US, "%.6f", v)
        val form = MultipartBody.Builder().setType(MultipartBody.FORM)
            .addFormDataPart("kimlik", cloudId)
            .addFormDataPart("tarih", r.tarih.toString())
            .addFormDataPart("hastalik", r.hastalik)
            .addFormDataPart("oneri", r.oneri)
        r.guvenYuzde?.let { form.addFormDataPart("guven_yuzde", num(it)) }
        r.sicaklikC?.let { form.addFormDataPart("sicaklik_c", num(it)) }
        r.nemYuzde?.let { form.addFormDataPart("nem_yuzde", num(it)) }
        r.konumMetni?.let { form.addFormDataPart("konum_metni", it) }
        r.enlem?.let { form.addFormDataPart("enlem", num(it)) }
        r.boylam?.let { form.addFormDataPart("boylam", num(it)) }
        r.kullaniciNotu?.let { form.addFormDataPart("kullanici_notu", it) }
        if (photo != null) form.addFormDataPart("foto", "foto.jpg", photo.asRequestBody(JPEG))
        val body: RequestBody = form.build()
        send(context, "gecmis/", token) { post(body) }
    }

    fun delete(context: Context, token: String, cloudId: String) {
        send(context, "gecmis/$cloudId", token) { delete() }
    }

    fun deleteAll(context: Context, token: String) {
        send(context, "gecmis/", token) { delete() }
    }

    fun photo(context: Context, token: String, cloudId: String): ByteArray =
        send(context, "gecmis/$cloudId/foto", token) { get() }

    // ---------- Ortak ----------

    private fun send(
        context: Context,
        path: String,
        token: String?,
        configure: Request.Builder.() -> Request.Builder
    ): ByteArray {
        val url: HttpUrl = AppSettings.url(context, path)
            ?: throw ApiException("Sunucu adresi geçersiz. Sunucu adresini kontrol edin.", ApiException.NO_CONNECTION)
        val builder = configure(Request.Builder().url(url))
        if (token != null) builder.header("Authorization", "Bearer $token")
        val request = builder.build()
        val (code, bytes) = try {
            AnalysisApi.client.newCall(request).execute().use {
                it.code to (it.body?.bytes() ?: ByteArray(0))
            }
        } catch (e: IOException) {
            Log.w(TAG, "Sunucuya ulaşılamadı: $url", e)
            throw ApiException(
                "Sunucuya ulaşılamadı. İnternet bağlantınızı ve sunucu adresini kontrol edin.",
                ApiException.NO_CONNECTION
            )
        }
        if (code !in 200..299) {
            // Sunucu hata nedenini {"detail": "..."} olarak Türkçe gönderir
            val detail = runCatching {
                JSONObject(String(bytes, Charsets.UTF_8)).opt("detail") as? String
            }.getOrNull()
            Log.w(TAG, "Sunucu $code döndürdü: $path")
            throw ApiException(detail ?: "Sunucu isteği tamamlayamadı. Biraz sonra tekrar deneyin.", code)
        }
        return bytes
    }
}
