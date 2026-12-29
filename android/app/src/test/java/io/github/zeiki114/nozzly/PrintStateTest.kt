package io.github.zeiki114.nozzly

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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
        assertNull(s.problem)
    }

    @Test fun problemeDeFilament() {
        val s = running.merge(JSONObject("""{"gcode_state":"PAUSE","print_error":${0x07FF8011}}"""))
        assertEquals("error", s.state)
        assertEquals(Problem(R.string.problem_filament), s.problem)
        assertTrue(s.active)
    }

    @Test fun codeInconnuAffiche() {
        val s = running.merge(JSONObject("""{"print_error":${0x03001234}}"""))
        assertEquals(Problem(R.string.problem_error, "0300-1234"), s.problem)
    }

    @Test fun seulsLesHmsGravesSontAffiches() {
        val info = running.merge(JSONObject("""{"hms":[{"attr":50331648,"code":${4 shl 16}}]}"""))
        assertNull(info.problem)
        val grave = running.merge(JSONObject("""{"hms":[{"attr":50331648,"code":${(1 shl 16) + 2}}]}"""))
        assertEquals(Problem(R.string.problem_hms, "0300-0002"), grave.problem)
    }

    @Test fun impressionActiveOuNon() {
        assertTrue(running.active)
        for (gcode in listOf("", "IDLE", "FINISH", "FAILED")) assertFalse(running.copy(gcode = gcode).active)
    }

    @Test fun messagePourLaMontre() {
        val m = running.toWatch("", 90)
        assertEquals("printing", m["state"])
        assertEquals(42, m["pct"])
        assertEquals(90, m["age"])
        assertEquals("", m["problem"])
    }

    @Test fun durees() {
        assertEquals("59 min", PrintState.duration(59))
        assertEquals("1 h 05", PrintState.duration(65))
    }
}
