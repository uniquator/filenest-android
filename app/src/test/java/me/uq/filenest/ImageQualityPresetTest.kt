package me.uq.filenest

import org.junit.Assert.assertEquals
import org.junit.Test

class ImageQualityPresetTest {

    @Test
    fun testQualityPresetMaxPixelsAndSizeBytes() {
        assertEquals(12_000_000L, QualityPreset.HI.maxPixels)
        assertEquals(2_097_152L, QualityPreset.HI.maxSizeBytes) // 2 MB

        assertEquals(10_000_000L, QualityPreset.MI.maxPixels)
        assertEquals(1_572_864L, QualityPreset.MI.maxSizeBytes) // 1.5 MB

        assertEquals(8_000_000L, QualityPreset.LO.maxPixels)
        assertEquals(1_048_576L, QualityPreset.LO.maxSizeBytes) // 1 MB
    }

    @Test
    fun testQualityPresetLabels() {
        assertEquals("HI", QualityPreset.HI.label)
        assertEquals("12 MP", QualityPreset.HI.mpText)

        assertEquals("MI", QualityPreset.MI.label)
        assertEquals("10 MP", QualityPreset.MI.mpText)

        assertEquals("LO", QualityPreset.LO.label)
        assertEquals("8 MP", QualityPreset.LO.mpText)
    }
}
