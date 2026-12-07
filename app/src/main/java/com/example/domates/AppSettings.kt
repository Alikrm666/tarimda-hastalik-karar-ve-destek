package com.example.domates

import android.content.Context
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** Uygulama ayarları (sunucu adresi, konum izninin sorulup sorulmadığı). */
object AppSettings {
    private const val PREFS = "domates_ayarlar"
    private const val KEY_SERVER = "sunucu_adresi"
    private const val KEY_LOCATION_ASKED = "konum_izni_soruldu"

    // Emülatörde 10.0.2.2 bilgisayarın kendisidir. Gerçek telefonda
    // bilgisayarın ağdaki IP adresini girin (örn. http://192.168.1.20:8000).
    const val DEFAULT_SERVER = "http://10.0.2.2:8000"
    private const val ENDPOINT = "analyze-leaf/"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun serverBaseUrl(context: Context): String =
        prefs(context).getString(KEY_SERVER, DEFAULT_SERVER) ?: DEFAULT_SERVER

    /** Geçerli bir adresse kaydeder ve true döner. */
    fun setServerBaseUrl(context: Context, value: String): Boolean {
        val cleaned = value.trim().trimEnd('/')
        if ("$cleaned/".toHttpUrlOrNull() == null) return false
        prefs(context).edit().putString(KEY_SERVER, cleaned).apply()
        return true
    }

    fun resetServer(context: Context) {
        prefs(context).edit().remove(KEY_SERVER).apply()
    }

    fun analyzeUrl(context: Context): HttpUrl? =
        "${serverBaseUrl(context).trim().trimEnd('/')}/".toHttpUrlOrNull()?.resolve(ENDPOINT)

    fun wasLocationAsked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LOCATION_ASKED, false)

    fun setLocationAsked(context: Context) {
        prefs(context).edit().putBoolean(KEY_LOCATION_ASKED, true).apply()
    }
}
