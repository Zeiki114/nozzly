package io.github.zeiki114.nozzly

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

class CloudException(message: String) : Exception(message)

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
            throw CloudException("Bambu demande une étape de connexion non gérée (${r.optString("loginType")})")
        }
        return token
    }

    fun userId(token: String): String {
        val uid = call("/v1/design-user-service/my/preference", token).optString("uid")
        if (uid.isEmpty()) throw CloudException("Identifiant de compte introuvable")
        return uid
    }

    fun printers(token: String): List<Printer> {
        val a = call("/v1/iot-service/api/user/bind", token).optJSONArray("devices") ?: return emptyList()
        return (0 until a.length()).map { a.getJSONObject(it) }
            .map { Printer(it.getString("dev_id"), it.optString("name", "Imprimante")) }
    }

    private fun call(path: String, token: String? = null, body: JSONObject? = null): JSONObject {
        val c = URL(API + path).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 15_000
            c.readTimeout = 15_000
            c.setRequestProperty("Accept", "application/json")
            c.setRequestProperty("User-Agent", "Nozzly/0.1")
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
            throw CloudException(when {
                text.contains("cloudflare", ignoreCase = true) -> "Accès bloqué par la protection du site Bambu (HTTP $status)"
                status == 400 && json.optInt("code") == 1 -> "Code expiré, demande-en un nouveau"
                status == 400 && json.optInt("code") == 2 -> "Code incorrect"
                status == 401 -> "Session expirée, reconnecte-toi"
                status == 429 -> "Trop de demandes, réessaie plus tard"
                else -> "Erreur Bambu HTTP $status"
            })
        } finally {
            c.disconnect()
        }
    }
}
