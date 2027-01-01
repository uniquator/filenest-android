package me.uq.filenest

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import android.Manifest
import android.app.Activity
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallMerge
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.LocationOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.net.Uri
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextStyle
import me.uq.filenest.ui.theme.GoogleSansFontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.result.IntentSenderRequest
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.foundation.shape.CircleShape
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import me.uq.filenest.ui.theme.LocalDarkTheme
import me.uq.filenest.ui.theme.FilenestTheme
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable

data class ToolItem(
    val id: String,
    val title: String,
    val description: String,
    val icon: ImageVector? = null,
    val iconRes: Int? = null,
    val category: String, // "PDF", "Images", "Other"
    val color: Color
)

object ToolRegistry {
    val ALL_TOOLS = listOf(
        ToolItem("img_to_pdf", "Image to PDF", "Create PDF from images", Icons.Rounded.PictureAsPdf, category = "PDF", color = Color(0xFFFF5252)),
        ToolItem("pdf_to_img", "PDF to Image", "Convert PDF pages to images", Icons.Rounded.Image, category = "PDF", color = Color(0xFFFF5252)),
        ToolItem("pdf_merge", "PDF Merge", "Combine multiple PDFs", Icons.AutoMirrored.Rounded.CallMerge, category = "PDF", color = Color(0xFFFF5252)),
        ToolItem("pdf_split", "PDF Split", "Split PDF into multiple files", Icons.AutoMirrored.Rounded.CallSplit, category = "PDF", color = Color(0xFFFF5252)),
        ToolItem("pdf_protect", "Protect PDF", "Add password to PDF", Icons.Rounded.Lock, category = "PDF", color = Color(0xFFFF5252)),
        ToolItem("pdf_unlock", "Unlock PDF", "Remove password from PDF", Icons.Rounded.LockOpen, category = "PDF", color = Color(0xFFFF5252)),
        ToolItem("pdf_rearrange", "PDF Rearrange", "Reorder PDF pages", Icons.Rounded.Reorder, category = "PDF", color = Color(0xFFFF5252)),
        ToolItem("img_compress", "Image Compress", "Reduce image file size", Icons.Rounded.Compress, category = "Images", color = Color(0xFF2196F3)),
        ToolItem("img_converter", "Image Converter", "Convert image formats", Icons.Rounded.Transform, category = "Images", color = Color(0xFF2196F3)),
        ToolItem("tts", "Text to Speech", "Read text aloud with TTS", Icons.Rounded.RecordVoiceOver, category = "Other", color = Color(0xFFE91E63)),
        ToolItem("whatsapp", "WhatsApp Chat", "Chat without saving number", iconRes = R.drawable.whatsapp, category = "Other", color = Color(0xFF25D366)),
        ToolItem("qr_generator", "QR Generator", "Create custom QR codes", Icons.Rounded.QrCode2, category = "Other", color = Color(0xFF673AB7)),
        ToolItem("qr_scanner", "Scan any QR", "Scan QR codes quickly", Icons.Rounded.QrCodeScanner, category = "Other", color = Color(0xFF4CAF50)),
        ToolItem("compass", "Compass", "Device orientation tool", Icons.Rounded.Explore, category = "Other", color = Color(0xFFFF9800)),
        ToolItem("location", "Location", "Location and satellite info", Icons.Rounded.LocationOn, category = "Other", color = Color(0xFF00BCD4))
    )

    fun findById(id: String): ToolItem? = ALL_TOOLS.find { it.id == id }
}

object ToolUsageManager {
    private const val PREF_USAGE = "filenest_tool_usage"

    fun trackToolUsage(context: Context, toolId: String) {
        val prefs = context.getSharedPreferences(PREF_USAGE, Context.MODE_PRIVATE)
        val currentCount = prefs.getInt("count_$toolId", 0)
        prefs.edit()
            .putInt("count_$toolId", currentCount + 1)
            .putLong("last_used_$toolId", System.currentTimeMillis())
            .apply()
    }

    fun getDistinctUsedCount(context: Context): Int {
        val prefs = context.getSharedPreferences(PREF_USAGE, Context.MODE_PRIVATE)
        return ToolRegistry.ALL_TOOLS.count { prefs.getInt("count_${it.id}", 0) > 0 }
    }

    fun getCustomSlot(context: Context, slotIndex: Int): String? {
        val prefs = context.getSharedPreferences(PREF_USAGE, Context.MODE_PRIVATE)
        return prefs.getString("custom_slot_$slotIndex", null)
    }

    fun setCustomSlot(context: Context, slotIndex: Int, toolId: String) {
        val prefs = context.getSharedPreferences(PREF_USAGE, Context.MODE_PRIVATE)
        prefs.edit().putString("custom_slot_$slotIndex", toolId).apply()
    }

    fun getFeaturedSlot(context: Context, slotIndex: Int): String? {
        val prefs = context.getSharedPreferences(PREF_USAGE, Context.MODE_PRIVATE)
        return prefs.getString("featured_slot_$slotIndex", null)
    }

    fun setFeaturedSlot(context: Context, slotIndex: Int, toolId: String) {
        val prefs = context.getSharedPreferences(PREF_USAGE, Context.MODE_PRIVATE)
        prefs.edit().putString("featured_slot_$slotIndex", toolId).apply()
    }

    fun isFeaturedCustomized(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREF_USAGE, Context.MODE_PRIVATE)
        return (0..2).any { prefs.contains("featured_slot_$it") }
    }

    fun getFeaturedTools(context: Context): List<ToolItem> {
        val defaultFeaturedIds = listOf("img_to_pdf", "qr_scanner", "img_compress")
        val usedFeaturedIds = mutableSetOf<String>()
        val result = mutableListOf<ToolItem>()

        for (i in 0..2) {
            val customId = getFeaturedSlot(context, i)
            val customTool = customId?.let { ToolRegistry.findById(it) }
            if (customTool != null && !usedFeaturedIds.contains(customTool.id)) {
                result.add(customTool)
                usedFeaturedIds.add(customTool.id)
            } else {
                val fallbackId = defaultFeaturedIds.getOrElse(i) { "img_to_pdf" }
                var tool = ToolRegistry.findById(fallbackId)
                if (tool == null || usedFeaturedIds.contains(tool.id)) {
                    tool = ToolRegistry.ALL_TOOLS.firstOrNull { !usedFeaturedIds.contains(it.id) }
                        ?: ToolRegistry.ALL_TOOLS[i]
                }
                result.add(tool)
                usedFeaturedIds.add(tool.id)
            }
        }
        return result
    }

    fun getGridTools(context: Context): List<ToolItem> {
        val prefs = context.getSharedPreferences(PREF_USAGE, Context.MODE_PRIVATE)
        val distinctCount = getDistinctUsedCount(context)
        val isReturningUser = distinctCount > 4

        val defaultIds = listOf("pdf_to_img", "pdf_merge", "pdf_split", "img_converter", "qr_generator", "tts", "whatsapp", "compass", "location")

        val featuredTools = getFeaturedTools(context)
        val usedToolIds = featuredTools.map { it.id }.toMutableSet()

        val sortedUsedTools = ToolRegistry.ALL_TOOLS
            .filter { prefs.getInt("count_${it.id}", 0) > 0 }
            .sortedWith(
                compareByDescending<ToolItem> { prefs.getInt("count_${it.id}", 0) }
                    .thenByDescending { prefs.getLong("last_used_${it.id}", 0L) }
            )

        val result = mutableListOf<ToolItem>()
        for (i in 0..3) {
            val customId = getCustomSlot(context, i)
            val customTool = customId?.let { ToolRegistry.findById(it) }

            if (customTool != null && !usedToolIds.contains(customTool.id)) {
                result.add(customTool)
                usedToolIds.add(customTool.id)
            } else {
                var selectedTool: ToolItem? = null
                if (isReturningUser) {
                    selectedTool = sortedUsedTools.firstOrNull { !usedToolIds.contains(it.id) }
                }
                if (selectedTool == null) {
                    val fallbackId = defaultIds.firstOrNull { !usedToolIds.contains(it) }
                    selectedTool = fallbackId?.let { ToolRegistry.findById(it) }
                }
                if (selectedTool == null) {
                    selectedTool = ToolRegistry.ALL_TOOLS.firstOrNull { !usedToolIds.contains(it.id) }
                        ?: ToolRegistry.ALL_TOOLS[i]
                }
                result.add(selectedTool)
                usedToolIds.add(selectedTool.id)
            }
        }
        return result
    }
}

class HomeActivity : ComponentActivity() {

    private val themeModeState = mutableStateOf("SYSTEM")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        FileUtils.createMissingFolders(this)
        FileUtils.consolidateFiles(this)

        val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        themeModeState.value = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"

        val sharedImages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra("SHARED_IMAGES", Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>("SHARED_IMAGES")
        }

        setContent {
            FilenestTheme {
                HomeScreen(initialSharedImages = sharedImages ?: emptyList())
            }
        }
    }

    override fun onResume() {
        super.onResume()
        FileUtils.consolidateFiles(this)

        lifecycleScope.launch(Dispatchers.IO) {
            BetaManager.validateBetaUserIfNeeded(applicationContext)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(initialSharedImages: List<Uri> = emptyList()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE) }
    
    var selectedTab by remember { mutableStateOf("Home") }
    var searchQuery by remember { mutableStateOf("") }

    // Back navigation: dismiss search first, then return any home section to the main tab.
    // When already on the main tab, let Android perform its normal activity Back behavior.
    BackHandler(enabled = searchQuery.isNotEmpty() || selectedTab != "Home") {
        if (searchQuery.isNotEmpty()) {
            searchQuery = ""
        } else {
            selectedTab = "Home"
        }
    }

    val isDarkMode = LocalDarkTheme.current

    var sharedImages by remember { mutableStateOf(initialSharedImages) }

    LaunchedEffect(initialSharedImages) {
        if (initialSharedImages.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                val cached = initialSharedImages.map { FileUtils.copyUriToCache(context, it) }
                withContext(Dispatchers.Main) {
                    sharedImages = cached
                }
            }
        }
    }

    // Update and Privacy states
    var showUpdateModal by remember { mutableStateOf(false) }
    var showAlteredModal by remember { mutableStateOf(false) }
    var showChangelogModal by remember { mutableStateOf(false) }
    var showPrivacyModal by remember { mutableStateOf(!prefs.getBoolean("privacy_policy_accepted", true)) }
    
    val initialPendingUpdate = remember { UpdateManager.getPendingUpdate(context) }

    var newVersion by remember { mutableStateOf(initialPendingUpdate?.version ?: "") }
    var changelogText by remember { mutableStateOf(initialPendingUpdate?.changelog ?: "") }
    var newPrivacyVersion by remember { mutableIntStateOf(0) }
    
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var isDownloading by remember { mutableStateOf(false) }
    var isCheckingUpdate by remember { mutableStateOf(false) }

    var cachedApkInfo by remember { mutableStateOf<CachedApkInfo?>(null) }
    var latestReleaseInfo by remember { mutableStateOf<GitHubRelease?>(null) }
    var isUpdateAvailable by remember { mutableStateOf(initialPendingUpdate != null) }
    var isModalDownloadedState by remember { mutableStateOf(false) }
    var isBetaToStableSwitchState by remember { mutableStateOf(initialPendingUpdate?.isBetaToStableSwitch ?: false) }
    var isStableToBetaSwitchState by remember { mutableStateOf(initialPendingUpdate?.isStableToBetaSwitch ?: false) }

    fun startApkDownload(release: GitHubRelease) {
        isDownloading = true
        downloadProgress = 0f
        UpdateManager.downloadApk(
            context,
            downloadUrl = release.apkDownloadUrl,
            versionTag = release.tagName,
            onProgress = { downloadProgress = it },
            onSuccess = {
                isDownloading = false
                cachedApkInfo = UpdateManager.getCachedApkInfo(context)
                isModalDownloadedState = true
            },
            onFailure = { error ->
                isDownloading = false
                Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
            }
        )
    }

    fun onLogoClick() {
        scope.launch {
            val updateCheckResult = UpdateManager.checkForUpdate(context)
            val cached = updateCheckResult.cachedApk
            cachedApkInfo = cached
            latestReleaseInfo = updateCheckResult.latestRelease
            isBetaToStableSwitchState = updateCheckResult.isBetaToStableSwitch
            isStableToBetaSwitchState = updateCheckResult.isStableToBetaSwitch

            if (updateCheckResult.latestRelease != null) {
                val releaseTag = updateCheckResult.latestRelease.tagName
                changelogText = updateCheckResult.latestRelease.body ?: "No release notes provided."

                if (updateCheckResult.isUpdateAvailable) {
                    isUpdateAvailable = true
                    newVersion = releaseTag
                    UpdateManager.savePendingUpdate(
                        context = context,
                        versionTag = releaseTag,
                        changelog = changelogText,
                        isBetaToStableSwitch = updateCheckResult.isBetaToStableSwitch,
                        isStableToBetaSwitch = updateCheckResult.isStableToBetaSwitch
                    )
                    if (cached != null && cached.version == releaseTag) {
                        isModalDownloadedState = true
                    } else {
                        isModalDownloadedState = false
                    }
                    showUpdateModal = true
                } else {
                    isUpdateAvailable = false
                    UpdateManager.clearPendingUpdate(context)
                    if (cached != null) {
                        newVersion = cached.version
                        isModalDownloadedState = true
                        showUpdateModal = true
                    } else {
                        Toast.makeText(context, "Filenest is up to date (v${updateCheckResult.currentVersion})", Toast.LENGTH_SHORT).show()
                    }
                }
            } else if (cached != null) {
                newVersion = cached.version
                isUpdateAvailable = true
                isModalDownloadedState = true
                showUpdateModal = true
            } else {
                Toast.makeText(context, "Unable to check for updates. Check internet connection.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    var todaySpecialDay by remember { mutableStateOf<SpecialDay?>(null) }
    var showSpecialDayModal by remember { mutableStateOf(false) }
    var showScannerNoInternetModal by remember { mutableStateOf(false) }

    // Slot selector state for long-press
    var slotToReplace by remember { mutableStateOf<Int?>(null) }
    var featuredSlotToReplace by remember { mutableStateOf<Int?>(null) }
    var gridRefreshTrigger by remember { mutableIntStateOf(0) }

    val docScannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanningResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val pageUris = scanningResult?.pages?.mapNotNull { it.imageUri } ?: emptyList()
            if (pageUris.isNotEmpty()) {
                val previewIntent = Intent(context, ScannedPreviewActivity::class.java).apply {
                    putParcelableArrayListExtra("EXTRA_SCANNED_URIS", ArrayList(pageUris))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(previewIntent)
            }
        }
    }

    fun isNetworkAvailable(ctx: Context): Boolean {
        val connectivityManager = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = connectivityManager.activeNetwork ?: return false
        val activeNetwork = connectivityManager.getNetworkCapabilities(network) ?: return false
        return activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun startDocumentScan() {
        if (!DocumentScannerManager.canProceedWithScanner(context)) {
            showScannerNoInternetModal = true
            return
        }

        val gmsAvailability = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        if (gmsAvailability != ConnectionResult.SUCCESS) {
            Toast.makeText(context, "Google Play services scanner is not available on this device.", Toast.LENGTH_LONG).show()
            return
        }

        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setGalleryImportAllowed(true)
            .setPageLimit(50)
            .setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF
            )
            .build()

        val scanner = GmsDocumentScanning.getClient(options)
        val activity = context as? Activity
        if (activity != null) {
            scanner.getStartScanIntent(activity)
                .addOnSuccessListener { intentSender ->
                    DocumentScannerManager.logScannerOpened(context)
                    docScannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                }
                .addOnFailureListener { e ->
                    DocumentScannerManager.logScannerError(e)
                    Toast.makeText(context, "Document Scanner error: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
        }
    }

    fun launchTool(tool: ToolItem) {
        ToolUsageManager.trackToolUsage(context, tool.id)
        gridRefreshTrigger++
        when (tool.id) {
            "img_to_pdf" -> context.startActivity(Intent(context, ImageToPdfActivity::class.java))
            "pdf_to_img" -> context.startActivity(Intent(context, PdfToImageActivity::class.java))
            "pdf_merge" -> context.startActivity(Intent(context, PdfMergeActivity::class.java))
            "pdf_split" -> context.startActivity(Intent(context, PdfSplitActivity::class.java))
            "pdf_protect" -> context.startActivity(Intent(context, PdfProtectActivity::class.java))
            "pdf_unlock" -> context.startActivity(Intent(context, PdfUnlockActivity::class.java))
            "pdf_rearrange" -> context.startActivity(Intent(context, PdfRearrangeActivity::class.java))
            "img_compress" -> context.startActivity(Intent(context, ImageCompressActivity::class.java))
            "img_converter" -> context.startActivity(Intent(context, ImageConverterActivity::class.java))
            "tts" -> context.startActivity(Intent(context, TtsActivity::class.java))
            "whatsapp" -> context.startActivity(Intent(context, WhatsAppChatActivity::class.java))
            "qr_generator" -> context.startActivity(Intent(context, QrGeneratorActivity::class.java))
            "qr_scanner" -> context.startActivity(Intent(context, QrScannerActivity::class.java))
            "compass" -> context.startActivity(Intent(context, CompassActivity::class.java))
            "location" -> context.startActivity(Intent(context, LocationActivity::class.java))
            else -> Toast.makeText(context, "Opening ${tool.title}...", Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(Unit) {
        scope.launch {
            todaySpecialDay = SpecialDayManager.getTodaySpecialDay(context)
        }
        cachedApkInfo = UpdateManager.getCachedApkInfo(context)

        scope.launch {
            if (UpdateManager.shouldCheckForUpdate(context)) {
                val updateCheckResult = UpdateManager.checkForUpdate(context)
                latestReleaseInfo = updateCheckResult.latestRelease
                val cached = updateCheckResult.cachedApk
                cachedApkInfo = cached
                isBetaToStableSwitchState = updateCheckResult.isBetaToStableSwitch
                isStableToBetaSwitchState = updateCheckResult.isStableToBetaSwitch

                if (updateCheckResult.latestRelease != null) {
                    val releaseTag = updateCheckResult.latestRelease.tagName
                    changelogText = updateCheckResult.latestRelease.body ?: "No release notes provided."

                    if (updateCheckResult.isUpdateAvailable) {
                        newVersion = releaseTag
                        isUpdateAvailable = true
                        UpdateManager.savePendingUpdate(
                            context = context,
                            versionTag = releaseTag,
                            changelog = changelogText,
                            isBetaToStableSwitch = updateCheckResult.isBetaToStableSwitch,
                            isStableToBetaSwitch = updateCheckResult.isStableToBetaSwitch
                        )
                        if (cached != null && cached.version == releaseTag) {
                            isModalDownloadedState = true
                        } else {
                            isModalDownloadedState = false
                        }
                        showUpdateModal = true
                    } else {
                        isUpdateAvailable = false
                        UpdateManager.clearPendingUpdate(context)
                        if (updateCheckResult.isAltered) {
                            newVersion = releaseTag
                            showAlteredModal = true
                        } else if (cached != null) {
                            newVersion = cached.version
                            isModalDownloadedState = true
                        }
                    }
                } else if (cachedApkInfo != null) {
                    newVersion = cachedApkInfo!!.version
                    isUpdateAvailable = true
                    isModalDownloadedState = true
                }

                UpdateManager.markUpdateChecked(context)
            } else {
                val pending = UpdateManager.getPendingUpdate(context)
                if (pending != null) {
                    isUpdateAvailable = true
                    newVersion = pending.version
                    changelogText = pending.changelog
                    isBetaToStableSwitchState = pending.isBetaToStableSwitch
                    isStableToBetaSwitchState = pending.isStableToBetaSwitch
                    isModalDownloadedState = cachedApkInfo != null && cachedApkInfo!!.version == pending.version
                } else if (cachedApkInfo != null) {
                    isUpdateAvailable = true
                    newVersion = cachedApkInfo!!.version
                    isModalDownloadedState = true
                    UpdateManager.savePendingUpdate(context, cachedApkInfo!!.version)
                } else {
                    isUpdateAvailable = false
                }
            }
            
            val remotePrivacyVer = UpdateManager.getRemotePrivacyVersion()
            val localPrivacyVer = UpdateManager.getLocalPrivacyVersion(context)
            if (remotePrivacyVer != null && remotePrivacyVer > localPrivacyVer) {
                newPrivacyVersion = remotePrivacyVer
                prefs.edit().putBoolean("privacy_policy_accepted", false).apply()
                showPrivacyModal = true
            }
        }
    }
    
    if (showPrivacyModal) {
        PrivacyUpdateModal(
            onAccept = {
                prefs.edit().putBoolean("privacy_policy_accepted", true).apply()
                if (newPrivacyVersion > 0) {
                    UpdateManager.savePrivacyVersion(context, newPrivacyVersion)
                }
                showPrivacyModal = false
            },
            onWithdraw = {
                (context as? ComponentActivity)?.finishAffinity()
            }
        )
    }

    if (showAlteredModal) {
        AlteredAppModal(
            onInstallCorrect = {
                val release = latestReleaseInfo
                if (release != null) {
                    isDownloading = true
                    UpdateManager.downloadAndInstallApk(
                        context,
                        downloadUrl = release.apkDownloadUrl,
                        versionTag = release.tagName,
                        onProgress = { downloadProgress = it },
                        onSuccess = { isDownloading = false; showAlteredModal = false },
                        onFailure = { isDownloading = false; Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                    )
                } else {
                    Toast.makeText(context, "Download URL unavailable", Toast.LENGTH_SHORT).show()
                }
            },
            isDownloading = isDownloading,
            progress = downloadProgress
        )
    }

    if (showUpdateModal) {
        FullScreenUpdateView(
            version = newVersion,
            isDownloaded = isModalDownloadedState,
            isBetaToStableSwitch = isBetaToStableSwitchState,
            isStableToBetaSwitch = isStableToBetaSwitchState,
            onDownload = {
                if (isCheckingUpdate || isDownloading) return@FullScreenUpdateView
                scope.launch {
                    isCheckingUpdate = true
                    val previousVersion = newVersion
                    val result = UpdateManager.checkForUpdate(context)
                    isCheckingUpdate = false

                    val latest = result.latestRelease
                    val cached = result.cachedApk
                    latestReleaseInfo = latest
                    cachedApkInfo = cached
                    isBetaToStableSwitchState = result.isBetaToStableSwitch
                    isStableToBetaSwitchState = result.isStableToBetaSwitch

                    if (latest != null) {
                        if (result.isUpdateAvailable) {
                            changelogText = latest.body ?: "No release notes provided."
                            val hasNewerRelease = previousVersion.isNotBlank() && latest.tagName != previousVersion
                            newVersion = latest.tagName
                            isUpdateAvailable = true
                            UpdateManager.savePendingUpdate(
                                context = context,
                                versionTag = latest.tagName,
                                changelog = changelogText,
                                isBetaToStableSwitch = result.isBetaToStableSwitch,
                                isStableToBetaSwitch = result.isStableToBetaSwitch
                            )

                            if (cached != null && cached.version == latest.tagName) {
                                isModalDownloadedState = true
                                Toast.makeText(context, "Version ${latest.tagName} is already downloaded and ready to install.", Toast.LENGTH_SHORT).show()
                            } else {
                                if (cached != null && cached.version != latest.tagName) {
                                    UpdateManager.clearCachedApk(context)
                                    cachedApkInfo = null
                                }
                                isModalDownloadedState = false
                                if (hasNewerRelease) {
                                    Toast.makeText(context, "New version ${latest.tagName} found. Downloading...", Toast.LENGTH_SHORT).show()
                                }
                                startApkDownload(latest)
                            }
                        } else {
                            isUpdateAvailable = false
                            isModalDownloadedState = false
                            UpdateManager.clearPendingUpdate(context)
                            UpdateManager.clearCachedApk(context)
                            cachedApkInfo = null
                            showUpdateModal = false
                            Toast.makeText(context, "Filenest is already up to date (v${result.currentVersion})", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val fallbackRelease = latestReleaseInfo
                        if (fallbackRelease != null) {
                            startApkDownload(fallbackRelease)
                        } else {
                            Toast.makeText(context, "Unable to verify latest version. Check internet connection.", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            },
            onInstall = {
                if (isCheckingUpdate || isDownloading) return@FullScreenUpdateView
                scope.launch {
                    isCheckingUpdate = true
                    val result = UpdateManager.checkForUpdate(context)
                    isCheckingUpdate = false

                    val latest = result.latestRelease
                    val cached = cachedApkInfo ?: result.cachedApk
                    latestReleaseInfo = latest
                    isBetaToStableSwitchState = result.isBetaToStableSwitch
                    isStableToBetaSwitchState = result.isStableToBetaSwitch

                    if (latest != null && result.isUpdateAvailable) {
                        changelogText = latest.body ?: "No release notes provided."
                        val downloadedTag = cached?.version ?: newVersion

                        if (latest.tagName != downloadedTag) {
                            UpdateManager.clearCachedApk(context)
                            cachedApkInfo = null
                            newVersion = latest.tagName
                            isUpdateAvailable = true
                            isModalDownloadedState = false
                            UpdateManager.savePendingUpdate(
                                context = context,
                                versionTag = latest.tagName,
                                changelog = changelogText,
                                isBetaToStableSwitch = result.isBetaToStableSwitch,
                                isStableToBetaSwitch = result.isStableToBetaSwitch
                            )
                            Toast.makeText(context, "New version ${latest.tagName} found. Removing old APK and downloading...", Toast.LENGTH_SHORT).show()
                            startApkDownload(latest)
                            return@launch
                        }
                    } else if (latest != null && !result.isUpdateAvailable) {
                        UpdateManager.clearPendingUpdate(context)
                        UpdateManager.clearCachedApk(context)
                        cachedApkInfo = null
                        isUpdateAvailable = false
                        isModalDownloadedState = false
                        showUpdateModal = false
                        Toast.makeText(context, "Filenest is already up to date (v${result.currentVersion})", Toast.LENGTH_SHORT).show()
                        return@launch
                    }

                    val fileToInstall = cached?.file
                    if (fileToInstall != null && fileToInstall.exists()) {
                        UpdateManager.installApk(context, fileToInstall)
                    } else {
                        UpdateManager.installApk(context)
                    }
                }
            },
            onChangelog = {
                if (changelogText.isNotBlank()) {
                    showChangelogModal = true
                } else {
                    scope.launch {
                        val log = UpdateManager.getChangelog(context)
                        changelogText = log ?: "No release notes provided."
                        showChangelogModal = true
                    }
                }
            },
            onDismiss = { showUpdateModal = false },
            isChecking = isCheckingUpdate,
            isDownloading = isDownloading,
            progress = downloadProgress
        )
        if (showChangelogModal) {
            ChangelogModal(
                content = changelogText,
                onDismiss = { showChangelogModal = false }
            )
        }
        return
    }

    if (showChangelogModal) {
        ChangelogModal(
            content = changelogText,
            onDismiss = { showChangelogModal = false }
        )
    }

    val filteredTools = if (searchQuery.isNotEmpty()) {
        ToolRegistry.ALL_TOOLS.filter { it.title.contains(searchQuery, ignoreCase = true) || it.description.contains(searchQuery, ignoreCase = true) }
    } else if (selectedTab != "Home") {
        ToolRegistry.ALL_TOOLS.filter { it.category == selectedTab }
    } else {
        emptyList()
    }

    val gridTools = remember(gridRefreshTrigger, selectedTab) {
        ToolUsageManager.getGridTools(context)
    }
    val featuredTools = remember(gridRefreshTrigger, selectedTab) {
        ToolUsageManager.getFeaturedTools(context)
    }
    val isFeaturedCustomized = remember(gridRefreshTrigger) {
        ToolUsageManager.isFeaturedCustomized(context)
    }
    val featuredSectionTitle = if (isFeaturedCustomized) "Pinned Tools" else "Featured Tools"

    val distinctUsedCount = remember(gridRefreshTrigger) {
        ToolUsageManager.getDistinctUsedCount(context)
    }
    val gridSectionTitle = if (distinctUsedCount > 4) "Most Used" else "Discover More"

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            // Repositioned slightly lower (bottom = 12.dp) to sit closer to the floating bottom navigation bar
            FloatingActionButton(
                onClick = { startDocumentScan() },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 2.dp, pressedElevation = 4.dp),
                modifier = Modifier.padding(bottom = 12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.DocumentScanner,
                    contentDescription = "Scan Document",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(28.dp)
                )
            }
        },
        floatingActionButtonPosition = FabPosition.End,
        bottomBar = {
            ExpressiveFloatingBottomBar(
                selectedTab = selectedTab,
                onTabSelected = { selectedTab = it }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
                .imePadding()
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            todaySpecialDay?.let { day ->
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                        .clickable { showSpecialDayModal = true },
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp)
                    ) {
                        Text(
                            text = "It's ${day.name} \u2192",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.align(Alignment.CenterStart)
                        )
                        Text(
                            text = day.date,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.align(Alignment.CenterEnd)
                        )
                    }
                }
            }
            
            // Top App Bar: Logo (Left) + Actions in order: Notifications, Files, Settings (Right)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val logoRes = if (isDarkMode) R.drawable.filenest_dark_tp else R.drawable.filenest_light_tp
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { onLogoClick() }
                        .padding(4.dp)
                ) {
                    Image(
                        painter = painterResource(id = logoRes),
                        contentDescription = "Filenest Logo",
                        modifier = Modifier.height(44.dp)
                    )
                    val cachedVerNum = cachedApkInfo?.version?.toDoubleOrNull() ?: 0.0
                    val newVerNum = newVersion.toDoubleOrNull() ?: 0.0
                    val hasNewerServerUpdate = isUpdateAvailable && (cachedApkInfo == null || newVerNum > cachedVerNum)

                    if (cachedApkInfo != null && !hasNewerServerUpdate) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .align(Alignment.TopEnd)
                                .background(Color(0xFF2196F3), CircleShape)
                                .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape)
                        )
                    } else if (isUpdateAvailable) {
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .align(Alignment.TopEnd)
                                .background(Color(0xFFFF5252), CircleShape)
                                .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape)
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // 1. Notifications
                    IconButton(onClick = {
                        val intent = Intent(context, NotificationsActivity::class.java)
                        context.startActivity(intent)
                    }) {
                        Icon(
                            imageVector = Icons.Outlined.Notifications,
                            contentDescription = "Notifications",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    // 2. Files (File Manager)
                    IconButton(onClick = {
                        val intent = Intent(context, FilesActivity::class.java)
                        context.startActivity(intent)
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = "My Files",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    // 3. Settings
                    IconButton(onClick = {
                        val intent = Intent(context, SettingsActivity::class.java)
                        context.startActivity(intent)
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            
            // Full-width Search Bar
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                placeholder = { Text("Search tools...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Clear search")
                        }
                    }
                },
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.Transparent,
                )
            )

            // Conditional Update Banner (compact pill under search bar, only when update is available)
            if (isUpdateAvailable) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    onClick = { showUpdateModal = true },
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.85f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.SystemUpdate,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = "Update Available",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                        Text(
                            text = "Tap to view →",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        )
                    }
                }
            }

            if (searchQuery.isEmpty() && selectedTab == "Home") {
                val greetingText = remember { GreetingUtils.getGreetingText() }
                Text(
                    text = greetingText,
                    style = TextStyle(
                        fontFamily = GoogleSansFontFamily,
                        fontWeight = FontWeight(500),
                        fontSize = 12.5.sp,
                        lineHeight = 15.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 6.dp, bottom = 8.dp)
                )
            } else {
                Spacer(modifier = Modifier.height(20.dp))
            }

            if (searchQuery.isNotEmpty()) {
                Text(
                    text = "Search Results",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                if (filteredTools.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.Search,
                                contentDescription = null,
                                modifier = Modifier.size(64.dp),
                                tint = Color.Gray.copy(alpha = 0.5f)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "No results found for \"$searchQuery\"",
                                style = MaterialTheme.typography.bodyLarge,
                                color = Color.Gray,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                } else {
                    filteredTools.forEach { tool ->
                        ExpressiveToolCard(tool) { launchTool(tool) }
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            } else if (selectedTab != "Home") {
                Text(
                    text = "$selectedTab Tools",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                filteredTools.forEach { tool ->
                    ExpressiveToolCard(tool) { launchTool(tool) }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            } else {
                // Home tab view: Bento Grid + Dynamic 2x2 Grid
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = featuredSectionTitle,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Bento Grid
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(210.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val mainTool = featuredTools[0]
                    BentoMainCard(
                        tool = mainTool,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        onClick = { launchTool(mainTool) },
                        onLongClick = { featuredSlotToReplace = 0 }
                    )

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        val topTool = featuredTools[1]
                        val bottomTool = featuredTools[2]

                        BentoSubCard(
                            tool = topTool,
                            modifier = Modifier.weight(1f),
                            onClick = { launchTool(topTool) },
                            onLongClick = { featuredSlotToReplace = 1 }
                        )

                        BentoSubCard(
                            tool = bottomTool,
                            modifier = Modifier.weight(1f),
                            onClick = { launchTool(bottomTool) },
                            onLongClick = { featuredSlotToReplace = 2 }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Dynamic 2x2 Section: Discover More vs Most Used
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = gridSectionTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        GridToolCard(
                            tool = gridTools[0],
                            modifier = Modifier.weight(1f),
                            onClick = { launchTool(gridTools[0]) },
                            onLongClick = { slotToReplace = 0 }
                        )
                        GridToolCard(
                            tool = gridTools[1],
                            modifier = Modifier.weight(1f),
                            onClick = { launchTool(gridTools[1]) },
                            onLongClick = { slotToReplace = 1 }
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        GridToolCard(
                            tool = gridTools[2],
                            modifier = Modifier.weight(1f),
                            onClick = { launchTool(gridTools[2]) },
                            onLongClick = { slotToReplace = 2 }
                        )
                        GridToolCard(
                            tool = gridTools[3],
                            modifier = Modifier.weight(1f),
                            onClick = { launchTool(gridTools[3]) },
                            onLongClick = { slotToReplace = 3 }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(100.dp))
        }

        // Dialog for replacing featured slot on long-press
        if (featuredSlotToReplace != null) {
            val slotIndex = featuredSlotToReplace!!
            val currentFeatured = ToolUsageManager.getFeaturedTools(context)
            val currentGrid = ToolUsageManager.getGridTools(context)
            val excludedIds = (currentFeatured.map { it.id } + currentGrid.map { it.id }).toSet() - currentFeatured[slotIndex].id

            ToolSelectorModal(
                excludedToolIds = excludedIds,
                onDismiss = { featuredSlotToReplace = null },
                onSelectTool = { selectedTool ->
                    ToolUsageManager.setFeaturedSlot(context, slotIndex, selectedTool.id)
                    gridRefreshTrigger++
                    featuredSlotToReplace = null
                    Toast.makeText(context, "Replaced slot with ${selectedTool.title}", Toast.LENGTH_SHORT).show()
                }
            )
        }

        // Dialog for replacing a grid slot on long-press
        if (slotToReplace != null) {
            val slotIndex = slotToReplace!!
            val currentFeatured = ToolUsageManager.getFeaturedTools(context)
            val currentGrid = ToolUsageManager.getGridTools(context)
            val excludedIds = (currentFeatured.map { it.id } + currentGrid.map { it.id }).toSet() - currentGrid[slotIndex].id

            ToolSelectorModal(
                excludedToolIds = excludedIds,
                onDismiss = { slotToReplace = null },
                onSelectTool = { selectedTool ->
                    ToolUsageManager.setCustomSlot(context, slotIndex, selectedTool.id)
                    gridRefreshTrigger++
                    slotToReplace = null
                    Toast.makeText(context, "Replaced slot with ${selectedTool.title}", Toast.LENGTH_SHORT).show()
                }
            )
        }

        if (showSpecialDayModal && todaySpecialDay != null) {
            val day = todaySpecialDay!!
            Dialog(
                onDismissRequest = { showSpecialDayModal = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .padding(16.dp),
                    shape = RoundedCornerShape(24.dp),
                    color = MaterialTheme.colorScheme.surface
                ) {
                    Column(
                        modifier = Modifier.padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = day.name,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = day.description,
                            style = MaterialTheme.typography.bodyLarge,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            OutlinedButton(
                                onClick = { showSpecialDayModal = false },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Close")
                            }
                            Button(
                                onClick = {
                                    showSpecialDayModal = false
                                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(day.link))
                                    context.startActivity(intent)
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Know More")
                            }
                        }
                    }
                }
            }
        }

        if (sharedImages.isNotEmpty()) {
            ImageToolSelectorDialog(
                isMultiple = sharedImages.size > 1,
                onDismiss = { sharedImages = emptyList() },
                onToolSelected = { tool ->
                    val uris = ArrayList(sharedImages)
                    sharedImages = emptyList()
                    when (tool) {
                        "PDF" -> {
                            val intent = Intent(context, ImageToPdfActivity::class.java).apply {
                                putParcelableArrayListExtra("INITIAL_URIS", uris)
                            }
                            FileUtils.attachClipData(intent, uris, "Images")
                            context.startActivity(intent)
                        }
                        "COMPRESS" -> {
                            val intent = Intent(context, ImageCompressActivity::class.java).apply {
                                putParcelableArrayListExtra("INITIAL_URIS", uris)
                            }
                            FileUtils.attachClipData(intent, uris, "Images")
                            context.startActivity(intent)
                        }
                        "CONVERT" -> {
                            val intent = Intent(context, ImageConverterActivity::class.java).apply {
                                putParcelableArrayListExtra("INITIAL_URIS", uris)
                            }
                            FileUtils.attachClipData(intent, uris, "Images")
                            context.startActivity(intent)
                        }
                    }
                }
            )
        }

        if (showScannerNoInternetModal) {
            ScannerNoInternetModal(
                onDismiss = { showScannerNoInternetModal = false },
                onRetry = {
                    showScannerNoInternetModal = false
                    if (isNetworkAvailable(context)) {
                        startDocumentScan()
                    } else {
                        Toast.makeText(context, "Still offline. Please connect to internet and try again.", Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
    }
}

// Bento Grid Main Card (Large left card)
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BentoMainCard(
    tool: ToolItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(tool.color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                if (tool.icon != null) {
                    Icon(
                        imageVector = tool.icon,
                        contentDescription = null,
                        tint = tool.color,
                        modifier = Modifier.size(32.dp)
                    )
                } else if (tool.iconRes != null) {
                    Image(
                        painter = painterResource(id = tool.iconRes),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(tool.color),
                        modifier = Modifier.size(32.dp)
                    )
                }
            }

            Column {
                Text(
                    text = tool.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = tool.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

// Bento Grid Sub Cards (Stacked right cards)
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BentoSubCard(
    tool: ToolItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null
) {
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tool.color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                if (tool.icon != null) {
                    Icon(
                        imageVector = tool.icon,
                        contentDescription = null,
                        tint = tool.color,
                        modifier = Modifier.size(24.dp)
                    )
                } else if (tool.iconRes != null) {
                    Image(
                        painter = painterResource(id = tool.iconRes),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(tool.color),
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = tool.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = tool.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

// 2x2 Grid Tool Card with Long Press support
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun GridToolCard(
    tool: ToolItem,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    Surface(
        modifier = modifier
            .height(110.dp)
            .clip(RoundedCornerShape(20.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(tool.color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                if (tool.icon != null) {
                    Icon(
                        imageVector = tool.icon,
                        contentDescription = null,
                        tint = tool.color,
                        modifier = Modifier.size(22.dp)
                    )
                } else if (tool.iconRes != null) {
                    Image(
                        painter = painterResource(id = tool.iconRes),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(tool.color),
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Column {
                Text(
                    text = tool.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = tool.description,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

// Modal dialog for selecting replacement tool
@Composable
fun ToolSelectorModal(
    excludedToolIds: Set<String> = emptySet(),
    onDismiss: () -> Unit,
    onSelectTool: (ToolItem) -> Unit
) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .fillMaxHeight(0.75f)
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Text(
                    text = "Select Tool for Slot",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Choose a tool to place in this slot",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))

                val availableTools = ToolRegistry.ALL_TOOLS.filter { it.id !in excludedToolIds }

                Box(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    if (availableTools.isEmpty()) {
                        Text(
                            text = "All tools are already placed on your Home screen.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            availableTools.forEach { tool ->
                                Surface(
                                    onClick = { onSelectTool(tool) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(tool.color.copy(alpha = 0.15f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (tool.icon != null) {
                                                Icon(
                                                    imageVector = tool.icon,
                                                    contentDescription = null,
                                                    tint = tool.color,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            } else if (tool.iconRes != null) {
                                                Image(
                                                    painter = painterResource(id = tool.iconRes),
                                                    contentDescription = null,
                                                    colorFilter = ColorFilter.tint(tool.color),
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = tool.title,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold
                                            )
                                            Text(
                                                text = tool.description,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Cancel")
                }
            }
        }
    }
}

// Floating Bottom Navigation Bar with Liquid Slide active indicator & custom press effect
@Composable
fun ExpressiveFloatingBottomBar(
    selectedTab: String,
    onTabSelected: (String) -> Unit
) {
    val tabs = listOf(
        Pair("Home", Icons.Rounded.Home),
        Pair("PDF", Icons.Rounded.PictureAsPdf),
        Pair("Images", Icons.Rounded.Image),
        Pair("Other", Icons.Rounded.MoreHoriz)
    )

    val selectedIndex = tabs.indexOfFirst { it.first == selectedTab }.coerceAtLeast(0)

    val slideOffset by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = spring(
            stiffness = Spring.StiffnessMediumLow,
            dampingRatio = Spring.DampingRatioLowBouncy
        ),
        label = "liquid_slide"
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.95f),
            tonalElevation = 0.dp,
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val tabWidth = maxWidth / tabs.size
                
                // Liquid Slide active indicator box
                Box(
                    modifier = Modifier
                        .offset(x = tabWidth * slideOffset)
                        .width(tabWidth)
                        .fillMaxHeight()
                        .padding(horizontal = 6.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(26.dp))
                        .background(MaterialTheme.colorScheme.primaryContainer)
                )

                Row(modifier = Modifier.fillMaxSize()) {
                    tabs.forEach { (tabName, icon) ->
                        val isSelected = tabName == selectedTab
                        val interactionSource = remember { MutableInteractionSource() }
                        val isPressed by interactionSource.collectIsPressedAsState()

                        // Custom translucent press state color dynamically derived from active theme primary color
                        val pressOverlayColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)

                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .padding(horizontal = 4.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(24.dp))
                                .background(if (isPressed) pressOverlayColor else Color.Transparent)
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    onClick = { onTabSelected(tabName) }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = tabName,
                                    tint = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(22.dp)
                                )
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(
                                    text = tabName,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

// Tool Card for full-width tool listings across the app (restored previous larger dimensions: height 90dp, icon 54dp, etc.)
@Composable
fun ExpressiveToolCard(tool: ToolItem, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .height(90.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(tool.color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                if (tool.icon != null) {
                    Icon(
                        imageVector = tool.icon,
                        contentDescription = null,
                        tint = tool.color,
                        modifier = Modifier.size(28.dp)
                    )
                } else if (tool.iconRes != null) {
                    Image(
                        painter = painterResource(id = tool.iconRes),
                        contentDescription = null,
                        colorFilter = ColorFilter.tint(tool.color),
                        modifier = Modifier
                            .size(28.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(20.dp))
            Column {
                Text(
                    text = tool.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = tool.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun PrivacyUpdateModal(onAccept: () -> Unit, onWithdraw: () -> Unit) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = { },
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(0.9f)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Rounded.PrivacyTip,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(48.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "Privacy Policy Updated",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "We have updated our privacy policy. To continue using Filenest, please review and agree to the new terms.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "View Privacy Policy",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://uniquator.github.io/public/policies/filenest"))
                        context.startActivity(intent)
                    }
                )
                Spacer(modifier = Modifier.height(24.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onWithdraw,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Withdraw")
                    }
                    Button(
                        onClick = onAccept,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Agree")
                    }
                }
            }
        }
    }
}

@Composable
fun AlteredAppModal(
    onInstallCorrect: () -> Unit,
    isDownloading: Boolean,
    progress: Float
) {
    Dialog(
        onDismissRequest = { },
        properties = DialogProperties(dismissOnBackPress = false, dismissOnClickOutside = false)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(0.9f)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "This App is Altered and Not Official",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    color = MaterialTheme.colorScheme.error
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "The version you are using seems to be modified or unofficial. Please install the official version for your safety.",
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(24.dp))
                
                if (isDownloading) {
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(text = "${(progress * 100).toInt()}%", fontSize = 12.sp)
                } else {
                    Button(
                        onClick = onInstallCorrect,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text("Install Official App")
                    }
                }
            }
        }
    }
}

@Composable
fun FullScreenUpdateView(
    version: String,
    isDownloaded: Boolean = false,
    isBetaToStableSwitch: Boolean = false,
    isStableToBetaSwitch: Boolean = false,
    onDownload: () -> Unit,
    onInstall: () -> Unit = {},
    onChangelog: () -> Unit,
    onDismiss: () -> Unit,
    isChecking: Boolean = false,
    isDownloading: Boolean,
    progress: Float
) {
    val isDarkMode = LocalDarkTheme.current
    BackHandler {
        onDismiss()
    }

    val updateTitle = when {
        isDownloaded -> "Update Ready to Install"
        isBetaToStableSwitch -> "Stable Version is Available"
        isStableToBetaSwitch -> "Beta Version Available"
        else -> "Update Available"
    }

    val updateBody = when {
        isDownloaded -> "The update is downloaded and ready to install. Install now to get the latest features."
        isBetaToStableSwitch -> "You have signed out of the Beta program. A stable release of Filenest is available for installation."
        isStableToBetaSwitch -> "You are on the Beta update channel. A new beta release of Filenest is available."
        else -> "A new version of Filenest is available. Update now for new features and improvements."
    }

    val downloadButtonText = when {
        isStableToBetaSwitch -> "Download Beta"
        isBetaToStableSwitch -> "Download Stable"
        else -> "Download Update"
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back to Home",
                        modifier = Modifier.size(28.dp)
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    text = "App Update",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
            }

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 16.dp)
            ) {
                Image(
                    painter = painterResource(id = if (isDarkMode) R.drawable.filenest_dark_tp else R.drawable.filenest_light_tp),
                    contentDescription = "Filenest Logo",
                    modifier = Modifier.size(96.dp)
                )
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = updateTitle,
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Version $version",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray
                )
                Spacer(modifier = Modifier.height(20.dp))
                Text(
                    text = updateBody,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = "View Changelog",
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.clickable { onChangelog() }
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (isDownloading) {
                    WavyLinearProgressIndicator(
                        progress = progress,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(20.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Downloading... ${(progress * 100).toInt()}%",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                } else if (isDownloaded) {
                    Button(
                        onClick = onInstall,
                        enabled = !isChecking,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(if (isChecking) "Checking..." else "Install Update", fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Later")
                    }
                } else {
                    Button(
                        onClick = onDownload,
                        enabled = !isChecking,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text(if (isChecking) "Checking..." else downloadButtonText, fontWeight = FontWeight.Bold)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Later")
                    }
                }
            }
        }
    }
}

@Composable
fun ChangelogModal(content: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(0.9f).fillMaxHeight(0.7f)
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = "What's New",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(16.dp))
                Box(modifier = Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Text(text = content, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(modifier = Modifier.height(16.dp))
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("Close")
                }
            }
        }
    }
}

@Composable
fun ImageToolSelectorDialog(
    isMultiple: Boolean,
    onDismiss: () -> Unit,
    onToolSelected: (String) -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .wrapContentHeight(),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (isMultiple) "Multiple Images Selected" else "Select Image Tool",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                
                Spacer(modifier = Modifier.height(24.dp))
                
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ImageToolItem("Image to PDF", Icons.Rounded.PictureAsPdf) { onToolSelected("PDF") }
                    if (!isMultiple) {
                        ImageToolItem("Image Compress", Icons.Rounded.Compress) { onToolSelected("COMPRESS") }
                    }
                    ImageToolItem("Image Converter", Icons.Rounded.Transform) { onToolSelected("CONVERT") }
                }
                
                Spacer(modifier = Modifier.height(24.dp))
                
                TextButton(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Cancel", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}

@Composable
fun ImageToolItem(title: String, icon: ImageVector, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(28.dp)
            )
            Spacer(modifier = Modifier.width(20.dp))
            Text(
                title, 
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
