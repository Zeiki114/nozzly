package io.github.zeiki114.nozzly

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private val main = Handler(Looper.getMainLooper())
    private val account by lazy { Account(this) }

    private lateinit var loginBox: LinearLayout
    private lateinit var trackBox: LinearLayout
    private lateinit var email: EditText
    private lateinit var code: EditText
    private lateinit var message: TextView
    private lateinit var status: TextView
    private lateinit var toggle: Button

    private val refresh = object : Runnable {
        override fun run() {
            showStatus()
            main.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        email = EditText(this).apply {
            hint = "E-mail du compte Bambu Lab"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        code = EditText(this).apply {
            hint = "Code reçu par e-mail"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        loginBox = column(
            email,
            button("Recevoir un code") { requestCode() },
            code,
            button("Se connecter") { login() },
        )

        status = TextView(this).apply { textSize = 18f }
        toggle = button("") { toggleTracking() }
        trackBox = column(
            status,
            toggle,
            button("Réglages de batterie") {
                startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            },
            button("Se déconnecter") { logout() },
        )

        message = TextView(this)
        val root = column(message, loginBox, trackBox)
        val pad = (20 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)
        setContentView(ScrollView(this).apply { addView(root) })

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
    }

    override fun onResume() {
        super.onResume()
        refresh.run()
    }

    override fun onPause() {
        main.removeCallbacks(refresh)
        super.onPause()
    }

    private fun requestCode() {
        val mail = email.text.toString().trim()
        if (mail.isEmpty()) return
        background("Envoi du code...") {
            BambuCloud.sendCode(mail)
            say("Code envoyé, regarde tes e-mails.")
        }
    }

    private fun login() {
        val mail = email.text.toString().trim()
        val value = code.text.toString().trim()
        if (mail.isEmpty() || value.isEmpty()) return
        background("Connexion...") {
            val token = BambuCloud.login(mail, value)
            val userId = BambuCloud.userId(token)
            val printers = BambuCloud.printers(token)
            main.post { choosePrinter(token, userId, printers) }
        }
    }

    private fun choosePrinter(token: String, userId: String, printers: List<Printer>) {
        when {
            isFinishing -> return
            printers.isEmpty() -> message.text = "Aucune imprimante liée à ce compte."
            printers.size == 1 -> connected(token, userId, printers[0])
            else -> AlertDialog.Builder(this)
                .setTitle("Quelle imprimante ?")
                .setItems(printers.map { it.name }.toTypedArray()) { _, i ->
                    connected(token, userId, printers[i])
                }
                .show()
        }
    }

    private fun connected(token: String, userId: String, printer: Printer) {
        account.save(token, userId, printer)
        code.text.clear()
        message.text = ""
        showStatus()
    }

    private fun toggleTracking() {
        val intent = Intent(this, TrackingService::class.java)
        if (TrackingService.running) stopService(intent) else startForegroundService(intent)
    }

    private fun logout() {
        stopService(Intent(this, TrackingService::class.java))
        account.clear()
        showStatus()
    }

    private fun showStatus() {
        val ready = account.ready
        loginBox.visibility = if (ready) View.GONE else View.VISIBLE
        trackBox.visibility = if (ready) View.VISIBLE else View.GONE
        if (!ready) return
        toggle.text = if (TrackingService.running) "Arrêter le suivi" else "Démarrer le suivi"
        status.text = buildString {
            appendLine(account.printerName)
            appendLine(TrackingService.info)
            if (TrackingService.running) {
                appendLine(TrackingService.current.summary())
                appendLine(TrackingService.watchInfo)
            }
        }
    }

    private fun background(label: String, work: () -> Unit) {
        message.text = label
        thread {
            try {
                work()
            } catch (e: CloudException) {
                say(e.message ?: "Erreur")
            } catch (e: Exception) {
                say("Problème de connexion : ${e.javaClass.simpleName}")
            }
        }
    }

    private fun say(text: String) {
        main.post { message.text = text }
    }

    private fun column(vararg views: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        views.forEach { addView(it) }
    }

    private fun button(label: String, action: () -> Unit) = Button(this).apply {
        text = label
        setOnClickListener { action() }
    }
}
