package me.uq.filenest

import android.content.Context

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PdfUnlockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extracted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra("INITIAL_URIS", Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>("INITIAL_URIS")
        } ?: FileUtils.extractUrisFromIntent(intent)
        val initialUri = extracted.firstOrNull()

        enableEdgeToEdge()
        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            FilenestTheme(themeMode = themeMode) {
                PdfUnlockScreen(
                    onBack = { finish() },
                    initialUri = initialUri
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfUnlockScreen(onBack: () -> Unit, initialUri: Uri? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedPdf by remember { mutableStateOf<PdfInfo?>(null) }
    var pdfTitle by remember { mutableStateOf("Untitled File") }

    var success by remember { mutableStateOf(false) }
    var unlockedFileUri by remember { mutableStateOf<Uri?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var password by remember { mutableStateOf("") }
    var showLowStorageAlert by remember { mutableStateOf(false) }
    var showLimitWarning by remember { mutableStateOf(false) }
    var showLongOperationModal by remember { mutableStateOf(false) }
    var operationTimerJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var isDecrypting by remember { mutableStateOf(false) }
    var decryptedUri by remember { mutableStateOf<Uri?>(null) }

    val nativeSelectorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            uri?.let {
                decryptedUri?.path?.let { java.io.File(it).delete() }
                decryptedUri = null
                scope.launch {
                    val encrypted = withContext(Dispatchers.IO) {
                        FileUtils.isPdfEncrypted(context, it)
                    }
                    selectedPdf = PdfInfo(
                        it,
                        FileUtils.getFileName(context, it),
                        if (encrypted) 0 else FileUtils.getPdfPageCount(context, it),
                        FileUtils.getFileSize(context, it),
                        isEncrypted = encrypted
                    )
                    success = false
                    unlockedFileUri = null
                    if (encrypted) {
                        showPasswordDialog = true
                    } else {
                        Toast.makeText(context, "This PDF is not password protected", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    )

    LaunchedEffect(initialUri) {
        if (initialUri != null) {
            withContext(Dispatchers.IO) {
                val cachedUri = FileUtils.copyUriToCache(context, initialUri)
                val encrypted = FileUtils.isPdfEncrypted(context, cachedUri)
                val name = FileUtils.getFileName(context, cachedUri)
                val pageCount = if (encrypted) 0 else FileUtils.getPdfPageCount(context, cachedUri)
                val size = FileUtils.getFileSize(context, cachedUri)
                withContext(Dispatchers.Main) {
                    selectedPdf = PdfInfo(cachedUri, name, pageCount, size, isEncrypted = encrypted)
                    if (encrypted) {
                        showPasswordDialog = true
                    } else {
                        Toast.makeText(context, "This PDF is not password protected", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            decryptedUri?.path?.let { java.io.File(it).delete() }
        }
    }

    if (showPasswordDialog) {
        PasswordDialog(
            onDismiss = { showPasswordDialog = false },
            onConfirm = { inputPassword ->
                password = inputPassword
                showPasswordDialog = false
                
                selectedPdf?.let { pdf ->
                    isDecrypting = true
                    scope.launch {
                        val result = FileUtils.decryptPdfToCache(context, pdf.uri, inputPassword)
                        isDecrypting = false
                        if (result != null) {
                            decryptedUri?.path?.let { java.io.File(it).delete() }
                            decryptedUri = result
                            
                            // Now save it permanently as unlocked
                            isProcessing = true
                            val finalUri = saveUnlockedPdf(context, pdf.name, result, customBaseName = pdfTitle.ifEmpty { "Untitled File" })
                            isProcessing = false
                            if (finalUri != null) {
                                unlockedFileUri = finalUri
                                success = true
                                val folderName = FileUtils.getSavingFolderName(context)
                                Toast.makeText(context, "PDF saved successfully in $folderName", Toast.LENGTH_LONG).show()
                            } else {
                                Toast.makeText(context, "Failed to save unlocked PDF", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            Toast.makeText(context, "Incorrect password", Toast.LENGTH_SHORT).show()
                            showPasswordDialog = true
                        }
                    }
                }
            }
        )
    }

    if (isDecrypting || isProcessing) {
        DecryptionProgressDialog(message = if (isDecrypting) "Decrypting..." else "Saving...")
    }

    val isDarkMode = LocalDarkTheme.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    InlineEditablePdfTitle(
                        title = pdfTitle,
                        onTitleChange = { pdfTitle = it },
                        toolName = "Unlock PDF"
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                },
                actions = {
                    if (success) {
                        IconButton(onClick = {
                            FileUtils.uploadToGoogleDrive(context, unlockedFileUri)
                        }) {
                            Icon(
                                imageVector = Icons.Rounded.CloudUpload,
                                contentDescription = "Upload to Drive",
                                modifier = Modifier.size(26.dp)
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp)
        ) {
            if (selectedPdf == null) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(
                            imageVector = Icons.Rounded.PictureAsPdf,
                            contentDescription = null,
                            modifier = Modifier.size(120.dp),
                            alpha = 0.5f
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text("No PDF selected", color = Color.Gray)
                    }
                }
            } else {
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(modifier = Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(imageVector = Icons.Rounded.PictureAsPdf, contentDescription = null, tint = Color.Red, modifier = Modifier.size(48.dp))
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(selectedPdf!!.name, fontWeight = FontWeight.Bold, maxLines = 1)
                            Text(FileUtils.formatFileSize(selectedPdf!!.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        }
                IconButton(onClick = { 
                    selectedPdf = null
                    success = false 
                    decryptedUri?.path?.let { java.io.File(it).delete() }
                    decryptedUri = null
                }) {
                    Icon(imageVector = Icons.Rounded.Delete, contentDescription = "Remove", tint = Color.Red)
                }
                    }
                }

                if (!success && selectedPdf?.isEncrypted == false) {
                    Text(
                        "This PDF is not password protected. Unlocking is not required.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(vertical = 16.dp)
                    )
                }

                Spacer(modifier = Modifier.weight(1f))
            }

            if (!success) {
                Button(
                    onClick = { nativeSelectorLauncher.launch(arrayOf("application/pdf")) },
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onBackground
                    )
                ) {
                    Icon(imageVector = Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (selectedPdf == null) "Select PDF" else "Change PDF")
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (selectedPdf?.isEncrypted == true) {
                    Button(
                        onClick = { showPasswordDialog = true },
                        modifier = Modifier.align(Alignment.CenterHorizontally).height(60.dp).padding(bottom = 12.dp),
                        shape = RoundedCornerShape(30.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp)
                    ) {
                        Text("Unlock PDF", fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            val intent = Intent(context, ViewPdfActivity::class.java).apply {
                                putExtra(Intent.EXTRA_STREAM, unlockedFileUri)
                            }
                            context.startActivity(intent)
                        },
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    ) {
                        Icon(imageVector = Icons.Rounded.PictureAsPdf, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("View")
                    }

                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(Intent.EXTRA_STREAM, unlockedFileUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share PDF"))
                        },
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    ) {
                        Icon(imageVector = Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Share")
                    }

                    // Quick Share Button
                    QuickShareButton(
                        fileUri = unlockedFileUri,
                        mimeType = "application/pdf",
                        toolKey = "PDF_UNLOCK"
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = onBack,
                    modifier = Modifier.align(Alignment.CenterHorizontally).height(60.dp).padding(bottom = 12.dp),
                    shape = RoundedCornerShape(30.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp)
                ) {
                    Icon(imageVector = Icons.Rounded.CheckCircle, contentDescription = null, modifier = Modifier.size(24.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            }
        }

        if (showLowStorageAlert) {
            AlertDialog(
                onDismissRequest = { showLowStorageAlert = false },
                title = { Text("Low Storage") },
                text = { Text("Your device storage is almost full. Please free up some space to continue.") },
                confirmButton = {
                    TextButton(onClick = { showLowStorageAlert = false }) { Text("OK") }
                }
            )
        }

        if (showLimitWarning) {
            val limit = StorageUtils.getPdfLimit(context)
            AlertDialog(
                onDismissRequest = { showLimitWarning = false },
                title = { Text("Large File Warning") },
                text = {
                    Text("This PDF exceeds the recommended processing limit for your device (${limit.maxPages} pages or ${limit.maxSizeMB}MB). Processing may be slow or cause the app to restart.")
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showLimitWarning = false
                            selectedPdf?.let { pdf ->
                                isProcessing = true
                                operationTimerJob = scope.launch {
                                    kotlinx.coroutines.delay(10000)
                                    if (isProcessing) {
                                        showLongOperationModal = true
                                    }
                                }
                                scope.launch {
                                    val result = FileUtils.decryptPdfToCache(context, pdf.uri, password)
                                    if (result != null) {
                                        decryptedUri?.path?.let { java.io.File(it).delete() }
                                        decryptedUri = result
                                        
                                        val finalUri = saveUnlockedPdf(context, pdf.name, result, customBaseName = pdfTitle.ifEmpty { "Untitled File" })
                                        withContext(Dispatchers.Main) {
                                            isProcessing = false
                                            showLongOperationModal = false
                                            operationTimerJob?.cancel()
                                            if (finalUri != null) {
                                                unlockedFileUri = finalUri
                                                success = true
                                                val folderName = context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
                                                    .getString("saving_folder_name", "Documents/Filenest")
                                                Toast.makeText(context, "PDF saved successfully in $folderName", Toast.LENGTH_LONG).show()
                                            } else {
                                                Toast.makeText(context, "Failed to save unlocked PDF", Toast.LENGTH_SHORT).show()
                                            }
                                        }
                                    } else {
                                        withContext(Dispatchers.Main) {
                                            isProcessing = false
                                            showLongOperationModal = false
                                            operationTimerJob?.cancel()
                                            Toast.makeText(context, "Incorrect password or decryption failed", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        }
                    ) {
                        Text("Continue Anyway")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showLimitWarning = false }) {
                        Text("OK")
                    }
                }
            )
        }
        if (showLongOperationModal) {
            LongOperationModal(
                title = "Unlocking PDF",
                message = "This operation is taking longer than expected. Please wait...",
                onCancel = {
                    isProcessing = false
                    showLongOperationModal = false
                    operationTimerJob?.cancel()
                    Toast.makeText(context, "Operation cancelled", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

private suspend fun saveUnlockedPdf(context: android.content.Context, originalName: String, decryptedUri: Uri, customBaseName: String? = null): Uri? {
    return withContext(Dispatchers.IO) {
        try {
            val now = Date()
            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(now)
            val resolvedBaseName = customBaseName?.trim()?.takeIf { it.isNotEmpty() }?.let { base ->
                val cleanBase = if (base.lowercase().endsWith(".pdf")) base.substring(0, base.length - 4) else base
                FileUtils.resolveOutputFileName(context, cleanBase, "pdf", "PDF")
            }
            val fileName = if (resolvedBaseName != null) "$resolvedBaseName.pdf" else "Unlocked_${originalName.substringBeforeLast(".")}_$timeStamp.pdf"

            val uri = FileUtils.getTargetUri(context, fileName, "application/pdf", "PDF")
            if (uri != null) {
                FileUtils.openInputStream(context, decryptedUri)?.use { input ->
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        input.copyTo(output)
                    }
                }
                uri
            } else null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}

