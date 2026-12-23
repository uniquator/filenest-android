package me.uq.filenest

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import android.Manifest
import android.app.Activity
import android.os.Build
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.net.Uri
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.result.IntentSenderRequest
import androidx.compose.foundation.shape.CircleShape
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import me.uq.filenest.ui.theme.LocalDarkTheme
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import me.uq.filenest.ui.theme.FilenestTheme

class HomeActivity : ComponentActivity() {

    // 1. Create a reactive state for the theme mode
    private val themeModeState = mutableStateOf("SYSTEM")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Consolidate files silently on startup and ensure folders exist
        FileUtils.createMissingFolders(this)
        FileUtils.consolidateFiles(this)

        // 2. Load the initial preference
        val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        themeModeState.value = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"

        val sharedImages = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra("SHARED_IMAGES", Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>("SHARED_IMAGES")
        }

        setContent {
            // 3. Pass the reactive state value to your theme wrapper
            FilenestTheme(themeMode = themeModeState.value) {
                HomeScreen(initialSharedImages = sharedImages ?: emptyList())
            }
        }
    }

    // 4. Refresh the theme every time the user comes back to this screen!
    override fun onResume() {
        super.onResume()
        val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        themeModeState.value = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
        
        // Refresh and consolidate files on every resume
        FileUtils.consolidateFiles(this)

        // Periodic 2-day Beta user validation check
        lifecycleScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            BetaManager.validateBetaUserIfNeeded(applicationContext)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(initialSharedImages: List<Uri> = emptyList()) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE) }
    
    var selectedCategory by remember { mutableStateOf("PDF") }
    var searchQuery by remember { mutableStateOf("") }
    var showMenu by remember { mutableStateOf(false) }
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
    
    var newVersion by remember { mutableStateOf("") }
    var changelogText by remember { mutableStateOf("") }
    var newPrivacyVersion by remember { mutableIntStateOf(0) }
    
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var isDownloading by remember { mutableStateOf(false) }

    var cachedApkInfo by remember { mutableStateOf<CachedApkInfo?>(null) }
    var latestReleaseInfo by remember { mutableStateOf<GitHubRelease?>(null) }
    var isUpdateAvailable by remember { mutableStateOf(false) }
    var isModalDownloadedState by remember { mutableStateOf(false) }
    var isBetaToStableSwitchState by remember { mutableStateOf(false) }
    var isStableToBetaSwitchState by remember { mutableStateOf(false) }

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
                    if (cached != null && cached.version == releaseTag) {
                        isModalDownloadedState = true
                    } else {
                        isModalDownloadedState = false
                    }
                    showUpdateModal = true
                } else {
                    isUpdateAvailable = false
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
                isModalDownloadedState = true
                showUpdateModal = true
            } else {
                Toast.makeText(context, "Unable to check for updates. Check internet connection.", Toast.LENGTH_SHORT).show()
            }
        }
    }

    var todaySpecialDay by remember { mutableStateOf<SpecialDay?>(null) }
    var showSpecialDayModal by remember { mutableStateOf(false) }

    var showPermissionModal by remember { mutableStateOf(false) }
    var pendingToolAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var isPermanentDenial by remember { mutableStateOf(false) }
    var missingPermissionsList by remember { mutableStateOf<List<String>>(emptyList()) }

    fun getRequiredPermissions(includeCamera: Boolean = true): List<String> {
        return if (includeCamera) listOf(Manifest.permission.CAMERA) else emptyList()
    }

    fun hasStoragePermissions(): Boolean {
        return true
    }

    fun hasCameraPermission(): Boolean {
        return context.checkSelfPermission(Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    fun checkAndRun(action: () -> Unit) {
        action()
    }

    var showScannerNoInternetModal by remember { mutableStateOf(false) }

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
                        if (cached != null && cached.version == releaseTag) {
                            isModalDownloadedState = true
                        } else {
                            isModalDownloadedState = false
                        }
                        showUpdateModal = true
                    } else if (updateCheckResult.isAltered) {
                        newVersion = releaseTag
                        showAlteredModal = true
                    }
                } else if (cachedApkInfo != null) {
                    newVersion = cachedApkInfo!!.version
                    isModalDownloadedState = true
                }

                UpdateManager.markUpdateChecked(context)
            } else if (cachedApkInfo != null) {
                newVersion = cachedApkInfo!!.version
                isModalDownloadedState = true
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
        UpdateModal(
            version = newVersion,
            isDownloaded = isModalDownloadedState,
            isBetaToStableSwitch = isBetaToStableSwitchState,
            isStableToBetaSwitch = isStableToBetaSwitchState,
            onDownload = {
                val release = latestReleaseInfo
                if (release != null) {
                    isDownloading = true
                    downloadProgress = 0f
                    UpdateManager.downloadApk(
                        context,
                        downloadUrl = release.apkDownloadUrl,
                        versionTag = release.tagName,
                        onProgress = { downloadProgress = it },
                        onSuccess = { file ->
                            isDownloading = false
                            cachedApkInfo = UpdateManager.getCachedApkInfo(context)
                            isModalDownloadedState = true
                        },
                        onFailure = { error ->
                            isDownloading = false
                            Toast.makeText(context, error, Toast.LENGTH_SHORT).show()
                        }
                    )
                } else {
                    Toast.makeText(context, "Download URL unavailable", Toast.LENGTH_SHORT).show()
                }
            },
            onInstall = {
                val cached = cachedApkInfo
                if (cached != null) {
                    UpdateManager.installApk(context, cached.file)
                } else {
                    UpdateManager.installApk(context)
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
            onDismiss = { if (!isDownloading) showUpdateModal = false },
            isDownloading = isDownloading,
            progress = downloadProgress
        )
    }

    if (showChangelogModal) {
        ChangelogModal(
            content = changelogText,
            onDismiss = { showChangelogModal = false }
        )
    }
    
    val sections = listOf(
        SectionItem("PDF", R.drawable.pdf, Color(0xFFFFE5E5))
    )

    val allTools = mapOf(
        "PDF" to listOf(
            ToolItem("Image to PDF", "Create PDF from images", R.drawable.pdf, Color(0xFFFF5252)),
            ToolItem("PDF to Image", "Convert PDF pages to images", R.drawable.image, Color(0xFFFF5252)),
            ToolItem("PDF Merge", "Combine multiple PDFs", R.drawable.merge, Color(0xFFFF5252)),
            ToolItem("PDF Split", "Split PDF into multiple files", R.drawable.split, Color(0xFFFF5252)),
            ToolItem("Protect PDF", "Add password to PDF", R.drawable.lock, Color(0xFFFF5252)),
            ToolItem("Unlock PDF", "Remove password from PDF", R.drawable.lock_open, Color(0xFFFF5252)),
            ToolItem("PDF Rearrange", "Reorder PDF pages", R.drawable.rearrange, Color(0xFFFF5252))
        ),
        "Images" to listOf(
            ToolItem("Image Compress", "Reduce image file size", R.drawable.compress, Color(0xFF2196F3)),
            ToolItem("Image Converter", "Convert image formats", R.drawable.convert, Color(0xFF2196F3))
        ),
        "Others" to listOf(
            ToolItem("Text to Speech", "Read text aloud with on-device TTS", R.drawable.tts, Color(0xFFE91E63)),
            ToolItem("WhatsApp Chat", "Chat without saving number", R.drawable.whatsapp, Color(0xFF25D366)),
            ToolItem("QR Generator", "Create custom QR codes", R.drawable.qr, Color(0xFF673AB7)),
            ToolItem("Compass", "Device orientation tool", R.drawable.compass, Color(0xFFFF9800)),
            ToolItem("Location", "Location and satellite info", R.drawable.location, Color(0xFF00BCD4))
        )
    )

    val filteredTools = if (searchQuery.isEmpty()) {
        allTools[selectedCategory] ?: emptyList()
    } else {
        allTools.values.flatten().filter { it.title.contains(searchQuery, ignoreCase = true) }
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.background,
        floatingActionButton = {
            FloatingActionButton(
                onClick = { startDocumentScan() },
                shape = CircleShape,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                elevation = FloatingActionButtonDefaults.elevation(defaultElevation = 6.dp)
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.scan),
                    contentDescription = "Scan Document",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(28.dp)
                )
            }
        },
        floatingActionButtonPosition = FabPosition.End,
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedCategory == "PDF",
                    onClick = { selectedCategory = "PDF" },
                    icon = { Icon(painterResource(id = R.drawable.pdf), contentDescription = null, modifier = Modifier.size(24.dp)) },
                    label = { Text("PDF") }
                )
                NavigationBarItem(
                    selected = selectedCategory == "Images",
                    onClick = { selectedCategory = "Images" },
                    icon = { Icon(painterResource(id = R.drawable.image), contentDescription = null, modifier = Modifier.size(24.dp)) },
                    label = { Text("Images") }
                )
                NavigationBarItem(
                    selected = selectedCategory == "Others",
                    onClick = { selectedCategory = "Others" },
                    icon = { Icon(Icons.Default.MoreHoriz, contentDescription = null, modifier = Modifier.size(24.dp)) },
                    label = { Text("Others") }
                )
            }
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            todaySpecialDay?.let { day ->
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 16.dp)
                        .clickable { showSpecialDayModal = true },
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF808080))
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
                            color = Color.White,
                            modifier = Modifier.align(Alignment.CenterStart)
                        )
                        Text(
                            text = day.date,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.align(Alignment.CenterEnd)
                        )
                    }
                }
            }
            
            // Top Bar: Logo and Icons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                val logoRes = if (isDarkMode) R.mipmap.logo_monochrome_foreground else R.mipmap.logo_foreground
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onLogoClick() }
                        .padding(4.dp)
                ) {
                    Image(
                        painter = painterResource(id = logoRes),
                        contentDescription = "Filenest Logo",
                        modifier = Modifier.height(48.dp)
                    )
                    val cachedVerNum = cachedApkInfo?.version?.toDoubleOrNull() ?: 0.0
                    val newVerNum = newVersion.toDoubleOrNull() ?: 0.0
                    val hasNewerServerUpdate = isUpdateAvailable && (cachedApkInfo == null || newVerNum > cachedVerNum)

                    if (cachedApkInfo != null && !hasNewerServerUpdate) {
                        // Blue dot if downloaded but not installed
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .align(Alignment.TopEnd)
                                .background(Color(0xFF2196F3), CircleShape)
                                .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape)
                        )
                    } else if (isUpdateAvailable) {
                        // Red dot if update is available and not downloaded
                        Box(
                            modifier = Modifier
                                .size(10.dp)
                                .align(Alignment.TopEnd)
                                .background(Color(0xFFFF5252), CircleShape)
                                .border(1.5.dp, MaterialTheme.colorScheme.background, CircleShape)
                        )
                    }
                }

                Row {
                    IconButton(onClick = {
                        val intent = Intent(context, QrScannerActivity::class.java)
                        context.startActivity(intent)
                    }) {
                        Icon(
                            painter = painterResource(id = R.drawable.scanqr),
                            contentDescription = "Scan QR",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    IconButton(onClick = { 
                        checkAndRun {
                            val intent = Intent(context, FilesActivity::class.java)
                            context.startActivity(intent)
                        }
                    }) {
                        Icon(
                            painter = painterResource(id = R.drawable.folder),
                            contentDescription = "My Files",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    IconButton(onClick = {
                        val intent = Intent(context, SettingsActivity::class.java)
                        context.startActivity(intent)
                    }) {
                        Icon(
                            painter = painterResource(id = R.drawable.settings),
                            contentDescription = "Settings",
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            
            // Search Bar - Rounded as per design
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search tools...") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                shape = RoundedCornerShape(30.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = if (isDarkMode) Color(0xFF1E1E1E) else Color(0xFFF5F5F5),
                    unfocusedContainerColor = if (isDarkMode) Color(0xFF1E1E1E) else Color(0xFFF5F5F5),
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = Color.Transparent,
                )
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Tools List
            if (filteredTools.isEmpty() && searchQuery.isNotEmpty()) {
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
                Text(
                    text = if (searchQuery.isEmpty()) "$selectedCategory Tools" else "Search Results",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 16.dp)
                )

                filteredTools.forEach { tool ->
                    ToolCard(tool) {
                        checkAndRun {
                            when (tool.title) {
                                "Image to PDF" -> {
                                    val intent = Intent(context, ImageToPdfActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "PDF to Image" -> {
                                    val intent = Intent(context, PdfToImageActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "Protect PDF" -> {
                                    val intent = Intent(context, PdfProtectActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "Unlock PDF" -> {
                                    val intent = Intent(context, PdfUnlockActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "PDF Rearrange" -> {
                                    val intent = Intent(context, PdfRearrangeActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "PDF Merge" -> {
                                    val intent = Intent(context, PdfMergeActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "PDF Split" -> {
                                    val intent = Intent(context, PdfSplitActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "Image Compress" -> {
                                    val intent = Intent(context, ImageCompressActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "Image Converter" -> {
                                    val intent = Intent(context, ImageConverterActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "Text to Speech" -> {
                                    val intent = Intent(context, TtsActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "WhatsApp Chat" -> {
                                    val intent = Intent(context, WhatsAppChatActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "QR Generator" -> {
                                    val intent = Intent(context, QrGeneratorActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "QR Scanner" -> {
                                    val intent = Intent(context, QrScannerActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "Compass" -> {
                                    val intent = Intent(context, CompassActivity::class.java)
                                    context.startActivity(intent)
                                }
                                "Location" -> {
                                    val intent = Intent(context, LocationActivity::class.java)
                                    context.startActivity(intent)
                                }
                                else -> {
                                    Toast.makeText(context, "Opening ${tool.title}...", Toast.LENGTH_SHORT).show()
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }
            Spacer(modifier = Modifier.height(24.dp))
        }



        if (showSpecialDayModal && todaySpecialDay != null) {
            val day = todaySpecialDay!!
            Dialog(
                onDismissRequest = { showSpecialDayModal = false },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.9f)
                        .padding(16.dp),
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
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

@Composable
fun PrivacyUpdateModal(onAccept: () -> Unit, onWithdraw: () -> Unit) {
    val context = LocalContext.current
    Dialog(
        onDismissRequest = { }, // Mandatory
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
                    painter = painterResource(id = R.drawable.privacy),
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
fun UpdateModal(
    version: String,
    isDownloaded: Boolean = false,
    isBetaToStableSwitch: Boolean = false,
    isStableToBetaSwitch: Boolean = false,
    onDownload: () -> Unit,
    onInstall: () -> Unit = {},
    onChangelog: () -> Unit,
    onDismiss: () -> Unit,
    isDownloading: Boolean,
    progress: Float
) {
    val modalTitle = when {
        isDownloaded -> "Update Ready to Install"
        isBetaToStableSwitch -> "Stable Version is Available"
        isStableToBetaSwitch -> "Beta Version Available"
        else -> "Update Available"
    }

    val modalBody = when {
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

    Dialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !isDownloading, dismissOnClickOutside = !isDownloading)
    ) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth(0.9f)
        ) {
            Box(modifier = Modifier.fillMaxWidth()) {
                if (!isDownloading) {
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close",
                            tint = Color.Gray
                        )
                    }
                }
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Image(
                        painter = painterResource(id = R.mipmap.logo_foreground),
                        contentDescription = null,
                        modifier = Modifier.size(64.dp)
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = modalTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Version $version",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.Gray
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = modalBody,
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "View Changelog",
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.clickable { onChangelog() }
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    
                    if (isDownloading) {
                        LinearProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(text = "${(progress * 100).toInt()}%", fontSize = 12.sp)
                    } else if (isDownloaded) {
                        Button(
                            onClick = onInstall,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text("Install")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = onDismiss) {
                            Text("Later", color = Color.Gray)
                        }
                    } else {
                        Button(
                            onClick = onDownload,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(downloadButtonText)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(onClick = onDismiss) {
                            Text("Later", color = Color.Gray)
                        }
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

data class SectionItem(val title: String, val iconRes: Int, val bgColor: Color)
data class ToolItem(val title: String, val description: String, val iconRes: Int, val color: Color)

@Composable
fun SmallCategoryItem(section: SectionItem, isSelected: Boolean, onClick: () -> Unit) {
    val isDarkMode = LocalDarkTheme.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.clickable { onClick() }
    ) {
        Box(
            modifier = Modifier
                .size(42.dp) // Smaller box
                .clip(RoundedCornerShape(12.dp))
                .background(if (isDarkMode) Color(0xFF1E1E1E) else section.bgColor)
                .then(
                    if (isSelected) {
                        Modifier.border(
                            width = 2.dp,
                            color = if (isDarkMode) Color.White else Color.Black,
                            shape = RoundedCornerShape(12.dp)
                        )
                    } else Modifier
                ),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(id = section.iconRes),
                contentDescription = section.title,
                modifier = Modifier
                    .height(18.dp) // Compact icon
                    .padding(horizontal = 2.dp),
                colorFilter = ColorFilter.tint(if (isDarkMode) section.bgColor else Color.Black)
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = section.title,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.Medium,
            fontSize = 10.sp
        )
    }
}

@Composable
fun ToolCard(tool: ToolItem, onClick: () -> Unit) {
    val isDarkMode = LocalDarkTheme.current
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(90.dp)
            .clickable { onClick() },
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isDarkMode) Color(0xFF1E1E1E) else Color(0xFFF9F9F9)
        )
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
                    .clip(RoundedCornerShape(14.dp))
                    .background(tool.color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = tool.iconRes),
                    contentDescription = null,
                    colorFilter = ColorFilter.tint(tool.color),
                    modifier = Modifier
                        .height(28.dp)
                        .padding(horizontal = 4.dp)
                )
            }
            Spacer(modifier = Modifier.width(20.dp))
            Column {
                Text(
                    text = tool.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = tool.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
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
    val isDarkMode = isSystemInDarkTheme()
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
                    ImageToolItem("Image to PDF", R.drawable.pdf) { onToolSelected("PDF") }
                    if (!isMultiple) {
                        ImageToolItem("Image Compress", R.drawable.compress) { onToolSelected("COMPRESS") }
                    }
                    ImageToolItem("Image Converter", R.drawable.convert) { onToolSelected("CONVERT") }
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
fun ImageToolItem(title: String, iconRes: Int, onClick: () -> Unit) {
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
                painter = painterResource(id = iconRes),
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
