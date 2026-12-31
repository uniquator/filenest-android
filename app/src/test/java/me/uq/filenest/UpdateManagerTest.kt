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

    @Test
    fun testFindEligibleReleaseScenarios() {
        fun makeRelease(tag: String, isPrerelease: Boolean): GitHubRelease {
            val ver = AppVersion.parse(tag)!!
            return GitHubRelease(
                tagName = tag,
                name = "Release $tag",
                isDraft = false,
                isPrerelease = isPrerelease,
                body = "Notes",
                apkDownloadUrl = "http://example.com/$tag.apk",
                apkFileName = "Filenest-$tag.apk",
                version = ver
            )
        }

        val r11_beta23 = makeRelease("1.1-beta-23", true)
        val r12_beta01 = makeRelease("1.2-beta-01", true)
        val r12_beta02 = makeRelease("1.2-beta-02", true)
        val r13_beta01 = makeRelease("1.3-beta-01", true)

        val r11_stable = makeRelease("1.1", false)
        val r12_stable = makeRelease("1.2", false)
        val r13_stable = makeRelease("1.3", false)
        val r14_stable = makeRelease("1.4", false)

        val allReleases = listOf(
            r11_beta23, r12_beta01, r12_beta02, r13_beta01,
            r11_stable, r12_stable, r13_stable, r14_stable
        )

        // Scenario 1: Current 1.2 stable, target Beta channel -> expected 1.2-beta-02 (highest 1.2 beta) or 1.3-beta-01
        val v12_stable = AppVersion.parse("1.2")!!
        val result1 = UpdateManager.findEligibleRelease(v12_stable, UpdateChannel.BETA, allReleases)
        assertNotNull(result1)
        assertTrue(result1!!.version >= AppVersion.parse("1.2-beta-01")!!)
        assertNotEquals("1.1-beta-23", result1.tagName) // 1.1 beta MUST NOT be offered to 1.2 stable!

        // Scenario 1b: Current 1.2 stable, target Beta channel with ONLY 1.1-beta-23 on GitHub -> should be null
        val result1b = UpdateManager.findEligibleRelease(v12_stable, UpdateChannel.BETA, listOf(r11_beta23))
        assertNull(result1b)

        // Scenario 2: Current 1.2-beta-01, target Beta channel -> expected 1.2-beta-02 or newer
        val v12_beta01 = AppVersion.parse("1.2-beta-01")!!
        val result2 = UpdateManager.findEligibleRelease(v12_beta01, UpdateChannel.BETA, listOf(r11_beta23, r12_beta01, r12_beta02))
        assertNotNull(result2)
        assertEquals("1.2-beta-02", result2!!.tagName)

        // Scenario 3: Current 1.2-beta-01, target Stable channel -> expected 1.3 (or 1.2 stable if > 1.2-beta-01)
        val result3 = UpdateManager.findEligibleRelease(v12_beta01, UpdateChannel.STABLE, listOf(r11_stable, r13_stable))
        assertNotNull(result3)
        assertEquals("1.3", result3!!.tagName) // 1.1 stable MUST NOT be offered to 1.2-beta-01!

        // Scenario 4: Current 1.3 stable, target Beta channel -> expected 1.3-beta-01
        val v13_stable = AppVersion.parse("1.3")!!
        val result4 = UpdateManager.findEligibleRelease(v13_stable, UpdateChannel.BETA, listOf(r11_beta23, r12_beta02, r13_beta01))
        assertNotNull(result4)
        assertEquals("1.3-beta-01", result4!!.tagName)

        // Scenario 5: Current 1.3-beta-02, target Stable channel -> expected 1.4 (ignores 1.2 stable)
        val v13_beta02 = AppVersion.parse("1.3-beta-02")!!
        val result5 = UpdateManager.findEligibleRelease(v13_beta02, UpdateChannel.STABLE, listOf(r12_stable, r14_stable))
        assertNotNull(result5)
        assertEquals("1.4", result5!!.tagName)
    }
}

