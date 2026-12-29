package io.github.zeiki114.nozzly

import java.io.IOException
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Sert l'état de l'impression à la montre, qui vient le lire à travers Garmin Connect.
 * Complète les messages de [WatchLink], que certaines versions de Garmin Connect ne transmettent pas.
 *
 * Accessible uniquement depuis le téléphone, en lecture seule.
 * [body] : état en JSON, ou null s'il n'est pas encore connu. Appelé hors du thread principal.
 */
class StateServer(private val port: Int = PORT, private val body: () -> String?) {
    @Volatile private var socket: ServerSocket? = null

    /** Port réellement ouvert. */
    val localPort: Int get() = socket?.localPort ?: 0

    @Throws(IOException::class)
    fun start() {
        val server = ServerSocket()
        try {
            server.reuseAddress = true
            server.bind(InetSocketAddress(InetAddress.getByName(HOST), port))
        } catch (e: IOException) {
            server.close()
            throw e
        }
        socket = server
        thread(name = "nozzly-serveur", isDaemon = true) {
            while (!server.isClosed) {
                try {
                    server.accept().use { answer(it) }
                } catch (e: IOException) {
                    // Requête interrompue, ou serveur arrêté : la boucle vérifie.
                }
            }
        }
    }

    fun stop() {
        try {
            socket?.close()
        } catch (e: IOException) {
            // Déjà fermé.
        }
        socket = null
    }

    private fun answer(client: Socket) {
        client.soTimeout = 3_000
        val input = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
        val request = input.readLine() ?: return
        var host = ""
        while (true) {
            val line = input.readLine() ?: return
            if (line.isEmpty()) break
            if (line.startsWith("Host:", ignoreCase = true)) host = line.substring(5).trim()
        }
        // Le nom d'hôte est vérifié pour qu'un site web ne puisse pas lire l'état.
        val known = host.substringBefore(':') in setOf(HOST, "localhost")
        val path = request.split(' ').getOrElse(1) { "" }.substringBefore('?')
        val json = if (known && request.startsWith("GET ") && path == PATH) body() else null
        val status = when {
            json != null -> "200 OK"
            known && path == PATH -> "503 Service Unavailable"
            else -> "404 Not Found"
        }
        val content = (json ?: "{}").toByteArray()
        // Garmin Connect a besoin de Content-Length.
        val header = "HTTP/1.1 $status\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${content.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "Connection: close\r\n\r\n"
        client.getOutputStream().run {
            write(header.toByteArray() + content)
            flush()
        }
    }

    companion object {
        const val HOST = "127.0.0.1"

        /** Port et chemin : doivent rester identiques à STATE_URL, côté montre. */
        const val PORT = 47165
        const val PATH = "/state"
    }
}
