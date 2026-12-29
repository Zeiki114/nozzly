package io.github.zeiki114.nozzly

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Vérifie l'imprimante dès que Bambu Handy envoie une notification.
 * Seule l'app d'origine est regardée : le contenu des notifications n'est jamais lu.
 */
class HandyListener : NotificationListenerService() {
    private val busy = AtomicBoolean()
    @Volatile private var checkedAt: Long? = null

    override fun onNotificationPosted(notification: StatusBarNotification) {
        if (notification.packageName != HANDY || TrackingService.running || !AutoStart.active(this)) return
        val last = checkedAt
        if (last != null && SystemClock.elapsedRealtime() - last < MIN_GAP) return
        if (!busy.compareAndSet(false, true)) return
        val lock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nozzly:notification")
        lock.acquire(90_000)
        thread {
            try {
                // Bambu Lab peut annoncer l'impression un peu après la notification.
                for (wait in DELAYS) {
                    Thread.sleep(wait)
                    if (TrackingService.running) break
                    try {
                        AutoStart.check(this)
                    } catch (e: Exception) {
                        Log.w("HandyListener", "vérification", e)
                    }
                }
            } finally {
                checkedAt = SystemClock.elapsedRealtime()
                busy.set(false)
                if (lock.isHeld) lock.release()
            }
        }
    }

    companion object {
        private const val HANDY = "bbl.intl.bambulab.com"
        private const val MIN_GAP = 2 * 60_000L
        private val DELAYS = longArrayOf(0, 5_000, 10_000, 15_000, 20_000)

        fun enabled(context: Context): Boolean =
            (Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners") ?: "")
                .split(':').any { ComponentName.unflattenFromString(it)?.packageName == context.packageName }

        /** Écran d'Android où autoriser l'accès aux notifications. */
        fun settings(context: Context): Intent =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(
                    Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                    ComponentName(context, HandyListener::class.java).flattenToString())
            } else {
                Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            }
    }
}
