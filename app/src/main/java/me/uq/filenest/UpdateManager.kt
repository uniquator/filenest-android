package me.uq.filenest

import android.content.Context
import android.content.Intent
import androidx.activity.ComponentActivity
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.*
import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

enum class UpdateChannel {
    STABLE,
    BETA
}

data class AppVersion(
    val major: Int,
    val minor: Int,
    val patch: Int = 0,
    val isBeta: Boolean = false,
    val betaSequence: Int = 0,
    val rawTag: String
) : Comparable<AppVersion> {

    override fun compareTo(other: AppVersion): Int {
        if (this.major != other.major) return this.major.compareTo(other.major)
        if (this.minor != other.minor) return this.minor.compareTo(other.minor)
        if (this.patch != other.patch) return this.patch.compareTo(other.patch)

        if (this.isBeta != other.isBeta) {
            return if (this.isBeta) -1 else 1
        }
        if (this.isBeta) {
            return this.betaSequence.compareTo(other.betaSequence)
        }
        return 0
    }

    companion object {
        // Matches tag patterns like "1.0", "1.0-beta-01", "1.1-beta-02", "v1.0"
        private val VERSION_REGEX = """^v?(\d+)\.(\d+)(?:\.(\d+))?(?:-beta-(\d+))?$""".toRegex(RegexOption.IGNORE_CASE)

        fun parse(tag: String?): AppVersion? {
            if (tag.isNullOrBlank()) return null
            val match = VERSION_REGEX.matchEntire(tag.trim()) ?: return null
            val major = match.groupValues[1].toIntOrNull() ?: return null
            val minor = match.groupValues[2].toIntOrNull() ?: return null
            val patchStr = match.groupValues[3]
            val patch = if (patchStr.isNotEmpty()) (patchStr.toIntOrNull() ?: 0) else 0
            val betaSeqStr = match.groupValues[4]
            val isBeta = betaSeqStr.isNotEmpty()
            val betaSeq = if (isBeta) (betaSeqStr.toIntOrNull() ?: 0) else 0
            return AppVersion(major, minor, patch, isBeta, betaSeq, tag.trim())
        }
    }
}

data class GitHubRelease(
    val tagName: String,
    val name: String,
    val isDraft: Boolean,
    val isPrerelease: Boolean,
    val body: String?,
    val apkDownloadUrl: String,
    val apkFileName: String,
    val version: AppVersion
)

data class CachedApkInfo(
    val version: String,
    val timestamp: Long,
    val file: File
)

data class PendingUpdateInfo(
    val version: String,
    val changelog: String = "",
    val isBetaToStableSwitch: Boolean = false,
    val isStableToBetaSwitch: Boolean = false
)

data class AppUpdateCheckResult(
    val isUpdateAvailable: Boolean,
    val isAltered: Boolean,
    val currentVersion: String,
    val latestRelease: GitHubRelease?,
    val cachedApk: CachedApkInfo?,
    val isBetaToStableSwitch: Boolean = false,
    val isStableToBetaSwitch: Boolean = false
)

object UpdateManager {
    private const val PREFS_NAME = "filenest_prefs"
    private const val KEY_LAST_UPDATE_CHECK = "last_update_check"
    private const val KEY_PRIVACY_VERSION = "privacy_policy_version"
    private const val KEY_CACHED_APK_VERSION = "cached_apk_version"
    private const val KEY_CACHED_APK_TIMESTAMP = "cached_apk_timestamp"
    private const val KEY_UPDATE_CHANNEL = "update_channel"
    private const val KEY_PENDING_UPDATE_VERSION = "pending_update_version"
    private const val KEY_PENDING_UPDATE_CHANGELOG = "pending_update_changelog"
    private const val KEY_PENDING_UPDATE_BETA_TO_STABLE = "pending_update_beta_to_stable"
    private const val KEY_PENDING_UPDATE_STABLE_TO_BETA = "pending_update_stable_to_beta"

    private const val GITHUB_RELEASES_API_URL = "https://api.github.com/repos/uniquator/filenest-android/releases?per_page=100"
    private const val PRIVACY_VERSION_URL = "https://uniquator.github.io/filenest/android/privacypolicyversion.txt"
    private const val CREDITS_URL = "https://uniquator.github.io/filenest/android/credits.txt"
    const val CREDITS_HTML_URL = "https://uniquator.github.io/filenest/android/credits.html"

    fun getSelectedChannel(context: Context): UpdateChannel {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val channelStr = prefs.getString(KEY_UPDATE_CHANNEL, UpdateChannel.STABLE.name)
        return try {
            UpdateChannel.valueOf(channelStr ?: UpdateChannel.STABLE.name)
        } catch (e: Exception) {
            UpdateChannel.STABLE
        }
    }

    fun setSelectedChannel(context: Context, channel: UpdateChannel) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(KEY_UPDATE_CHANNEL, channel.name).apply()
    }

    fun getEffectiveChannel(context: Context): UpdateChannel {
        val selected = getSelectedChannel(context)
        if (selected == UpdateChannel.BETA) {
            if (BetaManager.isBetaTester(context)) {
                return UpdateChannel.BETA
            } else {
                // Return to STABLE if beta verification is revoked or user signed out
                setSelectedChannel(context, UpdateChannel.STABLE)
                return UpdateChannel.STABLE
            }
        }
        return UpdateChannel.STABLE
    }

    fun getDeviceAbi(): String {
        val abis = android.os.Build.SUPPORTED_ABIS
        return if (abis != null && abis.isNotEmpty()) abis[0] else "universal"
    }

    fun parseReleasesJson(jsonString: String): List<GitHubRelease> {
        val list = mutableListOf<GitHubRelease>()
        try {
            val jsonArray = JSONArray(jsonString)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val isDraft = obj.optBoolean("draft", false)
                if (isDraft) continue

                val tagName = obj.optString("tag_name", "")
                val version = AppVersion.parse(tagName) ?: continue
                val name = obj.optString("name", tagName)
                val isPrerelease = obj.optBoolean("prerelease", false)
                val body = if (obj.has("body") && !obj.isNull("body")) obj.optString("body") else null

                val assetsArray = obj.optJSONArray("assets") ?: continue
                var selectedApkUrl: String? = null
                var selectedApkName: String? = null

                val expectedAssetPatternPk = "filenest-${tagName.lowercase()}.apk"
                val expectedAssetPatternPl = "filenest-${tagName.lowercase()}.apl"
                val expectedAssetPatternPkNoV = "filenest-${tagName.lowercase().removePrefix("v")}.apk"
                val expectedAssetPatternPlNoV = "filenest-${tagName.lowercase().removePrefix("v")}.apl"

                val deviceAbi = getDeviceAbi().lowercase()
                for (j in 0 until assetsArray.length()) {
                    val assetObj = assetsArray.getJSONObject(j)
                    val assetName = assetObj.optString("name", "")
                    val downloadUrl = assetObj.optString("browser_download_url", "")
                    if (assetName.isEmpty() || downloadUrl.isEmpty()) continue

                    val lowerName = assetName.lowercase()

                    // Match device ABI specific asset if available, or universal / standard pattern
                    if (lowerName.contains(deviceAbi) && (lowerName.endsWith(".apk") || lowerName.endsWith(".apl"))) {
                        selectedApkUrl = downloadUrl
                        selectedApkName = assetName
                        break
                    } else if (lowerName == expectedAssetPatternPk || lowerName == expectedAssetPatternPl ||
                        lowerName == expectedAssetPatternPkNoV || lowerName == expectedAssetPatternPlNoV) {
                        if (selectedApkUrl == null || !selectedApkName.orEmpty().lowercase().contains(deviceAbi)) {
                            selectedApkUrl = downloadUrl
                            selectedApkName = assetName
                        }
                    } else if (selectedApkUrl == null && (lowerName.endsWith(".apk") || lowerName.endsWith(".apl")) && lowerName.startsWith("filenest-")) {
                        selectedApkUrl = downloadUrl
                        selectedApkName = assetName
                    } else if (selectedApkUrl == null && (lowerName.endsWith(".apk") || lowerName.endsWith(".apl"))) {
                        selectedApkUrl = downloadUrl
                        selectedApkName = assetName
                    }
                }

                if (selectedApkUrl != null && selectedApkName != null) {
                    list.add(
                        GitHubRelease(
                            tagName = tagName,
                            name = name,
                            isDraft = isDraft,
                            isPrerelease = isPrerelease,
                            body = body,
                            apkDownloadUrl = selectedApkUrl,
                            apkFileName = selectedApkName,
                            version = version
                        )
                    )
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return list
    }

    fun baseVersionCompare(v1: AppVersion, v2: AppVersion): Int {
        if (v1.major != v2.major) return v1.major.compareTo(v2.major)
        if (v1.minor != v2.minor) return v1.minor.compareTo(v2.minor)
        return v1.patch.compareTo(v2.patch)
    }

    fun findEligibleRelease(
        currentVer: AppVersion,
        targetChannel: UpdateChannel,
        releases: List<GitHubRelease>
    ): GitHubRelease? {
        val eligibleCandidates = releases.filter { release ->
            val relVer = release.version
            when (targetChannel) {
                UpdateChannel.STABLE -> {
                    !relVer.isBeta &&
                    baseVersionCompare(relVer, currentVer) >= 0 &&
                    relVer > currentVer
                }
                UpdateChannel.BETA -> {
                    relVer.isBeta &&
                    baseVersionCompare(relVer, currentVer) >= 0 &&
                    if (currentVer.isBeta) relVer > currentVer else true
                }
            }
        }
        return eligibleCandidates.maxByOrNull { it.version }
    }

    fun filterReleasesByChannel(releases: List<GitHubRelease>, channel: UpdateChannel): List<GitHubRelease> {
        return when (channel) {
            UpdateChannel.STABLE -> releases.filter { !it.isPrerelease }
            UpdateChannel.BETA -> releases.filter { it.isPrerelease }
        }
    }

    fun selectLatestRelease(releases: List<GitHubRelease>, channel: UpdateChannel): GitHubRelease? {
        val filtered = filterReleasesByChannel(releases, channel)
        return filtered.maxByOrNull { it.version }
    }

    suspend fun fetchGitHubReleases(): List<GitHubRelease> = withContext(Dispatchers.IO) {
        try {
            val client = OkHttpClient()
            val request = Request.Builder()
                .url(GITHUB_RELEASES_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Filenest-Android")
                .build()
            client.newCall(request).execute().use { response ->
                if (response.isSuccessful) {
                    val jsonText = response.body?.string() ?: return@withContext emptyList()
                    parseReleasesJson(jsonText)
                } else {
                    emptyList()
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    suspend fun getLatestRelease(context: Context, channel: UpdateChannel = getEffectiveChannel(context)): GitHubRelease? {
        val releases = fetchGitHubReleases()
        return findEligibleRelease(
            currentVer = AppVersion.parse(VersionConfig.VERSION_NAME) ?: AppVersion(0, 0, 0, false, 0, VersionConfig.VERSION_NAME),
            targetChannel = channel,
            releases = releases
        )
    }

    suspend fun checkForUpdate(context: Context, channel: UpdateChannel = getEffectiveChannel(context)): AppUpdateCheckResult = withContext(Dispatchers.IO) {
        val currentVerStr = VersionConfig.VERSION_NAME
        val currentVer = AppVersion.parse(currentVerStr) ?: AppVersion(0, 0, 0, false, 0, currentVerStr)
        val cached = getCachedApkInfo(context)

        val releases = fetchGitHubReleases()
        val eligibleRelease = findEligibleRelease(currentVer, channel, releases)

        val isStableToBetaSwitch = (!currentVer.isBeta && channel == UpdateChannel.BETA)
        val isBetaToStableSwitch = (currentVer.isBeta && channel == UpdateChannel.STABLE)

        if (eligibleRelease == null) {
            val latestChannelRelease = selectLatestRelease(releases, channel)
            val isAltered = latestChannelRelease != null &&
                    latestChannelRelease.version < currentVer &&
                    !currentVer.isBeta &&
                    (channel == UpdateChannel.STABLE)

            return@withContext AppUpdateCheckResult(
                isUpdateAvailable = false,
                isAltered = isAltered,
                currentVersion = currentVerStr,
                latestRelease = latestChannelRelease,
                cachedApk = cached,
                isBetaToStableSwitch = isBetaToStableSwitch,
                isStableToBetaSwitch = isStableToBetaSwitch
            )
        }

        AppUpdateCheckResult(
            isUpdateAvailable = true,
            isAltered = false,
            currentVersion = currentVerStr,
            latestRelease = eligibleRelease,
            cachedApk = cached,
            isBetaToStableSwitch = isBetaToStableSwitch,
            isStableToBetaSwitch = isStableToBetaSwitch
        )
    }

    fun getApkFile(context: Context, tag: String = "latest"): File {
        val safeTag = tag.replace("[^a-zA-Z0-9._-]".toRegex(), "_")
        return File(context.cacheDir, "filenest-update-$safeTag.apk")
    }

    fun isValidApk(context: Context, file: File): Boolean {
        if (!file.exists() || file.length() <= 0L) return false
        return try {
            val pm = context.packageManager
            val info = pm.getPackageArchiveInfo(file.absolutePath, 0)
            info != null && !info.packageName.isNullOrEmpty()
        } catch (e: Exception) {
            false
        }
    }

    fun getCachedApkInfo(context: Context): CachedApkInfo? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val versionTag = prefs.getString(KEY_CACHED_APK_VERSION, null) ?: return null
        val timestamp = prefs.getLong(KEY_CACHED_APK_TIMESTAMP, 0L)
        val currentTime = System.currentTimeMillis()
        val apkFile = getApkFile(context, versionTag)

        if (!apkFile.exists() || !isValidApk(context, apkFile) || (currentTime - timestamp) > 24 * 60 * 60 * 1000L) {
            clearCachedApk(context)
            return null
        }

        val currentVer = AppVersion.parse(VersionConfig.VERSION_NAME) ?: AppVersion(0, 0, 0, false, 0, VersionConfig.VERSION_NAME)
        val cachedVer = AppVersion.parse(versionTag) ?: AppVersion(0, 0, 0, false, 0, versionTag)

        if (cachedVer <= currentVer) {
            clearCachedApk(context)
            return null
        }

        return CachedApkInfo(versionTag, timestamp, apkFile)
    }

    fun saveCachedApkInfo(context: Context, versionTag: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_CACHED_APK_VERSION, versionTag)
            .putLong(KEY_CACHED_APK_TIMESTAMP, System.currentTimeMillis())
            .apply()
    }

    fun clearCachedApk(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val versionTag = prefs.getString(KEY_CACHED_APK_VERSION, null)
        prefs.edit()
            .remove(KEY_CACHED_APK_VERSION)
            .remove(KEY_CACHED_APK_TIMESTAMP)
            .apply()

        if (versionTag != null) {
            val apkFile = getApkFile(context, versionTag)
            if (apkFile.exists()) {
                try { apkFile.delete() } catch (_: Exception) {}
            }
        }
        val legacyFile = File(context.cacheDir, "latest-filenest.apk")
        if (legacyFile.exists()) {
            try { legacyFile.delete() } catch (_: Exception) {}
        }
    }

    fun savePendingUpdate(
        context: Context,
        versionTag: String,
        changelog: String? = null,
        isBetaToStableSwitch: Boolean = false,
        isStableToBetaSwitch: Boolean = false
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .putString(KEY_PENDING_UPDATE_VERSION, versionTag)
            .putString(KEY_PENDING_UPDATE_CHANGELOG, changelog ?: "")
            .putBoolean(KEY_PENDING_UPDATE_BETA_TO_STABLE, isBetaToStableSwitch)
            .putBoolean(KEY_PENDING_UPDATE_STABLE_TO_BETA, isStableToBetaSwitch)
            .apply()
    }

    fun clearPendingUpdate(context: Context) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit()
            .remove(KEY_PENDING_UPDATE_VERSION)
            .remove(KEY_PENDING_UPDATE_CHANGELOG)
            .remove(KEY_PENDING_UPDATE_BETA_TO_STABLE)
            .remove(KEY_PENDING_UPDATE_STABLE_TO_BETA)
            .apply()
    }

    fun getPendingUpdate(context: Context): PendingUpdateInfo? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val versionTag = prefs.getString(KEY_PENDING_UPDATE_VERSION, null) ?: return null
        if (versionTag.isBlank()) {
            clearPendingUpdate(context)
            return null
        }

        val isBetaToStable = prefs.getBoolean(KEY_PENDING_UPDATE_BETA_TO_STABLE, false)
        val isStableToBeta = prefs.getBoolean(KEY_PENDING_UPDATE_STABLE_TO_BETA, false)

        if (versionTag.equals(VersionConfig.VERSION_NAME, ignoreCase = true)) {
            clearPendingUpdate(context)
            return null
        }

        val currentVer = AppVersion.parse(VersionConfig.VERSION_NAME)
        val pendingVer = AppVersion.parse(versionTag)
        if (currentVer != null && pendingVer != null) {
            val isAlreadyInstalled = if (isStableToBeta) {
                currentVer.isBeta && pendingVer <= currentVer
            } else {
                pendingVer <= currentVer
            }
            if (isAlreadyInstalled) {
                clearPendingUpdate(context)
                return null
            }
        }

        return PendingUpdateInfo(
            version = versionTag,
            changelog = prefs.getString(KEY_PENDING_UPDATE_CHANGELOG, "") ?: "",
            isBetaToStableSwitch = isBetaToStable,
            isStableToBetaSwitch = isStableToBeta
        )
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

    suspend fun getLatestVersion(context: Context? = null): String? {
        val channel = if (context != null) getEffectiveChannel(context) else UpdateChannel.STABLE
        val release = fetchGitHubReleases().let { selectLatestRelease(it, channel) }
        return release?.tagName
    }

    sealed class CreditsLoadResult {
        data class Html(val url: String) : CreditsLoadResult()
        data class Text(val content: String) : CreditsLoadResult()
        data object NoInternet : CreditsLoadResult()
    }

    suspend fun loadCredits(): CreditsLoadResult = withContext(Dispatchers.IO) {
        val client = OkHttpClient()
        try {
            val htmlRequest = Request.Builder().url(CREDITS_HTML_URL).build()
            client.newCall(htmlRequest).execute().use { response ->
                if (response.isSuccessful) {
                    return@withContext CreditsLoadResult.Html(CREDITS_HTML_URL)
                }
            }
        } catch (e: java.io.IOException) {
            return@withContext CreditsLoadResult.NoInternet
        } catch (_: Exception) {
            // Fall through to credits.txt
        }

        try {
            val txtRequest = Request.Builder().url(CREDITS_URL).build()
            client.newCall(txtRequest).execute().use { response ->
                if (response.isSuccessful) {
                    val body = response.body?.string()?.trim()
                    if (!body.isNullOrEmpty()) {
                        return@withContext CreditsLoadResult.Text(body)
                    }
                }
            }
        } catch (_: Exception) {
            // Fall through to NoInternet
        }

        CreditsLoadResult.NoInternet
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

    suspend fun getChangelog(context: Context? = null): String? {
        val channel = if (context != null) getEffectiveChannel(context) else UpdateChannel.STABLE
        val release = fetchGitHubReleases().let { selectLatestRelease(it, channel) }
        return release?.body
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
        downloadUrl: String,
        versionTag: String,
        onProgress: (Float) -> Unit,
        onSuccess: (File) -> Unit,
        onFailure: (String) -> Unit
    ) {
        val client = OkHttpClient()
        val request = Request.Builder()
            .url(downloadUrl)
            .header("User-Agent", "Filenest-Android")
            .build()

        client.newCall(request).enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                (context as? ComponentActivity)?.runOnUiThread { onFailure("Download failed: ${e.localizedMessage ?: "Network error"}") }
            }

            override fun onResponse(call: Call, response: Response) {
                if (!response.isSuccessful) {
                    (context as? ComponentActivity)?.runOnUiThread { onFailure("Server error: ${response.code}") }
                    return
                }

                val body = response.body ?: run {
                    (context as? ComponentActivity)?.runOnUiThread { onFailure("Empty response") }
                    return
                }

                val apkFile = getApkFile(context, versionTag)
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

                    if (!isValidApk(context, apkFile)) {
                        try { apkFile.delete() } catch (_: Exception) {}
                        (context as? ComponentActivity)?.runOnUiThread {
                            onFailure("Downloaded file is not a valid APK")
                        }
                        return
                    }

                    saveCachedApkInfo(context, versionTag)

                    (context as? ComponentActivity)?.runOnUiThread {
                        onSuccess(apkFile)
                    }
                } catch (e: Exception) {
                    try { apkFile.delete() } catch (_: Exception) {}
                    (context as? ComponentActivity)?.runOnUiThread { onFailure("Write error: ${e.localizedMessage}") }
                }
            }
        })
    }

    fun downloadAndInstallApk(
        context: Context,
        downloadUrl: String,
        versionTag: String,
        onProgress: (Float) -> Unit,
        onSuccess: () -> Unit,
        onFailure: (String) -> Unit
    ) {
        downloadApk(
            context = context,
            downloadUrl = downloadUrl,
            versionTag = versionTag,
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
