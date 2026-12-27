package io.github.zeiki114.nozzly

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import org.eclipse.paho.client.mqttv3.IMqttActionListener
import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.IMqttToken
import org.eclipse.paho.client.mqttv3.MqttAsyncClient
import org.eclipse.paho.client.mqttv3.MqttCallbackExtended
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject
import java.util.UUID

/** Suit l'imprimante en arrière-plan, envoie l'état à la montre et les alertes au téléphone. */
class TrackingService : Service(), MqttCallbackExtended {
    private val main = Handler(Looper.getMainLooper())
    private val account by lazy { Account(this) }
    private lateinit var watch: WatchLink
    private var client: MqttAsyncClient? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var stopped = false
    private var sessionExpired = false

    private var state = PrintState()
    private var lastSent: Map<String, Any>? = null
    private var lastSentAt = 0L
    private var lastFullRequestAt = 0L

    private val sendNow = Runnable { sendToWatch() }
    private val heartbeat = object : Runnable {
        override fun run() {
            sendToWatch()
            main.postDelayed(this, HEARTBEAT_MS)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_STICKY
        createChannels()
        try {
            val notification = ongoing("Connexion...")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(ONGOING_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(ONGOING_ID, notification)
            }
        } catch (e: Exception) {
            // Android peut refuser une relance automatique en arrière-plan.
            Log.w(TAG, "startForeground", e)
            stopSelf()
            return START_NOT_STICKY
        }
        if (!account.ready) {
            stopSelf()
            return START_NOT_STICKY
        }
        running = true
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nozzly:suivi")
            .apply { acquire() }
        watch = WatchLink(this) { main.post { sendToWatch() } }
        watch.start()
        main.postDelayed(heartbeat, HEARTBEAT_MS)
        connect()
        return START_STICKY
    }

    override fun onDestroy() {
        stopped = true
        main.removeCallbacksAndMessages(null)
        try { client?.disconnect() } catch (e: MqttException) { Log.d(TAG, "disconnect", e) }
        if (running) watch.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
        running = false
        if (!sessionExpired) info = "Suivi arrêté"
        super.onDestroy()
    }

    // --- Imprimante (MQTT) ---

    private fun connect() {
        if (stopped) return
        info = "Connexion au cloud Bambu..."
        try {
            val c = MqttAsyncClient(BROKER, "nozzly-" + UUID.randomUUID().toString().take(12), MemoryPersistence())
            client = c
            c.setCallback(this)
            val options = MqttConnectOptions().apply {
                userName = "u_" + account.userId
                password = account.token.toCharArray()
                isCleanSession = true
                isAutomaticReconnect = true
                keepAliveInterval = 60
                connectionTimeout = 20
            }
            c.connect(options, null, object : IMqttActionListener {
                override fun onSuccess(token: IMqttToken?) {}
                override fun onFailure(token: IMqttToken?, error: Throwable?) {
                    main.post { connectFailed(error) }
                }
            })
        } catch (e: MqttException) {
            connectFailed(e)
        }
    }

    private fun connectFailed(error: Throwable?) {
        if (stopped) return
        Log.w(TAG, "connect", error)
        val reason = (error as? MqttException)?.reasonCode ?: -1
        if (reason == MqttException.REASON_CODE_FAILED_AUTHENTICATION.toInt() ||
            reason == MqttException.REASON_CODE_NOT_AUTHORIZED.toInt()) {
            sessionExpired = true
            info = "Session Bambu expirée : déconnecte-toi puis reconnecte-toi"
            notifyAlert(Alert("Nozzly", "Reconnexion au compte Bambu nécessaire"))
            stopSelf()
            return
        }
        info = "Cloud Bambu injoignable, nouvel essai dans 30 s"
        main.postDelayed({ connect() }, 30_000)
    }

    override fun connectComplete(reconnect: Boolean, serverURI: String?) {
        main.post {
            val c = client ?: return@post
            if (stopped) {
                try { c.disconnect() } catch (e: MqttException) { Log.d(TAG, "disconnect", e) }
                return@post
            }
            info = "Connecté au cloud Bambu"
            try {
                c.subscribe("device/${account.serial}/report", 0)
                // État complet : pas plus d'une fois toutes les 5 min, pour ménager l'imprimante.
                val now = SystemClock.elapsedRealtime()
                if (state.gcode.isEmpty() || now - lastFullRequestAt > 5 * 60_000) {
                    lastFullRequestAt = now
                    c.publish("device/${account.serial}/request", PUSH_ALL.toByteArray(), 0, false)
                }
            } catch (e: MqttException) {
                Log.w(TAG, "subscribe", e)
            }
        }
    }

    override fun connectionLost(cause: Throwable?) {
        info = "Connexion perdue, reconnexion..."
    }

    override fun messageArrived(topic: String?, message: MqttMessage) {
        val print = runCatching { JSONObject(String(message.payload)).optJSONObject("print") }.getOrNull() ?: return
        if (print.optString("command") != "push_status") return
        main.post { if (!stopped) update(state.merge(print)) }
    }

    override fun deliveryComplete(token: IMqttDeliveryToken?) {}

    // --- Traitement ---

    private fun update(new: PrintState) {
        val old = state
        if (new == old) return
        state = new
        current = new
        alertFor(old, new)?.let { notifyAlert(it) }
        if (new.summary() != old.summary()) {
            notifications().notify(ONGOING_ID, ongoing(new.summary()))
        }

        // Montre : tout de suite si l'état change, sinon au plus toutes les 15 s.
        main.removeCallbacks(sendNow)
        val urgent = new.state != old.state || new.problem != old.problem
        val wait = lastSentAt + WATCH_INTERVAL_MS - SystemClock.elapsedRealtime()
        if (urgent || wait <= 0) {
            if (new.toWatch() != lastSent) sendToWatch()
        } else {
            main.postDelayed(sendNow, wait)
        }
    }

    private fun sendToWatch() {
        if (stopped || state.gcode.isEmpty()) return
        val message = state.toWatch()
        lastSent = message
        lastSentAt = SystemClock.elapsedRealtime()
        watch.send(message)
        watchInfo = watch.status
    }

    // --- Notifications ---

    private fun notifications() = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

    private fun createChannels() {
        notifications().createNotificationChannel(
            NotificationChannel(ONGOING, "Suivi en cours", NotificationManager.IMPORTANCE_LOW))
        notifications().createNotificationChannel(
            NotificationChannel(ALERTS, "Alertes d'impression", NotificationManager.IMPORTANCE_HIGH))
    }

    private fun builder(channel: String) = Notification.Builder(this, channel)
        .setSmallIcon(R.drawable.ic_notif)
        .setContentIntent(PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))

    private fun ongoing(text: String): Notification = builder(ONGOING)
        .setContentTitle(account.printerName.ifEmpty { "Nozzly" })
        .setContentText(text)
        .setOngoing(true)
        .setOnlyAlertOnce(true)
        .build()

    /** Garmin Connect recopie ces notifications sur la montre, qui vibre. */
    private fun notifyAlert(alert: Alert) {
        notifications().notify(ALERT_ID, builder(ALERTS)
            .setContentTitle(alert.title)
            .setContentText(alert.text)
            .setAutoCancel(true)
            .build())
    }

    companion object {
        private const val TAG = "TrackingService"
        private const val BROKER = "ssl://us.mqtt.bambulab.com:8883"
        private const val PUSH_ALL =
            """{"pushing":{"sequence_id":"0","command":"pushall","version":1,"push_target":1}}"""
        private const val WATCH_INTERVAL_MS = 15_000L
        private const val HEARTBEAT_MS = 5 * 60_000L
        private const val ONGOING = "suivi"
        private const val ALERTS = "alertes"
        private const val ONGOING_ID = 1
        private const val ALERT_ID = 2

        // Lus par l'écran de l'app.
        @Volatile var running = false
            private set
        @Volatile var info = "Suivi arrêté"
            private set
        @Volatile var watchInfo = ""
            private set
        @Volatile var current = PrintState()
            private set
    }
}
