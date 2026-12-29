package io.github.zeiki114.nozzly

import org.json.JSONObject
import java.util.Locale

/** Problème à afficher : un texte traduit et, si besoin, le code de Bambu Lab. */
data class Problem(val text: Int, val code: String = "")

/** État de l'imprimante, reconstruit à partir des messages MQTT de Bambu Lab. */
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

    /** Vrai tant qu'une impression est en cours, même en pause. */
    val active: Boolean get() = gcode in ACTIVE

    /** Problème en cours, ou null. */
    val problem: Problem?
        get() {
            if (gcode == "IDLE" || gcode == "FINISH" || gcode == "") return null
            if (printError != 0L) {
                return KNOWN[printError] ?: Problem(R.string.problem_error, code(printError ushr 16, printError))
            }
            // Gravité HMS : 1 = fatale, 2 = sérieuse, 3 = courante, 4 = information.
            val grave = hms.firstOrNull { (_, code) -> (code ushr 16) in 1L..2L }
            if (grave != null) return Problem(R.string.problem_hms, code(grave.first ushr 16, grave.second))
            return if (gcode == "FAILED") Problem(R.string.problem_stopped) else null
        }

    /** État simplifié, compris par la montre. */
    val state: String
        get() = when (gcode) {
            "PREPARE", "SLICING", "RUNNING" -> "printing"
            "PAUSE" -> if (problem == null) "paused" else "error"
            "FAILED" -> "error"
            "FINISH" -> "finished"
            else -> "idle"
        }

    /**
     * Message envoyé à la montre. Pour ajouter une donnée, l'ajouter ici.
     * [age] : secondes écoulées depuis le dernier message de l'imprimante.
     */
    fun toWatch(problemText: String, age: Int): Map<String, Any> = hashMapOf(
        "state" to state,
        "pct" to pct,
        "left" to left,
        "layer" to layer,
        "layers" to layers,
        "nozzle" to nozzle,
        "bed" to bed,
        "problem" to problemText,
        "job" to job.take(40),
        "age" to age,
    )

    companion object {
        private val ACTIVE = setOf("PREPARE", "SLICING", "RUNNING", "PAUSE")

        /** Codes d'erreur traduits. À compléter au fil des problèmes rencontrés. */
        private val KNOWN = mapOf(
            0x07FF8011L to Problem(R.string.problem_filament),
            0x07008011L to Problem(R.string.problem_filament),
            0x03008004L to Problem(R.string.problem_filament),
        )

        private fun code(high: Long, low: Long) =
            "%04X-%04X".format(Locale.ROOT, high and 0xFFFF, low and 0xFFFF)

        fun duration(min: Int): String =
            if (min < 60) "$min min" else "%d h %02d".format(Locale.ROOT, min / 60, min % 60)
    }
}
