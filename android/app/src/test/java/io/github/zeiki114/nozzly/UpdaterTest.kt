package io.github.zeiki114.nozzly

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    private val releases = "https://github.com/Zeiki114/nozzly/releases"

    @Test fun comparaisonDesVersions() {
        assertTrue(Updater.isNewer("0.2.2", "0.2.1"))
        assertTrue(Updater.isNewer("0.10.0", "0.9.9"))
        assertTrue(Updater.isNewer("1.0", "0.9.9"))
        assertFalse(Updater.isNewer("0.2.1", "0.2.1"))
        assertFalse(Updater.isNewer("0.2", "0.2.0"))
        assertFalse(Updater.isNewer("0.2.0", "0.2.1"))
    }

    @Test fun adresseDeLAPK() {
        assertEquals(Release("0.3.0", "$releases/download/v0.3.0/nozzly-0.3.0.apk"),
            Updater.parse("$releases/tag/v0.3.0"))
    }

    @Test fun uneAutreAdresseEstRefusee() {
        assertNull(Updater.parse("https://exemple.com/releases/tag/v0.3.0"))
        assertNull(Updater.parse("$releases/tag/v0.3.0/../../autre"))
        assertNull(Updater.parse(releases))
        assertNull(Updater.parse(""))
    }
}
