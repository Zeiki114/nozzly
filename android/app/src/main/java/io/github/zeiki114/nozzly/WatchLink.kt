package io.github.zeiki114.nozzly

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp

/** Liaison avec l'app de la montre, via Garmin Connect. À utiliser sur le thread principal. */
class WatchLink(
    private val context: Context,
    private val onReady: () -> Unit,
    private val onRequest: () -> Unit,
) {
    private val iq = ConnectIQ.getInstance(context, ConnectIQ.IQConnectType.WIRELESS)
    private val app = IQApp(WATCH_APP_ID)
    private val listening = mutableSetOf<Long>()
    private var ready = false
    private var startedAt = 0L

    /** Permet d'ignorer les réponses d'une liaison déjà fermée. */
    private var session = 0

    var status = context.getString(R.string.garmin_connecting)
        private set

    fun start() {
        startedAt = SystemClock.elapsedRealtime()
        val id = ++session
        try {
            iq.initialize(context, false, object : ConnectIQ.ConnectIQListener {
                override fun onSdkReady() {
                    if (id != session) return
                    ready = true
                    status = context.getString(R.string.garmin_ready)
                    onReady()
                }

                override fun onInitializeError(error: ConnectIQ.IQSdkErrorStatus?) {
                    if (id == session) lost()
                }

                override fun onSdkShutDown() {
                    if (id == session) lost()
                }
            })
        } catch (e: Exception) {
            lost()
            Log.w(TAG, "initialize", e)
        }
    }

    fun send(message: Map<String, Any>, onDelivered: () -> Unit) {
        if (!ready) {
            // Garmin Connect a pu redémarrer : on rétablit la liaison.
            if (SystemClock.elapsedRealtime() - startedAt >= RESTART_INTERVAL) {
                stop()
                start()
            }
            return
        }
        try {
            val devices = iq.connectedDevices ?: emptyList()
            if (devices.isEmpty()) status = context.getString(R.string.watch_disconnected)
            for (device in devices) {
                if (device.deviceIdentifier !in listening) {
                    // La montre envoie un message quand l'app est ouverte ou qu'on appuie sur START.
                    iq.registerForAppEvents(device, app) { _, _, _, _ -> onRequest() }
                    listening.add(device.deviceIdentifier)
                }
                iq.sendMessage(device, app, message) { _, _, result ->
                    status = context.getString(R.string.watch_status, device.friendlyName, result.toString())
                    if (result == ConnectIQ.IQMessageStatus.SUCCESS) onDelivered()
                }
            }
        } catch (e: Exception) {
            lost()
            Log.w(TAG, "send", e)
        }
    }

    fun stop() {
        session++
        try {
            iq.unregisterAllForEvents()
        } catch (e: Exception) {
            Log.d(TAG, "unregister", e)
        }
        try {
            iq.shutdown(context)
        } catch (e: Exception) {
            Log.d(TAG, "shutdown", e)
        }
        lost()
    }

    private fun lost() {
        ready = false
        listening.clear()
        status = context.getString(R.string.garmin_unavailable)
    }

    private companion object {
        const val TAG = "WatchLink"
        const val RESTART_INTERVAL = 60_000L

        /** Doit rester identique à l'id de watch/manifest.xml. */
        const val WATCH_APP_ID = "7c1e5a90b3d24f68a1c79e042d5b8f36"
    }
}
