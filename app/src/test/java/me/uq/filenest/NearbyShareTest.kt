package me.uq.filenest

import org.junit.Assert.*
import org.junit.Test

class NearbyShareTest {

    @Test
    fun test6DigitPinGeneration() {
        repeat(50) {
            val pin = NearbyShareUtils.generate6DigitPin()
            assertEquals(6, pin.length)
            assertTrue(pin.all { it.isDigit() })
            val num = pin.toInt()
            assertTrue(num in 100000..999999)
        }
    }

    @Test
    fun testDeviceNameGeneration() {
        val deviceName = NearbyShareUtils.generateDeviceName("SAMS25")
        assertTrue(deviceName.startsWith("SAMS25_"))
        val parts = deviceName.split("_")
        assertEquals(2, parts.size)
        assertEquals(4, parts[1].length)
        assertTrue(parts[1].all { it.isDigit() })
    }

    @Test
    fun testCalculateTotalChunks() {
        assertEquals(1, NearbyShareUtils.calculateTotalChunks(0L))
        assertEquals(1, NearbyShareUtils.calculateTotalChunks(5 * 1024 * 1024L)) // 5MB
        assertEquals(1, NearbyShareUtils.calculateTotalChunks(10 * 1024 * 1024L)) // 10MB
        assertEquals(2, NearbyShareUtils.calculateTotalChunks(10 * 1024 * 1024L + 1)) // 10MB + 1 byte -> 2 chunks
        assertEquals(3, NearbyShareUtils.calculateTotalChunks(25 * 1024 * 1024L)) // 25MB -> 3 chunks
        assertEquals(10, NearbyShareUtils.calculateTotalChunks(100 * 1024 * 1024L)) // 100MB -> 10 chunks
    }

    @Test
    fun testPayloadEncodingAndParsing() {
        val pin = "654321"
        val deviceName = "Test Pixel 8"
        val ip = "192.168.49.1"
        val port = 8888

        val encoded = NearbyShareUtils.encodePayload(pin, deviceName, ip, port)
        assertTrue(encoded.startsWith("FILENEST_NEARBY:"))

        val parsed = NearbyShareUtils.parsePayload(encoded)
        assertNotNull(parsed)
        assertEquals(pin, parsed?.pin)
        assertEquals(deviceName, parsed?.deviceName)
        assertEquals(ip, parsed?.ipAddress)
        assertEquals(port, parsed?.port)
    }

    @Test
    fun testInvalidPayloadParsing() {
        val parsed = NearbyShareUtils.parsePayload("INVALID_PAYLOAD_STRING")
        assertNull(parsed)
    }

    @Test
    fun testChunkOffsetCalculation() {
        val chunkSize = NearbyShareUtils.CHUNK_SIZE_BYTES
        val fileLength = 25 * 1024 * 1024L

        val lastReceivedChunkIndex = 1 // Chunks 0 and 1 completed
        val nextChunkIndex = lastReceivedChunkIndex + 1 // Start chunk = 2

        val offset = nextChunkIndex.toLong() * chunkSize
        assertEquals(20 * 1024 * 1024L, offset)
        assertTrue(offset < fileLength)
    }
}
