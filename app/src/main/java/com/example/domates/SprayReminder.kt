package com.example.domates

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/*
 * İlaçlama hatırlatıcısı: teşhisten sonra kurulan ilaçlama takvimi ve bildirimleri.
 * Her şey telefonda çalışır (AlarmManager + bildirim), sunucu veya ücretli servis gerekmez.
 * Takvimler SharedPreferences'ta JSON olarak tutulur.
 */

/** Takvimdeki tek bir ilaçlama günü. doneOn: ilaçlamanın yapıldığı gün (yapılmadıysa null). */
data class SprayDose(val date: String, val doneOn: String? = null)

data class SprayPlan(
    val id: Long,
    val disease: String,
    val intervalDays: Int,
    val hour: Int,
    val minute: Int,
    /** İlacın etiketindeki hasat öncesi bekleme süresi (gün). Girilmediyse null. */
    val waitDays: Int?,
    val doses: List<SprayDose>
) {
    val nextIndex: Int get() = doses.indexOfFirst { it.doneOn == null }
    val next: SprayDose? get() = doses.firstOrNull { it.doneOn == null }
    val finished: Boolean get() = next == null
    val doneCount: Int get() = doses.count { it.doneOn != null }
    val lastDone: String? get() = doses.lastOrNull { it.doneOn != null }?.doneOn

    /** Son ilaçlamadan sonra bekleme süresi dolunca hasat edilebilecek en erken gün. */
    fun harvestDate(): String? {
        val wait = waitDays ?: return null
        val last = lastDone ?: return null
        return SprayDates.add(last, wait)
    }

    val timeText: String get() = String.format(Locale.US, "%02d:%02d", hour, minute)

    /** Bildirim ve PendingIntent kimliği. */
    val requestCode: Int get() = (id % Int.MAX_VALUE).toInt()
}

/** Günler "yyyy-MM-dd" metni olarak tutulur (minSdk 24, java.time yok). */
object SprayDates {
    private val TR: Locale = Locale.forLanguageTag("tr-TR")
    private fun iso() = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    fun today(): String = iso().format(Date())

    fun of(cal: Calendar): String = iso().format(cal.time)

    fun cal(day: String): Calendar = Calendar.getInstance().apply {
        time = iso().parse(day) ?: Date()
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }

    fun add(day: String, days: Int): String {
        val c = cal(day)
        c.add(Calendar.DAY_OF_MONTH, days)
        return of(c)
    }

    /** to - from, gün olarak (yaz saati geçişlerinde de doğru: yuvarlanır). */
    fun between(from: String, to: String): Int =
        ((cal(to).timeInMillis - cal(from).timeInMillis) / 3_600_000.0 / 24.0).roundToInt()

    fun fromToday(day: String): Int = between(today(), day)

    /** Verilen gün ve saatin zamanı (ms). */
    fun at(day: String, hour: Int, minute: Int): Long = cal(day).apply {
        set(Calendar.HOUR_OF_DAY, hour)
        set(Calendar.MINUTE, minute)
    }.timeInMillis

    /** "17 Aralık Perşembe" */
    fun pretty(day: String): String = SimpleDateFormat("d MMMM EEEE", TR).format(cal(day).time)

    /** "17 Ara" */
    fun short(day: String): String = SimpleDateFormat("d MMM", TR).format(cal(day).time)

    fun relative(day: String): String {
        val d = fromToday(day)
        return when {
            d == 0 -> "Bugün"
            d == 1 -> "Yarın"
            d > 1 -> "$d gün sonra"
            d == -1 -> "1 gün gecikti"
            else -> "${-d} gün gecikti"
        }
    }
}

/** Takvim oluşturma ve güncelleme kuralları. */
object SprayPlanner {

    /**
     * Önerilen ilaçlama aralığı (gün). Koruyucu ilaçlarda etiketlerde genelde 7-14 gün yazar;
     * hızlı yayılan Geç Yanıklık ve Bakteriyel Lekede kısa aralık seçilir. Etiket her zaman önceliklidir.
     */
    fun defaultInterval(disease: String): Int = when (disease) {
        "Gec_Yaniklik", "Bakteriyel_Leke" -> 7
        else -> 10
    }

    fun create(
        disease: String,
        startDay: String,
        intervalDays: Int,
        count: Int,
        hour: Int,
        minute: Int,
        waitDays: Int?
    ): SprayPlan = SprayPlan(
        id = System.currentTimeMillis(),
        disease = disease,
        intervalDays = intervalDays,
        hour = hour,
        minute = minute,
        waitDays = waitDays,
        doses = (0 until count).map { SprayDose(SprayDates.add(startDay, it * intervalDays)) }
    )

    /** Sıradaki ilaçlama bugün yapıldı. Sonraki günler bugüne göre yeniden hesaplanır. */
    fun markDone(plan: SprayPlan): SprayPlan {
        val idx = plan.nextIndex
        if (idx < 0) return plan
        val today = SprayDates.today()
        val doses = plan.doses.mapIndexed { i, d ->
            when {
                i < idx -> d
                i == idx -> d.copy(doneOn = today)
                else -> d.copy(date = SprayDates.add(today, (i - idx) * plan.intervalDays))
            }
        }
        return plan.copy(doses = doses)
    }

    /** Sıradaki ilaçlamayı (gecikmişse yarına) bir gün ileri alır; sonrakiler de kayar. */
    fun postpone(plan: SprayPlan): SprayPlan {
        val next = plan.next ?: return plan
        val today = SprayDates.today()
        val base = if (SprayDates.between(today, next.date) < 0) today else next.date
        val shift = SprayDates.between(next.date, SprayDates.add(base, 1))
        return plan.copy(doses = plan.doses.map {
            if (it.doneOn == null) it.copy(date = SprayDates.add(it.date, shift)) else it
        })
    }
}

/** Takvimleri telefonda saklar. */
object SprayStore {
    private const val PREFS = "ilaclama"
    private const val KEY = "takvimler"

    private fun prefs(ctx: Context) =
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    @Synchronized
    fun all(ctx: Context): List<SprayPlan> {
        val raw = prefs(ctx).getString(KEY, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { decode(arr.getJSONObject(it)) }
        }.getOrDefault(emptyList())
    }

    fun get(ctx: Context, id: Long): SprayPlan? = all(ctx).firstOrNull { it.id == id }

    /** Aynı hastalık için devam eden takvim (yeni takvim bunun yerine geçer). */
    fun activeFor(ctx: Context, disease: String): SprayPlan? =
        all(ctx).firstOrNull { it.disease == disease && !it.finished }

    @Synchronized
    fun save(ctx: Context, plan: SprayPlan) {
        val list = all(ctx).filter { it.id != plan.id } + plan
        write(ctx, list)
    }

    @Synchronized
    fun delete(ctx: Context, id: Long) {
        write(ctx, all(ctx).filter { it.id != id })
    }

    @Synchronized
    fun clear(ctx: Context) {
        prefs(ctx).edit().remove(KEY).apply()
    }

    private fun write(ctx: Context, list: List<SprayPlan>) {
        val arr = JSONArray()
        list.forEach { arr.put(encode(it)) }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply()
    }

    private fun encode(p: SprayPlan) = JSONObject().apply {
        put("id", p.id)
        put("hastalik", p.disease)
        put("aralik", p.intervalDays)
        put("saat", p.hour)
        put("dakika", p.minute)
        if (p.waitDays != null) put("bekleme", p.waitDays)
        put("ilaclamalar", JSONArray().apply {
            p.doses.forEach { d ->
                put(JSONObject().apply {
                    put("gun", d.date)
                    if (d.doneOn != null) put("yapildi", d.doneOn)
                })
            }
        })
    }

    private fun decode(o: JSONObject): SprayPlan {
        val arr = o.getJSONArray("ilaclamalar")
        return SprayPlan(
            id = o.getLong("id"),
            disease = o.getString("hastalik"),
            intervalDays = o.getInt("aralik"),
            hour = o.optInt("saat", 8),
            minute = o.optInt("dakika", 0),
            waitDays = if (o.has("bekleme")) o.getInt("bekleme") else null,
            doses = (0 until arr.length()).map {
                val d = arr.getJSONObject(it)
                SprayDose(d.getString("gun"), d.optString("yapildi").takeIf { s -> s.isNotBlank() })
            }
        )
    }
}

/** İlaçlama günü için hava: yağmur ilacı yıkar, rüzgâr ilacı sürükler. */
data class SprayDayWeather(val rainProbability: Int?, val rainMm: Double?, val windMaxKmh: Double?) {

    /** İlaçlamaya engel bir durum varsa çiftçi dilinde uyarı, yoksa null. */
    fun warning(): String? {
        val msgs = mutableListOf<String>()
        val prob = rainProbability ?: 0
        val mm = rainMm ?: 0.0
        if (prob >= 60 || mm >= 2.0) {
            msgs += "Yağmur bekleniyor" + (if (rainProbability != null) " (ihtimal %$prob)" else "") +
                ". İlaç yapraktan yıkanabilir; yağmurdan sonra yapraklar kuruyunca ilaçlayın."
        }
        val wind = windMaxKmh
        if (wind != null && wind >= 20.0) {
            msgs += "Rüzgâr ${wind.roundToInt()} km/sa'e kadar çıkabilir. İlaç sürüklenir; " +
                "sabah erken ya da akşamüstü rüzgârsız saatte ilaçlayın."
        }
        return msgs.joinToString("\n").ifBlank { null }
    }

    fun summary(): String {
        val parts = mutableListOf<String>()
        rainProbability?.let { parts += "yağmur ihtimali %$it" }
        windMaxKmh?.let { parts += "rüzgâr en çok ${it.roundToInt()} km/sa" }
        return parts.joinToString(", ")
    }
}

object SprayWeather {
    // Bildirim arka planda kısa sürede bitmeli: istek en fazla 8 saniye bekler
    private val client by lazy { AnalysisApi.client.newBuilder().callTimeout(8, TimeUnit.SECONDS).build() }

    /** Open-Meteo'dan 7 günlük yağış ve rüzgâr tahmini: gün -> hava. Engelleyici çağrı. */
    fun fetch(lat: Double, lon: Double): Map<String, SprayDayWeather> {
        val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
            .addQueryParameter("latitude", String.format(Locale.US, "%.4f", lat))
            .addQueryParameter("longitude", String.format(Locale.US, "%.4f", lon))
            .addQueryParameter("daily", "precipitation_probability_max,precipitation_sum,wind_speed_10m_max")
            .addQueryParameter("wind_speed_unit", "kmh")
            .addQueryParameter("forecast_days", "7")
            .addQueryParameter("timezone", "auto")
            .build()
        val body = client.newCall(Request.Builder().url(url).build()).execute().use {
            if (!it.isSuccessful) throw IOException("Hava durumu alınamadı (kod ${it.code})")
            it.body?.string() ?: throw IOException("Hava durumu boş geldi")
        }
        val daily = JSONObject(body).getJSONObject("daily")
        val days = daily.getJSONArray("time")
        fun num(key: String, i: Int): Double? {
            val arr = daily.optJSONArray(key) ?: return null
            return if (i >= arr.length() || arr.isNull(i)) null else arr.getDouble(i)
        }
        return (0 until days.length()).associate { i ->
            days.getString(i) to SprayDayWeather(
                rainProbability = num("precipitation_probability_max", i)?.roundToInt(),
                rainMm = num("precipitation_sum", i),
                windMaxKmh = num("wind_speed_10m_max", i)
            )
        }
    }

    /** Bildirim için konum: son analizin konumu (arka planda GPS istemiyoruz). */
    fun lastPlace(ctx: Context): Pair<Double, Double>? =
        runCatching { HistoryStore(ctx).lastLocation() }.getOrNull()
}

/** Alarmları kurar ve kaldırır. Tam saat izni gerekmez: setAndAllowWhileIdle kullanılır. */
object SprayScheduler {
    const val EXTRA_PLAN = "takvim_id"
    const val ACTION_REMIND = "com.example.domates.ILACLAMA_HATIRLAT"
    const val ACTION_DONE = "com.example.domates.ILACLAMA_YAPILDI"

    /** İlaçlama yapılmadıysa en fazla bu kadar gün, her sabah yeniden hatırlatılır. */
    private const val MAX_LATE_DAYS = 3

    private fun pending(ctx: Context, plan: SprayPlan, action: String): PendingIntent {
        val intent = Intent(ctx, SprayAlarmReceiver::class.java)
            .setAction(action)
            .putExtra(EXTRA_PLAN, plan.id)
        val code = if (action == ACTION_DONE) plan.requestCode xor 0x40000000 else plan.requestCode
        return PendingIntent.getBroadcast(
            ctx, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    fun donePendingIntent(ctx: Context, plan: SprayPlan) = pending(ctx, plan, ACTION_DONE)

    /** Sıradaki hatırlatma zamanı; hatırlatma saati geçtiyse ertesi gün (gecikme hatırlatması). */
    fun nextTrigger(plan: SprayPlan, now: Long = System.currentTimeMillis()): Long? {
        val dose = plan.next ?: return null
        var day = dose.date
        while (SprayDates.at(day, plan.hour, plan.minute) <= now) {
            day = SprayDates.add(day, 1)
            if (SprayDates.between(dose.date, day) > MAX_LATE_DAYS) return null
        }
        return SprayDates.at(day, plan.hour, plan.minute)
    }

    fun schedule(ctx: Context, plan: SprayPlan) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = pending(ctx, plan, ACTION_REMIND)
        am.cancel(pi)
        val trigger = nextTrigger(plan) ?: return
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, trigger, pi)
    }

    fun cancel(ctx: Context, plan: SprayPlan) {
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(pending(ctx, plan, ACTION_REMIND))
        NotificationManagerCompat.from(ctx).cancel(plan.requestCode)
    }

    /** Telefon yeniden başlayınca, uygulama güncellenince ve uygulama açılınca çağrılır. */
    fun rescheduleAll(ctx: Context) {
        SprayStore.all(ctx).forEach { schedule(ctx, it) }
    }

    fun cancelAll(ctx: Context) {
        SprayStore.all(ctx).forEach { cancel(ctx, it) }
    }
}

object SprayNotifier {
    private const val CHANNEL = "ilaclama"

    fun canNotify(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(ctx).areNotificationsEnabled()
    }

    private fun ensureChannel(ctx: Context) {
        if (Build.VERSION.SDK_INT < 26) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) != null) return
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "İlaçlama hatırlatmaları", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Teşhisten sonra kurduğunuz ilaçlama takviminin hatırlatmaları"
            }
        )
    }

    fun show(ctx: Context, plan: SprayPlan, weather: SprayDayWeather?) {
        val dose = plan.next ?: return
        if (!canNotify(ctx)) return
        ensureChannel(ctx)
        val name = DiseaseNames.display(plan.disease)
        val late = -SprayDates.fromToday(dose.date)
        val title = if (late > 0) "İlaçlama gecikti: $name" else "Bugün ilaçlama günü: $name"
        val text = buildString {
            append("${plan.nextIndex + 1}. ilaçlama (toplam ${plan.doses.size}).")
            if (late > 0) append(" Planlanan gün: ${SprayDates.short(dose.date)}.")
            val warning = weather?.warning()
            when {
                warning != null -> append("\n").append(warning)
                weather != null -> append("\nHava ilaçlamaya uygun görünüyor (${weather.summary()}).")
            }
            append("\nİlaçladıktan sonra \"İlaçladım\"a dokunun.")
        }
        val open = Intent(ctx, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_TAB, MainActivity.TAB_SPRAY)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val contentIntent = PendingIntent.getActivity(
            ctx, plan.requestCode, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_nav_calendar)
            .setContentTitle(title)
            .setContentText(text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(contentIntent)
            .setAutoCancel(true)
            .addAction(0, "İlaçladım", SprayScheduler.donePendingIntent(ctx, plan))
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(plan.requestCode, notification)
        } catch (e: SecurityException) {
            // İzin bu arada kaldırıldıysa sessizce geç
        }
    }
}

/** Hatırlatma zamanı gelince bildirimi gösterir; bildirimdeki "İlaçladım" düğmesini de karşılar. */
class SprayAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        val id = intent.getLongExtra(SprayScheduler.EXTRA_PLAN, -1L)
        val action = intent.action
        val result = goAsync()
        Thread {
            try {
                val plan = SprayStore.get(app, id)
                if (plan != null) {
                    when (action) {
                        SprayScheduler.ACTION_DONE -> {
                            val updated = SprayPlanner.markDone(plan)
                            SprayStore.save(app, updated)
                            NotificationManagerCompat.from(app).cancel(plan.requestCode)
                            SprayScheduler.schedule(app, updated)
                        }
                        else -> if (!plan.finished) {
                            val place = SprayWeather.lastPlace(app)
                            val weather = place?.let { (lat, lon) ->
                                runCatching { SprayWeather.fetch(lat, lon)[SprayDates.today()] }.getOrNull()
                            }
                            SprayNotifier.show(app, plan, weather)
                            // İlaçlama yapılmazsa ertesi sabah yeniden hatırlatılır
                            SprayScheduler.schedule(app, plan)
                        }
                    }
                }
            } finally {
                result.finish()
            }
        }.start()
    }
}

/** Telefon yeniden başlayınca ya da uygulama güncellenince alarmlar silinir: yeniden kurulur. */
class SprayBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED ->
                SprayScheduler.rescheduleAll(context.applicationContext)
        }
    }
}
