package io.github.zeiki114.nozzly

import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.Socket

class StateServerTest {
    private var body: String? = null
    private val server = StateServer(port = 0) { body }.apply { start() }

    @After fun arret() = server.stop()

    private fun get(path: String, host: String = "127.0.0.1:47165"): String =
        Socket(StateServer.HOST, server.localPort).use {
            it.soTimeout = 5_000
            it.getOutputStream().write("GET $path HTTP/1.1\r\nHost: $host\r\n\r\n".toByteArray())
            it.getInputStream().readBytes().toString(Charsets.UTF_8)
        }

    @Test fun laMontreLitLEtat() {
        val state = PrintState(gcode = "RUNNING", pct = 42, left = 75, job = "Pièce")
        body = JSONObject(state.toWatch("", 3)).toString()
        repeat(3) {
            val (header, content) = get("/state").split("\r\n\r\n", limit = 2)
            assertTrue(header.startsWith("HTTP/1.1 200 "))
            assertTrue(header.contains("Content-Length: ${content.toByteArray().size}"))
            val json = JSONObject(content)
            assertEquals("printing", json.getString("state"))
            assertEquals(42, json.getInt("pct"))
            assertEquals(3, json.getInt("age"))
            assertEquals("Pièce", json.getString("job"))
        }
    }

    @Test fun etatPasEncoreConnu() = assertTrue(get("/state").startsWith("HTTP/1.1 503 "))

    @Test fun autresDemandesRefusees() {
        body = "{\"pct\":42}"
        assertTrue(get("/").startsWith("HTTP/1.1 404 "))
        val other = get("/state", host = "exemple.com:47165")
        assertTrue(other.startsWith("HTTP/1.1 404 "))
        assertTrue(!other.contains("42"))
    }
}
