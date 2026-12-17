package com.example.tarimkds

import android.app.Application
import android.graphics.Bitmap
import android.location.Location
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.util.concurrent.Executors

enum class StatusKind { INFO, BUSY, SUCCESS, ERROR }

class LeafPhoto(val bitmap: Bitmap, val bytes: ByteArray)

class RejectedPhoto(val photo: LeafPhoto, val problems: List<String>, val canOverride: Boolean)

data class AnalysisState(
    val photos: List<LeafPhoto> = emptyList(),
    val selected: Int = 0,
    val rejected: List<RejectedPhoto> = emptyList(),
    val busy: Boolean = false,
    val status: String? = null,
    val result: AnalysisResult? = null,
    val statusKind: StatusKind = StatusKind.INFO
) {
    val bitmap: Bitmap? get() = (photos.getOrNull(selected) ?: photos.firstOrNull())?.bitmap
    val imageBytes: ByteArray? get() = photos.firstOrNull()?.bytes
    val canAddMore: Boolean get() = photos.size < MAX_PHOTOS

    companion object {
        const val MAX_PHOTOS = 5
        const val DEFAULT_STATUS =
            "Hastalıklı görünen yaprağın yakından, gün ışığında fotoğrafını çekin veya galeriden seçin."
    }
}

class AnalysisViewModel(app: Application) : AndroidViewModel(app) {
    private val _state = MutableLiveData(AnalysisState())
    val state: LiveData<AnalysisState> = _state

    var pendingCameraUri: Uri? = null

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val history = HistoryStore(app)

    var resultTab = 0

    init {
        executor.execute { LocalAnalyzer.warmUp(app) }
    }

    private fun current() = _state.value ?: AnalysisState()

    private fun update(block: (AnalysisState) -> AnalysisState) {
        main.post { _state.value = block(current()) }
    }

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

    fun loadImage(uri: Uri) = loadImages(listOf(uri))

    fun loadImages(uris: List<Uri>) {
        if (uris.isEmpty()) return
        val start = current()
        val room = AnalysisState.MAX_PHOTOS - start.photos.size
        if (room <= 0) {
            setStatus(
                "En fazla ${AnalysisState.MAX_PHOTOS} fotoğraf eklenebilir. Yeni eklemek için birini kaldırın.",
                busy = false,
                kind = StatusKind.ERROR
            )
            return
        }
        val taken = uris.take(room)
        val dropped = uris.size - taken.size
        _state.value = start.copy(
            busy = true,
            result = null,
            status = if (taken.size > 1) "Fotoğraflar hazırlanıyor ve kontrol ediliyor..." else "Fotoğraf hazırlanıyor ve kontrol ediliyor...",
            statusKind = StatusKind.BUSY
        )
        val resolver = getApplication<Application>().contentResolver
        executor.execute {
            val accepted = mutableListOf<LeafPhoto>()
            val rejected = mutableListOf<RejectedPhoto>()
            var failed = 0
            for (uri in taken) {
                runCatching {
                    val (bitmap, bytes) = ImageUtils.prepareImage(resolver, uri)
                    val photo = LeafPhoto(bitmap, bytes)
                    val report = ImageQuality.check(bitmap)
                    Log.i(
                        TAG,
                        "Kalite: parlaklık=%.1f netlik=%.1f bitki=%.2f".format(
                            report.brightness, report.sharpness, report.plantScore
                        )
                    )
                    val notTomato = !report.notLeaf && LocalAnalyzer.isNotTomato(getApplication(), bytes)
                    val problems = if (notTomato) {
                        listOf("Bu fotoğraf domates yaprağına benzemiyor. Başka bir bitki ya da nesne çekilmiş olabilir.") + report.problems
                    } else {
                        report.problems
                    }
                    if (problems.isEmpty()) {
                        accepted += photo
                    } else {
                        rejected += RejectedPhoto(photo, problems, !report.notLeaf && !notTomato)
                    }
                }.onFailure {
                    Log.w(TAG, "Fotoğraf okunamadı", it)
                    failed++
                }
            }
            update { s ->
                val photos = s.photos + accepted
                val messages = mutableListOf<String>()
                if (failed > 0) messages += "$failed fotoğraf açılamadı."
                if (dropped > 0) messages += "En fazla ${AnalysisState.MAX_PHOTOS} fotoğraf eklenebildiği için $dropped fotoğraf alınmadı."
                val kind = if (failed > 0 || dropped > 0 || (accepted.isEmpty() && rejected.isEmpty())) {
                    StatusKind.ERROR
                } else {
                    StatusKind.SUCCESS
                }
                if (failed > 0 && accepted.isEmpty() && rejected.isEmpty()) {
                    messages.clear()
                    messages += "Bu fotoğraf açılamadı. Başka bir fotoğraf çekin veya seçin."
                }
                if (photos.isNotEmpty()) messages += readyText(photos.size)
                s.copy(
                    photos = photos,
                    selected = if (accepted.isNotEmpty()) photos.size - 1 else s.selected,
                    rejected = s.rejected + rejected,
                    busy = false,
                    result = null,
                    status = messages.joinToString(" ").ifBlank { null },
                    statusKind = kind
                )
            }
        }
    }

    private fun readyText(count: Int): String = if (count == 1) {
        "Fotoğraf hazır. Daha doğru sonuç için aynı bitkinin farklı yapraklarından fotoğraf ekleyebilir ya da \"Yaprağı Analiz Et\" düğmesine basabilirsiniz."
    } else {
        "$count fotoğraf hazır, birlikte değerlendirilecek."
    }

    fun acceptRejected() {
        val s = current()
        val first = s.rejected.firstOrNull() ?: return
        if (!s.canAddMore) {
            dropRejected()
            return
        }
        val photos = s.photos + first.photo
        _state.value = s.copy(
            photos = photos,
            selected = photos.size - 1,
            rejected = s.rejected.drop(1),
            status = "Uygun görünmeyen fotoğraf eklendi; sonuç daha az güvenilir olabilir. " + readyText(photos.size),
            statusKind = StatusKind.INFO
        )
    }

    fun dropRejected() {
        val s = current()
        if (s.rejected.isEmpty()) return
        _state.value = s.copy(
            rejected = s.rejected.drop(1),
            status = if (s.photos.isEmpty()) {
                "Fotoğraf eklenmedi. Yaprağı yakından, gün ışığında ve telefonu sabit tutarak yeniden çekin."
            } else {
                "Uygun olmayan fotoğraf eklenmedi. " + readyText(s.photos.size)
            },
            statusKind = if (s.photos.isEmpty()) StatusKind.ERROR else StatusKind.INFO
        )
    }

    fun selectPhoto(index: Int) {
        val s = current()
        if (index in s.photos.indices) _state.value = s.copy(selected = index)
    }

    fun removePhoto(index: Int) {
        val s = current()
        if (s.busy || index !in s.photos.indices) return
        val photos = s.photos.toMutableList().apply { removeAt(index) }
        _state.value = s.copy(
            photos = photos,
            selected = s.selected.coerceAtMost(photos.size - 1).coerceAtLeast(0),
            result = null,
            status = if (photos.isEmpty()) null else readyText(photos.size),
            statusKind = StatusKind.INFO
        )
    }

    fun analyze(location: Location?) {
        val photos = current().photos
        if (photos.isEmpty()) return
        val base = current().copy(
            busy = true,
            status = if (photos.size > 1) {
                "${photos.size} fotoğraf analiz ediliyor... Bu birkaç saniye sürebilir."
            } else {
                "Yaprak analiz ediliyor... Bu birkaç saniye sürebilir."
            },
            result = null,
            statusKind = StatusKind.BUSY
        )
        _state.value = base
        val lat = location?.latitude
        val lon = location?.longitude
        val images = photos.map { it.bytes }
        executor.execute {
            try {
                val result = LocalAnalyzer.analyzeMany(getApplication(), images, lat, lon)
                val best = result.bestPhotoIndex.coerceIn(0, images.size - 1)
                if (DiseaseNames.isSupported(result.rawDisease)) {
                    runCatching { history.add(result, images[best], lat, lon) }
                }
                update { it.copy(busy = false, status = null, result = result, selected = best) }
            } catch (e: AnalysisException) {
                update { it.copy(busy = false, status = e.message, statusKind = StatusKind.ERROR) }
            } catch (e: Exception) {
                Log.e(TAG, "Analiz sırasında beklenmeyen hata", e)
                update {
                    it.copy(
                        busy = false,
                        status = "Bir sorun oluştu, analiz tamamlanamadı. Lütfen tekrar deneyin.",
                        statusKind = StatusKind.ERROR
                    )
                }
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
