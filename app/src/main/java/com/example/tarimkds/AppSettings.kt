package com.example.tarimkds

import android.content.Context
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object AppSettings {
    private const val PREFS = "tarimkds_ayarlar"
    private const val KEY_SERVER = "sunucu_adresi_yayin"
    private const val KEY_LOCATION_ASKED = "konum_izni_soruldu"
    private const val KEY_NOTIFICATION_ASKED = "bildirim_izni_soruldu"

    const val DEFAULT_SERVER = "https://alikrm66.pythonanywhere.com"
    const val SERVER_HINT = "Varsayılan: $DEFAULT_SERVER\nKendi bilgisayarınızda deneme: emülatörde http://10.0.2.2:8000, telefonda bilgisayarın IP adresi, örn. http://192.168.1.20:8000"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun serverBaseUrl(context: Context): String =
        prefs(context).getString(KEY_SERVER, DEFAULT_SERVER) ?: DEFAULT_SERVER

    fun setServerBaseUrl(context: Context, value: String): Boolean {
        val cleaned = value.trim().trimEnd('/')
        if ("$cleaned/".toHttpUrlOrNull() == null) return false
        prefs(context).edit().putString(KEY_SERVER, cleaned).apply()
        return true
    }

    fun resetServer(context: Context) {
        prefs(context).edit().remove(KEY_SERVER).apply()
    }

    fun url(context: Context, path: String): HttpUrl? =
        "${serverBaseUrl(context).trim().trimEnd('/')}/".toHttpUrlOrNull()?.resolve(path)

    fun wasLocationAsked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_LOCATION_ASKED, false)

    fun setLocationAsked(context: Context) {
        prefs(context).edit().putBoolean(KEY_LOCATION_ASKED, true).apply()
    }

    fun wasNotificationAsked(context: Context): Boolean =
        prefs(context).getBoolean(KEY_NOTIFICATION_ASKED, false)

    fun setNotificationAsked(context: Context) {
        prefs(context).edit().putBoolean(KEY_NOTIFICATION_ASKED, true).apply()
    }
}
