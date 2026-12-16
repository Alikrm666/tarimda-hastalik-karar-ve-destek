package com.example.tarimkds

import android.content.Context

object Account {
    private const val PREFS = "tarimkds_hesap"
    private const val KEY_TOKEN = "anahtar"
    private const val KEY_NAME = "ad"
    private const val KEY_EMAIL = "eposta"
    private const val KEY_LOCAL_OWNER = "yerel_veri_sahibi"
    private const val KEY_PENDING_DELETES = "bekleyen_silmeler"
    private const val KEY_PENDING_CLEAR = "tumunu_sil_bekliyor"

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun token(context: Context): String? = prefs(context).getString(KEY_TOKEN, null)

    fun isLoggedIn(context: Context): Boolean = token(context) != null

    fun name(context: Context): String = prefs(context).getString(KEY_NAME, null).orEmpty()

    fun email(context: Context): String = prefs(context).getString(KEY_EMAIL, null).orEmpty()

    fun save(context: Context, token: String, name: String, email: String) {
        prefs(context).edit()
            .putString(KEY_TOKEN, token)
            .putString(KEY_NAME, name)
            .putString(KEY_EMAIL, email)
            .apply()
    }

    fun clearSession(context: Context) {
        prefs(context).edit().remove(KEY_TOKEN).remove(KEY_NAME).remove(KEY_EMAIL).apply()
    }

    fun localOwner(context: Context): String? = prefs(context).getString(KEY_LOCAL_OWNER, null)

    fun setLocalOwner(context: Context, email: String?) {
        prefs(context).edit().apply {
            if (email == null) remove(KEY_LOCAL_OWNER) else putString(KEY_LOCAL_OWNER, email)
        }.apply()
    }

    @Synchronized
    fun pendingDeletes(context: Context): Set<String> =
        HashSet(prefs(context).getStringSet(KEY_PENDING_DELETES, emptySet()) ?: emptySet())

    @Synchronized
    fun addPendingDelete(context: Context, cloudId: String) {
        val set = pendingDeletes(context) + cloudId
        prefs(context).edit().putStringSet(KEY_PENDING_DELETES, set).apply()
    }

    @Synchronized
    fun removePendingDelete(context: Context, cloudId: String) {
        val set = pendingDeletes(context) - cloudId
        prefs(context).edit().putStringSet(KEY_PENDING_DELETES, set).apply()
    }

    fun isClearPending(context: Context): Boolean = prefs(context).getBoolean(KEY_PENDING_CLEAR, false)

    @Synchronized
    fun setClearPending(context: Context, pending: Boolean) {
        val e = prefs(context).edit().putBoolean(KEY_PENDING_CLEAR, pending)
        if (pending) e.remove(KEY_PENDING_DELETES)
        e.apply()
    }

    @Synchronized
    fun clearPending(context: Context) {
        prefs(context).edit().remove(KEY_PENDING_DELETES).remove(KEY_PENDING_CLEAR).apply()
    }
}
