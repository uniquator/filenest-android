package me.uq.filenest

import org.junit.Assert.assertEquals
import org.junit.Test

class QrUtilsTest {

    @Test
    fun testQrPageSizeDimensionsAndAspectRatio() {
        assertEquals(595f, QrPageSize.A4.widthPt, 0.001f)
        assertEquals(842f, QrPageSize.A4.heightPt, 0.001f)
        assertEquals(595f / 842f, QrPageSize.A4.aspectRatio, 0.001f)

        assertEquals(612f, QrPageSize.LETTER.widthPt, 0.001f)
        assertEquals(792f, QrPageSize.LETTER.heightPt, 0.001f)
        assertEquals(612f / 792f, QrPageSize.LETTER.aspectRatio, 0.001f)

        assertEquals(842f, QrPageSize.A3.widthPt, 0.001f)
        assertEquals(1191f, QrPageSize.A3.heightPt, 0.001f)
        assertEquals(842f / 1191f, QrPageSize.A3.aspectRatio, 0.001f)

        assertEquals(612f, QrPageSize.LEGAL.widthPt, 0.001f)
        assertEquals(1008f, QrPageSize.LEGAL.heightPt, 0.001f)
        assertEquals(612f / 1008f, QrPageSize.LEGAL.aspectRatio, 0.001f)
    }

    @Test
    fun testQrPageSizeEnumValues() {
        val entries = QrPageSize.entries
        assertEquals(4, entries.size)
        assertEquals("A4", QrPageSize.A4.displayName)
        assertEquals("Letter", QrPageSize.LETTER.displayName)
        assertEquals("A3", QrPageSize.A3.displayName)
        assertEquals("Legal", QrPageSize.LEGAL.displayName)
    }
}
