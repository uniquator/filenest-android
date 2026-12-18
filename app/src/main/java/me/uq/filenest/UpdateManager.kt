package me.uq.filenest

import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.*
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

data class CachedApkInfo(
    val version: String,
    val timestamp: Long,
    val file: File
)

object UpdateManager {
    private const val PREFS_NAME = "filenest_prefs"
    private const val KEY_LAST_UPDATE_CHECK = "last_update_check"
    private const val KEY_PRIVACY_VERSION = "privacy_policy_version"
    private const val KEY_CACHED_APK_VERSION = "cached_apk_version"
    private const val KEY_CACHED_APK_TIMESTAMP = "cached_apk_timestamp"
    
    private const val UPDATE_URL = "https://uniquator.github.io/filenest/android/lver.txt"
    private const val CHANGELOG_URL = "https://uniquator.github.io/filenest/android/changelog.txt"
    private const val PRIVACY_VERSION_URL = "https://uniquator.github.io/filenest/android/privacypolicyversion.txt"
    private const val APK_URL = "https://uniquator.github.io/filenest/android/latest-filenest.apk"
    private const val CREDITS_URL = "https://uniquator.github.io/filenest/android/credits.txt"

    fun getApkFile(context: Context): File {
        return File(context.cacheDir, "latest-filenest.apk")
    }

    fun getCachedApkInfo(context: Context): CachedApkInfo? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val version = prefs.getString(KEY_CACHED_APK_VERSION, null) ?: return null
        val timestamp = prefs.getLong(KEY_CACHED_APK_TIMESTAMP, 0L)
        val currentTime = System.currentTimeMillis()
        val apkFile = getApkFile(context)

        // Expire after 24 hours or if file missing
        if (!apkFile.exists() || (currentTime - timestamp) > 24 * 60 * 60 * 1000L) {
            clearCachedApk(context)
            return null
        }

        // If installed app version is already >= cached version, clear cache
        val currentVer = VersionConfig.VERSION_NAME.toDoubleOrNull() ?: 0.0
        val cachedVer = version.toDoubleOrNull() ?: 0.0
        if (cachedVer <= currentVer) {
            clearCachedApk(context)
            return null
        }

        return CachedApkInfo(version, timestamp, apkFile)
    }

    fun saveCachedApkInfo(context: Context, version: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_CACHED_APK_VERSION, version)
            .putLong(KEY_CACHED_APK_TIMESTAMP, System.currentTimeMillis())
            .apply()
    }

    fun clearCachedApk(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .remove(KEY_CACHED_APK_VERSION)
            .remove(KEY_CACHED_APK_TIMESTAMP)
            .apply()
        val apkFile = getApkFile(context)
        if (apkFile.exists()) {
            try { apkFile.delete() } catch (_: Exception) {}
        }
    }

    fun shouldCheckForUpdate(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val lastCheck = prefs.getLong(KEY_LAST_UPDATE_CHECK, 0L)
        val currentTime = System.currentTimeMillis()
        return (currentTime - lastCheck) >= 24 * 60 * 60 * 1000L
    }

    fun markUpdateChecked(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putLong(KEY_LAST_UPDATE_CHECK, System.currentTimeMillis()).apply()
    }

    suspend fun getLatestVersion(): String? = withContext(Dispatchers.IO) {
        try {
            val client = OkHttpClient()
            val request = Request.Builder().url(UPDATE_URL).build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string()?.trim() else null
            }
        } catch (e: Exception) {
            null
        }
    }

    suspend fun getCredits(): String? = withContext(Dispatchers.IO) {
        try {
            val client = OkHttpClient()
            val request = Request.Builder().url(CREDITS_URL).build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string()?.trim() else null
            }
        } catch (e: Exception) {
            null
        }
    }

    suspend fun getChangelog(): String? = withContext(Dispatchers.IO) {
        try {
            val client = OkHttpClient()
            val request = Request.Builder().url(CHANGELOG_URL).build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string()?.trim() else null
            }
        } catch (e: Exception) {
            null
        }
    }

    suspend fun getRemotePrivacyVersion(): Int? = withContext(Dispatchers.IO) {
        try {
            val client = OkHttpClient()
            val request = Request.Builder().url(PRIVACY_VERSION_URL).build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) response.body?.string()?.trim()?.toIntOrNull() else null
            }
        } catch (e: Exception) {
            null
        }
    }

    fun getLocalPrivacyVersion(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getInt(KEY_PRIVACY_VERSION, 0)
    }

    fun savePrivacyVersion(context: Context, version: Int) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putInt(KEY_PRIVACY_VERSION, version).apply()
    }

    fun downloadApk(
        context: Context,
        version: String,
        onProgress: (Float) -> Unit,
        onSuccess: (File) -> Unit,
        onFailure: (String) -> Unit
    ) {
        val client = OkHttpClient()
        val request = Request.Builder().url(APK_URL).build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                (context as? ComponentActivity)?.runOnUiThread { onFailure("Download failed") }
            }

            override fun onResponse(call: Call, response: Response) {
                if (!response.isSuccessful) {
                    (context as? ComponentActivity)?.runOnUiThread { onFailure("Server error") }
                    return
                }

                val body = response.body ?: run {
                    (context as? ComponentActivity)?.runOnUiThread { onFailure("Empty response") }
                    return
                }

                val apkFile = getApkFile(context)
                try {
                    val inputStream: InputStream = body.byteStream()
                    val outputStream = FileOutputStream(apkFile)
                    val data = ByteArray(8192)
                    var total = 0L
                    val length = body.contentLength()
                    var count: Int

                    while (inputStream.read(data).also { count = it } != -1) {
                        total += count
                        if (length > 0) {
                            (context as? ComponentActivity)?.runOnUiThread {
                                onProgress(total.toFloat() / length.toFloat())
                            }
                        }
                        outputStream.write(data, 0, count)
                    }
                    outputStream.flush()
                    outputStream.close()
                    inputStream.close()

                    saveCachedApkInfo(context, version)

                    (context as? ComponentActivity)?.runOnUiThread {
                        onSuccess(apkFile)
                    }
                } catch (e: Exception) {
                    (context as? ComponentActivity)?.runOnUiThread { onFailure("Write error") }
                }
            }
        })
    }

    fun downloadAndInstallApk(
        context: Context,
        onProgress: (Float) -> Unit,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit,
        version: String = "1.0"
    ) {
        downloadApk(
            context = context,
            version = version,
            onProgress = onProgress,
            onSuccess = { file ->
                onSuccess()
                installApk(context, file)
            },
            onFailure = onFailure
        )
    }

    fun installApk(context: Context, file: File = getApkFile(context)) {
        try {
            val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            // Handle failure to prompt install
        }
    }
}
