package io.github.zeiki114.nozzly

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PrintStateTest {
    private val running = PrintState().merge(
        JSONObject("""{"gcode_state":"RUNNING","mc_percent":42,"mc_remaining_time":75,"layer_num":10,"total_layer_num":50,"nozzle_temper":219.8,"subtask_name":"Cube"}""")
    )

    @Test fun unMessagePartielGardeLeReste() {
        val s = running.merge(JSONObject("""{"mc_percent":43}"""))
        assertEquals(43, s.pct)
        assertEquals(75, s.left)
        assertEquals("printing", s.state)
        assertEquals("43 % - reste 1 h 15", s.summary())
    }

    @Test fun problemeDeFilament() {
        val s = running.merge(JSONObject("""{"gcode_state":"PAUSE","print_error":${0x07FF8011}}"""))
        assertEquals("error", s.state)
        assertEquals("Plus de filament", s.problem)
        assertEquals("Problème d'impression", alertFor(running, s)!!.title)
        assertEquals("Impression reprise", alertFor(s, running)!!.title)
    }

    @Test fun codeInconnuAffiche() {
        val s = running.merge(JSONObject("""{"print_error":${0x03001234}}"""))
        assertEquals("Erreur 0300-1234", s.problem)
    }

    @Test fun hmsInformatifIgnore() {
        val s = running.merge(JSONObject("""{"hms":[{"attr":50331648,"code":${4 shl 16}}]}"""))
        assertEquals("", s.problem)
    }

    @Test fun alertesDebutEtFin() {
        val idle = PrintState(gcode = "IDLE")
        assertNull(alertFor(PrintState(), running))
        assertEquals("Impression démarrée", alertFor(idle, running)!!.title)
        assertEquals("Impression terminée", alertFor(running, running.copy(gcode = "FINISH"))!!.title)
        assertNull(alertFor(running, running.copy(pct = 50)))
    }
}
