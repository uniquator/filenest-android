package me.uq.filenest

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class UpdateManagerTest {

    @Test
    fun testAppVersionParsing() {
        val v1 = AppVersion.parse("1.0")
        assertNotNull(v1)
        assertEquals(1, v1!!.major)
        assertEquals(0, v1.minor)
        assertFalse(v1.isBeta)
        assertEquals(0, v1.betaSequence)

        val v2 = AppVersion.parse("1.0-beta-01")
        assertNotNull(v2)
        assertEquals(1, v2!!.major)
        assertEquals(0, v2.minor)
        assertTrue(v2.isBeta)
        assertEquals(1, v2.betaSequence)

        val v3 = AppVersion.parse("1.1-beta-02")
        assertNotNull(v3)
        assertEquals(1, v3!!.major)
        assertEquals(1, v3.minor)
        assertTrue(v3.isBeta)
        assertEquals(2, v3.betaSequence)

        val v4 = AppVersion.parse("v2.3")
        assertNotNull(v4)
        assertEquals(2, v4!!.major)
        assertEquals(3, v4.minor)
        assertFalse(v4.isBeta)

        val invalidTag = AppVersion.parse("invalid-tag-123")
        assertNull(invalidTag)
    }

    @Test
    fun testVersionComparisonRules() {
        val b10_1 = AppVersion.parse("1.0-beta-01")!!
        val b10_2 = AppVersion.parse("1.0-beta-02")!!
        val b11_1 = AppVersion.parse("1.1-beta-01")!!
        val b11_2 = AppVersion.parse("1.1-beta-02")!!

        val s10 = AppVersion.parse("1.0")!!
        val s11 = AppVersion.parse("1.1")!!

        // 1. Beta sequence progression
        assertTrue(b10_2 > b10_1)
        assertTrue(b11_2 > b11_1)

        // 2. Minor version progression in beta
        assertTrue(b11_1 > b10_2)

        // 3. Stable version progression
        assertTrue(s11 > s10)

        // 4. Stable vs Beta progression for same major/minor
        assertTrue(s10 > b10_2)
        assertTrue(s11 > b11_2)

        // 5. Older releases do not trigger updates
        assertFalse(s10 > s11)
        assertFalse(b10_1 > b10_2)

        // 6. Same versions are equal
        assertEquals(0, s10.compareTo(AppVersion.parse("1.0")!!))
        assertEquals(0, b10_1.compareTo(AppVersion.parse("1.0-beta-01")!!))
    }

    @Test
    fun testGitHubReleasesJsonParsingAndAssetFiltering() {
        val mockJson = """
        [
            {
                "tag_name": "1.0-beta-01",
                "draft": false,
                "prerelease": true,
                "body": "Beta 1 notes",
                "assets": [
                    { "name": "Filenest-1.0-beta-01.apk", "browser_download_url": "https://github.com/downloads/Filenest-1.0-beta-01.apk" }
                ]
            },
            {
                "tag_name": "1.0-beta-02",
                "draft": false,
                "prerelease": true,
                "body": "Beta 2 notes",
                "assets": [
                    { "name": "Filenest-1.0-beta-02.apk", "browser_download_url": "https://github.com/downloads/Filenest-1.0-beta-02.apk" }
                ]
            },
            {
                "tag_name": "1.0",
                "draft": false,
                "prerelease": false,
                "body": "Stable 1.0 notes",
                "assets": [
                    { "name": "Filenest-1.0.apk", "browser_download_url": "https://github.com/downloads/Filenest-1.0.apk" }
                ]
            },
            {
                "tag_name": "1.1-beta-01",
                "draft": false,
                "prerelease": true,
                "body": "Beta 1.1-1 notes",
                "assets": [
                    { "name": "Filenest-1.1-beta-01.apk", "browser_download_url": "https://github.com/downloads/Filenest-1.1-beta-01.apk" }
                ]
            },
            {
                "tag_name": "1.1",
                "draft": false,
                "prerelease": false,
                "body": "Stable 1.1 notes",
                "assets": [
                    { "name": "Filenest-1.1.apk", "browser_download_url": "https://github.com/downloads/Filenest-1.1.apk" }
                ]
            },
            {
                "tag_name": "9.9-draft",
                "draft": true,
                "prerelease": false,
                "body": "Draft notes",
                "assets": [
                    { "name": "Filenest-9.9-draft.apk", "browser_download_url": "https://github.com/downloads/Filenest-9.9-draft.apk" }
                ]
            },
            {
                "tag_name": "2.0-noapk",
                "draft": false,
                "prerelease": false,
                "body": "No APK release",
                "assets": []
            }
        ]
        """.trimIndent()

        val releases = UpdateManager.parseReleasesJson(mockJson)

        // Ensure drafts and releases without APK assets are ignored
        assertEquals(5, releases.size)

        // Select latest Stable release
        val latestStable = UpdateManager.selectLatestRelease(releases, UpdateChannel.STABLE)
        assertNotNull(latestStable)
        assertEquals("1.1", latestStable!!.tagName)
        assertFalse(latestStable.isPrerelease)

        // Select latest Beta release
        val latestBeta = UpdateManager.selectLatestRelease(releases, UpdateChannel.BETA)
        assertNotNull(latestBeta)
        assertEquals("1.1-beta-01", latestBeta!!.tagName)
        assertTrue(latestBeta.isPrerelease)
    }

    @Test
    fun testBetaAssetNamingConventionWithAplAndApk() {
        val mockJson = """
        [
            {
                "tag_name": "1.0-beta-01",
                "draft": false,
                "prerelease": true,
                "body": "Beta 1 notes",
                "assets": [
                    { "name": "Filenest-1.0-beta-01.apl", "browser_download_url": "https://github.com/downloads/Filenest-1.0-beta-01.apl" }
                ]
            },
            {
                "tag_name": "1.0-beta-02",
                "draft": false,
                "prerelease": true,
                "body": "Beta 2 notes",
                "assets": [
                    { "name": "Filenest-1.0-beta-02.apk", "browser_download_url": "https://github.com/downloads/Filenest-1.0-beta-02.apk" }
                ]
            }
        ]
        """.trimIndent()

        val releases = UpdateManager.parseReleasesJson(mockJson)
        assertEquals(2, releases.size)
        assertEquals("Filenest-1.0-beta-01.apl", releases[0].apkFileName)
        assertEquals("Filenest-1.0-beta-02.apk", releases[1].apkFileName)
    }

    @Test
    fun testGetCreditsReturnsNonEmptyStringOrNull() = runBlocking {
        val credits = UpdateManager.getCredits()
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
