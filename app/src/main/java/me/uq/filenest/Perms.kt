package me.uq.filenest

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.Mt3PrefKeys

class PermsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.decorView.isForceDarkAllowed = false
        }

        enableEdgeToEdge()

        val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        val themeMode = Mt3PrefKeys.getThemeMode(this)
        val themeColor = Mt3PrefKeys.getThemeColor(this)
        val themeFont = Mt3PrefKeys.getThemeFont(this)

        setContent {
            val scope = rememberCoroutineScope()

            FilenestTheme(
                themeMode = themeMode,
                themeColor = themeColor,
                themeFont = themeFont
            ) {
                PermsScreen(
                    onPermissionsGranted = {
                        prefs.edit().putBoolean("onboarding_complete", true).apply()
                        scope.launch {
                            val remoteVersion = UpdateManager.getRemotePrivacyVersion()
                            if (remoteVersion != null) {
                                UpdateManager.savePrivacyVersion(this@PermsActivity, remoteVersion)
                            }
                        }
                        val intent = Intent(this@PermsActivity, HomeActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                        }
                        startActivity(intent)
                        finish()
                    }
                )
            }
        }
    }
}

data class PermsCarouselSlideData(
    val title: String,
    val description: String,
    val privacyNote: String? = null,
    val isOptional: Boolean = false,
    val primaryIcon: ImageVector,
    val badgeLabel: String? = null
)

@Composable
fun PermsScreen(
    modifier: Modifier = Modifier,
    onPermissionsGranted: () -> Unit
) {
    val context = LocalContext.current
    var warningMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showDontAllowWarning by remember { mutableStateOf(false) }
    var showLearnMoreModal by remember { mutableStateOf(false) }
    var isNotificationGranted by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
        )
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        isNotificationGranted = granted
        if (granted) {
            Toast.makeText(context, "Notifications enabled", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(context, "Notifications permission denied", Toast.LENGTH_SHORT).show()
        }
    }

    val safFolderLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            when (val result = StorageFolderManager.processAndSaveSelectedFolder(context, uri)) {
                is ProcessFolderResult.Success -> {
                    Toast.makeText(context, "Storage folder set to '${result.folderName}'", Toast.LENGTH_SHORT).show()
                    onPermissionsGranted()
                }
                is ProcessFolderResult.Warning -> {
                    warningMessage = result.message
                }
                is ProcessFolderResult.Error -> {
                    errorMessage = result.message
                }
            }
        } else {
            Toast.makeText(context, "Folder selection is required to proceed.", Toast.LENGTH_SHORT).show()
        }
    }

    val slides = remember {
        listOf(
            PermsCarouselSlideData(
                title = "Files & Folder Access",
                description = "Allow Filenest to access the folders you select to save and manage your documents using its supported tools.",
                privacyNote = "Your files are processed locally on your device and are not uploaded to Filenest servers.",
                isOptional = false,
                primaryIcon = Icons.Rounded.FolderOpen
            ),
            PermsCarouselSlideData(
                title = "Location Access",
                description = "Location access powers location-dependent tools, including your current coordinates and location information.",
                isOptional = true,
                primaryIcon = Icons.Rounded.LocationOn,
                badgeLabel = "Optional"
            ),
            PermsCarouselSlideData(
                title = "Camera Access",
                description = "Camera access powers camera-dependent features, such as document scanning and capturing images.",
                isOptional = true,
                primaryIcon = Icons.Rounded.PhotoCamera,
                badgeLabel = "Optional"
            ),
            PermsCarouselSlideData(
                title = "Notification Access",
                description = "Allow notifications to receive app updates, important alerts, and announcements.",
                isOptional = true,
                primaryIcon = Icons.Rounded.Notifications,
                badgeLabel = "Optional"
            )
        )
    }

    val pagerState = rememberPagerState(pageCount = { slides.size })
    var isLifecycleResumed by remember { mutableStateOf(true) }
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            isLifecycleResumed = event == Lifecycle.Event.ON_RESUME
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Carousel auto-advance every 3 seconds (3000 ms), respecting touch scrolling and lifecycle pause
    LaunchedEffect(pagerState.isScrollInProgress, isLifecycleResumed) {
        if (isLifecycleResumed && !pagerState.isScrollInProgress) {
            while (isActive) {
                delay(3000)
                if (!pagerState.isScrollInProgress && isLifecycleResumed) {
                    val nextPage = (pagerState.currentPage + 1) % slides.size
                    pagerState.animateScrollToPage(
                        page = nextPage,
                        animationSpec = tween(durationMillis = 600, easing = FastOutSlowInEasing)
                    )
                }
            }
        }
    }

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(12.dp))

                // 1. SCREEN HEADING AND SHORT INTRODUCTION
                Text(
                    text = "Permissions & Access",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Review features and select your saving folder",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(20.dp))

                // 2. LARGE GRAPHICAL PERMISSION CAROUSEL
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.fillMaxWidth()
                ) { page ->
                    PermsCarouselSlideItem(slide = slides[page], pageIndex = page)
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 3. THREE SMALL CAROUSEL PAGE INDICATORS
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    slides.indices.forEach { index ->
                        val isSelected = pagerState.currentPage == index
                        val indicatorWidth by animateDpAsState(
                            targetValue = if (isSelected) 28.dp else 8.dp,
                            animationSpec = tween(300),
                            label = "indicator_width"
                        )
                        val indicatorColor by animateColorAsState(
                            targetValue = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            animationSpec = tween(300),
                            label = "indicator_color"
                        )

                        Box(
                            modifier = Modifier
                                .padding(horizontal = 4.dp)
                                .height(8.dp)
                                .width(indicatorWidth)
                                .clip(CircleShape)
                                .background(indicatorColor)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // "LEARN MORE" TEXT LINK DIRECTLY ABOVE "SELECT FOLDER TO SAVE"
                TextButton(
                    onClick = { showLearnMoreModal = true },
                    modifier = Modifier.padding(bottom = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HelpOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "Why & How to select a folder? Learn More",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                        textDecoration = TextDecoration.Underline
                    )
                }

                // 4. PROMINENT SELECT FOLDER TO SAVE SPLIT BUTTON
                PermsSplitButton(
                    onMainClick = { safFolderLauncher.launch(null) },
                    onDontAllowClick = { showDontAllowWarning = true }
                )

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = {
                            if (!isNotificationGranted) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }
                        },
                        enabled = !isNotificationGranted,
                        shape = RoundedCornerShape(20.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Icon(
                            imageVector = if (isNotificationGranted) Icons.Rounded.CheckCircle else Icons.Rounded.Notifications,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (isNotificationGranted) "Notifications Allowed" else "Allow Notifications",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // 5. SMALL PRIVACY AND OPTIONAL-PERMISSION NOTE
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Camera, location, and notification access are optional. Filenest only requests them when you use a feature that needs them.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    // Modal dialog for "Learn More"
    if (showLearnMoreModal) {
        AlertDialog(
            onDismissRequest = { showLearnMoreModal = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.HelpOutline,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(36.dp)
                )
            },
            title = {
                Text(
                    text = "Selecting a Storage Folder",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    textAlign = TextAlign.Center
                )
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "Why select a folder?",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "• Privacy & Security: Filenest only accesses the specific folder you designate rather than scanning your entire device storage.\n• Organization: Keeps all your converted PDFs, images, QR codes, and documents safely organized in one dedicated place.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "How to select a folder:",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "1. Tap 'Select Folder to Save' below.\n2. Navigate to 'Documents' (or your preferred location) and create or choose a folder (e.g., 'Filenest').\n3. Tap 'Use this folder' at the bottom and confirm 'Allow'.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showLearnMoreModal = false },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp)
                ) {
                    Text("Got it", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // Warning dialog when user chooses "Don't Allow" (Enforces Folder Selection Gate)
    if (showDontAllowWarning) {
        AlertDialog(
            onDismissRequest = { showDontAllowWarning = false },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = Color(0xFFFF9800),
                    modifier = Modifier.size(36.dp)
                )
            },
            title = {
                Text(
                    text = "Storage Folder Options",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "You can choose a custom storage folder, or use the automatic App Media directory inside Android/media/ without granting broad storage permissions.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            showDontAllowWarning = false
                            safFolderLauncher.launch(null)
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Select Custom Folder")
                    }
                    OutlinedButton(
                        onClick = {
                            showDontAllowWarning = false
                            StorageFolderManager.setupDefaultAppMediaStorage(context)
                            Toast.makeText(context, "Using Android/media Storage", Toast.LENGTH_SHORT).show()
                            onPermissionsGranted()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Use Android/media Storage")
                    }
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showDontAllowWarning = false }
                ) {
                    Text("Cancel")
                }
            }
        )
    }

    // Restricted folder warning alert dialog (DCIM, Download, Android)
    warningMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { warningMessage = null },
            icon = {
                Icon(
                    imageVector = Icons.Rounded.Warning,
                    contentDescription = null,
                    tint = Color(0xFFFF9800),
                    modifier = Modifier.size(36.dp)
                )
            },
            title = {
                Text(
                    text = "Restricted Folder Selected",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium
                )
            },
            text = { Text(text = msg, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = {
                Button(
                    onClick = {
                        warningMessage = null
                        safFolderLauncher.launch(null)
                    }
                ) {
                    Text("Choose Different Folder")
                }
            }
        )
    }

    // Folder setup error alert dialog
    errorMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("Folder Setup Error", fontWeight = FontWeight.Bold) },
            text = { Text(msg) },
            confirmButton = {
                Button(
                    onClick = {
                        errorMessage = null
                        safFolderLauncher.launch(null)
                    }
                ) {
                    Text("Try Again")
                }
            }
        )
    }
}

@Composable
private fun PermsCarouselSlideItem(
    slide: PermsCarouselSlideData,
    pageIndex: Int
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 340.dp),
        shape = RoundedCornerShape(32.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            // Optional / Badge indicator
            if (slide.badgeLabel != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = when (pageIndex) {
                        1 -> MaterialTheme.colorScheme.secondaryContainer
                        2 -> MaterialTheme.colorScheme.tertiaryContainer
                        3 -> MaterialTheme.colorScheme.primaryContainer
                        else -> MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(
                        text = slide.badgeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = when (pageIndex) {
                            1 -> MaterialTheme.colorScheme.onSecondaryContainer
                            2 -> MaterialTheme.colorScheme.onTertiaryContainer
                            3 -> MaterialTheme.colorScheme.onPrimaryContainer
                            else -> MaterialTheme.colorScheme.onPrimaryContainer
                        },
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            } else {
                Spacer(modifier = Modifier.height(24.dp))
            }

            Spacer(modifier = Modifier.height(8.dp))

            // Large Expressive Icon Illustration Container
            PermsSlideGraphicContainer(pageIndex = pageIndex, icon = slide.primaryIcon)

            Spacer(modifier = Modifier.height(24.dp))

            // Slide Title
            Text(
                text = slide.title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            // Supporting Description
            Text(
                text = slide.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                lineHeight = 20.sp
            )

            // Privacy Note (Slide 1)
            if (!slide.privacyNote.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(12.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                    border = androidx.compose.foundation.BorderStroke(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                    )
                ) {
                    Text(
                        text = slide.privacyNote,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PermsSlideGraphicContainer(
    pageIndex: Int,
    icon: ImageVector
) {
    val containerColor = when (pageIndex) {
        0 -> MaterialTheme.colorScheme.primaryContainer
        1 -> MaterialTheme.colorScheme.secondaryContainer
        2 -> MaterialTheme.colorScheme.tertiaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }

    val iconColor = when (pageIndex) {
        0 -> MaterialTheme.colorScheme.primary
        1 -> MaterialTheme.colorScheme.secondary
        2 -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }

    Box(
        modifier = Modifier
            .size(130.dp),
        contentAlignment = Alignment.Center
    ) {
        // Outer decorative ring / background surface
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(36.dp))
                .background(containerColor.copy(alpha = 0.4f))
                .border(
                    width = 1.5.dp,
                    color = iconColor.copy(alpha = 0.2f),
                    shape = RoundedCornerShape(36.dp)
                )
        )

        // Inner main rounded icon container
        Surface(
            modifier = Modifier.size(96.dp),
            shape = RoundedCornerShape(28.dp),
            color = containerColor,
            shadowElevation = 6.dp,
            tonalElevation = 6.dp
        ) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconColor,
                    modifier = Modifier.size(52.dp)
                )
            }
        }

        // Layered decorative Material accent badges according to slide topic
        when (pageIndex) {
            0 -> {
                // Slide 1: Document/File overlay badge
                Surface(
                    modifier = Modifier
                        .size(34.dp)
                        .align(Alignment.BottomEnd),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 4.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.Description,
                            contentDescription = null,
                            tint = iconColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            1 -> {
                // Slide 2: Location radar overlay badge
                Surface(
                    modifier = Modifier
                        .size(34.dp)
                        .align(Alignment.TopStart),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 4.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.MyLocation,
                            contentDescription = null,
                            tint = iconColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            2 -> {
                // Slide 3: Camera crop overlay badge
                Surface(
                    modifier = Modifier
                        .size(34.dp)
                        .align(Alignment.BottomStart),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 4.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.CropFree,
                            contentDescription = null,
                            tint = iconColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            3 -> {
                // Slide 4: Notification active overlay badge
                Surface(
                    modifier = Modifier
                        .size(34.dp)
                        .align(Alignment.TopEnd),
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surface,
                    shadowElevation = 4.dp
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Rounded.NotificationsActive,
                            contentDescription = null,
                            tint = iconColor,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PermsSplitButton(
    onMainClick: () -> Unit,
    onDontAllowClick: () -> Unit
) {
    var showDropdown by remember { mutableStateOf(false) }

    val primaryColor = MaterialTheme.colorScheme.primary
    val isLightPrimary = (0.2126f * primaryColor.red + 0.7152f * primaryColor.green + 0.0722f * primaryColor.blue) > 0.5f
    val onPrimaryTextColor = if (isLightPrimary) Color.Black else Color.White

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .height(56.dp),
        shape = RoundedCornerShape(28.dp),
        color = primaryColor,
        tonalElevation = 6.dp,
        shadowElevation = 6.dp
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Main button segment
            Row(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clickable(onClick = onMainClick)
                    .padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.FolderOpen,
                    contentDescription = null,
                    tint = onPrimaryTextColor,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Select Folder to Save",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = onPrimaryTextColor
                )
            }

            // Divider between split button segments
            Box(
                modifier = Modifier
                    .width(1.dp)
                    .fillMaxHeight(0.5f)
                    .background(onPrimaryTextColor.copy(alpha = 0.25f))
            )

            // Separate trailing arrow segment
            Box(
                modifier = Modifier
                    .width(56.dp)
                    .fillMaxHeight()
                    .clickable { showDropdown = true },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.KeyboardArrowDown,
                    contentDescription = "Folder Options Menu",
                    tint = onPrimaryTextColor,
                    modifier = Modifier.size(26.dp)
                )

                DropdownMenu(
                    expanded = showDropdown,
                    onDismissRequest = { showDropdown = false },
                    modifier = Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    DropdownMenuItem(
                        text = {
                            Column {
                                Text(
                                    text = "Don't Allow",
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Deny folder access requirement",
                                    fontSize = 12.sp,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.DoNotDisturbOn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                        },
                        onClick = {
                            showDropdown = false
                            onDontAllowClick()
                        }
                    )
                }
            }
        }
    }
}
