package io.github.zeiki114.nozzly

import android.content.Context
import android.util.Log
import com.garmin.android.connectiq.ConnectIQ
import com.garmin.android.connectiq.IQApp

/** Liaison avec l'app de la montre, via Garmin Connect. À utiliser sur le thread principal. */
class WatchLink(private val context: Context, private val onRefresh: () -> Unit) {
    private val iq = ConnectIQ.getInstance(context, ConnectIQ.IQConnectType.WIRELESS)
    private val app = IQApp(WATCH_APP_ID)
    private val listening = mutableSetOf<Long>()
    private var ready = false

    var status = "Connexion à Garmin Connect..."
        private set

    fun start() {
        try {
            iq.initialize(context, false, object : ConnectIQ.ConnectIQListener {
                override fun onSdkReady() {
                    ready = true
                    status = "Garmin Connect prêt"
                    onRefresh()
                }

                override fun onInitializeError(error: ConnectIQ.IQSdkErrorStatus?) {
                    status = "Garmin Connect indisponible ($error)"
                }

                override fun onSdkShutDown() {
                    ready = false
                }
            })
        } catch (e: Exception) {
            status = "Garmin Connect indisponible"
            Log.w(TAG, "initialize", e)
        }
    }

    fun send(message: Map<String, Any>) {
        if (!ready) return
        try {
            val devices = iq.connectedDevices ?: emptyList()
            if (devices.isEmpty()) status = "Montre non connectée"
            for (device in devices) {
                if (listening.add(device.deviceIdentifier)) {
                    // La montre envoie un message quand on ouvre l'app ou qu'on appuie sur START.
                    iq.registerForAppEvents(device, app) { _, _, _, _ -> onRefresh() }
                }
                iq.sendMessage(device, app, message) { _, _, result ->
                    status = "Montre ${device.friendlyName} : $result"
                }
            }
        } catch (e: Exception) {
            status = "Envoi à la montre impossible"
            Log.w(TAG, "send", e)
        }
    }

    fun stop() {
        try {
            iq.unregisterAllForEvents()
            iq.shutdown(context)
        } catch (e: Exception) {
            Log.w(TAG, "shutdown", e)
        }
    }

    private companion object {
        const val TAG = "WatchLink"

        /** Doit rester identique à l'id de watch/manifest.xml. */
        const val WATCH_APP_ID = "7c1e5a90b3d24f68a1c79e042d5b8f36"
    }
}
