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
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttException
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import kotlin.concurrent.thread

/** Suit l'imprimante en arrière-plan et envoie son état à la montre. */
class TrackingService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val account by lazy { Account(this) }
    private lateinit var watch: WatchLink
    private val server = StateServer {
        stateForWatch()?.let {
            watchReadAt = System.currentTimeMillis()
            JSONObject(it).toString()
        }
    }
    private var client: MqttAsyncClient? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private var stopped = false
    private var stopReason = ""
    @Volatile private var sessionExpired = false
    private var attempt = 0
    private var startedByCheck = false
    private var sawPrint = false

    @Volatile private var state = PrintState()
    private var sent: PrintState? = null
    private var delivered = true

    // Instants, en temps écoulé depuis le démarrage du téléphone.
    private var sentAt = 0L
    @Volatile private var dataAt = 0L
    private var activeAt = 0L
    private var liveUntil = 0L
    private var fullRequestAt: Long? = null

    private val fullRequest = Runnable { requestFullState() }
    private val tick = object : Runnable {
        override fun run() {
            if (check()) main.postDelayed(this, TICK)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_STICKY
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(NOTIFICATION_ID, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
            } else {
                startForeground(NOTIFICATION_ID, notification())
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
        startedByCheck = intent?.getBooleanExtra(AutoStart.EXTRA_AUTO, false) ?: false
        AutoStart.schedule(this)
        current = state
        watchInfo = ""
        watchReadAt = 0
        dataAt = now()
        activeAt = now()
        wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nozzly:suivi")
            .apply { acquire() }
        watch = WatchLink(
            this,
            onReady = { main.post { sendToWatch() } },
            onRequest = {
                main.post {
                    liveUntil = now() + LIVE_DURATION
                    sendToWatch()
                }
            },
        )
        watch.start()
        try {
            server.start()
        } catch (e: IOException) {
            Log.w(TAG, "serveur", e)
        }
        main.postDelayed(tick, TICK)
        connect()
        return START_STICKY
    }

    override fun onDestroy() {
        stopped = true
        main.removeCallbacksAndMessages(null)
        client?.let { discard(it) }
        client = null
        server.stop()
        if (running) watch.stop()
        wakeLock?.let { if (it.isHeld) it.release() }
        running = false
        info = stopReason
        AutoStart.schedule(this)
        super.onDestroy()
    }

    // --- Imprimante (MQTT) ---

    private fun connect() {
        if (stopped) return
        info = getString(R.string.cloud_connecting)
        try {
            val c = MqttAsyncClient(BROKER, "nozzly-" + UUID.randomUUID().toString().take(12), MemoryPersistence())
            client = c
            c.setCallback(object : MqttCallback {
                override fun connectionLost(cause: Throwable?) {
                    main.post { if (c === client) retry(cause) }
                }

                override fun messageArrived(topic: String?, message: MqttMessage) {
                    val print = runCatching { JSONObject(String(message.payload)).optJSONObject("print") }
                        .getOrNull() ?: return
                    if (print.optString("command") != "push_status") return
                    main.post { if (c === client) update(state.merge(print)) }
                }

                override fun deliveryComplete(token: IMqttDeliveryToken?) {}
            })
            val options = MqttConnectOptions().apply {
                userName = "u_" + account.userId
                password = account.token.toCharArray()
                isCleanSession = true
                keepAliveInterval = 60
                connectionTimeout = 20
            }
            c.connect(options, null, object : IMqttActionListener {
                override fun onSuccess(token: IMqttToken?) {
                    if (stopped) discard(c) else main.post { if (c === client) connected(c) else discard(c) }
                }

                override fun onFailure(token: IMqttToken?, error: Throwable?) {
                    main.post { if (c === client) retry(error) }
                }
            })
        } catch (e: MqttException) {
            retry(e)
        }
    }

    private fun connected(c: MqttAsyncClient) {
        attempt = 0
        info = getString(R.string.cloud_connected)
        try {
            c.subscribe("device/${account.serial}/report", 0)
        } catch (e: MqttException) {
            retry(e)
            return
        }
        requestFullState()
    }

    /** Chaque nouvelle tentative repasse par connect() : une session expirée est donc toujours détectée. */
    private fun retry(error: Throwable?) {
        if (stopped || sessionExpired) return
        Log.w(TAG, "connexion", error)
        client?.let { discard(it) }
        client = null
        val reason = (error as? MqttException)?.reasonCode
        if (reason == MqttException.REASON_CODE_FAILED_AUTHENTICATION.toInt() ||
            reason == MqttException.REASON_CODE_NOT_AUTHORIZED.toInt()) {
            sessionExpired = true
            account.sessionExpired = true
            stopReason = getString(R.string.session_expired)
            info = stopReason
            sendToWatch()
            // Laisse le temps à la montre de l'apprendre.
            main.postDelayed({ stopSelf() }, 45_000)
            return
        }
        info = getString(R.string.cloud_retry)
        main.postDelayed({ connect() }, TrackingPolicy.retryDelay(attempt++))
    }

    /** Demande un état complet : au plus une fois toutes les 5 min, pour ménager l'imprimante. */
    private fun requestFullState() {
        val c = client ?: return
        if (!c.isConnected) return
        main.removeCallbacks(fullRequest)
        val wait = fullRequestAt?.let { it + FULL_REQUEST_INTERVAL - now() } ?: 0
        if (wait > 0) {
            main.postDelayed(fullRequest, wait)
            return
        }
        try {
            c.publish("device/${account.serial}/request", PUSH_ALL.toByteArray(), 0, false)
            fullRequestAt = now()
        } catch (e: MqttException) {
            Log.w(TAG, "publish", e)
        }
    }

    private fun discard(c: MqttAsyncClient) {
        thread {
            runCatching { c.disconnect().waitForCompletion(2_000) }
            runCatching { c.close(true) }
        }
    }

    // --- Suivi ---

    private fun update(new: PrintState) {
        dataAt = now()
        state = new
        current = new
        if (new.active) {
            activeAt = dataAt
            sawPrint = true
        }
        sendIfUseful()
    }

    /** Contrôle régulier. Renvoie false si le suivi s'arrête. */
    private fun check(): Boolean {
        if (sessionExpired) return false
        if (TrackingPolicy.shouldStop(state.active, now() - activeAt, now() - dataAt, AutoStart.allowed(this))) {
            // Bambu Lab annonce une impression que l'imprimante dément : ne pas relancer en boucle.
            if (startedByCheck && !sawPrint && state.gcode.isNotEmpty()) account.skipPrint = true
            stopReason = getString(R.string.auto_stopped)
            stopSelf()
            return false
        }
        // Plus de nouvelles de l'imprimante : on vérifie son état.
        if (now() - dataAt >= FULL_REQUEST_INTERVAL) requestFullState()
        sendIfUseful()
        return true
    }

    private fun sendIfUseful() {
        if (sessionExpired || state.gcode.isEmpty()) return
        if (TrackingPolicy.shouldSend(sent, state, now() - sentAt, now() < liveUntil, delivered)) sendToWatch()
    }

    private fun sendToWatch() {
        if (stopped) return
        val message = stateForWatch() ?: return
        sent = state
        sentAt = now()
        delivered = false
        watch.send(message) { main.post { delivered = true } }
        watchInfo = watch.status
    }

    /** État à transmettre à la montre, ou null s'il n'est pas encore connu. */
    private fun stateForWatch(): Map<String, Any>? {
        val s = state
        if (s.gcode.isEmpty() && !sessionExpired) return null
        val problem = if (sessionExpired) Problem(R.string.problem_session) else s.problem
        val text = problem?.let { getString(it.text, it.code) } ?: ""
        return s.toWatch(text, ((now() - dataAt) / 1000).toInt())
    }

    private fun now() = SystemClock.elapsedRealtime()

    /**
     * Android exige une notification pour un service au premier plan. L'app ne demande pas le droit
     * d'en afficher : à partir d'Android 13, celle-ci reste donc invisible.
     */
    private fun notification(): Notification {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).run {
            // Canal des alertes de la version 0.1.
            deleteNotificationChannel("alertes")
            createNotificationChannel(
                NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_MIN))
        }
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(getString(R.string.channel))
            .setContentIntent(PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
    }

    companion object {
        private const val TAG = "TrackingService"
        private const val BROKER = "ssl://us.mqtt.bambulab.com:8883"
        private const val PUSH_ALL =
            """{"pushing":{"sequence_id":"0","command":"pushall","version":1,"push_target":1}}"""
        private const val TICK = 15_000L
        private const val LIVE_DURATION = 2 * 60_000L
        private const val FULL_REQUEST_INTERVAL = 5 * 60_000L
        private const val CHANNEL = "suivi"
        private const val NOTIFICATION_ID = 1

        // Lus par l'écran de l'app.
        @Volatile var running = false
            private set
        @Volatile var info = ""
            private set
        @Volatile var watchInfo = ""
            private set

        /** Heure de la dernière lecture par la montre, 0 si aucune. */
        @Volatile var watchReadAt = 0L
            private set
        @Volatile var current = PrintState()
            private set

        fun clearInfo() {
            info = ""
        }
    }
}
