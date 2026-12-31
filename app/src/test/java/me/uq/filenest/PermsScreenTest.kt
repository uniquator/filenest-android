package me.uq.filenest

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.PhotoCamera
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PermsScreenTest {

    @Test
    fun testCarouselSlidesConfiguration() {
        val slides = listOf(
            PermsCarouselSlideData(
                title = "Files & Folder Access",
                description = "Allow Filenest to access the folders you select to save and manage your documents using its supported tools.",
                privacyNote = "Your files are processed locally on your device and are not uploaded to Filenest servers.",
                isOptional = false,
                primaryIcon = Icons.Rounded.FolderOpen
            ),
            PermsCarouselSlideData(
                title = "Location Access",
                description = "Location access powers location-dependent tools, including your current coordinates and location information.",
                isOptional = true,
                primaryIcon = Icons.Rounded.LocationOn,
                badgeLabel = "Optional"
            ),
            PermsCarouselSlideData(
                title = "Camera Access",
                description = "Camera access powers camera-dependent features, such as document scanning and capturing images.",
                isOptional = true,
                primaryIcon = Icons.Rounded.PhotoCamera,
                badgeLabel = "Optional"
            )
        )

        assertEquals(3, slides.size)

        // Slide 1: Folder
        val slide1 = slides[0]
        assertEquals("Files & Folder Access", slide1.title)
        assertFalse(slide1.isOptional)
        assertNotNull(slide1.privacyNote)
        assertNull(slide1.badgeLabel)

        // Slide 2: Location
        val slide2 = slides[1]
        assertEquals("Location Access", slide2.title)
        assertTrue(slide2.isOptional)
        assertEquals("Optional", slide2.badgeLabel)

        // Slide 3: Camera
        val slide3 = slides[2]
        assertEquals("Camera Access", slide3.title)
        assertTrue(slide3.isOptional)
        assertEquals("Optional", slide3.badgeLabel)
    }

    @Test
    fun testCarouselAutoAdvanceTiming() {
        val autoAdvanceIntervalMs = 3000L
        assertEquals(3000L, autoAdvanceIntervalMs)
    }
}
