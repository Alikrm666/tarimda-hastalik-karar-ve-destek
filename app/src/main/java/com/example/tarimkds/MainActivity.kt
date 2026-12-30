package com.example.tarimkds

import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.Fragment
import com.google.android.material.bottomnavigation.BottomNavigationView

class MainActivity : AppCompatActivity() {
    companion object {
        private const val KEY_TAB = "secili_sekme"
        const val EXTRA_TAB = "acilacak_sekme"
        const val TAB_SPRAY = "ilaclama"
        private val TABS = listOf(
            R.id.nav_analysis to "analiz",
            R.id.nav_history to "gecmis",
            R.id.nav_diseases to "hastaliklar",
            R.id.nav_spray to TAB_SPRAY,
            R.id.nav_weather to "hava"
        )
    }

    private lateinit var bottomNav: BottomNavigationView
    private var currentTab = R.id.nav_analysis

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        if (!Account.isLoggedIn(this)) {
            openLogin()
            return
        }
        setContentView(R.layout.activity_main)
        applySystemBarInsets()

        bottomNav = findViewById(R.id.bottomNav)
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener { showSettings() }
        SprayScheduler.rescheduleAll(this)

        if (savedInstanceState == null && intent?.getStringExtra(EXTRA_TAB) == TAB_SPRAY) {
            currentTab = R.id.nav_spray
        }
        if (savedInstanceState == null) {
            val tx = supportFragmentManager.beginTransaction()
            TABS.forEach { (id, tag) ->
                val f = createFragment(tag)
                tx.add(R.id.fragmentContainer, f, tag)
                if (id != currentTab) tx.hide(f)
            }
            tx.commitNow()
        } else {
            currentTab = savedInstanceState.getInt(KEY_TAB, R.id.nav_analysis)
        }
        showTab(currentTab)
        bottomNav.selectedItemId = currentTab
        bottomNav.setOnItemSelectedListener { item ->
            showTab(item.itemId)
            true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getStringExtra(EXTRA_TAB) == TAB_SPRAY && ::bottomNav.isInitialized) {
            bottomNav.selectedItemId = R.id.nav_spray
        }
    }

    override fun onStart() {
        super.onStart()
        if (!Account.isLoggedIn(this)) return
        HistorySync.onChanged = { historyFragment()?.refresh() }
        HistorySync.onAuthLost = {
            Toast.makeText(this, "Oturumunuz sona erdi. Lütfen yeniden giriş yapın.", Toast.LENGTH_LONG).show()
            openLogin()
        }
        HistorySync.request(this)
    }

    override fun onStop() {
        super.onStop()
        HistorySync.onChanged = null
        HistorySync.onAuthLost = null
    }

    private fun historyFragment() =
        supportFragmentManager.findFragmentByTag("gecmis") as? HistoryFragment

    private fun openLogin() {
        startActivity(Intent(this, LoginActivity::class.java))
        finish()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(KEY_TAB, currentTab)
    }

    private fun createFragment(tag: String): Fragment = when (tag) {
        "gecmis" -> HistoryFragment()
        "hastaliklar" -> DiseasesFragment()
        "hava" -> WeatherFragment()
        TAB_SPRAY -> SprayFragment()
        else -> AnalysisFragment()
    }

    private fun showTab(itemId: Int) {
        currentTab = itemId
        val fm = supportFragmentManager
        val tx = fm.beginTransaction()
        TABS.forEach { (id, tag) ->
            val f = fm.findFragmentByTag(tag) ?: createFragment(tag).also {
                tx.add(R.id.fragmentContainer, it, tag)
            }
            if (id == itemId) tx.show(f) else tx.hide(f)
        }
        tx.commit()
    }

    private fun applySystemBarInsets() {
        val root = findViewById<View>(R.id.root)
        val topBar = findViewById<View>(R.id.topBar)
        val nav = findViewById<View>(R.id.bottomNav)
        val topBase = topBar.paddingTop
        val navBase = nav.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            root.setPadding(bars.left, 0, bars.right, 0)
            topBar.setPadding(topBar.paddingLeft, topBase + bars.top, topBar.paddingRight, topBar.paddingBottom)
            nav.setPadding(nav.paddingLeft, nav.paddingTop, nav.paddingRight, navBase + bars.bottom)
            WindowInsetsCompat.CONSUMED
        }
    }

    private fun showSettings() {
        val ctx = this
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui.dp(ctx, 20)
            setPadding(p, Ui.dp(ctx, 8), p, 0)
        }

        box.addView(Ui.text(ctx, "HESAP", 11f, "#78909C", bold = true))
        box.addView(Ui.text(ctx, Account.name(ctx), 16f, bold = true))
        box.addView(Ui.text(ctx, Account.email(ctx), 14f, "#455A64"))
        val syncStatus = Ui.text(ctx, "Eşitleme durumu denetleniyor...", 13f, "#546E7A", topMarginDp = 4)
        box.addView(syncStatus)
        showSyncStatus(syncStatus)
        box.addView(Button(ctx).apply {
            text = "Şimdi eşitle"
            isAllCaps = false
            setOnClickListener {
                syncStatus.text = "Eşitleniyor..."
                Thread {
                    HistorySync.syncBlocking(applicationContext)
                    runOnUiThread { showSyncStatus(syncStatus) }
                }.start()
            }
        })
        val logoutButton = Button(ctx).apply {
            text = "Çıkış yap"
            isAllCaps = false
        }
        box.addView(logoutButton)
        val deleteButton = Button(ctx).apply {
            text = "Hesabımı sil"
            isAllCaps = false
            setTextColor(android.graphics.Color.parseColor("#C62828"))
        }
        box.addView(deleteButton)

        box.addView(Ui.text(ctx, "SUNUCU ADRESİ (HESAP VE GEÇMİŞ EŞİTLEME)", 11f, "#78909C", bold = true, topMarginDp = 16))
        box.addView(
            Ui.text(
                ctx,
                AppSettings.SERVER_HINT,
                12f, "#90A4AE"
            )
        )
        val input = EditText(ctx).apply {
            setText(AppSettings.serverBaseUrl(ctx))
            hint = AppSettings.DEFAULT_SERVER
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        box.addView(input)

        box.addView(Ui.text(ctx, "KONUM İZNİ", 11f, "#78909C", bold = true, topMarginDp = 16))
        val granted = LocationHelper.hasPermission(ctx)
        box.addView(
            Ui.text(
                ctx,
                if (granted) "Açık: analizlerde ve hava tahmininde telefonunuzun konumu kullanılıyor."
                else "Kapalı: hava verisi için varsayılan konum (Antalya) kullanılıyor.",
                14f
            )
        )
        box.addView(Button(ctx).apply {
            text = "Konum iznini telefon ayarlarından değiştir"
            isAllCaps = false
            setOnClickListener {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
            }
        })

        box.addView(Ui.text(ctx, "ANALİZ GEÇMİŞİ", 11f, "#78909C", bold = true, topMarginDp = 16))
        box.addView(Button(ctx).apply {
            text = "Geçmişi temizle"
            isAllCaps = false
            setOnClickListener { confirmClearHistory() }
        })

        val version = runCatching { packageManager.getPackageInfo(packageName, 0).versionName }.getOrNull() ?: "-"
        box.addView(Ui.text(ctx, "HAKKINDA", 11f, "#78909C", bold = true, topMarginDp = 16))
        box.addView(
            Ui.text(
                ctx,
                "${getString(R.string.app_name)} · Sürüm $version\n\n" +
                    "Domates yapraklarındaki hastalıkları fotoğraftan tahmin eden ve hava koşullarına göre " +
                    "öneri veren bir karar destek uygulamasıdır. Teşhis telefonda yapılır, internet gerekmez. Sonuçlar tahmindir; kesin teşhis ve ilaç " +
                    "kullanımı için bir ziraat mühendisine danışın.\n\nHava tahmini verisi: Open-Meteo.",
                13f, "#455A64", topMarginDp = 4
            )
        )

        val scroll = ScrollView(ctx).apply { addView(box) }
        val dialog = AlertDialog.Builder(ctx)
            .setTitle("Ayarlar")
            .setView(scroll)
            .setPositiveButton("Kaydet") { _, _ ->
                val ok = AppSettings.setServerBaseUrl(ctx, input.text.toString())
                Toast.makeText(
                    ctx,
                    if (ok) "Kaydedildi" else "Geçersiz adres, http:// ile başlamalı. Eski adres korundu.",
                    Toast.LENGTH_LONG
                ).show()
            }
            .setNeutralButton("Varsayılan adres") { _, _ ->
                AppSettings.resetServer(ctx)
                Toast.makeText(ctx, "Varsayılan adrese dönüldü", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Kapat", null)
            .show()
        logoutButton.setOnClickListener {
            dialog.dismiss()
            startLogout()
        }
        deleteButton.setOnClickListener {
            dialog.dismiss()
            confirmDeleteAccount()
        }
    }

    private fun confirmDeleteAccount() {
        val ctx = this
        val input = EditText(ctx).apply {
            hint = "Şifreniz"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setSingleLine()
        }
        val box = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            val p = Ui.dp(ctx, 20)
            setPadding(p, Ui.dp(ctx, 8), p, 0)
            addView(input)
        }
        AlertDialog.Builder(ctx)
            .setTitle("Hesabı sil")
            .setMessage(
                "Hesabınız, adınız, e-postanız, analiz geçmişiniz ve fotoğraflarınız sunucudan ve bu telefondan " +
                    "kalıcı olarak silinir. Bu işlem geri alınamaz.\n\nOnaylamak için şifrenizi yazın."
            )
            .setView(box)
            .setPositiveButton("Hesabı sil") { _, _ -> deleteAccount(input.text.toString()) }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    private fun deleteAccount(password: String) {
        val app = applicationContext
        val token = Account.token(app) ?: return
        if (password.isEmpty()) {
            Toast.makeText(this, "Şifrenizi yazın", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "Hesap siliniyor...", Toast.LENGTH_SHORT).show()
        Thread {
            val result = runCatching { AccountApi.deleteAccount(app, token, password) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess {
                    HistorySync.onChanged = null
                    HistorySync.onAuthLost = null
                    Account.clearSession(app)
                    SprayScheduler.cancelAll(app)
                    SprayStore.clear(app)
                    Thread {
                        runCatching { HistoryStore(app).clearLocal() }
                        Account.clearPending(app)
                        Account.setLocalOwner(app, null)
                        runOnUiThread {
                            Toast.makeText(app, "Hesabınız silindi", Toast.LENGTH_LONG).show()
                            openLogin()
                        }
                    }.start()
                }.onFailure { e ->
                    Toast.makeText(
                        this,
                        (e as? ApiException)?.message ?: "Hesap silinemedi. Lütfen tekrar deneyin.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }.start()
    }

    private fun showSyncStatus(target: android.widget.TextView) {
        Thread {
            val waiting = runCatching { HistoryStore(this).unsyncedCount() }.getOrDefault(0)
            val error = HistorySync.lastError
            runOnUiThread {
                target.text = when {
                    waiting == 0 -> "Tüm analizleriniz hesabınıza kaydedildi."
                    error != null -> "$waiting analiz hesabınıza yüklenmeyi bekliyor. $error"
                    else -> "$waiting analiz hesabınıza yüklenmeyi bekliyor."
                }
            }
        }.start()
    }

    private fun startLogout() {
        Toast.makeText(this, "Çıkış yapılıyor...", Toast.LENGTH_SHORT).show()
        val app = applicationContext
        Thread {
            val outcome = HistorySync.syncBlocking(app)
            val waiting = runCatching { HistoryStore(app).unsyncedCount() }.getOrDefault(0)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                when {
                    outcome == HistorySync.Outcome.AUTH_LOST -> Unit
                    waiting == 0 && outcome == HistorySync.Outcome.OK -> finishLogout()
                    else -> AlertDialog.Builder(this)
                        .setTitle("Bazı kayıtlar yüklenemedi")
                        .setMessage(
                            "Sunucuya ulaşılamadığı için son değişiklikleriniz" +
                                (if (waiting > 0) " ($waiting analiz)" else "") +
                                " hesabınıza yüklenemedi. Şimdi çıkış yaparsanız bunlar bu telefondan silinir " +
                                "ve geri getirilemez.\n\nİnternet bağlantınızı kontrol edip tekrar denemeniz önerilir."
                        )
                        .setPositiveButton("Vazgeç", null)
                        .setNegativeButton("Yine de çık") { _, _ -> finishLogout() }
                        .show()
                }
            }
        }.start()
    }

    private fun finishLogout() {
        val app = applicationContext
        val token = Account.token(app)
        HistorySync.onChanged = null
        HistorySync.onAuthLost = null
        Account.clearSession(app)
        SprayScheduler.cancelAll(app)
        SprayStore.clear(app)
        Thread {
            if (token != null) runCatching { AccountApi.logout(app, token) }
            runCatching { HistoryStore(app).clearLocal() }
            Account.clearPending(app)
            Account.setLocalOwner(app, null)
            runOnUiThread { openLogin() }
        }.start()
    }

    private fun confirmClearHistory() {
        AlertDialog.Builder(this)
            .setMessage("Tüm analiz geçmişi ve fotoğrafları hesabınızdan da silinsin mi? Bu işlem geri alınamaz.")
            .setPositiveButton("Sil") { _, _ ->
                Thread {
                    HistoryStore(this).clear()
                    runOnUiThread {
                        historyFragment()?.refresh()
                        Toast.makeText(this, "Geçmiş silindi", Toast.LENGTH_SHORT).show()
                    }
                }.start()
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }
}
