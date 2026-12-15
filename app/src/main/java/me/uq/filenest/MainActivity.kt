package me.uq.filenest

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.ClipData
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.widget.Toast
import android.os.Build
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import android.app.Activity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.provider.Settings
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.uq.filenest.ui.theme.FilenestTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        val onboardingComplete = prefs.getBoolean("onboarding_complete", false)
        val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
        
        if (onboardingComplete) {
            val sharedImageUris = getSharedImageUris(intent)
            if (sharedImageUris.isNotEmpty()) {
                val homeIntent = Intent(this, HomeActivity::class.java).apply {
                    putParcelableArrayListExtra("SHARED_IMAGES", ArrayList(sharedImageUris))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(homeIntent)
                finish()
                return
            }
            handleIncomingIntent(intent)
            return
        }

        // Programmatically disable Force Dark to prevent "solid white" image issues
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.decorView.isForceDarkAllowed = false
        }

        enableEdgeToEdge()
        
        val showPermissions = intent.getBooleanExtra("SHOW_PERMISSIONS", false)

        setContent {
            var currentScreen by remember { 
                mutableStateOf(if (showPermissions) "permissions" else "welcome") 
            }
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            var showNoInternetModal by remember { mutableStateOf(false) }
            var showPermissionModal by remember { mutableStateOf(false) }
            var isPermanentDenial by remember { mutableStateOf(false) }

            LaunchedEffect(Unit) {
                BetaManager.validateBetaUserIfNeeded(context)
            }

            fun getRequiredPermissions(): List<String> {
                return emptyList()
            }

            fun hasStoragePermissions(): Boolean {
                return true
            }

            val permissionLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { _ ->
                if (hasStoragePermissions()) {
                    showPermissionModal = false
                    handleIncomingIntent(intent)
                } else {
                    isPermanentDenial = getRequiredPermissions().any {
                        (context as Activity).shouldShowRequestPermissionRationale(it).not() &&
                        prefs.getBoolean("permission_requested_$it", false)
                    }
                }
            }

            // Monitor permissions when modal is shown
            if (showPermissionModal) {
                val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                DisposableEffect(lifecycleOwner) {
                    val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                        if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                            val granted = getRequiredPermissions().all {
                                context.checkSelfPermission(it) == android.content.pm.PackageManager.PERMISSION_GRANTED
                            }
                            if (granted) {
                                showPermissionModal = false
                                handleIncomingIntent(intent)
                            }
                        }
                    }
                    lifecycleOwner.lifecycle.addObserver(observer)
                    onDispose {
                        lifecycleOwner.lifecycle.removeObserver(observer)
                    }
                }
            }
            
            FilenestTheme(
                themeMode = themeMode
            ) {
                val currentDarkTheme = when (themeMode) {
                    "LIGHT" -> false
                    "DARK" -> true
                    else -> isSystemInDarkTheme()
                }
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (currentScreen) {
                            "welcome" -> {
                                val url = RegionUtils.getPrivacyPolicyUrl(isDarkMode = currentDarkTheme)
                                
                                // Pre-load the privacy policy in the background to cache it
                                AndroidView(
                                    factory = { context ->
                                        WebView(context).apply {
                                            settings.javaScriptEnabled = true
                                            webViewClient = WebViewClient()
                                            loadUrl(url)
                                        }
                                    },
                                    modifier = Modifier.size(0.dp) // Hidden
                                )

                                WelcomeScreen(
                                    onGetStartedClick = {
                                        if (!isNetworkAvailable(context)) {
                                            showNoInternetModal = true
                                        } else {
                                            val intent = Intent(this@MainActivity, PrivacyActivity::class.java).apply {
                                                putExtra("PRIVACY_URL", url)
                                            }
                                            startActivity(intent)
                                        }
                                    }
                                )
                            }
                            "permissions" -> PermissionScreen(
                                onPermissionsGranted = {
                                    prefs.edit().putBoolean("onboarding_complete", true).apply()
                                    // Save initial privacy policy version
                                    scope.launch {
                                        val remoteVersion = UpdateManager.getRemotePrivacyVersion()
                                        if (remoteVersion != null) {
                                            UpdateManager.savePrivacyVersion(context, remoteVersion)
                                        }
                                    }
                                    val intent = Intent(this@MainActivity, HomeActivity::class.java).apply {
                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                    }
                                    startActivity(intent)
                                }
                            )
                        }

                        if (showNoInternetModal) {
                            NoInternetModal(onDismiss = { showNoInternetModal = false })
                        }

                        if (showPermissionModal) {
                            val required = getRequiredPermissions()
                            val missing = required.filter { context.checkSelfPermission(it) != android.content.pm.PackageManager.PERMISSION_GRANTED }
                            PermissionModal(
                                onDismiss = { showPermissionModal = false },
                                onGrant = {
                                    required.forEach { prefs.edit().putBoolean("permission_requested_$it", true).apply() }
                                    permissionLauncher.launch(required.toTypedArray())
                                },
                                onSettings = {
                                    val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                        data = Uri.fromParts("package", context.packageName, null)
                                    }
                                    context.startActivity(intent)
                                },
                                isPermanentDenial = isPermanentDenial,
                                missingPermissions = missing
                            )
                        }
                    }
                }
            }
        }
    }

    private fun getSharedImageUris(intent: Intent): List<Uri> {
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return emptyList()
        
        val uris = mutableListOf<Uri>()
        if (intent.action == Intent.ACTION_SEND) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let { uris.add(it) }
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.add(it) }
            }
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let { uris.addAll(it) }
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
            }
        }
        
        if (uris.isEmpty()) return emptyList()

        val mimeType = intent.type
        val allImages = mimeType?.startsWith("image/") == true || uris.all { uri ->
            val type = contentResolver.getType(uri)
            type?.startsWith("image/") == true || listOf(".jpg", ".jpeg", ".png", ".webp").any { 
                uri.toString().lowercase().endsWith(it) 
            }
        }
        
        return if (allImages) uris else emptyList()
    }

    private fun isNetworkAvailable(context: Context): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val network = connectivityManager.activeNetwork ?: return false
        val activeNetwork = connectivityManager.getNetworkCapabilities(network) ?: return false
        return when {
            activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> true
            activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> true
            activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> true
            else -> false
        }
    }

    private fun handleIncomingIntent(intent: Intent) {
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_SEND_MULTIPLE) {
            val uris = mutableListOf<Uri>()
            if (intent.action == Intent.ACTION_SEND) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let { uris.add(it) }
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.add(it) }
                }
            } else {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java)?.let { uris.addAll(it) }
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
                }
            }

            if (uris.isNotEmpty()) {
                val mimeType = intent.type
                
                val isPdf = mimeType == "application/pdf" || uris.all { uri ->
                    val type = contentResolver.getType(uri)
                    type == "application/pdf" || uri.toString().lowercase().endsWith(".pdf")
                }
                
                val isImage = mimeType?.startsWith("image/") == true || uris.all { uri ->
                    val type = contentResolver.getType(uri)
                    type?.startsWith("image/") == true || listOf(".jpg", ".jpeg", ".png", ".webp").any { 
                        uri.toString().lowercase().endsWith(it) 
                    }
                }

                when {
                    isPdf && uris.size == 1 -> {
                        // Single PDF: Show Tool Selector Dialog
                        showToolSelector(uris[0])
                    }
                    isPdf && uris.size > 1 -> {
                        // Multiple PDFs: PDF Merge
                        val mergeIntent = Intent(this, PdfMergeActivity::class.java).apply {
                            putParcelableArrayListExtra("INITIAL_URIS", ArrayList(uris))
                            if (uris.isNotEmpty()) {
                                clipData = ClipData.newRawUri("PDFs", uris[0]).apply {
                                    for (i in 1 until uris.size) {
                                        addItem(ClipData.Item(uris[i]))
                                    }
                                }
                            }
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(mergeIntent)
                        finish()
                    }
                    isImage -> {
                        // Image(s): Go to HomeActivity for tool selection
                        val homeIntent = Intent(this, HomeActivity::class.java).apply {
                            putParcelableArrayListExtra("SHARED_IMAGES", ArrayList(uris))
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        startActivity(homeIntent)
                        finish()
                    }
                    else -> {
                        startHomeActivity()
                    }
                }
            } else {
                startHomeActivity()
            }
        } else {
            startHomeActivity()
        }
    }

    private fun startHomeActivity() {
        val intent = Intent(this, HomeActivity::class.java)
        startActivity(intent)
        finish()
    }

    private fun showToolSelector(uri: Uri) {
        val intent = Intent(this, ViewPdfActivity::class.java).apply {
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra("FROM_SHARESHEET", true)
            clipData = ClipData.newRawUri("PDF", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(intent)
        finish()
    }
}

@Composable
fun NoInternetModal(onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val isDarkMode = isSystemInDarkTheme()
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .fillMaxHeight(0.5f),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(if (isDarkMode) Color(0xFF222222) else Color(0xFFF5F5F5)),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.mipmap.no_internet_foreground),
                        contentDescription = "No Internet",
                        modifier = Modifier.size(100.dp)
                    )
                }
                
                Spacer(modifier = Modifier.height(24.dp))
                
                Text(
                    text = "No Internet Connection",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                
                Spacer(modifier = Modifier.height(8.dp))
                
                Text(
                    text = "Please connect to internet to continue",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )
                
                Spacer(modifier = Modifier.height(32.dp))
                
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text("OK")
                }
            }
        }
    }
}

@Composable
fun WelcomeScreen(modifier: Modifier = Modifier, onGetStartedClick: () -> Unit) {
    var animationStarted by remember { mutableStateOf(false) }
    var isClickable by remember { mutableStateOf(false) }

    val buttonWidth by animateDpAsState(
        targetValue = if (animationStarted) 200.dp else 56.dp,
        animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
        label = "ButtonWidth"
    )

    LaunchedEffect(Unit) {
        animationStarted = true
        delay(2000)
        isClickable = true
    }

    val context = LocalContext.current
    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            Column(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                val isDarkMode = isSystemInDarkTheme()
                val logoRes = if (isDarkMode) R.mipmap.logo_monochrome_foreground else R.mipmap.logo_foreground
                Image(
                    painter = painterResource(id = logoRes),
                    contentDescription = "Filenest Logo",
                    modifier = Modifier.size(128.dp)
                )
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "Welcome to Filenest",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "Convert your files easily",
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.Gray
                )
                Spacer(modifier = Modifier.height(64.dp))

                // The animated button with click feedback
                Box(
                    modifier = Modifier
                        .width(buttonWidth)
                        .height(56.dp)
                        .clip(RoundedCornerShape(28.dp))
                        .background(MaterialTheme.colorScheme.primary)
                        .clickable(
                            enabled = isClickable && buttonWidth > 160.dp,
                            onClick = onGetStartedClick
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        androidx.compose.animation.AnimatedVisibility(
                            visible = animationStarted && buttonWidth > 160.dp,
                            enter = slideInHorizontally(
                                initialOffsetX = { -20 },
                                animationSpec = tween(durationMillis = 800)
                            ) + fadeIn(animationSpec = tween(durationMillis = 800))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Text(
                                    text = "Get started",
                                    color = MaterialTheme.colorScheme.onPrimary,
                                    style = MaterialTheme.typography.labelLarge.copy(
                                        fontWeight = FontWeight.Bold
                                    ),
                                    maxLines = 1
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Icon(
                                    painter = painterResource(id = R.drawable.sign_right_white),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            TextButton(
                onClick = {
                    val intent = Intent(context, BetaRegisterActivity::class.java)
                    context.startActivity(intent)
                },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 32.dp)
            ) {
                Text(
                    text = "I am a Beta Tester",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
    }
}

@Composable
fun PermissionScreen(modifier: Modifier = Modifier, onPermissionsGranted: () -> Unit) {
    val context = LocalContext.current
    var warningMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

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

    Surface(
        modifier = modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    painter = painterResource(id = R.drawable.image),
                    contentDescription = "Folder Selection",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(80.dp)
                )
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = "Select Saving Folder",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    text = "Filenest needs access to a designated folder on your device to save and manage converted files, PDFs, QR codes, and images.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(36.dp))

                Button(
                    onClick = {
                        safFolderLauncher.launch(null)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(26.dp)
                ) {
                    Text("Select Folder", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }

    // Warning Alert Dialog if restricted directory (DCIM / Android / Downloads) selected
    warningMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { warningMessage = null },
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = Color(0xFFFF9800),
                    modifier = Modifier.size(40.dp)
                )
            },
            title = { Text("Restricted Folder Selected", fontWeight = FontWeight.Bold) },
            text = { Text(msg) },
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

    // Error Alert Dialog if folder selection failed
    errorMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("Folder Setup Error") },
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

