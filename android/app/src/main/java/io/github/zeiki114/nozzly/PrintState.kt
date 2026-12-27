package io.github.zeiki114.nozzly

import org.json.JSONObject

/** État de l'imprimante, reconstruit à partir des messages MQTT de Bambu. */
data class PrintState(
    val gcode: String = "",
    val pct: Int = 0,
    val left: Int = 0,
    val layer: Int = 0,
    val layers: Int = 0,
    val nozzle: Int = 0,
    val bed: Int = 0,
    val job: String = "",
    val printError: Long = 0,
    val hms: List<Pair<Long, Long>> = emptyList(),
) {
    /** L'imprimante peut n'envoyer que ce qui a changé : on garde donc le reste. */
    fun merge(p: JSONObject): PrintState = copy(
        gcode = p.optString("gcode_state", gcode),
        pct = p.optInt("mc_percent", pct).coerceIn(0, 100),
        left = p.optInt("mc_remaining_time", left),
        layer = p.optInt("layer_num", layer),
        layers = p.optInt("total_layer_num", layers),
        nozzle = p.optDouble("nozzle_temper", nozzle.toDouble()).toInt(),
        bed = p.optDouble("bed_temper", bed.toDouble()).toInt(),
        job = p.optString("subtask_name", job),
        printError = p.optLong("print_error", printError),
        hms = p.optJSONArray("hms")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                a.optJSONObject(i)?.let { it.optLong("attr") to it.optLong("code") }
            }
        } ?: hms,
    )

    /** Texte court du problème en cours, ou "" s'il n'y en a pas. */
    val problem: String
        get() {
            if (gcode == "IDLE" || gcode == "FINISH" || gcode == "") return ""
            if (printError != 0L) {
                return KNOWN[printError] ?: "Erreur %04X-%04X".format(printError ushr 16, printError and 0xFFFF)
            }
            // Gravité HMS : 1 = fatale, 2 = sérieuse, 3 = courante, 4 = information.
            val grave = hms.firstOrNull { (_, code) -> (code ushr 16) in 1L..2L }
            if (grave != null) {
                return "HMS %04X-%04X".format(grave.first ushr 16, grave.second and 0xFFFF)
            }
            return if (gcode == "FAILED") "Impression arrêtée" else ""
        }

    /** État simplifié, compris par la montre. */
    val state: String
        get() = when (gcode) {
            "PREPARE", "SLICING", "RUNNING" -> "printing"
            "PAUSE" -> if (problem.isEmpty()) "paused" else "error"
            "FAILED" -> "error"
            "FINISH" -> "finished"
            else -> "idle"
        }

    /** Message envoyé à la montre. Pour ajouter une donnée, l'ajouter ici. */
    fun toWatch(): Map<String, Any> = hashMapOf(
        "state" to state,
        "pct" to pct,
        "left" to left,
        "layer" to layer,
        "layers" to layers,
        "nozzle" to nozzle,
        "bed" to bed,
        "problem" to problem,
        "job" to job.take(40),
    )

    fun summary(): String = when (state) {
        "printing" -> "$pct % - reste ${duration(left)}"
        "paused" -> "$pct % - en pause"
        "error" -> "$pct % - $problem"
        "finished" -> "Impression terminée"
        else -> "Aucune impression en cours"
    }

    companion object {
        /** Codes d'erreur traduits. À compléter au fil des problèmes rencontrés. */
        val KNOWN = mapOf(
            0x07FF8011L to "Plus de filament",
            0x07008011L to "Plus de filament",
            0x03008004L to "Plus de filament",
        )

        fun duration(min: Int): String =
            if (min < 60) "$min min" else "%d h %02d".format(min / 60, min % 60)
    }
}

data class Alert(val title: String, val text: String)

/** Alerte à envoyer quand on passe de [old] à [new], ou null. */
fun alertFor(old: PrintState, new: PrintState): Alert? {
    // Premier message reçu : on ne sait pas ce qui vient de changer.
    if (old.gcode.isEmpty()) return null
    val job = new.job.ifEmpty { "Impression 3D" }
    return when {
        new.problem.isNotEmpty() && new.problem != old.problem ->
            Alert("Problème d'impression", "${new.problem} (${new.pct} %)")
        new.state == old.state -> null
        new.state == "paused" -> Alert("Impression en pause", "$job - ${new.pct} %")
        new.state == "finished" -> Alert("Impression terminée", job)
        new.state == "printing" && (old.state == "paused" || old.state == "error" && old.gcode == "PAUSE") ->
            Alert("Impression reprise", "$job - ${new.pct} %")
        new.state == "printing" -> Alert("Impression démarrée", job)
        else -> null
    }
}
