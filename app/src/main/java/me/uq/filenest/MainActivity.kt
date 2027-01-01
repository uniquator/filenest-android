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
import androidx.activity.compose.BackHandler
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.rounded.Image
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
import me.uq.filenest.ui.theme.LocalDarkTheme
import me.uq.filenest.ui.theme.Mt3PrefKeys

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        NotificationStore.captureFromIntent(this, intent)
        
        val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        val onboardingComplete = prefs.getBoolean("onboarding_complete", false)
        val themeMode = Mt3PrefKeys.getThemeMode(this)
        val themeColor = Mt3PrefKeys.getThemeColor(this)
        val themeFont = Mt3PrefKeys.getThemeFont(this)
        
        if (onboardingComplete) {
            handleIncomingIntent(intent)
            return
        }

        // Programmatically disable Force Dark to prevent "solid white" image issues
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.decorView.isForceDarkAllowed = false
        }

        enableEdgeToEdge()
        
        val showPermissions = intent.getBooleanExtra("SHOW_PERMISSIONS", false) || intent.getStringExtra("SCREEN") == "permissions"

        setContent {
            var currentScreen by remember { 
                mutableStateOf(if (showPermissions) "permissions" else "welcome") 
            }

            // Onboarding is a nested screen: Back returns from permissions to welcome.
            BackHandler(enabled = currentScreen == "permissions") {
                currentScreen = "welcome"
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
                        (context as? Activity)?.shouldShowRequestPermissionRationale(it)?.not() == true &&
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
            
            FilenestTheme {
                val currentDarkTheme = LocalDarkTheme.current
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Box(modifier = Modifier.padding(innerPadding)) {
                        when (currentScreen) {
                            "welcome" -> {
                                val url = RegionUtils.getPrivacyPolicyUrl(isDarkMode = currentDarkTheme)
                                
                                // Pre-load the privacy policy in the background to cache it
                                AndroidView(
                                    factory = { ctx ->
                                        try {
                                            WebView(ctx).apply {
                                                settings.javaScriptEnabled = true
                                                webViewClient = WebViewClient()
                                                loadUrl(url)
                                            }
                                        } catch (e: Exception) {
                                            android.view.View(ctx)
                                        }
                                    },
                                    modifier = Modifier.size(0.dp) // Hidden
                                )

                                OnboardingCarouselScreen(
                                    onSlideToContinue = {
                                        if (!isNetworkAvailable(context)) {
                                            showNoInternetModal = true
                                        } else {
                                            val intent = Intent(this@MainActivity, SetupActivity::class.java)
                                            startActivity(intent)
                                        }
                                    },
                                    onPrivacyPolicyClick = {
                                        val intent = Intent(this@MainActivity, PrivacyActivity::class.java).apply {
                                            putExtra("PRIVACY_URL", url)
                                        }
                                        startActivity(intent)
                                    },
                                    onBetaTesterClick = {
                                        val intent = Intent(context, BetaRegisterActivity::class.java)
                                        context.startActivity(intent)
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
                                    finish()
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

    private fun isNetworkAvailable(context: Context): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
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
            val uris = FileUtils.extractUrisFromIntent(intent)
            if (uris.isNotEmpty()) {
                val shareIntent = Intent(this, IncomingShareActivity::class.java).apply {
                    action = intent.action
                    type = intent.type
                    putParcelableArrayListExtra("INITIAL_URIS", ArrayList(uris))
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                FileUtils.attachClipData(shareIntent, uris, "Shared Files")
                startActivity(shareIntent)
                finish()
                return
            }
        }
        startHomeActivity()
    }

    private fun startHomeActivity() {
        val intent = Intent(this, HomeActivity::class.java)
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
                        .background(MaterialTheme.colorScheme.surfaceVariant),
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
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                
                Spacer(modifier = Modifier.height(32.dp))
                
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Text("OK", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
fun WelcomeScreen(modifier: Modifier = Modifier, onGetStartedClick: () -> Unit) {
    val context = LocalContext.current
    val currentDarkTheme = LocalDarkTheme.current
    val url = RegionUtils.getPrivacyPolicyUrl(isDarkMode = currentDarkTheme)
    
    OnboardingCarouselScreen(
        modifier = modifier,
        onSlideToContinue = onGetStartedClick,
        onPrivacyPolicyClick = {
            val intent = Intent(context, PrivacyActivity::class.java).apply {
                putExtra("PRIVACY_URL", url)
            }
            context.startActivity(intent)
        },
        onBetaTesterClick = {
            val intent = Intent(context, BetaRegisterActivity::class.java)
            context.startActivity(intent)
        }
    )
}

@Composable
fun PermissionScreen(modifier: Modifier = Modifier, onPermissionsGranted: () -> Unit) {
    PermsScreen(modifier = modifier, onPermissionsGranted = onPermissionsGranted)
}

