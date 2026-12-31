@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import java.io.BufferedReader
import java.io.InputStreamReader
import java.text.SimpleDateFormat
import java.util.*

class BugReportActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            FilenestTheme(themeMode = themeMode) {
                BugReportScreen(onBack = { finish() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BugReportScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var isGenerating by remember { mutableStateOf(false) }
    var logUri by remember { mutableStateOf<Uri?>(null) }
    var logPath by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Bug Report", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", modifier = Modifier.size(28.dp))
                    }
                }
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(16.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = Icons.Rounded.Settings,
                contentDescription = null,
                modifier = Modifier.size(80.dp),
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = "Help us improve Filenest",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = "If you encountered a problem, please generate a bug report log and share it with us.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.Gray,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Spacer(modifier = Modifier.height(32.dp))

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
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(12.dp),
                    enabled = !isGenerating
                ) {
                    if (isGenerating) {
                        ContainedLoadingIndicator(modifier = Modifier.size(28.dp))
                    } else {
                        Text("Generate Bug Report Log")
                    }
                }
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
                    )
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text("Report Generated!", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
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
                            shape = RoundedCornerShape(8.dp)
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
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text("Share Log File")
                        }
                    }
                }
            }
        }
    }
}

suspend fun generateBugReportLog(context: Context): Pair<Uri, String>? {
    return withContext(Dispatchers.IO) {
        try {
            val deviceModel = Build.MODEL
            val androidVersion = Build.VERSION.RELEASE
            val sdkVersion = Build.VERSION.SDK_INT
            val manufacturer = Build.MANUFACTURER
            
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val memoryInfo = ActivityManager.MemoryInfo()
            activityManager.getMemoryInfo(memoryInfo)
            val totalRam = memoryInfo.totalMem / (1024 * 1024) // MB
            
            val processor = Build.HARDWARE
            val timestamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(Date())
            val fileTimestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(Date())
            
            val logcat = StringBuilder()
            try {
                val process = Runtime.getRuntime().exec("logcat -d")
                val bufferedReader = BufferedReader(InputStreamReader(process.inputStream))
                var line: String?
                val maxLines = 500 // Limit logcat output
                val lines = mutableListOf<String>()
                while (bufferedReader.readLine().also { line = it } != null) {
                    lines.add(line!!)
                }
                // Get last 500 lines
                val lastLines = if (lines.size > maxLines) lines.subList(lines.size - maxLines, lines.size) else lines
                lastLines.forEach { logcat.append(it).append("\n") }
            } catch (e: Exception) {
                logcat.append("Could not fetch logcat: ${e.message}")
            }

            val logContent = """
                FILENEST BUG REPORT
                -------------------
                Generated at: $timestamp
                
                DEVICE INFO:
                Manufacturer: $manufacturer
                Model: $deviceModel
                Android Version: $androidVersion (SDK $sdkVersion)
                Total RAM: $totalRam MB
                Processor: $processor
                
                APP INFO:
                Version: 0.5
                Current Activity: BugReportActivity
                
                LAST ERROR LOGS:
                $logcat
            """.trimIndent()

            val fileName = "BugReport_$fileTimestamp.filenest"
            val uri = FileUtils.getTargetUri(context, fileName, "text/plain", "BugReport")
            
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    os.write(logContent.toByteArray())
                }
                
                val folderName = FileUtils.getSavingFolderName(context)
                
                Pair(uri, "$folderName/BugReport/$fileName")
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}
