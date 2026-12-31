package me.uq.filenest

import org.junit.Assert.*
import org.junit.Test

class ToolUsageManagerTest {

    @Test
    fun testToolRegistryContainsRequiredBentoAndGridTools() {
        val allTools = ToolRegistry.ALL_TOOLS
        assertTrue("Tool registry should contain 15 tools", allTools.size >= 15)

        val mainBentoTool = ToolRegistry.findById("img_to_pdf")
        assertNotNull("Image to PDF tool should be present", mainBentoTool)
        assertEquals("Image to PDF", mainBentoTool?.title)

        val qrScannerTool = ToolRegistry.findById("qr_scanner")
        assertNotNull("Scan any QR tool should be present", qrScannerTool)
        assertEquals("Scan any QR", qrScannerTool?.title)

        val compressTool = ToolRegistry.findById("img_compress")
        assertNotNull("Image Compress tool should be present", compressTool)
        assertEquals("Image Compress", compressTool?.title)
    }

    @Test
    fun testToolRegistryCategoryFiltering() {
        val pdfTools = ToolRegistry.ALL_TOOLS.filter { it.category == "PDF" }
        assertTrue("PDF tools should contain pdf tools", pdfTools.any { it.id == "img_to_pdf" })

        val imageTools = ToolRegistry.ALL_TOOLS.filter { it.category == "Images" }
        assertTrue("Image tools should contain img_compress", imageTools.any { it.id == "img_compress" })

        val otherTools = ToolRegistry.ALL_TOOLS.filter { it.category == "Other" }
        assertTrue("Other tools should contain tts", otherTools.any { it.id == "tts" })
    }

    @Test
    fun testToolRegistryUniqueToolIds() {
        val allTools = ToolRegistry.ALL_TOOLS
        val uniqueIds = allTools.map { it.id }.toSet()
        assertEquals("All tools in ToolRegistry must have unique IDs", allTools.size, uniqueIds.size)
    }
}
