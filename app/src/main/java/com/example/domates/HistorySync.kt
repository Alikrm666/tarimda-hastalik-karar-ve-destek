package com.example.domates

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Telefondaki geçmişi (Room) kullanıcının sunucudaki hesabıyla eşitler.
 *
 * Çalışma mantığı ("önce yerel"): her analiz önce telefondaki veritabanına yazılır,
 * böylece internet olmasa da kaybolmaz. Eşitleme arka planda üç adımda yapılır:
 *   1. Telefonda silinen kayıtlar sunucudan silinir.
 *   2. Henüz yüklenmemiş (yeni ya da notu değişmiş) kayıtlar sunucuya yüklenir.
 *   3. Sunucudaki liste indirilir: telefonda olmayanlar eklenir (yeni telefona geçiş),
 *      başka cihazda silinenler telefondan da silinir.
 * Bağlantı yoksa hiçbir şey kaybolmaz; bir sonraki denemede kaldığı yerden sürer.
 */
object HistorySync {

    private const val TAG = "Esitleme"

    enum class Outcome { OK, NOT_LOGGED_IN, AUTH_LOST, FAILED }

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val queued = AtomicBoolean(false)
    private val lock = Any()

    /** Eşitleme telefondaki kayıtları değiştirdiğinde (ana iş parçacığında) çağrılır. */
    @Volatile
    var onChanged: (() -> Unit)? = null

    /** Sunucu oturumu geçersiz saydığında çağrılır: kullanıcı yeniden giriş yapmalı. */
    @Volatile
    var onAuthLost: (() -> Unit)? = null

    /** Son denemenin hatası (kullanıcıya gösterilecek metin); sorun yoksa null. */
    @Volatile
    var lastError: String? = null
        private set

    /** Arka planda eşitleme ister. Art arda gelen istekler tek çalışmada birleşir. */
    fun request(context: Context) {
        val app = context.applicationContext
        if (!Account.isLoggedIn(app)) return
        if (!queued.compareAndSet(false, true)) return
        executor.execute {
            queued.set(false)
            syncBlocking(app)
        }
    }

    /** Eşitlemeyi çağıran iş parçacığında yapar (ana iş parçacığında çağırmayın). */
    fun syncBlocking(context: Context): Outcome {
        val app = context.applicationContext
        synchronized(lock) {
            val token = Account.token(app) ?: return Outcome.NOT_LOGGED_IN
            return try {
                val changed = syncOnce(app, token)
                lastError = null
                if (changed) main.post { onChanged?.invoke() }
                Outcome.OK
            } catch (e: ApiException) {
                if (e.isAuthError) {
                    // Oturum sunucuda yok (ör. başka yerden çıkış yapıldı): yeniden giriş gerekir.
                    // Telefondaki kayıtlar silinmez; aynı hesapla girilince yüklenirler.
                    Account.clearSession(app)
                    main.post { onAuthLost?.invoke() }
                    Outcome.AUTH_LOST
                } else {
                    lastError = e.message
                    Outcome.FAILED
                }
            } catch (e: Exception) {
                Log.e(TAG, "Eşitleme sırasında beklenmeyen hata", e)
                lastError = "Eşitleme tamamlanamadı."
                Outcome.FAILED
            }
        }
    }

    /** Asıl iş. Telefondaki kayıtlar değiştiyse true döner. */
    private fun syncOnce(context: Context, token: String): Boolean {
        val store = HistoryStore(context)
        val dao = AppDatabase.get(context).analysisDao()
        var changed = false
        // Eski sürümden kalan gecmis.json varsa önce veritabanına taşınsın
        store.unsyncedCount()

        // 1. Telefonda yapılan silmeleri sunucuya ilet
        if (Account.isClearPending(context)) {
            AccountApi.deleteAll(context, token)
            Account.setClearPending(context, false)
        }
        Account.pendingDeletes(context).forEach { cloudId ->
            AccountApi.delete(context, token, cloudId)
            Account.removePendingDelete(context, cloudId)
        }

        // 2. Yüklenmemiş kayıtları hesaba yükle
        dao.unsynced().forEach { r ->
            val cloudId = r.bulutKimligi ?: UUID.randomUUID().toString().also {
                // Eski sürümden kalan kayıtlara kimlik ilk yüklemede verilir
                dao.setCloudId(r.id, it)
            }
            AccountApi.upload(context, token, r, cloudId, store.photoFile(r.fotoDosya))
            dao.markSynced(r.id, r.kullaniciNotu)
        }

        // 3. Sunucudaki listeyi al ve telefonu ona göre güncelle
        val remote = AccountApi.list(context, token)
        val remoteIds = remote.mapTo(HashSet()) { it.cloudId }
        val deleting = Account.pendingDeletes(context)

        // Başka cihazda silinmiş kayıtlar bu telefondan da silinir
        dao.synced().forEach { r ->
            if (r.bulutKimligi != null && r.bulutKimligi !in remoteIds) {
                store.deleteLocal(r)
                changed = true
            }
        }

        remote.forEach { c ->
            if (c.cloudId in deleting) return@forEach
            val local = dao.findByCloudId(c.cloudId)
            if (local == null) {
                val id = dao.insert(AnalysisRecord().apply {
                    tarih = c.time
                    hastalik = c.disease
                    guvenYuzde = c.confidence
                    sicaklikC = c.temperatureC
                    nemYuzde = c.humidityPercent
                    oneri = c.recommendation
                    konumMetni = c.locationText
                    enlem = c.lat
                    boylam = c.lon
                    kullaniciNotu = c.note
                    bulutKimligi = c.cloudId
                    esitlendi = true
                })
                if (c.hasPhoto) downloadPhoto(context, token, store, dao, id, c.cloudId)
                changed = true
            } else {
                if (local.esitlendi && local.kullaniciNotu != c.note) {
                    dao.setNoteFromCloud(local.id, c.note)
                    changed = true
                }
                // Daha önce indirilemeyen fotoğrafı yeniden dene
                if (c.hasPhoto && store.photoFile(local.fotoDosya) == null) {
                    if (downloadPhoto(context, token, store, dao, local.id, c.cloudId)) changed = true
                }
            }
        }
        return changed
    }

    /** Fotoğraf inmezse kayıt yine de eklenir; fotoğraf sonraki eşitlemede yeniden denenir. */
    private fun downloadPhoto(
        context: Context, token: String, store: HistoryStore, dao: AnalysisDao, id: Long, cloudId: String
    ): Boolean = try {
        val name = store.savePhotoBytes(cloudId, AccountApi.photo(context, token, cloudId))
        dao.setPhotoFile(id, name)
        true
    } catch (e: ApiException) {
        if (e.isAuthError) throw e
        Log.w(TAG, "Fotoğraf indirilemedi: $cloudId")
        false
    } catch (e: Exception) {
        Log.w(TAG, "Fotoğraf kaydedilemedi: $cloudId", e)
        false
    }
}
