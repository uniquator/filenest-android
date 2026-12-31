@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ErrorOutline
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme

sealed class BetaUiState {
    object Idle : BetaUiState()
    data class Loading(val message: String = "Signing in...") : BetaUiState()
    data class Verified(val email: String, val status: String) : BetaUiState()
    data class Denied(val email: String) : BetaUiState()
    data class Error(val message: String, val isDeveloperError: Boolean = false) : BetaUiState()
}

class BetaRegisterActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val fromSettings = intent.getBooleanExtra("FROM_SETTINGS", false)

        setContent {
            FilenestTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    BetaRegisterScreen(
                        onNavigateSuccess = {
                            if (fromSettings) {
                                val intent = Intent(this, HomeActivity::class.java).apply {
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                }
                                startActivity(intent)
                                finish()
                            } else {
                                val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
                                val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
                                val isDarkMode = when (themeMode) {
                                    "LIGHT" -> false
                                    "DARK" -> true
                                    else -> (resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) == android.content.res.Configuration.UI_MODE_NIGHT_YES
                                }
                                val url = RegionUtils.getPrivacyPolicyUrl(isDarkMode = isDarkMode)

                                val intent = Intent(this, PrivacyActivity::class.java).apply {
                                    putExtra("PRIVACY_URL", url)
                                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
                                }
                                startActivity(intent)
                                finish()
                            }
                        },
                        onBackClick = { finish() }
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BetaRegisterScreen(
    onNavigateSuccess: () -> Unit,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var uiState by remember { mutableStateOf<BetaUiState>(BetaUiState.Idle) }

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
        coroutineScope.launch {
            uiState = BetaUiState.Loading("Signing in with Google...")
            try {
                val account = GoogleSignIn
                    .getSignedInAccountFromIntent(result.data)
                    .getResult(ApiException::class.java)

                val token = account?.idToken
                var email = account?.email

                if (!token.isNullOrEmpty()) {
                    uiState = BetaUiState.Loading("Authenticating with Firebase...")
                    try {
                        val credential = GoogleAuthProvider.getCredential(token, null)
                        val authResult = FirebaseAuth.getInstance().signInWithCredential(credential).await()
                        email = authResult.user?.email ?: email
                    } catch (fe: Exception) {
                        Log.e("FilenestAuth", "Firebase authentication error: ${fe.localizedMessage}", fe)
                    }
                }

                if (!email.isNullOrEmpty()) {
                    uiState = BetaUiState.Loading("Verifying Beta Access...")
                    when (val verificationResult = BetaManager.verifyBetaUser(email)) {
                        is BetaVerificationResult.Success -> {
                            BetaManager.saveBetaInfo(context, verificationResult.email, verificationResult.status)
                            UpdateManager.setSelectedChannel(context, UpdateChannel.BETA)
                            uiState = BetaUiState.Verified(verificationResult.email, verificationResult.status)
                            delay(1800)
                            onNavigateSuccess()
                        }
                        is BetaVerificationResult.NotABetaUser -> {
                            BetaManager.clearBetaInfo(context)
                            UpdateManager.setSelectedChannel(context, UpdateChannel.STABLE)
                            uiState = BetaUiState.Denied(email)
                        }
                        is BetaVerificationResult.Error -> {
                            uiState = BetaUiState.Error(verificationResult.message)
                        }
                    }
                } else {
                    uiState = BetaUiState.Error("Could not retrieve email from Google Account.")
                }
            } catch (e: ApiException) {
                Log.e("FilenestAuth", "Google Sign-In ApiException statusCode=${e.statusCode}", e)
                if (e.statusCode == 10) {
                    uiState = BetaUiState.Error(
                        message = "Google Sign-In DEVELOPER_ERROR (10).\n\nPlease uninstall the app, re-build & re-install to apply updated google-services.json credentials.",
                        isDeveloperError = true
                    )
                } else {
                    uiState = BetaUiState.Error("Google Sign-In failed (Code ${e.statusCode}). Please try again.")
                }
            } catch (e: Exception) {
                Log.e("FilenestAuth", "Authentication failed: ${e.localizedMessage}", e)
                uiState = BetaUiState.Error("Authentication failed: ${e.localizedMessage ?: "Unknown error"}")
            }
        }
    }

    fun launchGoogleSignIn(useWebClientId: Boolean = true) {
        uiState = BetaUiState.Loading("Opening Google Sign-In...")
        val gsoBuilder = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()

        if (useWebClientId) {
            val clientId = getWebClientId()
            Log.d("FilenestAuth", "Using Web Client ID: $clientId")
            if (clientId.isNotBlank()) {
                gsoBuilder.requestIdToken(clientId)
            }
        } else {
            Log.d("FilenestAuth", "Launching Google Sign-In with email request only")
        }

        val gso = gsoBuilder.build()
        val client = GoogleSignIn.getClient(context, gso)
        googleSignInLauncher.launch(client.signInIntent)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Beta Tester Registration") },
                navigationIcon = {
                    IconButton(onClick = onBackClick) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            when (val state = uiState) {
                is BetaUiState.Idle -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val isDarkMode = LocalDarkTheme.current
                        val logoRes = if (isDarkMode) R.drawable.filenest_dark_tp else R.drawable.filenest_light_tp
                        Image(
                            painter = painterResource(id = logoRes),
                            contentDescription = "Filenest Logo",
                            modifier = Modifier.size(100.dp)
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Text(
                            text = "Filenest Beta Program",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "Sign in with your registered Google account to verify your Beta Tester status and get early access.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(36.dp))

                        Button(
                            onClick = { launchGoogleSignIn(useWebClientId = true) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp),
                            shape = RoundedCornerShape(26.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.primary
                            )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    painter = painterResource(id = R.drawable.google),
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Sign in with Google",
                                    fontSize = 16.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                is BetaUiState.Loading -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        ContainedLoadingIndicator(
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(modifier = Modifier.height(24.dp))
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                is BetaUiState.Verified -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF4CAF50).copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.CheckCircle,
                                contentDescription = "Verified",
                                tint = Color(0xFF4CAF50),
                                modifier = Modifier.size(72.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                        Text(
                            text = "User Verified",
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF4CAF50)
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = state.email,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.padding(vertical = 4.dp)
                        ) {
                            Text(
                                text = "Status: ${state.status.uppercase()}",
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(modifier = Modifier.height(32.dp))
                        Button(
                            onClick = onNavigateSuccess,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(25.dp)
                        ) {
                            Text("Continue", fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                is BetaUiState.Denied -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Box(
                            modifier = Modifier
                                .size(96.dp)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.error.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.ErrorOutline,
                                contentDescription = "Access Denied",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(72.dp)
                            )
                        }
                        Spacer(modifier = Modifier.height(24.dp))
                        Text(
                            text = "Access Denied",
                            fontSize = 24.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.height(12.dp))
                        Text(
                            text = "The email ${state.email} is not registered in our Beta Testers list.",
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(32.dp))
                        OutlinedButton(
                            onClick = { launchGoogleSignIn(useWebClientId = true) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(25.dp)
                        ) {
                            Text("Try Another Account")
                        }
                    }
                }

                is BetaUiState.Error -> {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(
                            imageVector = Icons.Filled.ErrorOutline,
                            contentDescription = "Error",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = state.message,
                            style = MaterialTheme.typography.bodyMedium,
                            textAlign = TextAlign.Center,
                            color = MaterialTheme.colorScheme.error
                        )
                        Spacer(modifier = Modifier.height(24.dp))

                        if (state.isDeveloperError) {
                            Button(
                                onClick = { launchGoogleSignIn(useWebClientId = false) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                                shape = RoundedCornerShape(25.dp)
                            ) {
                                Text("Sign In with Email Only (Bypass Token)")
                            }
                        } else {
                            Button(
                                onClick = { launchGoogleSignIn(useWebClientId = true) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                                shape = RoundedCornerShape(25.dp)
                            ) {
                                Text("Retry Sign In")
                            }
                        }
                    }
                }
            }
        }
    }
}
