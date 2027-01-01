@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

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
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.itextpdf.text.pdf.PdfReader
import com.itextpdf.text.pdf.PdfStamper
import com.itextpdf.text.pdf.PdfWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PdfProtectActivity : ComponentActivity() {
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
                PdfProtectScreen(
                    onBack = { finish() },
                    initialUri = initialUri
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfProtectScreen(onBack: () -> Unit, initialUri: Uri? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedPdf by remember { mutableStateOf<PdfInfo?>(null) }
    var isProcessing by remember { mutableStateOf(false) }
    var showLongOperationModal by remember { mutableStateOf(false) }
    var operationTimerJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    var showPasswordDialog by remember { mutableStateOf(false) }
    var isDecrypting by remember { mutableStateOf(false) }
    var decryptedUri by remember { mutableStateOf<Uri?>(null) }
    var currentUri by remember { mutableStateOf(initialUri) }

    LaunchedEffect(initialUri) {
        if (initialUri != null) {
            withContext(Dispatchers.IO) {
                val cachedUri = FileUtils.copyUriToCache(context, initialUri)
                val encrypted = FileUtils.isPdfEncrypted(context, cachedUri)
                val name = FileUtils.getFileName(context, cachedUri)
                val pageCount = if (encrypted) 0 else FileUtils.getPdfPageCount(context, cachedUri)
                val size = FileUtils.getFileSize(context, cachedUri)
                withContext(Dispatchers.Main) {
                    currentUri = cachedUri
                    selectedPdf = PdfInfo(cachedUri, name, pageCount, size, isEncrypted = encrypted)
                    if (encrypted) {
                        showPasswordDialog = true
                    }
                }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            decryptedUri?.path?.let { File(it).delete() }
        }
    }

    if (showPasswordDialog) {
        PasswordDialog(
            onDismiss = {
                showPasswordDialog = false
                if (selectedPdf == null) onBack()
            },
            onConfirm = { password ->
                showPasswordDialog = false
                isDecrypting = true
                scope.launch {
                    val targetUri = currentUri ?: initialUri
                    if (targetUri != null) {
                        val result = FileUtils.decryptPdfToCache(context, targetUri, password)
                        isDecrypting = false
                        if (result != null) {
                            decryptedUri?.path?.let { File(it).delete() }
                            decryptedUri = result
                            currentUri = result
                            val name = FileUtils.getFileName(context, targetUri)
                            val pageCount = FileUtils.getPdfPageCount(context, result)
                            val size = FileUtils.getFileSize(context, result)
                            selectedPdf = PdfInfo(result, name, pageCount, size, isEncrypted = false)
                        } else {
                            Toast.makeText(context, "Incorrect password or decryption failed", Toast.LENGTH_SHORT).show()
                            showPasswordDialog = true
                        }
                    }
                }
            }
        )
    }

    if (isDecrypting) {
        DecryptionProgressDialog()
    }

    var success by remember { mutableStateOf(false) }
    var protectedFileUri by remember { mutableStateOf<Uri?>(null) }
    var setPassword by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var passwordVisible by remember { mutableStateOf(false) }
    var confirmPasswordVisible by remember { mutableStateOf(false) }
    var showLowStorageAlert by remember { mutableStateOf(false) }
    var showLimitWarning by remember { mutableStateOf(false) }

    val nativeSelectorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
            uri?.let {
                decryptedUri?.path?.let { path -> File(path).delete() }
                decryptedUri = null
                currentUri = it
                scope.launch {
                    val encrypted = withContext(Dispatchers.IO) {
                        FileUtils.isPdfEncrypted(context, it)
                    }
                    val name = FileUtils.getFileName(context, it)
                    val pageCount = if (encrypted) 0 else FileUtils.getPdfPageCount(context, it)
                    val size = FileUtils.getFileSize(context, it)
                    selectedPdf = PdfInfo(it, name, pageCount, size, isEncrypted = encrypted)

                    if (encrypted) {
                        showPasswordDialog = true
                    }
                }
                success = false
                protectedFileUri = null
            }
        }
    )

    var pdfTitle by remember { mutableStateOf("Untitled File") }

    val isDarkMode = LocalDarkTheme.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    InlineEditablePdfTitle(
                        title = pdfTitle,
                        onTitleChange = { pdfTitle = it },
                        toolName = "Protect PDF"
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
                            FileUtils.uploadToGoogleDrive(context, protectedFileUri)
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
                            Row {
                                Text("${selectedPdf!!.pageCount} Pages", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(FileUtils.formatFileSize(selectedPdf!!.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                        IconButton(onClick = { 
                            selectedPdf = null; 
                            success = false;
                            currentUri = null;
                            decryptedUri?.path?.let { File(it).delete() }
                            decryptedUri = null
                        }) {
                            Icon(imageVector = Icons.Rounded.Delete, contentDescription = "Remove", tint = Color.Red)
                        }
                    }
                }

                if (!success) {
                    OutlinedTextField(
                        value = setPassword,
                        onValueChange = { setPassword = it },
                        modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                        label = { Text("Set Password") },
                        placeholder = { Text("Enter password to protect PDF") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            val image = if (passwordVisible)
                                Icons.Default.Visibility
                            else Icons.Default.VisibilityOff

                            IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                Icon(imageVector = image, contentDescription = null)
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    OutlinedTextField(
                        value = confirmPassword,
                        onValueChange = { confirmPassword = it },
                        modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                        label = { Text("Confirm Password") },
                        placeholder = { Text("Re-enter password") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        visualTransformation = if (confirmPasswordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            val image = if (confirmPasswordVisible)
                                Icons.Default.Visibility
                            else Icons.Default.VisibilityOff

                            IconButton(onClick = { confirmPasswordVisible = !confirmPasswordVisible }) {
                                Icon(imageVector = image, contentDescription = null)
                            }
                        }
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("This password will be required to open the PDF.", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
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
                    Text("Select PDF")
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        selectedPdf?.let { pdf ->
                            if (setPassword.isEmpty()) {
                                Toast.makeText(context, "Please enter a password", Toast.LENGTH_SHORT).show()
                                return@let
                            }
                            if (setPassword != confirmPassword) {
                                Toast.makeText(context, "Passwords do not match", Toast.LENGTH_SHORT).show()
                                return@let
                            }
                            if (StorageUtils.isStorageLow()) {
                                showLowStorageAlert = true
                                return@let
                            }

                            val performProtection = {
                                isProcessing = true
                                operationTimerJob = scope.launch {
                                    kotlinx.coroutines.delay(10000)
                                    if (isProcessing) {
                                        showLongOperationModal = true
                                    }
                                }
                                scope.launch(Dispatchers.IO) {
                                    val resultUri = protectPdf(context, pdf, setPassword, customBaseName = pdfTitle.ifEmpty { "Untitled File" })
                                    withContext(Dispatchers.Main) {
                                        isProcessing = false
                                        showLongOperationModal = false
                                        operationTimerJob?.cancel()
                                        if (resultUri != null) {
                                            protectedFileUri = resultUri
                                            success = true
                                            val folderName = FileUtils.getSavingFolderName(context)
                                            Toast.makeText(context, "PDF saved successfully in $folderName", Toast.LENGTH_LONG).show()
                                        } else {
                                            Toast.makeText(context, "Protection failed", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }

                            val limit = StorageUtils.getPdfLimit(context)
                            val exceedsLimit = pdf.pageCount > limit.maxPages || pdf.size > limit.maxSizeMB * 1024L * 1024L

                            if (exceedsLimit) {
                                showLimitWarning = true
                            } else {
                                performProtection()
                            }
                        }
                    },
                    enabled = selectedPdf != null && !isProcessing,
                    modifier = Modifier.align(Alignment.CenterHorizontally).height(60.dp).padding(bottom = 12.dp),
                    shape = RoundedCornerShape(30.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp)
                ) {
                    if (isProcessing) {
                        ContainedLoadingIndicator(modifier = Modifier.size(28.dp))
                    } else {
                        Text("Protect PDF", fontWeight = FontWeight.Bold)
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
                                putExtra(Intent.EXTRA_STREAM, protectedFileUri)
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
                                putExtra(Intent.EXTRA_STREAM, protectedFileUri)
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
                        fileUri = protectedFileUri,
                        mimeType = "application/pdf",
                        toolKey = "PDF_PROTECT"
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
                                scope.launch(Dispatchers.IO) {
                                    val resultUri = protectPdf(context, pdf, setPassword, customBaseName = pdfTitle.ifEmpty { "Untitled File" })
                                    withContext(Dispatchers.Main) {
                                        isProcessing = false
                                        showLongOperationModal = false
                                        operationTimerJob?.cancel()
                                        if (resultUri != null) {
                                            protectedFileUri = resultUri
                                            success = true
                                            val folderName = FileUtils.getSavingFolderName(context)
                                            Toast.makeText(context, "PDF saved successfully in $folderName", Toast.LENGTH_LONG).show()
                                        } else {
                                            Toast.makeText(context, "Protection failed", Toast.LENGTH_SHORT).show()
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
                title = "Protecting PDF",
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

private suspend fun protectPdf(context: android.content.Context, pdf: PdfInfo, password: String, customBaseName: String? = null): Uri? {
    return withContext(Dispatchers.IO) {
        var tempInFile: File? = null
        var tempOutFile: File? = null

        try {
            // 1. Create temporary physical files in the app's cache
            tempInFile = File(context.cacheDir, "temp_source.pdf")
            tempOutFile = File(context.cacheDir, "temp_protected.pdf")

            // 2. Safely copy the Android URI data into our temp input file
            FileUtils.openInputStream(context, pdf.uri)?.use { input ->
                tempInFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }

            // 3. Process the file (OpenPDF loves physical files!)
            val reader = PdfReader(tempInFile.absolutePath)
            val os = tempOutFile.outputStream()
            val stamper = PdfStamper(reader, os)

            stamper.setEncryption(
                password.toByteArray(),
                password.toByteArray(),
                PdfWriter.ALLOW_PRINTING,
                PdfWriter.STANDARD_ENCRYPTION_128
            )

            stamper.close()
            reader.close()

            // 4. Move the encrypted file to the final destination
            val now = Date()
            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(now)
            val resolvedBaseName = customBaseName?.trim()?.takeIf { it.isNotEmpty() }?.let { base ->
                val cleanBase = if (base.lowercase().endsWith(".pdf")) base.substring(0, base.length - 4) else base
                FileUtils.resolveOutputFileName(context, cleanBase, "pdf", "PDF")
            }
            val fileName = if (resolvedBaseName != null) "$resolvedBaseName.pdf" else "Protected_${pdf.name.substringBeforeLast(".")}_$timeStamp.pdf"

            val finalUri = FileUtils.getTargetUri(context, fileName, "application/pdf", "PDF")
            if (finalUri != null) {
                context.contentResolver.openOutputStream(finalUri)?.use { finalOut ->
                    tempOutFile.inputStream().use { tempIn ->
                        tempIn.copyTo(finalOut)
                    }
                }
            }

            finalUri

        } catch (e: Throwable) {
            e.printStackTrace()
            null
        } finally {
            // 5. Clean up! Delete the temp files so we don't waste phone storage
            tempInFile?.delete()
            tempOutFile?.delete()
        }
    }
}