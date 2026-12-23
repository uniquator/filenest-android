package me.uq.filenest

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.documentfile.provider.DocumentFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.FileProvider
import java.io.File

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            
            FilenestTheme(themeMode = themeMode) {
                SettingsScreen(onBack = { finish() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE) }
    
    var themeMode by remember { mutableStateOf(prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM") }
    var imageSelector by remember { mutableStateOf(prefs.getString("image_selector", "APP") ?: "APP") }
    var savingFolderName by remember { mutableStateOf(FileUtils.getSavingFolderName(context)) }

    var isBetaTester by remember { mutableStateOf(BetaManager.isBetaTester(context)) }
    var betaStatus by remember { mutableStateOf(BetaManager.getBetaStatus(context) ?: "") }
    var betaEmail by remember { mutableStateOf(BetaManager.getBetaEmail(context) ?: "") }
    var selectedChannel by remember { mutableStateOf(UpdateManager.getEffectiveChannel(context)) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                isBetaTester = BetaManager.isBetaTester(context)
                betaStatus = BetaManager.getBetaStatus(context) ?: ""
                betaEmail = BetaManager.getBetaEmail(context) ?: ""
                selectedChannel = UpdateManager.getEffectiveChannel(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    var showThemeDialog by remember { mutableStateOf(false) }
    var showImageSelectorDialog by remember { mutableStateOf(false) }
    var showQuickShareSettingsModal by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showFolderInstructionDialog by remember { mutableStateOf(false) }
    var showChannelDialog by remember { mutableStateOf(false) }
    var showOverrideWarning by remember { mutableStateOf<Uri?>(null) }

    var isMigrating by remember { mutableStateOf(false) }
    var migrationProgress by remember { mutableIntStateOf(0) }
    var migrationTotal by remember { mutableIntStateOf(0) }
    var currentMigratingFile by remember { mutableStateOf("") }
    var migrationCancelled by remember { mutableStateOf(false) }

    var isCheckingUpdateForBug by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri ->
            uri?.let {
                val documentFile = DocumentFile.fromTreeUri(context, it)
                if (documentFile != null && documentFile.isDirectory) {
                    // Check if it's different from current
                    val currentUri = FileUtils.getSavingFolderUri(context)
                    if (currentUri != it) {
                        scope.launch {
                            isMigrating = true
                            migrationCancelled = false
                            migrationProgress = 0
                            migrationTotal = 0
                            
                            val success = FileUtils.migrateFiles(
                                context,
                                it,
                                onProgress = { current, total, name ->
                                    migrationProgress = current
                                    migrationTotal = total
                                    currentMigratingFile = name
                                },
                                onCancelled = { migrationCancelled }
                            )

                            if (success && !migrationCancelled) {
                                saveFolderPreference(context, it)
                                savingFolderName = documentFile.name ?: "Selected Folder"
                                FileUtils.createMissingFolders(context)
                                Toast.makeText(context, "Migration complete. New location: ${documentFile.name}", Toast.LENGTH_LONG).show()
                            } else if (migrationCancelled) {
                                Toast.makeText(context, "Migration cancelled", Toast.LENGTH_SHORT).show()
                            } else {
                                Toast.makeText(context, "Migration failed", Toast.LENGTH_SHORT).show()
                            }
                            isMigrating = false
                        }
                    }
                }
            }
        }
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(painter = painterResource(id = R.drawable.back), contentDescription = "Back", modifier = Modifier.size(30.dp))
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            SettingsItem(
                icon = Icons.Default.Palette,
                title = "Theme",
                subtitle = themeMode,
                onClick = { showThemeDialog = true }
            )

            SettingsItem(
                icon = Icons.Default.PhotoLibrary,
                title = "Image Selector",
                subtitle = if (imageSelector == "NATIVE") "Native System Picker" else "Built-in App Picker",
                onClick = { showImageSelectorDialog = true }
            )

            SettingsItem(
                icon = Icons.Default.Folder,
                title = "Saving Folder",
                subtitle = savingFolderName,
                onClick = { showFolderInstructionDialog = true }
            )

            SettingsItem(
                icon = Icons.Default.Share,
                title = "Quick Share App",
                subtitle = "Manage quick share destination apps",
                onClick = { showQuickShareSettingsModal = true }
            )

            SettingsItem(
                icon = Icons.Default.Info,
                title = "Update Channel",
                subtitle = if (selectedChannel == UpdateChannel.BETA) "Beta Channel" else "Stable Channel",
                onClick = {
                    if (isBetaTester) {
                        showChannelDialog = true
                    } else {
                        Toast.makeText(context, "Only verified Beta testers can select the Beta channel.", Toast.LENGTH_LONG).show()
                    }
                }
            )

            SettingsItem(
                icon = Icons.Default.Info,
                title = "About",
                subtitle = "App Info & Updates",
                onClick = { showAboutDialog = true }
            )

            SettingsItem(
                icon = Icons.Default.BugReport,
                title = "Report a Bug",
                subtitle = "Help us improve Filenest",
                onClick = {
                    scope.launch {
                        isCheckingUpdateForBug = true
                        val updateResult = checkForUpdateResult(context)
                        isCheckingUpdateForBug = false
                        
                        when (updateResult) {
                            UpdateResult.LATEST -> {
                                val intent = Intent(context, BugReportActivity::class.java)
                                context.startActivity(intent)
                            }
                            UpdateResult.UPDATE_AVAILABLE -> {
                                Toast.makeText(context, "Please update the app before reporting a bug", Toast.LENGTH_LONG).show()
                                showAboutDialog = true
                            }
                            UpdateResult.ALTERED -> {
                                Toast.makeText(context, "This App is Altered and Not Official", Toast.LENGTH_LONG).show()
                                showAboutDialog = true
                            }
                        }
                    }
                }
            )

            Spacer(modifier = Modifier.weight(1f))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                if (isBetaTester) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.padding(bottom = 8.dp)
                        ) {
                            val formattedStatus = when (betaStatus.lowercase()) {
                                "developer" -> "DEV"
                                "pro" -> "PRO"
                                "normal" -> "NORMAL"
                                else -> betaStatus.uppercase()
                            }
                            Text(
                                text = "$formattedStatus Beta Tester | $betaEmail",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                BetaManager.clearBetaInfo(context)
                                UpdateManager.setSelectedChannel(context, UpdateChannel.STABLE)
                                isBetaTester = false
                                betaStatus = ""
                                betaEmail = ""
                                selectedChannel = UpdateChannel.STABLE
                                Toast.makeText(context, "Signed out from Beta Program", Toast.LENGTH_SHORT).show()
                            },
                            modifier = Modifier.height(36.dp),
                            shape = RoundedCornerShape(18.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 0.dp)
                        ) {
                            Text("Sign out", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(context, BetaRegisterActivity::class.java).apply {
                                putExtra("FROM_SETTINGS", true)
                            }
                            context.startActivity(intent)
                        },
                        modifier = Modifier.height(40.dp),
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 0.dp)
                    ) {
                        Text("Sign in as a Beta Tester", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (isCheckingUpdateForBug) {
        AlertDialog(
            onDismissRequest = { },
            confirmButton = {},
            title = { Text("Checking for Updates") },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(16.dp))
                    Text("Please wait...")
                }
            }
        )
    }

    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("Select Theme") },
            text = {
                Column {
                    listOf("SYSTEM", "LIGHT", "DARK").forEach { mode ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    themeMode = mode
                                    prefs.edit().putString("theme_mode", mode).apply()
                                    showThemeDialog = false
                                    (context as? ComponentActivity)?.recreate()
                                }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = themeMode == mode, onClick = null)
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(mode)
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    if (showImageSelectorDialog) {
        AlertDialog(
            onDismissRequest = { showImageSelectorDialog = false },
            title = { Text("Image Selector") },
            text = {
                Column {
                    listOf("APP", "NATIVE").forEach { type ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    imageSelector = type
                                    prefs.edit().putString("image_selector", type).apply()
                                    showImageSelectorDialog = false
                                }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = imageSelector == type, onClick = null)
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(if (type == "NATIVE") "Native System Picker" else "Built-in App Picker")
                        }
                    }
                }
            },
            confirmButton = {}
        )
    }

    if (showQuickShareSettingsModal) {
        QuickShareSettingsModal(onDismiss = { showQuickShareSettingsModal = false })
    }

    if (showAboutDialog) {
        AboutDialog(onDismiss = { showAboutDialog = false })
    }

    if (isMigrating) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("Migrating Files") },
            text = {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Moving your files to the new location...")
                    Spacer(modifier = Modifier.height(16.dp))
                    if (migrationTotal > 0) {
                        LinearProgressIndicator(
                            progress = { migrationProgress.toFloat() / migrationTotal.toFloat() },
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("$migrationProgress / $migrationTotal", fontSize = 12.sp)
                    } else {
                        CircularProgressIndicator()
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = currentMigratingFile,
                        fontSize = 11.sp,
                        color = Color.Gray,
                        maxLines = 1,
                        textAlign = TextAlign.Center
                    )
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { migrationCancelled = true }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showFolderInstructionDialog) {
        AlertDialog(
            onDismissRequest = { showFolderInstructionDialog = false },
            title = { Text("Select Saving Folder") },
            text = {
                Text("Choose a folder where your converted PDFs and images will be saved. Filenest will create 'PDF' and 'Images' subfolders inside your selected directory.")
            },
            confirmButton = {
                TextButton(onClick = {
                    showFolderInstructionDialog = false
                    folderLauncher.launch(null)
                }) {
                    Text("Select Folder")
                }
            },
            dismissButton = {
                TextButton(onClick = { showFolderInstructionDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showChannelDialog) {
        AlertDialog(
            onDismissRequest = { showChannelDialog = false },
            title = { Text("Select Update Channel") },
            text = {
                Column {
                    listOf(UpdateChannel.STABLE, UpdateChannel.BETA).forEach { channel ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (channel == UpdateChannel.BETA && !isBetaTester) {
                                        Toast.makeText(context, "Only verified Beta testers can switch to Beta.", Toast.LENGTH_SHORT).show()
                                    } else {
                                        UpdateManager.setSelectedChannel(context, channel)
                                        selectedChannel = UpdateManager.getEffectiveChannel(context)
                                        showChannelDialog = false
                                    }
                                }
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = selectedChannel == channel,
                                onClick = null
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Column {
                                Text(
                                    text = if (channel == UpdateChannel.STABLE) "Stable Channel" else "Beta Channel",
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = if (channel == UpdateChannel.STABLE) "Official stable releases (default)" else "Early access preview builds",
                                    fontSize = 12.sp,
                                    color = Color.Gray
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showChannelDialog = false }) {
                    Text("Close")
                }
            }
        )
    }

    showOverrideWarning?.let { uri ->
        AlertDialog(
            onDismissRequest = { showOverrideWarning = null },
            title = { Text("Folder Exists") },
            text = { Text("The folders 'PDF' or 'Images' already exist in this directory. Do you want to move their contents to 'filenest_override' and continue?") },
            confirmButton = {
                TextButton(onClick = {
                    handleFolderOverride(context, uri)
                    saveFolderPreference(context, uri)
                    val df = DocumentFile.fromTreeUri(context, uri)
                    savingFolderName = df?.name ?: "Selected Folder"
                    showOverrideWarning = null
                }) {
                    Text("Override & Move")
                }
            },
            dismissButton = {
                TextButton(onClick = { showOverrideWarning = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

enum class UpdateResult {
    LATEST, UPDATE_AVAILABLE, ALTERED
}

suspend fun checkForUpdateResult(context: Context): UpdateResult {
    return withContext(Dispatchers.IO) {
        try {
            val result = UpdateManager.checkForUpdate(context)
            if (result.latestRelease == null) {
                UpdateResult.LATEST
            } else if (result.isUpdateAvailable || result.isStableToBetaSwitch || result.isBetaToStableSwitch) {
                UpdateResult.UPDATE_AVAILABLE
            } else if (result.isAltered) {
                UpdateResult.ALTERED
            } else {
                UpdateResult.LATEST
            }
        } catch (e: Exception) {
            UpdateResult.LATEST
        }
    }
}

@Composable
fun SettingsItem(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(modifier = Modifier.width(16.dp))
            Column {
                Text(text = title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(text = subtitle, fontSize = 14.sp, color = Color.Gray)
            }
        }
    }
}

@Composable
fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var updateStatus by remember { mutableStateOf("Checking for updates...") }
    var latestRelease by remember { mutableStateOf<GitHubRelease?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var isAltered by remember { mutableStateOf(false) }
    var isStableToBetaSwitch by remember { mutableStateOf(false) }
    var isBetaToStableSwitch by remember { mutableStateOf(false) }
    var isUpdateAvailable by remember { mutableStateOf(false) }
    var showCreditsModal by remember { mutableStateOf(false) }
    val currentVersion = VersionConfig.VERSION_NAME

    val channel = UpdateManager.getEffectiveChannel(context)

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            try {
                val result = UpdateManager.checkForUpdate(context)
                latestRelease = result.latestRelease
                isStableToBetaSwitch = result.isStableToBetaSwitch
                isBetaToStableSwitch = result.isBetaToStableSwitch
                isUpdateAvailable = result.isUpdateAvailable

                if (result.latestRelease == null) {
                    updateStatus = "Failed to fetch updates"
                    return@withContext
                }

                if (result.isBetaToStableSwitch) {
                    updateStatus = "Stable Version is Available: ${result.latestRelease.tagName}"
                } else if (result.isStableToBetaSwitch) {
                    updateStatus = "Beta version available: ${result.latestRelease.tagName} (Beta channel)"
                } else if (result.isUpdateAvailable) {
                    updateStatus = "New version available: ${result.latestRelease.tagName} (${channel.name} channel)"
                } else if (result.isAltered) {
                    updateStatus = "This App is Altered and Not Official"
                    isAltered = true
                } else {
                    updateStatus = "App is up to date (${channel.name} channel)"
                }
            } catch (e: Exception) {
                updateStatus = "Failed to fetch updates"
            }
        }
    }

    if (showCreditsModal) {
        CreditsModal(onDismiss = { showCreditsModal = false })
    }

    AlertDialog(
        onDismissRequest = if (isDownloading) ({}) else onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss, enabled = !isDownloading) { Text("Close") }
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = R.mipmap.logo_foreground),
                    contentDescription = null,
                    modifier = Modifier.size(40.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text("About Filenest")
            }
        },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                Text(text = "Filenest", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(text = "Version $currentVersion", fontSize = 14.sp, color = Color.Gray)
                Spacer(modifier = Modifier.height(16.dp))

                Text(text = "Made with ❤️ in India", fontSize = 14.sp)
                Text(
                    text = "by Bhavesh Rohilla",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://bhaveshrohilla.github.io"))
                        context.startActivity(intent)
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Credits",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable {
                        showCreditsModal = true
                    }
                )

                Spacer(modifier = Modifier.height(16.dp))
                Text(
                    text = updateStatus, 
                    textAlign = TextAlign.Center,
                    color = if (isAltered) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                    fontWeight = if (isAltered) FontWeight.Bold else FontWeight.Normal
                )

                if (isDownloading) {
                    Spacer(modifier = Modifier.height(16.dp))
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(text = "${(downloadProgress * 100).toInt()}%", fontSize = 12.sp)
                } else {
                    latestRelease?.let { release ->
                        val currentAppVer = AppVersion.parse(currentVersion) ?: AppVersion(0, 0, 0, false, 0, "")
                        if (isAltered || isUpdateAvailable || isStableToBetaSwitch || isBetaToStableSwitch || release.version > currentAppVer) {
                            val buttonText = when {
                                isAltered -> "Install Official App"
                                isStableToBetaSwitch -> "Download Beta"
                                isBetaToStableSwitch -> "Download Stable"
                                else -> "Download Latest (${release.tagName})"
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Button(
                                onClick = {
                                    isDownloading = true
                                    downloadProgress = 0f
                                    UpdateManager.downloadAndInstallApk(
                                        context,
                                        downloadUrl = release.apkDownloadUrl,
                                        versionTag = release.tagName,
                                        onProgress = { progress -> downloadProgress = progress },
                                        onSuccess = { isDownloading = false },
                                        onFailure = { error ->
                                            isDownloading = false
                                            updateStatus = "Failed: $error"
                                        }
                                    )
                                },
                                colors = if (isAltered) ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error) else ButtonDefaults.buttonColors()
                            ) {
                                Text(buttonText)
                            }
                        }
                    }
                }
            }
        }
    )
}

@Composable
fun CreditsModal(onDismiss: () -> Unit) {
    var creditsContent by remember { mutableStateOf<String?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isError by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTrigger) {
        isLoading = true
        isError = false
        val content = UpdateManager.getCredits()
        if (content != null) {
            creditsContent = content
            isLoading = false
        } else {
            isError = true
            isLoading = false
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .fillMaxHeight(0.7f)
        ) {
            Column(modifier = Modifier.padding(24.dp)) {
                Text(
                    text = "Credits",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(16.dp))

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (isLoading) {
                        CircularProgressIndicator()
                    } else if (isError) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = "Failed to load credits",
                                color = MaterialTheme.colorScheme.error,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            TextButton(onClick = { refreshTrigger++ }) {
                                Text("Retry")
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .verticalScroll(rememberScrollState())
                        ) {
                            Text(
                                text = creditsContent.orEmpty(),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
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

private fun installApk(context: Context, file: File): Boolean {
    return try {
        val apkUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        true
    } catch (e: Exception) {
        false
    }
}

fun saveFolderPreference(context: Context, uri: Uri) {
    when (val result = StorageFolderManager.processAndSaveSelectedFolder(context, uri)) {
        is ProcessFolderResult.Success -> {
            Toast.makeText(context, "Storage folder updated to '${result.folderName}'", Toast.LENGTH_SHORT).show()
        }
        is ProcessFolderResult.Warning -> {
            Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
        }
        is ProcessFolderResult.Error -> {
            Toast.makeText(context, result.message, Toast.LENGTH_SHORT).show()
        }
    }
}

fun createSubfolders(context: Context, treeUri: Uri) {
    val root = DocumentFile.fromTreeUri(context, treeUri) ?: return
    if (root.findFile("PDF") == null) root.createDirectory("PDF")
    if (root.findFile("Images") == null) root.createDirectory("Images")
}

fun handleFolderOverride(context: Context, treeUri: Uri) {
    val root = DocumentFile.fromTreeUri(context, treeUri) ?: return
    val overrideFolder = root.findFile("filenest_override") ?: root.createDirectory("filenest_override")
    
    val pdfFolder = root.findFile("PDF")
    val imagesFolder = root.findFile("Images")
    
    val timeStamp = System.currentTimeMillis()
    
    pdfFolder?.let { 
        val target = overrideFolder?.createDirectory("PDF_$timeStamp")
        moveContents(context, it, target)
        it.delete()
    }
    imagesFolder?.let {
        val target = overrideFolder?.createDirectory("Images_$timeStamp")
        moveContents(context, it, target)
        it.delete()
    }
    
    root.createDirectory("PDF")
    root.createDirectory("Images")
}

fun moveContents(context: Context, source: DocumentFile, target: DocumentFile?) {
    if (target == null) return
    source.listFiles().forEach { file ->
        if (file.isDirectory) {
            val nextTarget = target.createDirectory(file.name ?: "Folder")
            moveContents(context, file, nextTarget)
            file.delete()
        } else {
            try {
                val newFile = target.createFile(file.type ?: "application/octet-stream", file.name ?: "file")
                if (newFile != null) {
                    context.contentResolver.openInputStream(file.uri)?.use { input ->
                        context.contentResolver.openOutputStream(newFile.uri)?.use { output ->
                            input.copyTo(output)
                        }
                    }
                    file.delete()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}
