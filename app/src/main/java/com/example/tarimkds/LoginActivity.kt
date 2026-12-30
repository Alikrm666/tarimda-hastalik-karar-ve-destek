package com.example.tarimkds

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.util.Patterns
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.concurrent.Executors

class LoginActivity : AppCompatActivity() {
    private lateinit var txtTitle: TextView
    private lateinit var layoutName: TextInputLayout
    private lateinit var layoutEmail: TextInputLayout
    private lateinit var layoutPassword: TextInputLayout
    private lateinit var inputName: TextInputEditText
    private lateinit var inputEmail: TextInputEditText
    private lateinit var inputPassword: TextInputEditText
    private lateinit var txtError: TextView
    private lateinit var btnLogin: MaterialButton
    private lateinit var btnSwitch: MaterialButton
    private lateinit var btnForgot: MaterialButton
    private lateinit var btnPrivacy: MaterialButton
    private lateinit var progress: ProgressBar

    private val executor = Executors.newSingleThreadExecutor()
    private var registerMode = false
    private var busy = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_login)

        val root = findViewById<View>(R.id.loginRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        txtTitle = findViewById(R.id.txtLoginTitle)
        layoutName = findViewById(R.id.layoutName)
        layoutEmail = findViewById(R.id.layoutEmail)
        layoutPassword = findViewById(R.id.layoutPassword)
        inputName = findViewById(R.id.inputName)
        inputEmail = findViewById(R.id.inputEmail)
        inputPassword = findViewById(R.id.inputPassword)
        txtError = findViewById(R.id.txtLoginError)
        btnLogin = findViewById(R.id.btnLogin)
        btnSwitch = findViewById(R.id.btnSwitchMode)
        btnForgot = findViewById(R.id.btnForgotPassword)
        btnPrivacy = findViewById(R.id.btnPrivacy)
        progress = findViewById(R.id.progressLogin)

        registerMode = savedInstanceState?.getBoolean(KEY_MODE) ?: false
        if (savedInstanceState == null) {
            Account.localOwner(this)?.let { inputEmail.setText(it) }
        }
        renderMode()

        btnLogin.setOnClickListener { submit() }
        btnSwitch.setOnClickListener {
            registerMode = !registerMode
            showError(null)
            renderMode()
        }
        inputPassword.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                submit()
                true
            } else false
        }
        btnForgot.setOnClickListener {
            startActivity(
                Intent(this, ForgotPasswordActivity::class.java)
                    .putExtra(ForgotPasswordActivity.EXTRA_EMAIL, inputEmail.text?.toString()?.trim().orEmpty())
            )
        }
        findViewById<View>(R.id.btnServer).setOnClickListener { showServerDialog() }
        btnPrivacy.setOnClickListener { showPrivacy(this) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_MODE, registerMode)
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdown()
    }

    private fun renderMode() {
        txtTitle.text = if (registerMode) "Hesap oluşturun" else "Giriş yapın"
        layoutName.visibility = if (registerMode) View.VISIBLE else View.GONE
        btnForgot.visibility = if (registerMode) View.GONE else View.VISIBLE
        btnPrivacy.visibility = if (registerMode) View.VISIBLE else View.GONE
        layoutPassword.helperText = if (registerMode) "En az 6 karakter" else null
        btnSwitch.text =
            if (registerMode) "Zaten hesabınız var mı? Giriş yapın" else "Hesabınız yok mu? Kayıt olun"
        renderBusy()
    }

    private fun renderBusy() {
        btnLogin.isEnabled = !busy
        btnSwitch.isEnabled = !busy
        btnForgot.isEnabled = !busy
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        btnLogin.text = when {
            busy && registerMode -> "Hesap oluşturuluyor..."
            busy -> "Giriş yapılıyor..."
            registerMode -> "Kayıt Ol"
            else -> "Giriş Yap"
        }
    }

    private fun showError(message: String?) {
        txtError.text = message
        txtError.visibility = if (message == null) View.GONE else View.VISIBLE
    }

    private fun submit() {
        if (busy) return
        val name = inputName.text?.toString()?.trim().orEmpty()
        val email = inputEmail.text?.toString()?.trim().orEmpty()
        val password = inputPassword.text?.toString().orEmpty()

        layoutName.error = if (registerMode && name.isEmpty()) "Adınızı yazın" else null
        layoutEmail.error =
            if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) "Geçerli bir e-posta yazın, ör. ad@ornek.com" else null
        layoutPassword.error = when {
            password.isEmpty() -> "Şifrenizi yazın"
            registerMode && password.length < 6 -> "Şifre en az 6 karakter olmalı"
            else -> null
        }
        if (layoutName.error != null || layoutEmail.error != null || layoutPassword.error != null) return

        showError(null)
        busy = true
        renderBusy()
        val app = applicationContext
        val register = registerMode
        executor.execute {
            val result = runCatching {
                val login = if (register) AccountApi.register(app, name, email, password)
                else AccountApi.login(app, email, password)
                completeLogin(app, login)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                result.onSuccess {
                    HistorySync.request(app)
                    startActivity(Intent(this, MainActivity::class.java))
                    finish()
                }.onFailure { e ->
                    renderBusy()
                    showError((e as? ApiException)?.message ?: "Bir sorun oluştu. Lütfen tekrar deneyin.")
                }
            }
        }
    }

    private fun showServerDialog() {
        val input = EditText(this).apply {
            setText(AppSettings.serverBaseUrl(this@LoginActivity))
            hint = AppSettings.DEFAULT_SERVER
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setSingleLine()
        }
        val box = FrameLayout(this).apply {
            val p = Ui.dp(this@LoginActivity, 20)
            setPadding(p, Ui.dp(this@LoginActivity, 8), p, 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Sunucu adresi")
            .setMessage(AppSettings.SERVER_HINT)
            .setView(box)
            .setPositiveButton("Kaydet") { _, _ ->
                val ok = AppSettings.setServerBaseUrl(this, input.text.toString())
                Toast.makeText(
                    this,
                    if (ok) "Kaydedildi" else "Geçersiz adres, http:// ile başlamalı. Eski adres korundu.",
                    Toast.LENGTH_LONG
                ).show()
            }
            .setNegativeButton("Vazgeç", null)
            .show()
    }

    companion object {
        private const val KEY_MODE = "kayit_kipi"

        const val PRIVACY_TEXT =
            "TarımKDS bir bitirme projesidir ve ücretsizdir.\n\n" +
                "Saklanan bilgiler: adınız, e-posta adresiniz, şifrenizin geri çözülemeyen özeti ve hesabınıza " +
                "kaydettiğiniz analizler (yaprak fotoğrafı, tarih, sonuç, konum, hava bilgisi, notlarınız).\n\n" +
                "Amaç: girişi sağlamak, analiz geçmişinizi telefonlar arasında eşitlemek ve şifre sıfırlama kodu göndermek. " +
                "Bilgileriniz satılmaz, reklam için kullanılmaz ve kimseyle paylaşılmaz. Sunucu PythonAnywhere'de, " +
                "şifre sıfırlama e-postası Brevo üzerinden gider.\n\n" +
                "Teşhis telefonda yapılır. Her analizden sonra sonuç, yaprak fotoğrafının küçültülmüş hâli ve varsa konum, hesabınıza otomatik olarak yüklenir.\n\n" +
                "Hesabınızı ve tüm kayıtlarınızı istediğiniz zaman Ayarlar > Hesabımı sil ile kalıcı olarak silebilirsiniz."

        fun showPrivacy(context: Context) {
            AlertDialog.Builder(context)
                .setTitle("Kişisel veriler")
                .setMessage(PRIVACY_TEXT)
                .setPositiveButton("Tamam", null)
                .show()
        }

        fun completeLogin(app: Context, login: LoginResult) {
            val owner = Account.localOwner(app)
            if (owner != null && owner != login.email) {
                HistoryStore(app).clearLocal()
                Account.clearPending(app)
            }
            Account.setLocalOwner(app, login.email)
            Account.save(app, login.token, login.name, login.email)
        }
    }
}
