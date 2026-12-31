package me.uq.filenest

import org.junit.Assert.assertEquals
import org.junit.Test

class IncomingShareTest {

    private fun formatShareTitle(fileNames: List<String>): String {
        return if (fileNames.isEmpty()) {
            "No files shared"
        } else if (fileNames.size == 1) {
            fileNames[0]
        } else {
            "${fileNames[0]} +${fileNames.size - 1} others"
        }
    }

    @Test
    fun testSingleFileTitleFormat() {
        val title = formatShareTitle(listOf("document.pdf"))
        assertEquals("document.pdf", title)
    }

    @Test
    fun testMultipleFilesTitleFormat() {
        val title = formatShareTitle(listOf("invoice.pdf", "receipt.jpg", "notes.pdf"))
        assertEquals("invoice.pdf +2 others", title)
    }

    @Test
    fun testEmptyFilesTitleFormat() {
        val title = formatShareTitle(emptyList())
        assertEquals("No files shared", title)
    }
}
