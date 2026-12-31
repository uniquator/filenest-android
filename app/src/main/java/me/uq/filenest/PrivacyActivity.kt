@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import kotlinx.coroutines.delay
import me.uq.filenest.ui.theme.FilenestTheme

class PrivacyActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
        val isDarkMode = when (themeMode) {
            "LIGHT" -> false
            "DARK" -> true
            else -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
        }

        val regionUrl = RegionUtils.getPrivacyPolicyUrl(isDarkMode = isDarkMode)
        val url = intent.getStringExtra("PRIVACY_URL") ?: regionUrl
        
        enableEdgeToEdge()
        setContent {
            FilenestTheme(themeMode = themeMode) {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    PrivacyPolicyScreen(
                        url = url,
                        modifier = Modifier.padding(innerPadding),
                        onContinue = {
                            val intent = Intent(this, PermsActivity::class.java).apply {
                                flags = Intent.FLAG_ACTIVITY_CLEAR_TOP
                            }
                            startActivity(intent)
                            finish()
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun PrivacyPolicyScreen(url: String, modifier: Modifier = Modifier, onContinue: () -> Unit) {
    var accepted by remember { mutableStateOf(false) }
    var isLoading by remember { mutableStateOf(true) }
    var isSlowInternet by remember { mutableStateOf(false) }
    var hasError by remember { mutableStateOf(false) }
    val context = LocalContext.current

    val userRegion = remember { RegionUtils.detectUserRegion() }
    var selectedState by remember { mutableStateOf<String?>(null) }
    var expandedStateDropdown by remember { mutableStateOf(false) }
    var redactPersonalData by remember { mutableStateOf(false) }

    val activeUrl = url

    LaunchedEffect(isLoading) {
        if (isLoading) {
            delay(10000)
            if (isLoading) {
                isSlowInternet = true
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
                .padding(24.dp)
        ) {
            Text(
                text = "Privacy Policy",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            
            Spacer(modifier = Modifier.height(16.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                if (!isSlowInternet && !hasError) {
                    AndroidView(
                        factory = { context ->
                            WebView(context).apply {
                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        if (newProgress < 100) {
                                            isLoading = true
                                        } else {
                                            isLoading = false
                                        }
                                    }
                                }
                                webViewClient = object : WebViewClient() {
                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        isLoading = true
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        isLoading = false
                                        isSlowInternet = false
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        super.onReceivedError(view, request, error)
                                        if (request?.isForMainFrame == true) {
                                            hasError = true
                                            isLoading = false
                                        }
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val requestUrl = request?.url?.toString() ?: return false
                                        
                                        // Only allow if it's the main frame and matches the base URL (ignoring fragments/anchors)
                                        if (request.isForMainFrame) {
                                            val requestUri = Uri.parse(requestUrl).buildUpon().fragment(null).build().toString().removeSuffix("/")
                                            val baseUri = Uri.parse(activeUrl).buildUpon().fragment(null).build().toString().removeSuffix("/")
                                            
                                            if (requestUri == baseUri) {
                                                return false
                                            } else {
                                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(requestUrl))
                                                context.startActivity(intent)
                                                return true
                                            }
                                        }
                                        return false
                                    }
                                }
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                loadUrl(activeUrl)
                            }
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (isLoading && !isSlowInternet && !hasError) {
                    ContainedLoadingIndicator()
                }

                if (isSlowInternet || hasError) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxSize()
                    ) {
                        Image(
                            painter = painterResource(id = R.mipmap.no_internet_foreground),
                            contentDescription = null,
                            modifier = Modifier.size(120.dp)
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Text(
                            text = if (isSlowInternet) "Slow Internet" else "Error Loading Page",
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
                    }
                }
            }

            TextButton(
                onClick = {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(activeUrl))
                    context.startActivity(intent)
                },
                modifier = Modifier.align(Alignment.CenterHorizontally)
            ) {
                Text(
                    text = "Can't See Privacy Policy?",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    textDecoration = TextDecoration.Underline
                )
            }

            if (userRegion == UserRegion.US) {
                Spacer(modifier = Modifier.height(8.dp))
                Box(modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { expandedStateDropdown = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = selectedState ?: "Select your US State *",
                                color = if (selectedState != null) MaterialTheme.colorScheme.onSurface else Color.Gray,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(text = "▼", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    DropdownMenu(
                        expanded = expandedStateDropdown,
                        onDismissRequest = { expandedStateDropdown = false },
                        modifier = Modifier
                            .fillMaxWidth(0.85f)
                            .heightIn(max = 250.dp)
                    ) {
                        RegionUtils.US_STATES.forEach { state ->
                            DropdownMenuItem(
                                text = { Text(state) },
                                onClick = {
                                    selectedState = state
                                    expandedStateDropdown = false
                                }
                            )
                        }
                    }
                }

                if (RegionUtils.isCalifornia(selectedState)) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { redactPersonalData = !redactPersonalData }
                    ) {
                        Checkbox(
                            checked = redactPersonalData,
                            onCheckedChange = { redactPersonalData = it },
                            colors = CheckboxDefaults.colors(
                                checkedColor = MaterialTheme.colorScheme.primary,
                                uncheckedColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                            )
                        )
                        Text(
                            text = "Redact Personal Data while processing Submitted Data",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { accepted = !accepted }
            ) {
                Checkbox(
                    checked = accepted,
                    onCheckedChange = { accepted = it },
                    colors = CheckboxDefaults.colors(
                        checkedColor = MaterialTheme.colorScheme.primary,
                        uncheckedColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f)
                    )
                )
                Text(
                    text = "I accept the privacy policy",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            val isStateValid = userRegion != UserRegion.US || !selectedState.isNullOrBlank()
            val canContinue = accepted && isStateValid

            Button(
                onClick = {
                    val prefs = context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
                    prefs.edit()
                        .putString("user_region", userRegion.name)
                        .putString("us_state", selectedState ?: "")
                        .putBoolean("redact_personal_data", redactPersonalData)
                        .apply()
                    onContinue()
                },
                enabled = canContinue,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    disabledContainerColor = Color.Gray,
                    disabledContentColor = Color.White
                ),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Continue")
            }
        }
    }
}
