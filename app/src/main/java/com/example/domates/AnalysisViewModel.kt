package com.example.domates

import android.app.Application
import android.graphics.Bitmap
import android.location.Location
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.util.concurrent.Executors

/** Analiz ekranının durumu. Ekran döndüğünde de korunur. */
data class AnalysisState(
    val bitmap: Bitmap? = null,
    val imageBytes: ByteArray? = null,
    val busy: Boolean = false,
    val status: String? = DEFAULT_STATUS,
    val result: AnalysisResult? = null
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

    private fun current() = _state.value ?: AnalysisState()

    fun setStatus(text: String, busy: Boolean) {
        _state.value = current().copy(status = text, busy = busy)
    }

    fun loadImage(uri: Uri) {
        val base = current().copy(busy = true, status = "Fotoğraf hazırlanıyor...")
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
                        status = "Fotoğraf hazır. \"Yaprağı Analiz Et\" düğmesine basın.",
                        result = null
                    )
                )
            }.onFailure { e ->
                _state.postValue(base.copy(busy = false, status = "Fotoğraf okunamadı: ${e.localizedMessage}"))
            }
        }
    }

    fun analyze(location: Location?) {
        val bytes = current().imageBytes ?: return
        val url = AppSettings.analyzeUrl(getApplication())
        if (url == null) {
            _state.value = current().copy(
                busy = false,
                status = "Sunucu adresi geçersiz. Sağ üstteki ayarlardan düzeltin."
            )
            return
        }
        val base = current().copy(busy = true, status = "Yaprak analiz ediliyor...", result = null)
        _state.value = base
        val lat = location?.latitude
        val lon = location?.longitude
        executor.execute {
            try {
                val result = AnalysisApi.analyze(url, bytes, lat, lon)
                // Uygulamanın tanımadığı (kaldırılmış) sınıflar geçmişe kaydedilmez
                if (DiseaseNames.isSupported(result.rawDisease)) {
                    runCatching { history.add(result, bytes, lat, lon) }
                }
                _state.postValue(base.copy(busy = false, status = null, result = result))
            } catch (e: AnalysisException) {
                _state.postValue(base.copy(busy = false, status = e.message))
            } catch (e: Exception) {
                _state.postValue(base.copy(busy = false, status = "Beklenmeyen hata: ${e.localizedMessage}"))
            }
        }
    }

    override fun onCleared() {
        executor.shutdown()
    }
}
