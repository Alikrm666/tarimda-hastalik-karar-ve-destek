package com.example.domates

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Patterns
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.util.concurrent.Executors

/**
 * Şifremi unuttum ekranı (iki adım):
 *  1. Kullanıcı e-postasını yazar, sunucu bu adrese 6 haneli bir kod gönderir.
 *  2. Kullanıcı kodu ve yeni şifresini yazar. Kod doğruysa şifre değişir,
 *     diğer telefonlardaki oturumlar kapanır ve kullanıcı doğrudan giriş yapmış olur.
 * Sunucu tarafı: sunucu\hesap.py (/hesap/sifre-unuttum, /hesap/sifre-sifirla).
 */
class ForgotPasswordActivity : AppCompatActivity() {

    private lateinit var txtStep: TextView
    private lateinit var txtTitle: TextView
    private lateinit var txtInfo: TextView
    private lateinit var layoutEmail: TextInputLayout
    private lateinit var inputEmail: TextInputEditText
    private lateinit var groupCode: View
    private lateinit var layoutCode: TextInputLayout
    private lateinit var inputCode: TextInputEditText
    private lateinit var layoutNew: TextInputLayout
    private lateinit var inputNew: TextInputEditText
    private lateinit var layoutNew2: TextInputLayout
    private lateinit var inputNew2: TextInputEditText
    private lateinit var txtError: TextView
    private lateinit var btnPrimary: MaterialButton
    private lateinit var btnResend: MaterialButton
    private lateinit var btnChangeEmail: MaterialButton
    private lateinit var progress: ProgressBar

    private val executor = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private var codeStep = false
    private var busy = false
    private var email = ""
    private var serverMessage: String? = null
    /** "Kodu tekrar gönder" bu zamana kadar pasif (SystemClock.elapsedRealtime). */
    private var resendAt = 0L

    private val countdown = object : Runnable {
        override fun run() {
            renderResend()
            if (SystemClock.elapsedRealtime() < resendAt) handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_forgot_password)

        val root = findViewById<View>(R.id.forgotRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout() or
                    WindowInsetsCompat.Type.ime()
            )
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            WindowInsetsCompat.CONSUMED
        }

        txtStep = findViewById(R.id.txtForgotStep)
        txtTitle = findViewById(R.id.txtForgotTitle)
        txtInfo = findViewById(R.id.txtForgotInfo)
        layoutEmail = findViewById(R.id.layoutForgotEmail)
        inputEmail = findViewById(R.id.inputForgotEmail)
        groupCode = findViewById(R.id.groupCode)
        layoutCode = findViewById(R.id.layoutCode)
        inputCode = findViewById(R.id.inputCode)
        layoutNew = findViewById(R.id.layoutNewPassword)
        inputNew = findViewById(R.id.inputNewPassword)
        layoutNew2 = findViewById(R.id.layoutNewPassword2)
        inputNew2 = findViewById(R.id.inputNewPassword2)
        txtError = findViewById(R.id.txtForgotError)
        btnPrimary = findViewById(R.id.btnForgotPrimary)
        btnResend = findViewById(R.id.btnResend)
        btnChangeEmail = findViewById(R.id.btnChangeEmail)
        progress = findViewById(R.id.progressForgot)

        if (savedInstanceState != null) {
            codeStep = savedInstanceState.getBoolean(KEY_STEP)
            email = savedInstanceState.getString(KEY_EMAIL).orEmpty()
            serverMessage = savedInstanceState.getString(KEY_MESSAGE)
            resendAt = savedInstanceState.getLong(KEY_RESEND_AT)
        } else {
            intent.getStringExtra(EXTRA_EMAIL)?.takeIf { it.isNotBlank() }?.let { inputEmail.setText(it) }
        }
        render()

        btnPrimary.setOnClickListener { if (codeStep) resetPassword() else requestCode(resend = false) }
        btnResend.setOnClickListener { requestCode(resend = true) }
        btnChangeEmail.setOnClickListener {
            codeStep = false
            showError(null)
            inputCode.setText("")
            render()
        }
        findViewById<View>(R.id.btnBackToLogin).setOnClickListener { finish() }
        inputEmail.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE && !codeStep) {
                requestCode(resend = false)
                true
            } else false
        }
        inputNew2.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE && codeStep) {
                resetPassword()
                true
            } else false
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(KEY_STEP, codeStep)
        outState.putString(KEY_EMAIL, email)
        outState.putString(KEY_MESSAGE, serverMessage)
        outState.putLong(KEY_RESEND_AT, resendAt)
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacks(countdown)
        executor.shutdown()
    }

    // ---------- Görünüm ----------

    private fun render() {
        txtStep.text = if (codeStep) "Adım 2 / 2" else "Adım 1 / 2"
        txtTitle.text = if (codeStep) "Yeni şifre belirleyin" else "Şifrenizi mi unuttunuz?"
        txtInfo.text = if (codeStep) {
            (serverMessage ?: "Kod e-postanıza gönderildi.") +
                "\n\nE-posta: $email\nKod 15 dakika geçerlidir."
        } else {
            "Hesabınızın e-posta adresini yazın. Size 6 haneli bir kod göndereceğiz."
        }
        layoutEmail.visibility = if (codeStep) View.GONE else View.VISIBLE
        groupCode.visibility = if (codeStep) View.VISIBLE else View.GONE
        btnChangeEmail.visibility = if (codeStep) View.VISIBLE else View.GONE
        btnResend.visibility = if (codeStep) View.VISIBLE else View.GONE
        if (codeStep) {
            handler.removeCallbacks(countdown)
            handler.post(countdown)
        }
        renderBusy()
    }

    private fun renderBusy() {
        btnPrimary.isEnabled = !busy
        btnChangeEmail.isEnabled = !busy
        progress.visibility = if (busy) View.VISIBLE else View.GONE
        btnPrimary.text = when {
            busy && codeStep -> "Şifre değiştiriliyor..."
            busy -> "Kod gönderiliyor..."
            codeStep -> "Şifreyi Değiştir"
            else -> "Kod Gönder"
        }
        renderResend()
    }

    private fun renderResend() {
        val left = ((resendAt - SystemClock.elapsedRealtime()) / 1000).toInt()
        btnResend.isEnabled = !busy && left <= 0
        btnResend.text = if (left > 0) "Kodu tekrar gönder ($left sn)" else "Kodu tekrar gönder"
    }

    private fun showError(message: String?) {
        txtError.text = message
        txtError.visibility = if (message == null) View.GONE else View.VISIBLE
    }

    // ---------- 1. adım: kod iste ----------

    private fun requestCode(resend: Boolean) {
        if (busy) return
        val target = if (resend) email else inputEmail.text?.toString()?.trim().orEmpty()
        if (!resend) {
            layoutEmail.error =
                if (!Patterns.EMAIL_ADDRESS.matcher(target).matches()) "Geçerli bir e-posta yazın, ör. ad@ornek.com" else null
            if (layoutEmail.error != null) return
        }
        showError(null)
        busy = true
        renderBusy()
        val app = applicationContext
        executor.execute {
            val result = runCatching { AccountApi.requestResetCode(app, target) }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                result.onSuccess { message ->
                    email = target
                    serverMessage = message
                    codeStep = true
                    resendAt = SystemClock.elapsedRealtime() + RESEND_WAIT_MS
                    render()
                    if (resend) Toast.makeText(this, "Yeni kod gönderildi", Toast.LENGTH_SHORT).show()
                    inputCode.requestFocus()
                }.onFailure { e ->
                    renderBusy()
                    showError((e as? ApiException)?.message ?: "Bir sorun oluştu. Lütfen tekrar deneyin.")
                }
            }
        }
    }

    // ---------- 2. adım: kod + yeni şifre ----------

    private fun resetPassword() {
        if (busy) return
        val code = inputCode.text?.toString()?.trim().orEmpty()
        val newPassword = inputNew.text?.toString().orEmpty()
        val newPassword2 = inputNew2.text?.toString().orEmpty()

        layoutCode.error = if (!CODE.matches(code)) "E-postadaki 6 haneli kodu yazın" else null
        layoutNew.error = if (newPassword.length < 6) "Şifre en az 6 karakter olmalı" else null
        layoutNew2.error = if (layoutNew.error == null && newPassword != newPassword2) "Şifreler aynı değil" else null
        if (layoutCode.error != null || layoutNew.error != null || layoutNew2.error != null) return

        showError(null)
        busy = true
        renderBusy()
        val app = applicationContext
        val target = email
        executor.execute {
            val result = runCatching {
                val login = AccountApi.resetPassword(app, target, code, newPassword)
                LoginActivity.completeLogin(app, login)
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                busy = false
                result.onSuccess {
                    HistorySync.request(app)
                    Toast.makeText(this, "Şifreniz değiştirildi", Toast.LENGTH_LONG).show()
                    // Giriş ekranı da kapansın; geri tuşu tekrar şifre ekranına götürmesin
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                    )
                    finish()
                }.onFailure { e ->
                    renderBusy()
                    showError((e as? ApiException)?.message ?: "Bir sorun oluştu. Lütfen tekrar deneyin.")
                }
            }
        }
    }

    companion object {
        const val EXTRA_EMAIL = "eposta"
        private const val KEY_STEP = "kod_adimi"
        private const val KEY_EMAIL = "eposta"
        private const val KEY_MESSAGE = "sunucu_mesaji"
        private const val KEY_RESEND_AT = "tekrar_gonder"
        private const val RESEND_WAIT_MS = 60_000L
        private val CODE = Regex("^\\d{6}$")
    }
}
