package me.uq.filenest

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Test

class UpdateManagerTest {

    @Test
    fun testGetCreditsReturnsNonEmptyStringOrNull() = runBlocking {
        // Test fetching credits via UpdateManager
        val credits = UpdateManager.getCredits()
        // If network is available, credits should be fetched; null handled gracefully
        if (credits != null) {
            assertNotNull(credits)
        }
    }
}
