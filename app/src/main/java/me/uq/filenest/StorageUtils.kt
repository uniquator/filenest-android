package me.uq.filenest

import android.os.Environment
import android.os.StatFs

object StorageUtils {
    /**
     * Checks if the available storage on the device is below 50MB.
     * @return true if storage is low, false otherwise.
     */
    fun isStorageLow(): Boolean {
        return try {
            val stat = StatFs(Environment.getExternalStorageDirectory().path)
            val availableBytes = stat.availableBlocksLong * stat.blockSizeLong
            // Threshold: 50MB
            availableBytes < 50 * 1024 * 1024
        } catch (e: Exception) {
            false
        }
    }

    fun getTotalRAM(context: android.content.Context): Long {
        val actManager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
        val memInfo = android.app.ActivityManager.MemoryInfo()
        actManager.getMemoryInfo(memInfo)
        return memInfo.totalMem
    }

    data class PdfLimit(val maxPages: Int, val maxSizeMB: Int)

    fun getPdfLimit(context: android.content.Context): PdfLimit {
        val totalRamGb = getTotalRAM(context).toDouble() / (1024 * 1024 * 1024)
        return when {
            totalRamGb >= 6.0 -> PdfLimit(150, 300)
            totalRamGb >= 4.0 -> PdfLimit(100, 200)
            totalRamGb >= 3.0 -> PdfLimit(70, 100)
            else -> PdfLimit(40, 50)
        }
    }
}
