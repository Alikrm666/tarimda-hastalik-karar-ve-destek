package com.example.domates

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Analiz sırasında kullanıcıya gösterilecek hata mesajını taşır. */
class AnalysisException(message: String) : Exception(message)

/** Uygulamanın tüm ağ istekleri (hesap, geçmiş, hava durumu) için ortak HTTP istemcisi. */
object AnalysisApi {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
}
