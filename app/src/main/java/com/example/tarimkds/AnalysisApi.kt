package com.example.tarimkds

import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

class AnalysisException(message: String) : Exception(message)

object AnalysisApi {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build()
}
