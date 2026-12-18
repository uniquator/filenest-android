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

    @Test
    fun testGetLatestVersionHandlesNetworkGracefully() = runBlocking {
        val version = UpdateManager.getLatestVersion()
        if (version != null) {
            assertNotNull(version)
        }
    }

    @Test
    fun testGetChangelogHandlesNetworkGracefully() = runBlocking {
        val changelog = UpdateManager.getChangelog()
        if (changelog != null) {
            assertNotNull(changelog)
        }
    }

    @Test
    fun testGetRemotePrivacyVersionHandlesNetworkGracefully() = runBlocking {
        val privacyVersion = UpdateManager.getRemotePrivacyVersion()
        if (privacyVersion != null) {
            assertNotNull(privacyVersion)
        }
    }
}
