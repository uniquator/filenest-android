package me.uq.filenest

import org.junit.Assert.assertEquals
import org.junit.Test

class FileUtilsTest {

    @Test
    fun testFormatFileSize() {
        assertEquals("0 B", FileUtils.formatFileSize(0))
        assertEquals("500.0 B", FileUtils.formatFileSize(500))
        assertEquals("1.0 KB", FileUtils.formatFileSize(1024))
        assertEquals("1.5 MB", FileUtils.formatFileSize((1.5 * 1024 * 1024).toLong()))
        assertEquals("2.0 GB", FileUtils.formatFileSize((2L * 1024 * 1024 * 1024)))
    }
}
