package com.example.domates

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.os.CancellationSignal

object LocationHelper {
    private const val TIMEOUT_MS = 5000L
    private const val MAX_AGE_MS = 30 * 60 * 1000L

    fun hasPermission(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED

    /** İzin varsa telefonun konumunu alır; yoksa ya da 5 sn içinde alınamazsa null verir. */
    fun fetch(context: Context, onResult: (Location?) -> Unit) {
        if (!hasPermission(context)) { onResult(null); return }
        val lm = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager
        val providers = listOf(
            LocationManager.NETWORK_PROVIDER,
            LocationManager.GPS_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        ).filter { runCatching { lm.isProviderEnabled(it) }.getOrDefault(false) }

        // 1) Yakın zamanda bilinen konum varsa onu kullan
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val lastKnown = providers.mapNotNull { p ->
            try { lm.getLastKnownLocation(p) } catch (e: SecurityException) { null }
        }.filter { (nowNanos - it.elapsedRealtimeNanos) / 1_000_000 < MAX_AGE_MS }
            .maxByOrNull { it.elapsedRealtimeNanos }
        if (lastKnown != null) { onResult(lastKnown); return }

        // 2) Yoksa anlık konum iste, en fazla 5 saniye bekle
        val provider = providers.firstOrNull { it != LocationManager.PASSIVE_PROVIDER }
        if (provider == null) { onResult(null); return }

        var done = false
        val handler = Handler(Looper.getMainLooper())
        val cancel = CancellationSignal()
        fun finish(loc: Location?) {
            if (done) return
            done = true
            handler.removeCallbacksAndMessages(null)
            onResult(loc)
        }
        handler.postDelayed({ cancel.cancel(); finish(null) }, TIMEOUT_MS)
        try {
            LocationManagerCompat.getCurrentLocation(
                lm, provider, cancel, ContextCompat.getMainExecutor(context)
            ) { loc -> finish(loc) }
        } catch (e: Exception) {
            finish(null)
        }
    }
}
