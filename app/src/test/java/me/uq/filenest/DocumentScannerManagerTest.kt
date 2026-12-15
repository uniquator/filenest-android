package me.uq.filenest

import org.junit.Assert.assertEquals
import org.junit.Test

class DocumentScannerManagerTest {

    @Test
    fun testDocumentScannerManagerPreferencesKeys() {
        assertEquals("filenest_prefs", DocumentScannerManager.PREFS_NAME)
        assertEquals("scanner_internet_verified_once", DocumentScannerManager.KEY_INTERNET_VERIFIED)
        assertEquals("scanner_total_launches", DocumentScannerManager.KEY_LAUNCH_COUNT)
    }
}
