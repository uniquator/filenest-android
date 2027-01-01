@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme
import me.uq.filenest.ui.theme.Mt3PrefKeys

enum class SettingsSubScreen {
    MAIN_OVERVIEW,
    APPEARANCE,
    FILE_MANAGEMENT,
    USER_SHORTCUTS,
    UPDATES_AND_NOTICES,
    ABOUT,
    BUG_REPORTING
}

@Composable
private fun rememberThemeAwareLogoRes(): Int {
    val isDarkMode = LocalDarkTheme.current
    return if (isDarkMode) R.drawable.filenest_dark_tp else R.drawable.filenest_light_tp
}

class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            var themeMode by remember { mutableStateOf(Mt3PrefKeys.getThemeMode(this)) }
            var themeColor by remember { mutableStateOf(Mt3PrefKeys.getThemeColor(this)) }
            var themeFont by remember { mutableStateOf(Mt3PrefKeys.getThemeFont(this)) }

            FilenestTheme(
                themeMode = themeMode,
                themeColor = themeColor,
                themeFont = themeFont
            ) {
                SettingsScreen(
                    onThemeChange = { mode, color, font ->
                        themeMode = mode
                        themeColor = color
                        themeFont = font
                        Mt3PrefKeys.savePreferences(this, color, font, mode)
                    },
                    onBack = { finish() }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    onThemeChange: (mode: String, color: String, font: String) -> Unit,
    onBack: () -> Unit
) {
    var currentSubScreen by remember { mutableStateOf(SettingsSubScreen.MAIN_OVERVIEW) }

    // System Back Gesture / Button Handler
    BackHandler(enabled = currentSubScreen != SettingsSubScreen.MAIN_OVERVIEW) {
        currentSubScreen = SettingsSubScreen.MAIN_OVERVIEW
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = when (currentSubScreen) {
                            SettingsSubScreen.MAIN_OVERVIEW -> "Settings"
                            SettingsSubScreen.APPEARANCE -> "Appearance"
                            SettingsSubScreen.FILE_MANAGEMENT -> "File Management"
                            SettingsSubScreen.USER_SHORTCUTS -> "User Shortcuts"
                            SettingsSubScreen.UPDATES_AND_NOTICES -> "Updates & Notices"
                            SettingsSubScreen.ABOUT -> "About Filenest"
                            SettingsSubScreen.BUG_REPORTING -> "Bug Reporting"
                        },
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (currentSubScreen != SettingsSubScreen.MAIN_OVERVIEW) {
                            currentSubScreen = SettingsSubScreen.MAIN_OVERVIEW
                        } else {
                            onBack()
                        }
                    }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        // Motion Design: Directional Spatial Transitions using Spring Physics
        AnimatedContent(
            targetState = currentSubScreen,
            transitionSpec = {
                if (targetState != SettingsSubScreen.MAIN_OVERVIEW && initialState == SettingsSubScreen.MAIN_OVERVIEW) {
                    // Navigating forward into a sub-screen: slide in from right
                    (slideInHorizontally(
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
                        initialOffsetX = { fullWidth -> fullWidth }
                    ) + fadeIn(animationSpec = tween(220)))
                        .togetherWith(
                            slideOutHorizontally(
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
                                targetOffsetX = { fullWidth -> -fullWidth / 3 }
                            ) + fadeOut(animationSpec = tween(220))
                        )
                } else {
                    // Navigating back out to MAIN_OVERVIEW: slide in from left
                    (slideInHorizontally(
                        animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
                        initialOffsetX = { fullWidth -> -fullWidth / 3 }
                    ) + fadeIn(animationSpec = tween(220)))
                        .togetherWith(
                            slideOutHorizontally(
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow, dampingRatio = Spring.DampingRatioNoBouncy),
                                targetOffsetX = { fullWidth -> fullWidth }
                            ) + fadeOut(animationSpec = tween(220))
                        )
                }
            },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            label = "settings_subscreen_transition"
        ) { subScreen ->
            when (subScreen) {
                SettingsSubScreen.MAIN_OVERVIEW -> MainOverviewScreen(onNavigate = { currentSubScreen = it })
                SettingsSubScreen.APPEARANCE -> AppearanceSubScreen(onThemeChange = onThemeChange)
                SettingsSubScreen.FILE_MANAGEMENT -> FileManagementSubScreen()
                SettingsSubScreen.USER_SHORTCUTS -> UserShortcutsSubScreen()
                SettingsSubScreen.UPDATES_AND_NOTICES -> UpdatesAndNoticesSubScreen()
                SettingsSubScreen.ABOUT -> AboutSubScreen()
                SettingsSubScreen.BUG_REPORTING -> BugReportingSubScreen()
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 1. MAIN OVERVIEW SCREEN
// -----------------------------------------------------------------------------
@Composable
private fun MainOverviewScreen(onNavigate: (SettingsSubScreen) -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE) }

    var themeMode by remember { mutableStateOf(Mt3PrefKeys.getThemeMode(context)) }
    var themeColor by remember { mutableStateOf(Mt3PrefKeys.getThemeColor(context)) }
    var themeFont by remember { mutableStateOf(Mt3PrefKeys.getThemeFont(context)) }
    var savingFolderName by remember { mutableStateOf(FileUtils.getSavingFolderName(context)) }

    var isBetaTester by remember { mutableStateOf(BetaManager.isBetaTester(context)) }
    var betaStatus by remember { mutableStateOf(BetaManager.getBetaStatus(context) ?: "") }
    var betaEmail by remember { mutableStateOf(BetaManager.getBetaEmail(context) ?: "") }
    var selectedChannel by remember { mutableStateOf(UpdateManager.getEffectiveChannel(context)) }

    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                themeMode = Mt3PrefKeys.getThemeMode(context)
                themeColor = Mt3PrefKeys.getThemeColor(context)
                themeFont = Mt3PrefKeys.getThemeFont(context)
                savingFolderName = FileUtils.getSavingFolderName(context)
                isBetaTester = BetaManager.isBetaTester(context)
                betaStatus = BetaManager.getBetaStatus(context) ?: ""
                betaEmail = BetaManager.getBetaEmail(context) ?: ""
                selectedChannel = UpdateManager.getEffectiveChannel(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isDefaultAppMedia = prefs.getBoolean("use_default_app_storage", false)
    val folderSubtitle = if (isDefaultAppMedia) {
        "Android/media Storage (Fallback)"
    } else {
        savingFolderName
    }

    val themeSubtitle = "${themeMode.lowercase().replaceFirstChar { it.uppercase() }} • ${themeColor.lowercase().replaceFirstChar { it.uppercase() }} Accent"
    val channelSubtitle = if (selectedChannel == UpdateChannel.BETA) "Beta Channel (${UpdateManager.getDeviceAbi()})" else "Stable Channel (${UpdateManager.getDeviceAbi()})"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Grouped M3 1.5 Expressive Cards
        ExpressiveSettingsCategoryCard(
            icon = Icons.Rounded.Palette,
            title = "Appearance",
            subtitle = themeSubtitle,
            onClick = { onNavigate(SettingsSubScreen.APPEARANCE) }
        )

        ExpressiveSettingsCategoryCard(
            icon = Icons.Rounded.Folder,
            title = "File Management",
            subtitle = folderSubtitle,
            onClick = { onNavigate(SettingsSubScreen.FILE_MANAGEMENT) }
        )

        ExpressiveSettingsCategoryCard(
            icon = Icons.Rounded.Share,
            title = "User Shortcuts",
            subtitle = "Configure default destination apps for Quick Share",
            onClick = { onNavigate(SettingsSubScreen.USER_SHORTCUTS) }
        )

        ExpressiveSettingsCategoryCard(
            icon = Icons.Rounded.SystemUpdate,
            title = "Updates & Notices",
            subtitle = channelSubtitle,
            onClick = { onNavigate(SettingsSubScreen.UPDATES_AND_NOTICES) }
        )

        ExpressiveSettingsCategoryCard(
            icon = Icons.Rounded.Info,
            title = "About Filenest",
            subtitle = "Version ${VersionConfig.VERSION_NAME} • App Info & Credits",
            onClick = { onNavigate(SettingsSubScreen.ABOUT) }
        )

        ExpressiveSettingsCategoryCard(
            icon = Icons.Rounded.BugReport,
            title = "Bug Reporting",
            subtitle = "Generate error logs & report feedback",
            onClick = { onNavigate(SettingsSubScreen.BUG_REPORTING) }
        )

        if (isBetaTester) {
            Spacer(modifier = Modifier.weight(1f))

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) {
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
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 2. APPEARANCE SUB-SCREEN
// -----------------------------------------------------------------------------
@Composable
private fun AppearanceSubScreen(
    onThemeChange: (mode: String, color: String, font: String) -> Unit
) {
    val context = LocalContext.current
    var currentMode by remember { mutableStateOf(Mt3PrefKeys.getThemeMode(context)) }
    var currentColor by remember { mutableStateOf(Mt3PrefKeys.getThemeColor(context)) }
    var currentFont by remember { mutableStateOf(Mt3PrefKeys.getThemeFont(context)) }

    fun updateSelection(mode: String = currentMode, color: String = currentColor, font: String = currentFont) {
        currentMode = mode
        currentColor = color
        currentFont = font
        onThemeChange(mode, color, font)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Theme Mode Selector
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Theme Mode",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(12.dp))

                val modes = listOf(
                    "SYSTEM" to "System Default",
                    "LIGHT" to "Light Theme",
                    "DARK" to "Dark Theme"
                )

                modes.forEach { (modeKey, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { updateSelection(mode = modeKey) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = currentMode.uppercase() == modeKey,
                            onClick = null
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }

        // Color Scheme Selector
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Accent Color Scheme",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(12.dp))

                val colors = listOf(
                    "GREEN" to Pair("Expressive Green (Default)", Color(0xFF1B6D37)),
                    "PURPLE" to Pair("Expressive Purple", Color(0xFF6750A4)),
                    "BLUE" to Pair("Expressive Blue", Color(0xFF0061A4))
                )

                colors.forEach { (colorKey, details) ->
                    val (label, colorHex) = details
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { updateSelection(color = colorKey) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = currentColor.uppercase() == colorKey,
                            onClick = null
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(colorHex)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }

        // Font Family Selector
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Font Family",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(12.dp))

                val fonts = listOf(
                    "GOOGLE_SANS" to "Google Sans Flex (Default)",
                    "INTER" to "Inter Font",
                    "SYSTEM" to "System Native Font"
                )

                fonts.forEach { (fontKey, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { updateSelection(font = fontKey) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = currentFont.uppercase() == fontKey,
                            onClick = null
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(text = label, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 3. FILE MANAGEMENT SUB-SCREEN
// -----------------------------------------------------------------------------
@Composable
private fun FileManagementSubScreen() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE) }

    var savingFolderName by remember { mutableStateOf(FileUtils.getSavingFolderName(context)) }
    var isDefaultAppMedia by remember { mutableStateOf(prefs.getBoolean("use_default_app_storage", false)) }

    var showFolderInstructionDialog by remember { mutableStateOf(false) }
    var showOverrideWarning by remember { mutableStateOf<Uri?>(null) }

    var isMigrating by remember { mutableStateOf(false) }
    var migrationProgress by remember { mutableIntStateOf(0) }
    var migrationTotal by remember { mutableIntStateOf(0) }
    var currentMigratingFile by remember { mutableStateOf("") }
    var migrationCancelled by remember { mutableStateOf(false) }

    val scope = rememberCoroutineScope()

    val folderLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
        onResult = { uri ->
            uri?.let {
                val documentFile = DocumentFile.fromTreeUri(context, it)
                if (documentFile != null && documentFile.isDirectory) {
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
                                prefs.edit().putBoolean("use_default_app_storage", false).apply()
                                isDefaultAppMedia = false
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

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Active Storage Overview Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Rounded.FolderSpecial,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column {
                        Text(
                            text = "Active Storage Location",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = if (isDefaultAppMedia) "Android/media/ App Storage" else savingFolderName,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = if (isDefaultAppMedia) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface
                ) {
                    Text(
                        text = if (isDefaultAppMedia) {
                            "Permission Fallback Active: Files are stored safely inside Android/media/ without requiring broad storage permissions."
                        } else {
                            "Custom SAF Folder Active: Files are saved in your designated folder tree."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Action 1: Change Custom Folder
        ExpressiveSettingsCategoryCard(
            icon = Icons.Rounded.CreateNewFolder,
            title = "Select Custom Saving Folder",
            subtitle = "Choose a dedicated folder (e.g. Documents/Filenest) using system file picker",
            onClick = { showFolderInstructionDialog = true }
        )

        // Action 2: Use App Media Storage (Fallback)
        ExpressiveSettingsCategoryCard(
            icon = Icons.Rounded.FolderZip,
            title = "Use Android/media Storage (Fallback)",
            subtitle = "Save documents inside Android/media/ without granting broad storage permissions",
            onClick = {
                StorageFolderManager.setupDefaultAppMediaStorage(context)
                isDefaultAppMedia = true
                savingFolderName = "Filenest"
                Toast.makeText(context, "Switched to Android/media Storage Fallback", Toast.LENGTH_SHORT).show()
            }
        )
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
                        ContainedLoadingIndicator()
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
                Button(
                    onClick = {
                        showFolderInstructionDialog = false
                        folderLauncher.launch(null)
                    },
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text("Select Folder")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showFolderInstructionDialog = false },
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text("Cancel")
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
                Button(
                    onClick = {
                        handleFolderOverride(context, uri)
                        saveFolderPreference(context, uri)
                        val df = DocumentFile.fromTreeUri(context, uri)
                        savingFolderName = df?.name ?: "Selected Folder"
                        showOverrideWarning = null
                    },
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text("Override & Move")
                }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = { showOverrideWarning = null },
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text("Cancel")
                }
            }
        )
    }
}

// -----------------------------------------------------------------------------
// 4. USER SHORTCUTS SUB-SCREEN
// -----------------------------------------------------------------------------
@Composable
private fun UserShortcutsSubScreen() {
    val context = LocalContext.current
    var showQuickShareSettingsModal by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        ExpressiveSettingsCategoryCard(
            icon = Icons.Rounded.Share,
            title = "Quick Share App Settings",
            subtitle = "Configure default destination apps for one-tap Quick Share across PDF & Image tools",
            onClick = { showQuickShareSettingsModal = true }
        )
    }

    if (showQuickShareSettingsModal) {
        QuickShareSettingsModal(onDismiss = { showQuickShareSettingsModal = false })
    }
}

// -----------------------------------------------------------------------------
// 5. UPDATES AND NOTICES SUB-SCREEN
// -----------------------------------------------------------------------------
@Composable
private fun ExpressiveContainedLoadingIndicator(
    modifier: Modifier = Modifier,
    label: String = "Checking for updates…"
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            ContainedLoadingIndicator(
                modifier = Modifier.size(24.dp)
            )
            Spacer(modifier = Modifier.width(14.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }
    }
}

@Composable
private fun UpdatesAndNoticesSubScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isBetaTester by remember { mutableStateOf(BetaManager.isBetaTester(context)) }
    var selectedChannel by remember { mutableStateOf(UpdateManager.getEffectiveChannel(context)) }
    var showGoogleVerificationModal by remember { mutableStateOf(false) }

    var isChecking by remember { mutableStateOf(false) }
    var checkError by remember { mutableStateOf<String?>(null) }
    var latestEligibleRelease by remember { mutableStateOf<GitHubRelease?>(null) }
    var isDownloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var downloadError by remember { mutableStateOf<String?>(null) }

    val deviceAbi = remember { UpdateManager.getDeviceAbi() }
    val currentVersionStr = VersionConfig.VERSION_NAME

    fun runUpdateCheck() {
        if (isChecking) return
        isChecking = true
        checkError = null
        downloadError = null
        scope.launch {
            try {
                val checkResult = UpdateManager.checkForUpdate(context, selectedChannel)
                latestEligibleRelease = if (checkResult.isUpdateAvailable) checkResult.latestRelease else null
                UpdateManager.markUpdateChecked(context)
            } catch (e: Exception) {
                checkError = e.localizedMessage ?: "Failed to check for updates"
                latestEligibleRelease = null
            } finally {
                isChecking = false
            }
        }
    }

    LaunchedEffect(selectedChannel) {
        runUpdateCheck()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // CPU Architecture Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Device Architecture (ABI)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "CPU Architecture: $deviceAbi",
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Updates are automatically matched to your device's architecture.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray
                )
            }
        }

        // Update Channel Selector Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Update Channel",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(modifier = Modifier.height(12.dp))

                // Stable Option
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            if (selectedChannel != UpdateChannel.STABLE) {
                                UpdateManager.setSelectedChannel(context, UpdateChannel.STABLE)
                                selectedChannel = UpdateManager.getEffectiveChannel(context)
                                Toast.makeText(context, "Switched to Stable Channel", Toast.LENGTH_SHORT).show()
                            }
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedChannel == UpdateChannel.STABLE,
                        onClick = null
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text("Stable Channel", fontWeight = FontWeight.Bold)
                        Text("Official stable releases (Recommended)", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))

                // Beta Option
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .clickable {
                            isBetaTester = BetaManager.isBetaTester(context)
                            if (isBetaTester) {
                                if (selectedChannel != UpdateChannel.BETA) {
                                    UpdateManager.setSelectedChannel(context, UpdateChannel.BETA)
                                    selectedChannel = UpdateManager.getEffectiveChannel(context)
                                    Toast.makeText(context, "Switched to Beta Channel", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                showGoogleVerificationModal = true
                            }
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = selectedChannel == UpdateChannel.BETA,
                        onClick = null
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text("Beta Channel", fontWeight = FontWeight.Bold)
                        Text("Early access preview builds", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                    }
                }
            }
        }

        // Subsection: Check for Updates
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = "Check for Updates",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "${selectedChannel.name} Channel",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                when {
                    isChecking -> {
                        Box(
                            modifier = Modifier.fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            ExpressiveContainedLoadingIndicator(label = "Checking for updates…")
                        }
                    }

                    checkError != null -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Unable to check for updates",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = checkError ?: "",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            OutlinedButton(
                                onClick = { runUpdateCheck() },
                                shape = RoundedCornerShape(20.dp)
                            ) {
                                Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Retry")
                            }
                        }
                    }

                    latestEligibleRelease != null -> {
                        val release = latestEligibleRelease!!
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.primaryContainer,
                                modifier = Modifier.padding(bottom = 8.dp)
                            ) {
                                Text(
                                    text = "Update Available",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                                )
                            }

                            Text(
                                text = "Version ${release.tagName}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )

                            if (!release.name.isBlank() && release.name != release.tagName) {
                                Text(
                                    text = release.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            if (!release.body.isNullOrBlank()) {
                                Spacer(modifier = Modifier.height(8.dp))
                                Text(
                                    text = release.body,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 4
                                )
                            }

                            Spacer(modifier = Modifier.height(16.dp))

                            if (isDownloading) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    LinearProgressIndicator(
                                        progress = { downloadProgress },
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = "Downloading APK... ${(downloadProgress * 100).toInt()}%",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = Color.Gray,
                                        modifier = Modifier.align(Alignment.CenterHorizontally)
                                    )
                                }
                            } else {
                                if (downloadError != null) {
                                    Text(
                                        text = downloadError ?: "",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(bottom = 8.dp)
                                    )
                                }

                                Button(
                                    onClick = {
                                        isDownloading = true
                                        downloadProgress = 0f
                                        downloadError = null
                                        UpdateManager.downloadAndInstallApk(
                                            context = context,
                                            downloadUrl = release.apkDownloadUrl,
                                            versionTag = release.tagName,
                                            onProgress = { progress -> downloadProgress = progress },
                                            onSuccess = { isDownloading = false },
                                            onFailure = { err ->
                                                isDownloading = false
                                                downloadError = err
                                            }
                                        )
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    shape = RoundedCornerShape(16.dp)
                                ) {
                                    Icon(imageVector = Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Install Update (${release.tagName})", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }

                    else -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = Color(0xFF4CAF50),
                                modifier = Modifier.size(36.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "You're up to date",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "Current version $currentVersionStr on ${selectedChannel.name} channel",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.Gray
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            OutlinedButton(
                                onClick = { runUpdateCheck() },
                                shape = RoundedCornerShape(20.dp)
                            ) {
                                Icon(imageVector = Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Check Again")
                            }
                        }
                    }
                }
            }
        }
    }

    if (showGoogleVerificationModal) {
        GoogleVerificationModal(
            context = context,
            onDismiss = { showGoogleVerificationModal = false },
            onSuccess = {
                showGoogleVerificationModal = false
                isBetaTester = BetaManager.isBetaTester(context)
                selectedChannel = UpdateManager.getEffectiveChannel(context)
                runUpdateCheck()
            }
        )
    }
}

private sealed class BetaAuthState {
    object Idle : BetaAuthState()
    data class Loading(val message: String) : BetaAuthState()
    data class Success(val email: String, val status: String) : BetaAuthState()
    data class AccessDenied(val email: String) : BetaAuthState()
    data class Error(val message: String) : BetaAuthState()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun GoogleVerificationModal(
    context: Context,
    onDismiss: () -> Unit,
    onSuccess: () -> Unit
) {
    val scope = rememberCoroutineScope()
    val logoRes = rememberThemeAwareLogoRes()

    val currentVerStr = VersionConfig.VERSION_NAME
    val currentVer = remember { AppVersion.parse(currentVerStr) ?: AppVersion(0, 0, 0, false, 0, currentVerStr) }

    var isCalculatingBeta by remember { mutableStateOf(true) }
    var expectedBetaRelease by remember { mutableStateOf<GitHubRelease?>(null) }
    var authState by remember { mutableStateOf<BetaAuthState>(BetaAuthState.Idle) }

    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            val releases = UpdateManager.fetchGitHubReleases()
            expectedBetaRelease = UpdateManager.findEligibleRelease(currentVer, UpdateChannel.BETA, releases)
            isCalculatingBeta = false
        }
    }

    fun getWebClientId(): String {
        return try {
            val resId = context.resources.getIdentifier("default_web_client_id", "string", context.packageName)
            if (resId != 0) {
                val str = context.getString(resId)
                if (str.isNotBlank()) str else "525139641586-rdjfk2esh9g6ft28fabd2tds1mnum91t.apps.googleusercontent.com"
            } else {
                "525139641586-rdjfk2esh9g6ft28fabd2tds1mnum91t.apps.googleusercontent.com"
            }
        } catch (e: Exception) {
            "525139641586-rdjfk2esh9g6ft28fabd2tds1mnum91t.apps.googleusercontent.com"
        }
    }

    val googleSignInLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { result ->
        scope.launch {
            authState = BetaAuthState.Loading("Signing in with Google...")
            try {
                val account = GoogleSignIn.getSignedInAccountFromIntent(result.data)
                    .getResult(ApiException::class.java)

                val token = account?.idToken
                var email = account?.email

                if (!token.isNullOrEmpty()) {
                    authState = BetaAuthState.Loading("Authenticating with Firebase...")
                    try {
                        val credential = GoogleAuthProvider.getCredential(token, null)
                        val authResult = FirebaseAuth.getInstance().signInWithCredential(credential).await()
                        email = authResult.user?.email ?: email
                    } catch (fe: Exception) {
                        Log.e("FilenestAuth", "Firebase auth error: ${fe.localizedMessage}", fe)
                    }
                }

                if (!email.isNullOrEmpty()) {
                    authState = BetaAuthState.Loading("Verifying Beta Access...")
                    when (val verificationResult = BetaManager.verifyBetaUser(email)) {
                        is BetaVerificationResult.Success -> {
                            BetaManager.saveBetaInfo(context, verificationResult.email, verificationResult.status)
                            UpdateManager.setSelectedChannel(context, UpdateChannel.BETA)
                            authState = BetaAuthState.Success(verificationResult.email, verificationResult.status)
                            delay(1200)
                            onSuccess()
                        }
                        is BetaVerificationResult.NotABetaUser -> {
                            BetaManager.clearBetaInfo(context)
                            UpdateManager.setSelectedChannel(context, UpdateChannel.STABLE)
                            authState = BetaAuthState.AccessDenied(email)
                        }
                        is BetaVerificationResult.Error -> {
                            authState = BetaAuthState.Error(verificationResult.message)
                        }
                    }
                } else {
                    authState = BetaAuthState.Error("Could not retrieve email from Google Account.")
                }
            } catch (e: ApiException) {
                Log.e("FilenestAuth", "Google Sign-In ApiException statusCode=${e.statusCode}", e)
                if (e.statusCode == 12501 || e.statusCode == 4) {
                    authState = BetaAuthState.Idle
                } else if (e.statusCode == 10) {
                    authState = BetaAuthState.Error("Google Sign-In DEVELOPER_ERROR (10).\nPlease check google-services.json configuration.")
                } else {
                    authState = BetaAuthState.Error("Google Sign-In failed (Code ${e.statusCode}).")
                }
            } catch (e: Exception) {
                Log.e("FilenestAuth", "Authentication failed: ${e.localizedMessage}", e)
                authState = BetaAuthState.Error("Authentication failed: ${e.localizedMessage ?: "Unknown error"}")
            }
        }
    }

    fun startGoogleSignIn() {
        authState = BetaAuthState.Loading("Opening Google Sign-In...")
        val clientId = getWebClientId()
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .apply {
                if (clientId.isNotBlank()) requestIdToken(clientId)
            }
            .build()

        val client = GoogleSignIn.getClient(context, gso)
        googleSignInLauncher.launch(client.signInIntent)
    }

    AlertDialog(
        onDismissRequest = {
            if (authState !is BetaAuthState.Loading) onDismiss()
        },
        confirmButton = {},
        title = null,
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Image(
                    painter = painterResource(id = logoRes),
                    contentDescription = "Filenest Logo",
                    modifier = Modifier.size(64.dp)
                )
                Spacer(modifier = Modifier.height(12.dp))

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.tertiaryContainer
                ) {
                    Text(
                        text = "Beta Update Channel",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Verify Beta Program Access",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(12.dp))

                when (val state = authState) {
                    is BetaAuthState.Idle -> {
                        Text(
                            text = "Google sign-in is required to verify whether your account is authorized for the Filenest Beta Programme. This prevents unauthorized accounts from accessing preview builds.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
                        ) {
                            Column(modifier = Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        imageVector = Icons.Rounded.Info,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Expected Beta Release", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.labelLarge)
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Text("Current Installed Version: $currentVerStr", style = MaterialTheme.typography.bodySmall)

                                if (isCalculatingBeta) {
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        ContainedLoadingIndicator(modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Calculating expected beta release...", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                    }
                                } else if (expectedBetaRelease != null) {
                                    Text("Expected Beta Update: ${expectedBetaRelease!!.tagName}", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                                } else {
                                    Text("Expected Beta Update: No eligible beta release currently available for version $currentVerStr", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                                }

                                Spacer(modifier = Modifier.height(8.dp))
                                Text("Note: Beta releases provide early access to upcoming features, but may contain unfinished tools or bugs.", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        Button(
                            onClick = { startGoogleSignIn() },
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Icon(
                                painter = painterResource(id = R.drawable.google),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Continue with Google", fontWeight = FontWeight.Bold)
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = onDismiss,
                            modifier = Modifier.fillMaxWidth().height(48.dp),
                            shape = RoundedCornerShape(24.dp)
                        ) {
                            Text("Cancel")
                        }
                    }

                    is BetaAuthState.Loading -> {
                        Spacer(modifier = Modifier.height(20.dp))
                        ContainedLoadingIndicator(modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(state.message, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        Spacer(modifier = Modifier.height(20.dp))
                    }

                    is BetaAuthState.Success -> {
                        Spacer(modifier = Modifier.height(16.dp))
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = Color(0xFF4CAF50),
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Beta Access Verified!", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.height(4.dp))
                        Text("Account ${state.email} authorized (${state.status.uppercase()}). Switched to Beta channel.", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                        Spacer(modifier = Modifier.height(16.dp))
                    }

                    is BetaAuthState.AccessDenied -> {
                        Spacer(modifier = Modifier.height(16.dp))
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Beta Access Denied", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Your account (${state.email}) is not registered in the Filenest Beta Programme.", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { authState = BetaAuthState.Idle },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(20.dp)
                            ) {
                                Text("Try Again")
                            }
                            Button(
                                onClick = onDismiss,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(20.dp)
                            ) {
                                Text("Close")
                            }
                        }
                    }

                    is BetaAuthState.Error -> {
                        Spacer(modifier = Modifier.height(16.dp))
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text("Verification Error", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.error)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(state.message, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                        Spacer(modifier = Modifier.height(20.dp))
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { startGoogleSignIn() },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(20.dp)
                            ) {
                                Text("Retry")
                            }
                            Button(
                                onClick = onDismiss,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(20.dp)
                            ) {
                                Text("Close")
                            }
                        }
                    }
                }
            }
        }
    )
}

// -----------------------------------------------------------------------------
// 6. ABOUT SUB-SCREEN
// -----------------------------------------------------------------------------
@Composable
private fun AboutSubScreen() {
    val context = LocalContext.current
    var showCreditsModal by remember { mutableStateOf(false) }
    val currentVersion = VersionConfig.VERSION_NAME
    val logoRes = rememberThemeAwareLogoRes()

    if (showCreditsModal) {
        CreditsModal(onDismiss = { showCreditsModal = false })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.size(100.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Image(
                    painter = painterResource(id = logoRes),
                    contentDescription = null,
                    modifier = Modifier.size(72.dp)
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        Text(text = "Version $currentVersion", fontSize = 14.sp, color = Color.Gray)

        Spacer(modifier = Modifier.height(24.dp))

        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(text = "Made with ❤️ in India", fontSize = 15.sp)
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "by Bhavesh Rohilla",
                    fontSize = 15.sp,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable {
                        val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://bhaveshrohilla.github.io"))
                        context.startActivity(intent)
                    }
                )

                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider()
                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = { showCreditsModal = true },
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Icon(imageVector = Icons.Rounded.FormatQuote, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("View Credits & Libraries")
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// 7. BUG REPORTING SUB-SCREEN
// -----------------------------------------------------------------------------
@Composable
private fun BugReportingSubScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isGenerating by remember { mutableStateOf(false) }
    var logUri by remember { mutableStateOf<Uri?>(null) }
    var logPath by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Rounded.BugReport,
            contentDescription = null,
            modifier = Modifier.size(72.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Help Us Improve Filenest",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Generate an error log file containing system diagnostics and device logs to help us quickly resolve issues.",
            style = MaterialTheme.typography.bodyMedium,
            color = Color.Gray,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(24.dp))

        if (logUri == null) {
            Button(
                onClick = {
                    isGenerating = true
                    scope.launch {
                        val result = generateBugReportLog(context)
                        isGenerating = false
                        if (result != null) {
                            logUri = result.first
                            logPath = result.second
                            Toast.makeText(context, "Log generated successfully", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Failed to generate log", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(28.dp),
                enabled = !isGenerating
            ) {
                if (isGenerating) {
                    ContainedLoadingIndicator(modifier = Modifier.size(28.dp))
                } else {
                    Icon(imageVector = Icons.Rounded.Analytics, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Generate Bug Report Log")
                }
            }
        } else {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            ) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text("Report Generated!", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Saved to: $logPath", fontSize = 12.sp, color = Color.Gray)
                    Spacer(modifier = Modifier.height(16.dp))
                    Button(
                        onClick = {
                            val currentVersion = VersionConfig.VERSION_NAME
                            val url = "https://uniquator.github.io/filenest/android/reportbug?type=android&version=$currentVersion"
                            val intent = Intent(Intent.ACTION_VIEW, url.toUri())
                            context.startActivity(intent)
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Open Bug Report Website")
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_STREAM, logUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share Log File"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Share Log File")
                    }
                }
            }
        }
    }
}

// -----------------------------------------------------------------------------
// COMMON UI COMPONENTS & HELPERS
// -----------------------------------------------------------------------------
@Composable
fun ExpressiveSettingsCategoryCard(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(48.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Spacer(modifier = Modifier.height(2.dp))
                Text(text = subtitle, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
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
fun AboutDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var showCreditsModal by remember { mutableStateOf(false) }
    val currentVersion = VersionConfig.VERSION_NAME
    val logoRes = rememberThemeAwareLogoRes()

    if (showCreditsModal) {
        CreditsModal(onDismiss = { showCreditsModal = false })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Image(
                    painter = painterResource(id = logoRes),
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
            }
        }
    )
}

@Composable
fun CreditsModal(onDismiss: () -> Unit) {
    val context = LocalContext.current
    var creditsResult by remember { mutableStateOf<UpdateManager.CreditsLoadResult?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var isWebViewLoading by remember { mutableStateOf(false) }
    var hasNoInternet by remember { mutableStateOf(false) }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTrigger) {
        isLoading = true
        isWebViewLoading = false
        hasNoInternet = false
        creditsResult = null
        when (val result = UpdateManager.loadCredits()) {
            is UpdateManager.CreditsLoadResult.Html -> {
                creditsResult = result
                isWebViewLoading = true
                isLoading = false
            }
            is UpdateManager.CreditsLoadResult.Text -> {
                creditsResult = result
                isLoading = false
            }
            UpdateManager.CreditsLoadResult.NoInternet -> {
                hasNoInternet = true
                isLoading = false
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Credits",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    when (val result = creditsResult) {
                        is UpdateManager.CreditsLoadResult.Html -> {
                            if (!hasNoInternet) {
                                AndroidView(
                                    factory = { ctx ->
                                        WebView(ctx).apply {
                                            webChromeClient = object : WebChromeClient() {
                                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                                    if (newProgress >= 100) {
                                                        isWebViewLoading = false
                                                    }
                                                }
                                            }
                                            webViewClient = object : WebViewClient() {
                                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                                    super.onPageStarted(view, url, favicon)
                                                    isWebViewLoading = true
                                                }

                                                override fun onPageFinished(view: WebView?, url: String?) {
                                                    super.onPageFinished(view, url)
                                                    isWebViewLoading = false
                                                }

                                                override fun onReceivedError(
                                                    view: WebView?,
                                                    request: WebResourceRequest?,
                                                    error: WebResourceError?
                                                ) {
                                                    super.onReceivedError(view, request, error)
                                                    if (request?.isForMainFrame == true) {
                                                        hasNoInternet = true
                                                        isWebViewLoading = false
                                                    }
                                                }

                                                override fun shouldOverrideUrlLoading(
                                                    view: WebView?,
                                                    request: WebResourceRequest?
                                                ): Boolean {
                                                    val requestUrl = request?.url?.toString() ?: return false
                                                    if (request.isForMainFrame) {
                                                        val requestUri = Uri.parse(requestUrl).buildUpon().fragment(null).build().toString().removeSuffix("/")
                                                        val baseUri = Uri.parse(result.url).buildUpon().fragment(null).build().toString().removeSuffix("/")
                                                        if (requestUri == baseUri) {
                                                            return false
                                                        } else {
                                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(requestUrl)))
                                                            return true
                                                        }
                                                    }
                                                    return false
                                                }
                                            }
                                            settings.javaScriptEnabled = true
                                            settings.domStorageEnabled = true
                                            loadUrl(result.url)
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        is UpdateManager.CreditsLoadResult.Text -> {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 24.dp, vertical = 16.dp)
                            ) {
                                Text(
                                    text = result.content,
                                    style = MaterialTheme.typography.bodyMedium
                                )
                            }
                        }
                        null, UpdateManager.CreditsLoadResult.NoInternet -> Unit
                    }

                    if ((isLoading || isWebViewLoading) && !hasNoInternet) {
                        ContainedLoadingIndicator()
                    }

                    if (hasNoInternet) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(24.dp)
                        ) {
                            Image(
                                painter = painterResource(id = R.mipmap.no_internet_foreground),
                                contentDescription = null,
                                modifier = Modifier.size(120.dp)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = "No Internet",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Please connect to the internet to view credits.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color.Gray,
                                textAlign = TextAlign.Center
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = { refreshTrigger++ },
                                shape = RoundedCornerShape(12.dp)
                            ) {
                                Text("Retry")
                            }
                        }
                    }
                }
            }
        }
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
