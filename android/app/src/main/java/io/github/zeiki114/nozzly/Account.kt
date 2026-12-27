package io.github.zeiki114.nozzly

import android.content.Context

/** Compte et imprimante choisis, gardés dans l'espace privé de l'app sur le téléphone. */
class Account(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("compte", Context.MODE_PRIVATE)

    val token: String get() = prefs.getString("token", "") ?: ""
    val userId: String get() = prefs.getString("userId", "") ?: ""
    val serial: String get() = prefs.getString("serial", "") ?: ""
    val printerName: String get() = prefs.getString("printerName", "") ?: ""
    val ready: Boolean get() = token.isNotEmpty() && userId.isNotEmpty() && serial.isNotEmpty()

    fun save(token: String, userId: String, printer: Printer) {
        prefs.edit()
            .putString("token", token)
            .putString("userId", userId)
            .putString("serial", printer.serial)
            .putString("printerName", printer.name)
            .apply()
    }

    fun clear() = prefs.edit().clear().apply()
}
