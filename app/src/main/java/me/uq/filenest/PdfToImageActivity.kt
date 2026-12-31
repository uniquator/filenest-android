@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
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
import com.shockwave.pdfium.PdfiumCore
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme
import java.io.File
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.*

enum class ImageFormat {
    JPG, PNG
}

data class ImageQuality(val dpiScale: Int, val label: String) {
    companion object {
        val LOW = ImageQuality(1, "Low")
        val HIGH = ImageQuality(2, "High")
    }
}

class PdfToImageActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val extracted = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra("INITIAL_URIS", Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>("INITIAL_URIS")
        } ?: FileUtils.extractUrisFromIntent(intent)
        val pdfUri = extracted.firstOrNull()

        setContent {
            FilenestTheme {
                PdfToImageScreen(
                    onBack = { finish() },
                    initialUri = pdfUri
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfToImageScreen(onBack: () -> Unit, initialUri: Uri? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedPdf by remember { mutableStateOf<PdfInfo?>(null) }
    var selectedFormat by remember { mutableStateOf(ImageFormat.JPG) }
    var selectedQuality by remember { mutableStateOf(ImageQuality.HIGH) }

    var isConverting by remember { mutableStateOf(false) }
    var conversionProgress by remember { mutableFloatStateOf(0f) }
    var currentStep by remember { mutableIntStateOf(0) }
    var totalSteps by remember { mutableIntStateOf(0) }
    var showLongOperationModal by remember { mutableStateOf(false) }
    var operationTimerJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    
    var showPasswordDialog by remember { mutableStateOf(false) }
    var isDecrypting by remember { mutableStateOf(false) }
    var decryptedUri by remember { mutableStateOf<Uri?>(null) }
    var currentUri by remember { mutableStateOf(initialUri) }

    var hasConvertedAtLeastOnce by remember { mutableStateOf(false) }

    if (isDecrypting) {
        DecryptionProgressDialog(title = "Decrypting", message = "Decrypting PDF, please wait...")
    }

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
    var conversionSuccess by remember { mutableStateOf(false) }
    var convertedUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var lastSavedPath by remember { mutableStateOf("") }
    var showLowStorageAlert by remember { mutableStateOf(false) }
    var showLimitWarning by remember { mutableStateOf(false) }

    var lastFormat by remember { mutableStateOf<ImageFormat?>(null) }
    var lastQuality by remember { mutableStateOf<ImageQuality?>(null) }
    val isSettingsChanged = lastFormat != null && (selectedFormat != lastFormat || selectedQuality != lastQuality)

    val nativeSelectorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        uri?.let {
            decryptedUri?.path?.let { File(it).delete() }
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
            conversionSuccess = false
            convertedUris = emptyList()
            lastFormat = null
            lastQuality = null
            hasConvertedAtLeastOnce = false
        }
    }

    val isDarkMode = LocalDarkTheme.current
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("PDF to Image", fontWeight = FontWeight.Bold) },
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
                    if (conversionSuccess && !isSettingsChanged) {
                        IconButton(onClick = {
                            FileUtils.uploadToGoogleDrive(context, null, convertedUris, mimeType = if (selectedFormat == ImageFormat.JPG) "image/jpeg" else "image/png")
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
                // Empty State
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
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
                        Text(
                            text = "No PDF selected",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.Gray
                        )
                    }
                }
            } else {
                // Selected PDF Info
                Box(modifier = Modifier.weight(1f)) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PictureAsPdf,
                                contentDescription = null,
                                tint = Color.Red,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = selectedPdf!!.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1
                                )
                                Row {
                                    if (selectedPdf!!.isEncrypted) {
                                        Icon(
                                            imageVector = Icons.Rounded.Lock,
                                            contentDescription = "Encrypted",
                                            tint = Color.Gray,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text(
                                            text = "Protected",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.Gray
                                        )
                                    } else {
                                        Text(
                                            text = "${selectedPdf!!.pageCount} Pages",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = Color.Gray
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = FileUtils.formatFileSize(selectedPdf!!.size),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                            IconButton(onClick = { 
                                selectedPdf = null
                                conversionSuccess = false
                                hasConvertedAtLeastOnce = false
                                convertedUris = emptyList()
                                lastFormat = null
                                lastQuality = null
                            }) {
                                Icon(
                                    imageVector = Icons.Rounded.Delete,
                                    contentDescription = "Remove",
                                    tint = Color.Red
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Settings Section
            Text(
                text = "Output Settings",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Format Selection
                OutlinedCard(
                    onClick = {
                        selectedFormat = if (selectedFormat == ImageFormat.JPG) ImageFormat.PNG else ImageFormat.JPG
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Format", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        Text(selectedFormat.name, fontWeight = FontWeight.Medium)
                    }
                }

                // Quality selection
                OutlinedCard(
                    onClick = {
                        selectedQuality = if (selectedQuality == ImageQuality.HIGH) ImageQuality.LOW else ImageQuality.HIGH
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Quality", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        Text(selectedQuality.label, fontWeight = FontWeight.Medium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Action Buttons
            if (!conversionSuccess || isSettingsChanged) {
                Button(
                    onClick = {
                        nativeSelectorLauncher.launch(arrayOf("application/pdf"))
                    },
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

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = {
                        selectedPdf?.let { pdf ->
                            if (StorageUtils.isStorageLow()) {
                                showLowStorageAlert = true
                                return@let
                            }

                            val limit = StorageUtils.getPdfLimit(context)
                            val exceedsLimit = pdf.pageCount > limit.maxPages || pdf.size > limit.maxSizeMB * 1024L * 1024L

                            val performConversion = {
                                isConverting = true
                                operationTimerJob = scope.launch {
                                    kotlinx.coroutines.delay(5000)
                                    if (isConverting) {
                                        showLongOperationModal = true
                                    }
                                }
                                scope.launch(Dispatchers.IO) {
                                    val result = convertPdfToImages(context, pdf, selectedFormat, selectedQuality) { progress, step, total ->
                                        conversionProgress = progress
                                        currentStep = step
                                        totalSteps = total
                                    }
                                    withContext(Dispatchers.Main) {
                                        isConverting = false
                                        showLongOperationModal = false
                                        operationTimerJob?.cancel()
                                        if (result.uris.isNotEmpty()) {
                                            val validUris = result.uris.filter { !FileUtils.deleteIfZeroSize(context, it) }
                                            if (validUris.isEmpty()) {
                                                Toast.makeText(context, "Processing failed: Output files are empty", Toast.LENGTH_SHORT).show()
                                                return@withContext
                                            }
                                            convertedUris = validUris
                                            lastSavedPath = result.relativePath
                                            conversionSuccess = true
                                            hasConvertedAtLeastOnce = true
                                            lastFormat = selectedFormat
                                            lastQuality = selectedQuality
                                            val folderName = FileUtils.getSavingFolderName(context)
                                            Toast.makeText(context, "Images saved in $folderName", Toast.LENGTH_LONG).show()
                                        } else {
                                            Toast.makeText(context, "Conversion failed", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }

                            if (exceedsLimit) {
                                showLimitWarning = true
                            } else {
                                performConversion()
                            }
                        }
                    },
                    enabled = selectedPdf != null && !isConverting,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .height(60.dp)
                        .padding(bottom = 12.dp),
                    shape = RoundedCornerShape(30.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp)
                ) {
                    if (isConverting) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                ContainedLoadingIndicator(
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Text("Processing ($currentStep/$totalSteps)", fontWeight = FontWeight.Bold)
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            LinearProgressIndicator(
                                progress = { conversionProgress },
                                modifier = Modifier
                                    .width(120.dp)
                                    .height(4.dp),
                                color = MaterialTheme.colorScheme.onPrimary,
                                trackColor = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.2f),
                                strokeCap = androidx.compose.ui.graphics.StrokeCap.Round
                            )
                        }
                    } else {
                        val isReprocessing = hasConvertedAtLeastOnce
                        Text(if (isReprocessing) "Reprocess" else "Convert to Images", fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = if (isReprocessing) Icons.Rounded.Refresh else Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            } else {
                // Success State Buttons
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            val intent = Intent(context, FilesActivity::class.java).apply {
                                val folderName = FileUtils.getSavingFolderName(context)
                                putExtra("category", "Images")
                                putExtra("path", "$folderName/Images/")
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
                        Icon(imageVector = Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("View Files")
                    }

                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                type = if (selectedFormat == ImageFormat.JPG) "image/jpeg" else "image/png"
                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(convertedUris))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share Images"))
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
                        Text("Share All")
                    }

                    QuickShareButton(
                        fileUri = convertedUris.firstOrNull(),
                        fileUris = convertedUris,
                        mimeType = if (selectedFormat == ImageFormat.JPG) "image/jpeg" else "image/png",
                        toolKey = "PDF_TO_IMAGE"
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = onBack,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .height(60.dp)
                        .padding(bottom = 12.dp),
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
                    TextButton(onClick = { showLowStorageAlert = false }) {
                        Text("OK")
                    }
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
                                isConverting = true
                                operationTimerJob = scope.launch {
                                    kotlinx.coroutines.delay(5000)
                                    if (isConverting) {
                                        showLongOperationModal = true
                                    }
                                }
                                scope.launch(Dispatchers.IO) {
                                    val result = convertPdfToImages(context, pdf, selectedFormat, selectedQuality) { progress, step, total ->
                                        conversionProgress = progress
                                        currentStep = step
                                        totalSteps = total
                                    }
                                    withContext(Dispatchers.Main) {
                                        isConverting = false
                                        showLongOperationModal = false
                                        operationTimerJob?.cancel()
                                        if (result.uris.isNotEmpty()) {
                                            val validUris = result.uris.filter { !FileUtils.deleteIfZeroSize(context, it) }
                                            if (validUris.isEmpty()) {
                                                Toast.makeText(context, "Processing failed: Output files are empty", Toast.LENGTH_SHORT).show()
                                                return@withContext
                                            }
                                            convertedUris = validUris
                                            lastSavedPath = result.relativePath
                                            conversionSuccess = true
                                            hasConvertedAtLeastOnce = true
                                            lastFormat = selectedFormat
                                            lastQuality = selectedQuality
                                            val folderName = FileUtils.getSavingFolderName(context)
                                            Toast.makeText(context, "Images saved in $folderName", Toast.LENGTH_LONG).show()
                                        } else {
                                            Toast.makeText(context, "Conversion failed", Toast.LENGTH_SHORT).show()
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
                title = "Converting PDF",
                message = "This operation is taking longer than expected. Please wait...",
                totalSteps = totalSteps,
                currentStep = currentStep,
                stepLabel = "Page",
                progress = conversionProgress.takeIf { it > 0 },
                onCancel = {
                    isConverting = false
                    showLongOperationModal = false
                    operationTimerJob?.cancel()
                    Toast.makeText(context, "Operation cancelled", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

data class ConversionResult(val uris: List<Uri>, val relativePath: String)

private suspend fun convertPdfToImages(
    context: android.content.Context,
    pdfInfo: PdfInfo,
    format: ImageFormat,
    quality: ImageQuality,
    onProgress: (Float, Int, Int) -> Unit
): ConversionResult {
    return withContext(Dispatchers.IO) {
        val uris = mutableListOf<Uri>()
        val pdfiumCore = PdfiumCore(context)
        var pdfDocument: com.shockwave.pdfium.PdfDocument? = null
        var finalPath = ""
        try {
            val fd = FileUtils.openFileDescriptor(context, pdfInfo.uri, "r")
                ?: return@withContext ConversionResult(emptyList(), "")
            
            val now = Date()
            pdfDocument = try {
                pdfiumCore.newDocument(fd)
            } catch (e: Exception) {
                try {
                    pdfiumCore.newDocument(fd, "")
                } catch (e2: Exception) {
                    null
                }
            }
            
            if (pdfDocument == null) {
                 return@withContext ConversionResult(emptyList(), "")
            }

            val pageCount = pdfiumCore.getPageCount(pdfDocument)
            
            if (pageCount == 0) {
                 return@withContext ConversionResult(emptyList(), "")
            }

            finalPath = "Images"
            
            val timeStamp = SimpleDateFormat("ddMMyyyyHHmmss", Locale.getDefault()).format(now)
            val randomSuffix = (10..99).random()
            val baseFileName = "Filenest_${timeStamp}-${randomSuffix}"

            val scale = quality.dpiScale * 1.5f

            for (i in 0 until pageCount) {
                // Check if still converting (cancellation support)
                val currentProgress = (i + 1).toFloat() / pageCount
                withContext(Dispatchers.Main) {
                    onProgress(currentProgress, i + 1, pageCount)
                }
                
                pdfiumCore.openPage(pdfDocument, i)
                val pageSize = pdfiumCore.getPageSize(pdfDocument, i)
                
                var targetWidth = (pageSize.width * scale).toInt().coerceAtLeast(1)
                var targetHeight = (pageSize.height * scale).toInt().coerceAtLeast(1)

                // Cap extreme scales to 2048px while maintaining aspect ratio
                if (targetWidth > 2048 || targetHeight > 2048) {
                    val aspectRatio = pageSize.width.toFloat() / maxOf(1f, pageSize.height.toFloat())
                    if (targetWidth > targetHeight) {
                        targetWidth = 2048
                        targetHeight = (2048 / maxOf(0.01f, aspectRatio)).toInt().coerceAtLeast(1)
                    } else {
                        targetHeight = 2048
                        targetWidth = (2048 * aspectRatio).toInt().coerceAtLeast(1)
                    }
                }

                // Use RGB_565 for JPEG to save 50% memory
                val config = if (format == ImageFormat.JPG) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
                val finalBitmap = Bitmap.createBitmap(targetWidth, targetHeight, config)
                val canvas = Canvas(finalBitmap)
                canvas.drawColor(android.graphics.Color.WHITE)
                
                pdfiumCore.renderPageBitmap(pdfDocument, finalBitmap, i, 0, 0, targetWidth, targetHeight, true)
                
                val fileName = "${baseFileName}_page_${i + 1}.${format.name.lowercase()}"
                val mimeType = if (format == ImageFormat.JPG) "image/jpeg" else "image/png"
                
                val uri = FileUtils.getTargetUri(context, fileName, mimeType, finalPath)
                if (uri != null) {
                    val outputStream: OutputStream? = context.contentResolver.openOutputStream(uri)
                    outputStream?.use {
                        val compressFormat = if (format == ImageFormat.JPG) Bitmap.CompressFormat.JPEG else Bitmap.CompressFormat.PNG
                        // Use 90 quality for JPEG
                        finalBitmap.compress(compressFormat, 90, it)
                    }
                    uris.add(uri)
                }
                
                finalBitmap.recycle()
            }
            ConversionResult(uris, finalPath)
        } catch (e: Exception) {
            e.printStackTrace()
            ConversionResult(emptyList(), "")
        } finally {
            pdfDocument?.let { pdfiumCore.closeDocument(it) }
        }
    }
}
