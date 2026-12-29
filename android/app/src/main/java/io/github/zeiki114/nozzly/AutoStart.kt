package io.github.zeiki114.nozzly

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import kotlin.concurrent.thread

/**
 * Lance le suivi quand une impression commence.
 * Entre deux impressions, l'app ne reste ni ouverte ni connectée : elle interroge brièvement Bambu Lab.
 */
class AutoStart : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        if (!schedule(app) || TrackingService.running) return
        val pending = goAsync()
        thread {
            try {
                check(app)
            } catch (e: Exception) {
                // Sans réseau ou si Android refuse le lancement : on réessaie à la prochaine vérification.
                Log.w(TAG, "vérification", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "AutoStart"
        const val EXTRA_AUTO = "auto"

        /** Téléphone déjà réveillé : la vérification ne coûte presque rien. */
        private const val AWAKE_INTERVAL = 2 * 60_000L

        /** Téléphone en veille : chaque vérification le réveille quelques secondes. */
        private const val ASLEEP_INTERVAL = 10 * 60_000L

        /** Heure de la dernière vérification réussie, 0 si aucune. */
        @Volatile var checkedAt = 0L
            private set

        /** Android ne laisse démarrer le suivi en arrière-plan que sans restriction de batterie. */
        fun allowed(context: Context): Boolean =
            (context.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .isIgnoringBatteryOptimizations(context.packageName)

        /** Le démarrage automatique est-il possible ? */
        fun active(context: Context): Boolean {
            val account = Account(context)
            return account.ready && !account.sessionExpired && allowed(context)
        }

        /** Lance le suivi si une impression est en cours. Bloque : à appeler hors du thread principal. */
        fun check(context: Context) {
            val account = Account(context)
            val printing = try {
                BambuCloud.isPrinting(account.token, account.serial)
            } catch (e: CloudException) {
                if (e.text != R.string.session_expired) throw e
                account.sessionExpired = true
                // Le suivi prévient la montre, puis s'arrête.
                start(context)
                return
            }
            checkedAt = System.currentTimeMillis()
            if (!printing) account.skipPrint = false
            else if (!account.skipPrint && !TrackingService.running) start(context)
        }

        private fun start(context: Context) {
            context.startForegroundService(Intent(context, TrackingService::class.java).putExtra(EXTRA_AUTO, true))
        }

        /** Vérifie maintenant, puis régulièrement. */
        fun checkNow(context: Context) = context.sendBroadcast(Intent(context, AutoStart::class.java))

        /** Prévoit la prochaine vérification. Renvoie false si le démarrage automatique est inactif. */
        fun schedule(context: Context): Boolean {
            val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val awake = alarm(context, 0)
            val asleep = alarm(context, 1)
            if (!active(context)) {
                alarms.cancel(awake)
                alarms.cancel(asleep)
                return false
            }
            val now = SystemClock.elapsedRealtime()
            alarms.set(AlarmManager.ELAPSED_REALTIME, now + AWAKE_INTERVAL, awake)
            alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, now + ASLEEP_INTERVAL, asleep)
            return true
        }

        private fun alarm(context: Context, id: Int) = PendingIntent.getBroadcast(
            context, id, Intent(context, AutoStart::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    }
}
