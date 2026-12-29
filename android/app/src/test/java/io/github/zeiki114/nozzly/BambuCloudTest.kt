package io.github.zeiki114.nozzly

import org.json.JSONObject
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BambuCloudTest {
    private fun printing(status: String, serial: String = "A") = BambuCloud.isPrinting(
        JSONObject("""{"devices":[{"dev_id":"B","print_status":"RUNNING"},{"dev_id":"A","print_status":$status}]}"""),
        serial)

    @Test fun impressionEnCours() {
        assertTrue(printing("\"RUNNING\""))
        assertTrue(printing("\"PREPARE\""))
        assertTrue(printing("\"PAUSE\""))
    }

    @Test fun aucuneImpression() {
        assertFalse(printing("\"SUCCESS\""))
        assertFalse(printing("\"IDLE\""))
        assertFalse(printing("\"\""))
        assertFalse(printing("null"))
    }

    @Test fun imprimanteAbsente() {
        assertFalse(printing("\"RUNNING\"", "C"))
        assertFalse(BambuCloud.isPrinting(JSONObject("{}"), "A"))
    }
}
