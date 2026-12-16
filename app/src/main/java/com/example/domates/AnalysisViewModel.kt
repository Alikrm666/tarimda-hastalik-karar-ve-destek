package com.example.domates

import android.app.Application
import android.graphics.Bitmap
import android.location.Location
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.util.concurrent.Executors

/** Durum mesajının türü: ekranda renk ve simge buna göre seçilir. */
enum class StatusKind { INFO, BUSY, SUCCESS, ERROR }

/** Analiz ekranının durumu. Ekran döndüğünde de korunur. */
data class AnalysisState(
    val bitmap: Bitmap? = null,
    val imageBytes: ByteArray? = null,
    val busy: Boolean = false,
    // Açılışta durum kartı gizli: boş fotoğraf alanı ve ipuçları kartı ne yapılacağını zaten anlatıyor
    val status: String? = null,
    val result: AnalysisResult? = null,
    val statusKind: StatusKind = StatusKind.INFO
) {
    companion object {
        const val DEFAULT_STATUS =
            "Hastalıklı görünen yaprağın yakından, gün ışığında fotoğrafını çekin veya galeriden seçin."
    }
}

class AnalysisViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableLiveData(AnalysisState())
    val state: LiveData<AnalysisState> = _state

    /** Kamera uygulaması açıkken ekran dönerse fotoğrafın yazılacağı adres kaybolmasın. */
    var pendingCameraUri: Uri? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val history = HistoryStore(app)

    /** Sonuç ekranında seçili sekme (ekran dönünce korunur). */
    var resultTab = 0

    init {
        // Teşhis modeli (~10 MB) arka planda önceden yüklenir; ilk analiz beklemesin
        executor.execute { LocalAnalyzer.warmUp(app) }
    }

    private fun current() = _state.value ?: AnalysisState()

    /** "Yeni Analiz Yap": fotoğraf ve sonuç temizlenir, ilk ekrana dönülür. */
    fun reset() {
        resultTab = 0
        _state.value = AnalysisState()
    }

    fun setStatus(
        text: String,
        busy: Boolean,
        kind: StatusKind = if (busy) StatusKind.BUSY else StatusKind.INFO
    ) {
        _state.value = current().copy(status = text, busy = busy, statusKind = kind)
    }

    fun loadImage(uri: Uri) {
        val base = current().copy(busy = true, status = "Fotoğraf hazırlanıyor...", statusKind = StatusKind.BUSY)
        _state.value = base
        val resolver = getApplication<Application>().contentResolver
        executor.execute {
            val r = runCatching { ImageUtils.prepareImage(resolver, uri) }
            r.onSuccess { (bitmap, bytes) ->
                _state.postValue(
                    AnalysisState(
                        bitmap = bitmap,
                        imageBytes = bytes,
                        busy = false,
                        status = "Fotoğraf hazır. Şimdi \"Yaprağı Analiz Et\" düğmesine basın.",
                        result = null,
                        statusKind = StatusKind.SUCCESS
                    )
                )
            }.onFailure { e ->
                Log.w(TAG, "Fotoğraf okunamadı", e)
                _state.postValue(
                    base.copy(
                        busy = false,
                        status = "Bu fotoğraf açılamadı. Başka bir fotoğraf çekin veya seçin.",
                        statusKind = StatusKind.ERROR
                    )
                )
            }
        }
    }

    fun analyze(location: Location?) {
        val bytes = current().imageBytes ?: return
        val base = current().copy(
            busy = true,
            status = "Yaprak analiz ediliyor... Bu birkaç saniye sürebilir.",
            result = null,
            statusKind = StatusKind.BUSY
        )
        _state.value = base
        val lat = location?.latitude
        val lon = location?.longitude
        executor.execute {
            try {
                // Teşhis telefonda yapılır (internet gerekmez); sunucu yalnızca hesap ve geçmiş için
                val result = LocalAnalyzer.analyze(getApplication(), bytes, lat, lon)
                // Uygulamanın tanımadığı (kaldırılmış) sınıflar geçmişe kaydedilmez
                if (DiseaseNames.isSupported(result.rawDisease)) {
                    runCatching { history.add(result, bytes, lat, lon) }
                }
                _state.postValue(base.copy(busy = false, status = null, result = result))
            } catch (e: AnalysisException) {
                _state.postValue(base.copy(busy = false, status = e.message, statusKind = StatusKind.ERROR))
            } catch (e: Exception) {
                // Teknik ayrıntı kullanıcıya değil, geliştirici günlüğüne (Logcat) yazılır
                Log.e(TAG, "Analiz sırasında beklenmeyen hata", e)
                _state.postValue(
                    base.copy(
                        busy = false,
                        status = "Bir sorun oluştu, analiz tamamlanamadı. Lütfen tekrar deneyin.",
                        statusKind = StatusKind.ERROR
                    )
                )
            }
        }
    }

    private companion object {
        const val TAG = "Analiz"
    }

    override fun onCleared() {
        executor.shutdown()
    }
}
