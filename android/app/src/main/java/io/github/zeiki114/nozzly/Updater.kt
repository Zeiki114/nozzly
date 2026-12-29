package io.github.zeiki114.nozzly

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Version publiée sur GitHub. */
data class Release(val version: String, val apkUrl: String)

/**
 * Mise à jour depuis les versions publiées sur GitHub.
 * Android refuse un APK qui n'a pas la même signature que l'app installée.
 * [latest] et [install] bloquent : les appeler hors du thread principal.
 */
object Updater {
    private const val RELEASES = "https://github.com/Zeiki114/nozzly/releases"

    /** Texte à afficher pendant l'installation, 0 si aucun. Lu par l'écran de l'app. */
    @Volatile var message = 0

    /** Dernière version, si elle est plus récente que celle installée. */
    fun latest(context: Context): Release? {
        val installed = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: return null
        // Cette page renvoie vers la dernière version, sans la limite de demandes de l'API de GitHub.
        val address = open("$RELEASES/latest", 302) { it.getHeaderField("Location") }
        return parse(address ?: "")?.takeIf { isNewer(it.version, installed) }
    }

    /** Télécharge l'APK, puis demande à Android de l'installer. */
    fun install(context: Context, release: Release) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        params.setAppPackageName(context.packageName)
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                open(release.apkUrl, 200) { connection ->
                    val size = connection.contentLengthLong
                    session.openWrite("nozzly.apk", 0, size).use { output ->
                        val copied = connection.inputStream.use { it.copyTo(output) }
                        if (size >= 0 && copied != size) throw IOException("APK incomplet")
                        session.fsync(output)
                    }
                }
                // Android complète cet intent avec le résultat : il doit être modifiable.
                val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
                val result = PendingIntent.getBroadcast(
                    context, id, Intent(context, UpdateReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or mutable)
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    /** [address] : page d'une version, par exemple .../releases/tag/v0.2.1. */
    fun parse(address: String): Release? {
        val version = address.removePrefix("$RELEASES/tag/v")
        if (!version.matches(Regex("""\d+(\.\d+)+"""))) return null
        return Release(version, "$RELEASES/download/v$version/nozzly-$version.apk")
    }

    fun isNewer(candidate: String, installed: String): Boolean {
        val a = numbers(candidate)
        val b = numbers(installed)
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = a.getOrElse(i) { 0 } - b.getOrElse(i) { 0 }
            if (difference != 0) return difference > 0
        }
        return false
    }

    private fun numbers(version: String) = version.split('.').map { it.toIntOrNull() ?: 0 }

    private fun <T> open(url: String, status: Int, read: (HttpURLConnection) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("User-Agent", "Nozzly")
            connection.instanceFollowRedirects = status == 200
            if (connection.responseCode != status) throw IOException("HTTP ${connection.responseCode}")
            return read(connection)
        } finally {
            connection.disconnect()
        }
    }
}

/** Résultat de l'installation, envoyé par Android. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                Updater.message = 0
                @Suppress("DEPRECATION")
                val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
                context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> Updater.message = 0
            else -> {
                Log.w("Updater", "Installation : $status ${intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)}")
                Updater.message = R.string.update_failed
            }
        }
    }
}
