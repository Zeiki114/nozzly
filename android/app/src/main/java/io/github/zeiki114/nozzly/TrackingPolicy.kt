package io.github.zeiki114.nozzly

/** Règles qui limitent la consommation de la montre et du téléphone. Durées en millisecondes. */
object TrackingPolicy {
    /** Nozzly est ouverte sur la montre. */
    const val LIVE_INTERVAL = 15_000L

    /** Nozzly est fermée : chaque message réveille la montre. */
    const val CLOSED_INTERVAL = 60_000L
    const val HEARTBEAT = 10 * 60_000L

    const val STOP_WITHOUT_PRINT = 30 * 60_000L

    /** Le suivi redémarrera seul : inutile de garder le téléphone éveillé plus longtemps. */
    const val STOP_WITHOUT_PRINT_AUTO = 10 * 60_000L
    const val STOP_WITHOUT_DATA = 3 * 60 * 60_000L

    /** [delivered] : la montre a bien reçu le dernier message. */
    fun shouldSend(sent: PrintState?, now: PrintState, elapsed: Long, live: Boolean, delivered: Boolean): Boolean {
        if (sent == null || now.state != sent.state || now.problem != sent.problem) return true
        if (!delivered && elapsed >= CLOSED_INTERVAL) return true
        if (live) return now != sent && elapsed >= LIVE_INTERVAL
        if (!now.active) return false
        return now.pct != sent.pct && elapsed >= CLOSED_INTERVAL || elapsed >= HEARTBEAT
    }

    /** [auto] : le démarrage automatique est actif. */
    fun shouldStop(active: Boolean, sinceActive: Long, sinceData: Long, auto: Boolean): Boolean {
        val limit = if (auto) STOP_WITHOUT_PRINT_AUTO else STOP_WITHOUT_PRINT
        return !active && sinceActive >= limit || sinceData >= STOP_WITHOUT_DATA
    }

    /** 5 s, 10 s, 20 s... jusqu'à 5 min. */
    fun retryDelay(attempt: Int): Long = (5_000L shl attempt.coerceIn(0, 6)).coerceAtMost(5 * 60_000L)
}
