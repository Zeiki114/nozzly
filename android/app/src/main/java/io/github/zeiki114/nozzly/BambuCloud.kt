package io.github.zeiki114.nozzly

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Erreur à afficher : un texte traduit et, si besoin, un détail. */
class CloudException(val text: Int, val detail: String = "") : Exception()

data class Printer(val serial: String, val name: String)

/**
 * Accès au compte Bambu Lab (API non officielle).
 * Connexion par code reçu par e-mail : l'app ne demande jamais le mot de passe.
 * Ces fonctions bloquent : les appeler hors du thread principal.
 */
object BambuCloud {
    private const val API = "https://api.bambulab.com"

    fun sendCode(email: String) {
        call("/v1/user-service/user/sendemail/code", body = JSONObject()
            .put("email", email).put("type", "codeLogin"))
    }

    /** Renvoie le jeton d'accès (valable environ 3 mois). */
    fun login(email: String, code: String): String {
        val r = call("/v1/user-service/user/login", body = JSONObject()
            .put("account", email).put("code", code))
        val token = r.optString("accessToken")
        if (token.isEmpty()) {
            throw CloudException(R.string.error_login_step, r.optString("loginType"))
        }
        return token
    }

    fun userId(token: String): String {
        val uid = call("/v1/design-user-service/my/preference", token).optString("uid")
        if (uid.isEmpty()) throw CloudException(R.string.error_account)
        return uid
    }

    fun printers(token: String): List<Printer> {
        val a = call("/v1/iot-service/api/user/bind", token).optJSONArray("devices") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }
            .map { Printer(it.getString("dev_id"), it.optString("name", "Bambu Lab")) }
    }

    /** Une impression est-elle en cours sur l'imprimante [serial] ? */
    fun isPrinting(token: String, serial: String): Boolean =
        isPrinting(call("/v1/iot-service/api/user/bind", token), serial)

    fun isPrinting(answer: JSONObject, serial: String): Boolean {
        val a = answer.optJSONArray("devices") ?: return false
        val printer = (0 until a.length()).map { a.getJSONObject(it) }.find { it.optString("dev_id") == serial }
        return PrintState(gcode = printer?.optString("print_status") ?: "").active
    }

    private fun call(path: String, token: String? = null, body: JSONObject? = null): JSONObject {
        val c = URL(API + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "Nozzly/0.2.3")
            if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Content-Type", "application/json")
                c.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = c.responseCode
            val stream = if (status < 400) c.inputStream else c.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
            val json = runCatching { JSONObject(text) }.getOrDefault(JSONObject())
            if (status < 400) return json
            throw when {
                text.contains("cloudflare", ignoreCase = true) -> CloudException(R.string.error_blocked, "$status")
                status == 400 && json.optInt("code") == 1 -> CloudException(R.string.error_code_expired)
                status == 400 && json.optInt("code") == 2 -> CloudException(R.string.error_code_wrong)
                status == 401 -> CloudException(R.string.session_expired)
                status == 429 -> CloudException(R.string.error_too_many)
                else -> CloudException(R.string.error_http, "$status")
            }
        } finally {
            c.disconnect()
        }
    }
}
