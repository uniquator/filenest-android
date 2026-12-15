package me.uq.filenest

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Collections

class ScannedDocumentTest {

    data class MockPageItem(val id: String, val uriString: String)

    @Test
    fun testPageRemovalPreservesSequenceOfRemainingPages() {
        val initialPages = listOf(
            MockPageItem("1", "content://page1"),
            MockPageItem("2", "content://page2"),
            MockPageItem("3", "content://page3")
        )

        // Remove page 2
        val updatedPages = initialPages.filter { it.id != "2" }

        assertEquals(2, updatedPages.size)
        assertEquals("1", updatedPages[0].id)
        assertEquals("3", updatedPages[1].id)
    }

    @Test
    fun testPageRearrangingUpdatesOrderCorrectly() {
        val pages = mutableListOf(
            MockPageItem("A", "content://pageA"),
            MockPageItem("B", "content://pageB"),
            MockPageItem("C", "content://pageC")
        )

        // Swap first and last item
        Collections.swap(pages, 0, 2)

        assertEquals("C", pages[0].id)
        assertEquals("B", pages[1].id)
        assertEquals("A", pages[2].id)
    }

    @Test
    fun testAppendNewPagesPreservesExistingSequence() {
        val initialPages = listOf(
            MockPageItem("1", "content://page1"),
            MockPageItem("2", "content://page2")
        )

        val newPages = listOf(
            MockPageItem("3", "content://page3"),
            MockPageItem("4", "content://page4")
        )

        val combinedPages = initialPages + newPages

        assertEquals(4, combinedPages.size)
        assertEquals("1", combinedPages[0].id)
        assertEquals("2", combinedPages[1].id)
        assertEquals("3", combinedPages[2].id)
        assertEquals("4", combinedPages[3].id)
    }

    @Test
    fun testPageLimitCalculation() {
        val currentCount = 35
        val maxLimit = 50
        val remainingLimit = (maxLimit - currentCount).coerceIn(1, 50)

        assertEquals(15, remainingLimit)
    }

    @Test
    fun testEmptyStateWhenAllPagesRemoved() {
        var pages = listOf(
            MockPageItem("1", "content://page1")
        )

        pages = pages.filter { it.id != "1" }

        assertTrue(pages.isEmpty())
    }
}
