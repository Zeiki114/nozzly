package io.github.zeiki114.nozzly

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingPolicyTest {
    private val printing = PrintState(gcode = "RUNNING", pct = 40, left = 60, nozzle = 220)
    private val minute = 60_000L

    private fun send(now: PrintState, elapsed: Long, live: Boolean = false, delivered: Boolean = true) =
        TrackingPolicy.shouldSend(printing, now, elapsed, live, delivered)

    private fun stop(active: Boolean, sinceActive: Long = 0, sinceData: Long = 0, auto: Boolean = false) =
        TrackingPolicy.shouldStop(active, sinceActive, sinceData, auto)

    @Test fun unChangementDEtatPartToutDeSuite() {
        assertTrue(TrackingPolicy.shouldSend(null, printing, 0, false, true))
        assertTrue(send(printing.copy(gcode = "PAUSE"), 0))
        assertTrue(send(printing.copy(gcode = "FINISH"), 0))
        assertTrue(send(printing.copy(printError = 0x07FF8011), 0))
    }

    @Test fun laTemperatureNeReveillePasLaMontre() {
        assertFalse(send(printing.copy(nozzle = 221), 5 * minute))
        assertTrue(send(printing.copy(nozzle = 221), 15_000, live = true))
    }

    @Test fun auPlusUnMessageParMinuteAppFermee() {
        assertFalse(send(printing.copy(pct = 41), minute - 1))
        assertTrue(send(printing.copy(pct = 41), minute))
        assertTrue(send(printing, 10 * minute))
    }

    @Test fun plusAucunMessageApresLaFin() {
        val done = printing.copy(gcode = "FINISH")
        assertFalse(TrackingPolicy.shouldSend(done, done, 60 * minute, false, true))
    }

    @Test fun unMessageNonRecuEstRenvoye() {
        val done = printing.copy(gcode = "FINISH")
        assertFalse(TrackingPolicy.shouldSend(done, done, minute - 1, false, false))
        assertTrue(TrackingPolicy.shouldSend(done, done, minute, false, false))
    }

    @Test fun arretAutomatique() {
        assertFalse(stop(active = false, sinceActive = 29 * minute))
        assertTrue(stop(active = false, sinceActive = 30 * minute))
        assertFalse(stop(active = true, sinceData = 60 * minute))
        assertTrue(stop(active = true, sinceData = 180 * minute))
    }

    @Test fun arretPlusRapideAvecLeDemarrageAutomatique() {
        assertFalse(stop(active = false, sinceActive = 9 * minute, auto = true))
        assertTrue(stop(active = false, sinceActive = 10 * minute, auto = true))
        assertFalse(stop(active = true, sinceActive = 10 * minute, auto = true))
    }

    @Test fun delaiEntreDeuxEssais() {
        assertEquals(5_000L, TrackingPolicy.retryDelay(0))
        assertEquals(10_000L, TrackingPolicy.retryDelay(1))
        assertEquals(5 * minute, TrackingPolicy.retryDelay(50))
    }
}
