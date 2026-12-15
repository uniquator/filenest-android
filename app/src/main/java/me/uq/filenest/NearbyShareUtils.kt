package me.uq.filenest

import android.content.Context
import android.net.Uri
import java.security.MessageDigest
import kotlin.random.Random

object NearbyShareUtils {

    const val CHUNK_SIZE_BYTES = 10 * 1024 * 1024 // 10MB packet size
    const val DEFAULT_PORT = 8888
    private const val QR_PREFIX = "FILENEST_NEARBY:"

    fun generate6DigitPin(): String {
        return Random.nextInt(100000, 1000000).toString()
    }

    fun generateDeviceName(model: String = android.os.Build.MODEL): String {
        val cleanModel = model
            .replace(Regex("[^a-zA-Z0-9]"), "")
            .uppercase()
            .ifEmpty { "DEVICE" }
            .take(10)
        val randomNum = Random.nextInt(1000, 10000)
        return "${cleanModel}_$randomNum"
    }

    fun calculateMd5(context: Context, uri: Uri): String {
        return try {
            val digest = MessageDigest.getInstance("MD5")
            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                val buffer = ByteArray(8192)
                var bytesRead: Int
                while (inputStream.read(buffer).also { bytesRead = it } != -1) {
                    digest.update(buffer, 0, bytesRead)
                }
            }
            val md5Bytes = digest.digest()
            val hexString = StringBuilder()
            for (b in md5Bytes) {
                val hex = Integer.toHexString(0xFF and b.toInt())
                if (hex.length == 1) hexString.append('0')
                hexString.append(hex)
            }
            hexString.toString()
        } catch (e: Exception) {
            e.printStackTrace()
            // Fallback hash based on Uri string + timestamp if MD5 fails
            val fallbackStr = "${uri.toString()}_${System.currentTimeMillis()}"
            fallbackStr.hashCode().toString()
        }
    }

    fun calculateTotalChunks(fileSize: Long, chunkSize: Int = CHUNK_SIZE_BYTES): Int {
        if (fileSize <= 0) return 1
        return kotlin.math.ceil(fileSize.toDouble() / chunkSize.toDouble()).toInt()
    }

    fun encodePayload(pin: String, deviceName: String, ipAddress: String, port: Int = DEFAULT_PORT): String {
        val cleanDevice = deviceName.replace("\"", "\\\"")
        val cleanIp = ipAddress.replace("\"", "\\\"")
        return "$QR_PREFIX{\"pin\":\"$pin\",\"deviceName\":\"$cleanDevice\",\"ip\":\"$cleanIp\",\"port\":$port}"
    }

    fun parsePayload(content: String): NearbyConnectionPayload? {
        return try {
            val jsonStr = if (content.startsWith(QR_PREFIX)) {
                content.substring(QR_PREFIX.length)
            } else {
                content
            }
            val pin = extractJsonField(jsonStr, "pin") ?: return null
            val deviceName = extractJsonField(jsonStr, "deviceName") ?: "Unknown Device"
            val ipAddress = extractJsonField(jsonStr, "ip") ?: ""
            val portStr = extractJsonField(jsonStr, "port") ?: DEFAULT_PORT.toString()
            NearbyConnectionPayload(
                pin = pin,
                deviceName = deviceName,
                ipAddress = ipAddress,
                port = portStr.toIntOrNull() ?: DEFAULT_PORT
            )
        } catch (e: Exception) {
            null
        }
    }

    private fun extractJsonField(json: String, field: String): String? {
        val keyPattern = "\"$field\"\\s*:\\s*\"([^\"]*)\""
        val match = Regex(keyPattern).find(json)
        if (match != null) return match.groupValues[1]

        val numKeyPattern = "\"$field\"\\s*:\\s*(\\d+)"
        val numMatch = Regex(numKeyPattern).find(json)
        return numMatch?.groupValues?.get(1)
    }
}

data class NearbyConnectionPayload(
    val pin: String,
    val deviceName: String,
    val ipAddress: String,
    val port: Int = NearbyShareUtils.DEFAULT_PORT
)

data class NearbyFileItem(
    val uri: Uri,
    val fileId: String,
    val name: String,
    val size: Long,
    val totalChunks: Int
)

enum class NearbyTransferState {
    IDLE,
    DISCOVERING,
    CONNECTING,
    WAITING_FOR_PIN,
    HANDSHAKE,
    TRANSFERRING,
    PAUSED,
    COMPLETED,
    FAILED,
    CANCELLED
}

data class NearbyProgress(
    val state: NearbyTransferState = NearbyTransferState.IDLE,
    val currentFileName: String = "",
    val currentFileIndex: Int = 0,
    val totalFiles: Int = 0,
    val currentChunkIndex: Int = 0,
    val totalChunks: Int = 0,
    val transferredBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val message: String = "",
    val connectedDeviceName: String = "",
    val pinCode: String = ""
)
