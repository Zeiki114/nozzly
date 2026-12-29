package io.github.zeiki114.nozzly

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.text.format.DateFormat
import android.util.Log
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Date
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
    private lateinit var auto: Button
    private lateinit var handy: Button
    private lateinit var update: Button
    private var release: Release? = null

    private val refresh = object : Runnable {
        override fun run() {
            showStatus()
            main.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        email = EditText(this).apply {
            hint = getString(R.string.email)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        code = EditText(this).apply {
            hint = getString(R.string.code)
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        loginBox = column(
            email,
            button(R.string.request_code) { requestCode() },
            code,
            button(R.string.login) { login() },
        )

        status = TextView(this).apply { textSize = 18f }
        toggle = button(R.string.start) { toggleTracking() }
        auto = button(R.string.auto_enable) { batterySettings() }
        handy = button(R.string.handy_enable) { startActivity(HandyListener.settings(this)) }
        trackBox = column(
            status,
            toggle,
            auto,
            handy,
            button(R.string.logout) { logout() },
        )

        message = TextView(this)
        update = button(R.string.update_downloading) { installUpdate() }
        val root = column(message, update, loginBox, trackBox)
        val pad = (20 * resources.displayMetrics.density).toInt()
        root.setPadding(pad, pad, pad, pad)
        setContentView(ScrollView(this).apply { addView(root) })
    }

    override fun onResume() {
        super.onResume()
        checkUpdate()
        AutoStart.checkNow(this)
        refresh.run()
    }

    override fun onPause() {
        main.removeCallbacks(refresh)
        super.onPause()
    }

    private fun requestCode() {
        val mail = email.text.toString().trim()
        if (mail.isEmpty()) return
        background(R.string.sending_code) {
            BambuCloud.sendCode(mail)
            say(getString(R.string.code_sent))
        }
    }

    private fun login() {
        val mail = email.text.toString().trim()
        val value = code.text.toString().trim()
        if (mail.isEmpty() || value.isEmpty()) return
        background(R.string.logging_in) {
            val token = BambuCloud.login(mail, value)
            val userId = BambuCloud.userId(token)
            val printers = BambuCloud.printers(token)
            main.post { choosePrinter(token, userId, printers) }
        }
    }

    private fun choosePrinter(token: String, userId: String, printers: List<Printer>) {
        when {
            isFinishing || isDestroyed -> return
            printers.isEmpty() -> message.setText(R.string.no_printer)
            printers.size == 1 -> connected(token, userId, printers[0])
            else -> AlertDialog.Builder(this)
                .setTitle(R.string.choose_printer)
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
        AutoStart.checkNow(this)
        showStatus()
    }

    private fun toggleTracking() {
        val intent = Intent(this, TrackingService::class.java)
        if (TrackingService.running) {
            // Arrêt voulu : pas de relance automatique pour cette impression.
            account.skipPrint = TrackingService.current.active
            stopService(intent)
        } else {
            account.skipPrint = false
            startForegroundService(intent)
        }
    }

    /** Active le démarrage automatique ou, s'il l'est déjà, ouvre le réglage qui le désactive. */
    private fun batterySettings() {
        startActivity(
            if (AutoStart.allowed(this)) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:$packageName")))
    }

    private fun logout() {
        stopService(Intent(this, TrackingService::class.java))
        TrackingService.clearInfo()
        account.clear()
        AutoStart.schedule(this)
        showStatus()
    }

    private fun checkUpdate() {
        if (release != null) return
        thread {
            try {
                val found = Updater.latest(this)
                main.post { release = found }
            } catch (e: Exception) {
                // Sans réseau, on réessaie au prochain retour dans l'app.
                Log.w("MainActivity", "recherche de version", e)
            }
        }
    }

    private fun installUpdate() {
        val wanted = release ?: return
        Updater.message = R.string.update_downloading
        thread {
            try {
                Updater.install(applicationContext, wanted)
            } catch (e: Exception) {
                Log.w("MainActivity", "mise à jour", e)
                Updater.message = R.string.update_failed
            }
        }
    }

    private fun showUpdate() {
        val found = release
        update.visibility = if (found == null) View.GONE else View.VISIBLE
        if (found == null) return
        val downloading = Updater.message == R.string.update_downloading
        update.isEnabled = !downloading
        update.text = when (Updater.message) {
            0 -> getString(R.string.update_install, found.version)
            else -> getString(Updater.message)
        }
    }

    private fun showStatus() {
        showUpdate()
        val ready = account.ready
        loginBox.visibility = if (ready) View.GONE else View.VISIBLE
        trackBox.visibility = if (ready) View.VISIBLE else View.GONE
        if (!ready) return
        toggle.setText(if (TrackingService.running) R.string.stop else R.string.start)
        val autoAllowed = AutoStart.allowed(this)
        auto.setText(if (autoAllowed) R.string.battery else R.string.auto_enable)
        handy.visibility = if (autoAllowed && !HandyListener.enabled(this)) View.VISIBLE else View.GONE
        status.text = buildString {
            appendLine(account.printerName)
            appendLine(TrackingService.info.ifEmpty { getString(R.string.stopped) })
            if (TrackingService.running) {
                appendLine(summary(TrackingService.current))
                appendLine(TrackingService.watchInfo)
                val readAt = TrackingService.watchReadAt
                appendLine(if (readAt == 0L) getString(R.string.watch_not_read)
                    else getString(R.string.watch_read, time(readAt)))
            } else {
                appendLine(autoStatus())
            }
        }
    }

    private fun autoStatus(): String {
        val checkedAt = AutoStart.checkedAt
        return when {
            account.sessionExpired -> getString(R.string.session_expired)
            !AutoStart.allowed(this) -> getString(R.string.auto_off)
            checkedAt == 0L -> getString(R.string.auto_on)
            else -> getString(R.string.auto_checked, time(checkedAt))
        }
    }

    private fun time(at: Long): String = DateFormat.getTimeFormat(this).format(Date(at))

    private fun summary(s: PrintState): String {
        val problem = s.problem
        return when {
            problem != null -> getString(R.string.summary_problem, s.pct, getString(problem.text, problem.code))
            s.state == "printing" -> getString(R.string.summary_printing, s.pct, PrintState.duration(s.left))
            s.state == "paused" -> getString(R.string.summary_paused, s.pct)
            s.state == "finished" -> getString(R.string.summary_finished)
            else -> getString(R.string.summary_idle)
        }
    }

    private fun background(label: Int, work: () -> Unit) {
        message.setText(label)
        thread {
            try {
                work()
            } catch (e: CloudException) {
                say(getString(e.text, e.detail))
            } catch (e: Exception) {
                say(getString(R.string.error_network, e.javaClass.simpleName))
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

    private fun button(label: Int, action: () -> Unit) = Button(this).apply {
        setText(label)
        setOnClickListener { action() }
    }
}
