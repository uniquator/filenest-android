package me.uq.filenest

import org.junit.Assert.*
import org.junit.Test

class BetaManagerTest {

    @Test
    fun testSha256Hex_formatAndConsistency() {
        val email = "testuser@example.com"
        val hash1 = BetaManager.sha256Hex(email)
        val hash2 = BetaManager.sha256Hex(" TESTUSER@example.com  ")

        assertEquals("SHA-256 hash must be 64 hexadecimal characters long", 64, hash1.length)
        assertEquals("SHA-256 hash calculation must trim whitespace and ignore case", hash1, hash2)
        assertTrue("SHA-256 hash output must be lowercase hex string", hash1.matches("[0-9a-f]{64}".toRegex()))
    }

    @Test
    fun testSha256Hex_knownValues() {
        // Hashing empty string should yield standard SHA-256 for empty byte array
        val emptyHash = BetaManager.sha256Hex("")
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", emptyHash)
    }

    @Test
    fun testParseBetaUsersJson_validJsonArray() {
        val jsonInput = """
            [
              {
                "email": "091fb8efb90f467be11fea17c14155cb02529ac873bdc66cc055c2e2a14cd20f",
                "status": "pro"
              },
              {
                "email": "7504105398dfcd904800426b5a89459d9e1a78d803d75c414f665de232339f0b",
                "status": "normal"
              },
              {
                "email": "ee9e2c57278fa5e5761b31718fe79aae4db68a45fbc5c06377570a5b67ec82c8",
                "status": "developer"
              }
            ]
        """.trimIndent()

        val parsedList = BetaManager.parseBetaUsersJson(jsonInput)

        assertEquals(3, parsedList.size)
        assertEquals("091fb8efb90f467be11fea17c14155cb02529ac873bdc66cc055c2e2a14cd20f", parsedList[0].email)
        assertEquals("pro", parsedList[0].status)
        assertEquals("7504105398dfcd904800426b5a89459d9e1a78d803d75c414f665de232339f0b", parsedList[1].email)
        assertEquals("normal", parsedList[1].status)
        assertEquals("ee9e2c57278fa5e5761b31718fe79aae4db68a45fbc5c06377570a5b67ec82c8", parsedList[2].email)
        assertEquals("developer", parsedList[2].status)
    }

    @Test
    fun testMatchingHashedEmailInList() {
        val jsonInput = """
            [
              {
                "email": "091fb8efb90f467be11fea17c14155cb02529ac873bdc66cc055c2e2a14cd20f",
                "status": "pro"
              },
              {
                "email": "7504105398dfcd904800426b5a89459d9e1a78d803d75c414f665de232339f0b",
                "status": "normal"
              },
              {
                "email": "ee9e2c57278fa5e5761b31718fe79aae4db68a45fbc5c06377570a5b67ec82c8",
                "status": "developer"
              }
            ]
        """.trimIndent()

        val betaUsers = BetaManager.parseBetaUsersJson(jsonInput)

        val targetHashPro = "091fb8efb90f467be11fea17c14155cb02529ac873bdc66cc055c2e2a14cd20f"
        val matchPro = betaUsers.firstOrNull { it.email.equals(targetHashPro, ignoreCase = true) }
        assertNotNull(matchPro)
        assertEquals("pro", matchPro?.status)

        val targetHashDev = "ee9e2c57278fa5e5761b31718fe79aae4db68a45fbc5c06377570a5b67ec82c8"
        val matchDev = betaUsers.firstOrNull { it.email.equals(targetHashDev, ignoreCase = true) }
        assertNotNull(matchDev)
        assertEquals("developer", matchDev?.status)

        val unlistedHash = "0000000000000000000000000000000000000000000000000000000000000000"
        val matchNone = betaUsers.firstOrNull { it.email.equals(unlistedHash, ignoreCase = true) }
        assertNull(matchNone)
    }

    @Test
    fun testParseBetaUsersJson_emptyAndMalformed() {
        val emptyList = BetaManager.parseBetaUsersJson("")
        assertTrue(emptyList.isEmpty())

        val malformedList = BetaManager.parseBetaUsersJson("not valid json")
        assertTrue(malformedList.isEmpty())

        val emptyJsonArray = BetaManager.parseBetaUsersJson("[]")
        assertTrue(emptyJsonArray.isEmpty())
    }

    @Test
    fun testTwoDaysConstant_equals48HoursInMs() {
        val expectedFortyEightHoursMs = 2 * 24 * 60 * 60 * 1000L
        assertEquals(expectedFortyEightHoursMs, BetaManager.TWO_DAYS_MS)
    }

    @Test
    fun testValidationIntervalThreshold() {
        val now = 1700000000000L
        val lastCheckJustNow = now - 1000L // 1 sec ago
        assertFalse((now - lastCheckJustNow) >= BetaManager.TWO_DAYS_MS)

        val lastCheckOneDayAgo = now - (24 * 60 * 60 * 1000L)
        assertFalse((now - lastCheckOneDayAgo) >= BetaManager.TWO_DAYS_MS)

        val lastCheckExactlyTwoDaysAgo = now - (2 * 24 * 60 * 60 * 1000L)
        assertTrue((now - lastCheckExactlyTwoDaysAgo) >= BetaManager.TWO_DAYS_MS)

        val lastCheckThreeDaysAgo = now - (3 * 24 * 60 * 60 * 1000L)
        assertTrue((now - lastCheckThreeDaysAgo) >= BetaManager.TWO_DAYS_MS)
    }
}
