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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallMerge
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.itextpdf.text.exceptions.BadPasswordException
import java.io.IOException
import androidx.compose.material.icons.filled.Lock
import com.itextpdf.text.Document as ITextDocument
import com.itextpdf.text.pdf.PdfReader as ITextPdfReader
import com.itextpdf.text.pdf.PdfCopy as ITextPdfCopy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale

class PdfMergeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extracted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra("INITIAL_URIS", Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>("INITIAL_URIS")
        } ?: FileUtils.extractUrisFromIntent(intent)
        val initialUris = if (extracted.isNotEmpty()) extracted else null

        enableEdgeToEdge()
        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            FilenestTheme(themeMode = themeMode) {
                PdfMergeScreen(
                    onBack = { finish() },
                    initialUris = initialUris
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfMergeScreen(onBack: () -> Unit, initialUris: List<Uri>? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedPdfs by remember { mutableStateOf<List<PdfInfo>>(emptyList()) }

    LaunchedEffect(initialUris) {
        if (!initialUris.isNullOrEmpty()) {
            withContext(Dispatchers.IO) {
                val cachedUris = initialUris.map { FileUtils.copyUriToCache(context, it) }
                val loadedPdfs = cachedUris.map { uri ->
                    val encrypted = FileUtils.isPdfEncrypted(context, uri)
                    PdfInfo(
                        uri = uri,
                        name = FileUtils.getFileName(context, uri),
                        pageCount = if (encrypted) 0 else FileUtils.getPdfPageCount(context, uri),
                        size = FileUtils.getFileSize(context, uri),
                        isEncrypted = encrypted
                    )
                }
                withContext(Dispatchers.Main) {
                    selectedPdfs = loadedPdfs
                }
            }
        }
    }
    var isMerging by remember { mutableStateOf(false) }
    var mergeProgress by remember { mutableFloatStateOf(0f) }
    var currentStep by remember { mutableIntStateOf(0) }
    var totalSteps by remember { mutableIntStateOf(0) }
    var showLongOperationModal by remember { mutableStateOf(false) }
    var operationTimerJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    
    var mergedFileUri by remember { mutableStateOf<Uri?>(null) }
    var showLowStorageAlert by remember { mutableStateOf(false) }
    var showLimitWarning by remember { mutableStateOf(false) }
    var lastMergedPdfs by remember { mutableStateOf<List<PdfInfo>?>(null) }

    var showPasswordDialog by remember { mutableStateOf(false) }
    var pdfToDecrypt by remember { mutableStateOf<Pair<Int, PdfInfo>?>(null) }
    var isDecrypting by remember { mutableStateOf(false) }

    val isSelectionChanged = lastMergedPdfs != null && selectedPdfs != lastMergedPdfs

    // Drag and Drop state
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var deltaY by remember { mutableStateOf(0f) }
    val listState = rememberLazyListState()

    val selectorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
        onResult = { uris ->
            if (uris.isNotEmpty()) {
                scope.launch {
                    val newPdfs = uris.map { uri ->
                        // Try to persist permissions for URIs from ACTION_OPEN_DOCUMENT
                        try {
                            context.contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        } catch (e: Exception) {}
                        
                        val encrypted = withContext(Dispatchers.IO) {
                            FileUtils.isPdfEncrypted(context, uri)
                        }

                        PdfInfo(
                            uri = uri,
                            name = FileUtils.getFileName(context, uri),
                            pageCount = if (encrypted) 0 else FileUtils.getPdfPageCount(context, uri),
                            size = FileUtils.getFileSize(context, uri),
                            isEncrypted = encrypted
                        )
                    }
                    selectedPdfs = selectedPdfs + newPdfs
                    mergedFileUri = null
                }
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
                        toolName = "PDF Merge"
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
                    if (mergedFileUri != null && !isSelectionChanged) {
                        IconButton(onClick = {
                            FileUtils.uploadToGoogleDrive(context, mergedFileUri)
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
            if (selectedPdfs.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(
                            imageVector = Icons.AutoMirrored.Rounded.CallMerge,
                            contentDescription = null,
                            modifier = Modifier.size(120.dp),
                            alpha = 0.5f
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text("No PDFs selected", color = Color.Gray)
                    }
                }
            } else {
                Text(
                    "Long press and drag to reorder",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    modifier = Modifier.padding(top = 8.dp)
                )
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f).padding(vertical = 16.dp)
                ) {
                    itemsIndexed(selectedPdfs, key = { index, pdf -> "${pdf.uri}_$index" }) { index, pdf ->
                        val isDragging = draggingIndex == index
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 8.dp)
                                .animateItem()
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    translationY = if (isDragging) deltaY else 0f
                                    scaleX = if (isDragging) 1.05f else 1f
                                    scaleY = if (isDragging) 1.05f else 1f
                                }
                                .pointerInput(index) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { draggingIndex = index },
                                        onDragEnd = {
                                            draggingIndex = null
                                            deltaY = 0f
                                        },
                                        onDragCancel = {
                                            draggingIndex = null
                                            deltaY = 0f
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            deltaY += dragAmount.y
                                            
                                            val threshold = 60f
                                            if (deltaY > threshold && index < selectedPdfs.size - 1) {
                                                val newList = selectedPdfs.toMutableList()
                                                Collections.swap(newList, index, index + 1)
                                                selectedPdfs = newList
                                                draggingIndex = index + 1
                                                deltaY -= threshold * 1.5f
                                            } else if (deltaY < -threshold && index > 0) {
                                                val newList = selectedPdfs.toMutableList()
                                                Collections.swap(newList, index, index - 1)
                                                selectedPdfs = newList
                                                draggingIndex = index - 1
                                                deltaY += threshold * 1.5f
                                            }
                                        }
                                    )
                                }
                                .clickable {
                                    if (pdf.isEncrypted) {
                                        pdfToDecrypt = index to pdf
                                        showPasswordDialog = true
                                    }
                                },
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Row(modifier = Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.DragHandle,
                                    contentDescription = "Reorder",
                                    tint = Color.Gray,
                                    modifier = Modifier.size(24.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = "${index + 1}.",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Icon(imageVector = Icons.Rounded.PictureAsPdf, contentDescription = null, tint = Color.Red, modifier = Modifier.size(32.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pdf.name, fontWeight = FontWeight.Bold, maxLines = 1)
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (pdf.isEncrypted) {
                                            Icon(Icons.Default.Lock, contentDescription = "Locked", modifier = Modifier.size(14.dp), tint = Color.Gray)
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text("Protected", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                        } else {
                                            Text("${pdf.pageCount} pages", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                                        }
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(FileUtils.formatFileSize(pdf.size), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                                IconButton(onClick = { 
                                    selectedPdfs = selectedPdfs - pdf 
                                    mergedFileUri = null
                                }) {
                                    Icon(imageVector = Icons.Rounded.Delete, contentDescription = "Remove", tint = Color.Red)
                                }
                            }
                        }
                    }
                }
            }

            if (mergedFileUri == null || isSelectionChanged) {
                Button(
                    onClick = {
                        selectorLauncher.launch(arrayOf("application/pdf"))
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
                    Text("Add PDFs")
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        if (StorageUtils.isStorageLow()) {
                            showLowStorageAlert = true
                            return@Button
                        }

                        val hasLockedPdfs = selectedPdfs.any { it.isEncrypted }
                        if (hasLockedPdfs) {
                            Toast.makeText(context, "Please unlock all PDFs before merging", Toast.LENGTH_LONG).show()
                            return@Button
                        }

                        val limit = StorageUtils.getPdfLimit(context)
                        val totalPages = selectedPdfs.sumOf { it.pageCount }
                        val totalSize = selectedPdfs.sumOf { it.size }
                        val exceedsLimit = totalPages > limit.maxPages || totalSize > limit.maxSizeMB * 1024L * 1024L

                        val performMerge = {
                            mergedFileUri = null
                            isMerging = true
                            operationTimerJob = scope.launch {
                                kotlinx.coroutines.delay(5000)
                                if (isMerging) {
                                    showLongOperationModal = true
                                }
                            }
                            val mergeJob = scope.launch(Dispatchers.IO) {
                                val uri = mergePdfs(context, selectedPdfs, customBaseName = pdfTitle.ifEmpty { "Untitled File" }) { progress, step, total ->
                                    mergeProgress = progress
                                    currentStep = step
                                    totalSteps = total
                                }
                                withContext(Dispatchers.Main) {
                                    isMerging = false
                                    showLongOperationModal = false
                                    operationTimerJob?.cancel()
                                    if (uri != null) {
                                        if (FileUtils.deleteIfZeroSize(context, uri)) {
                                            Toast.makeText(context, "Processing failed: Output file is empty", Toast.LENGTH_SHORT).show()
                                            mergedFileUri = null
                                            return@withContext
                                        }
                                        mergedFileUri = uri
                                        lastMergedPdfs = selectedPdfs.toList()
                                        val folderName = FileUtils.getSavingFolderName(context)
                                        Toast.makeText(context, "PDF saved successfully in $folderName", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        }

                        if (exceedsLimit) {
                            showLimitWarning = true
                        } else {
                            performMerge()
                        }
                    },
                    enabled = selectedPdfs.size >= 2 && !isMerging,
                    modifier = Modifier.align(Alignment.CenterHorizontally).height(60.dp).padding(bottom = 12.dp),
                    shape = RoundedCornerShape(30.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp)
                ) {
                    if (isMerging) {
                        ContainedLoadingIndicator(modifier = Modifier.size(28.dp))
                    } else {
                        val text = if (isSelectionChanged) "Reprocess PDFs" else "Merge PDFs"
                        Text(text, fontWeight = FontWeight.Bold)
                    }
                }
            } else {
                // Success State Buttons
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // View Button
                    Button(
                        onClick = {
                            val intent = Intent(context, ViewPdfActivity::class.java).apply {
                                putExtra(Intent.EXTRA_STREAM, mergedFileUri)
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

                    // Share Button
                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(Intent.EXTRA_STREAM, mergedFileUri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share PDF"))
                        },
                        modifier = Modifier.size(56.dp).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(imageVector = Icons.Rounded.Share, contentDescription = "Share", modifier = Modifier.size(24.dp))
                    }

                    // Quick Share Button
                    QuickShareButton(
                        fileUri = mergedFileUri,
                        mimeType = "application/pdf",
                        toolKey = "PDF_MERGE"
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
                    Text("The combined PDFs exceed the recommended processing limit for your device (${limit.maxPages} pages or ${limit.maxSizeMB}MB). Merging may be slow or cause the app to restart.")
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showLimitWarning = false
                            isMerging = true
                            operationTimerJob = scope.launch {
                                kotlinx.coroutines.delay(5000)
                                if (isMerging) {
                                    showLongOperationModal = true
                                }
                            }
                            scope.launch(Dispatchers.IO) {
                                val uri = mergePdfs(context, selectedPdfs, customBaseName = pdfTitle.ifEmpty { "Untitled File" }) { progress, step, total ->
                                    mergeProgress = progress
                                    currentStep = step
                                    totalSteps = total
                                }
                                withContext(Dispatchers.Main) {
                                    isMerging = false
                                    showLongOperationModal = false
                                    operationTimerJob?.cancel()
                                    if (uri != null) {
                                        if (FileUtils.deleteIfZeroSize(context, uri)) {
                                            Toast.makeText(context, "Processing failed: Output file is empty", Toast.LENGTH_SHORT).show()
                                            mergedFileUri = null
                                            return@withContext
                                        }
                                        mergedFileUri = uri
                                        lastMergedPdfs = selectedPdfs.toList()
                                        val folderName = FileUtils.getSavingFolderName(context)
                                        Toast.makeText(context, "PDF saved successfully in $folderName", Toast.LENGTH_LONG).show()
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
                title = "Merging PDFs",
                message = "This operation is taking longer than expected. Please wait...",
                progress = mergeProgress,
                currentStep = currentStep,
                totalSteps = totalSteps,
                onCancel = {
                    isMerging = false
                    showLongOperationModal = false
                    operationTimerJob?.cancel()
                    // The actual merge coroutine will continue but its result will be ignored
                    // To truly cancel it, we'd need to pass a cancellation signal to mergePdfs
                    Toast.makeText(context, "Operation cancelled", Toast.LENGTH_SHORT).show()
                }
            )
        }

        if (showPasswordDialog && pdfToDecrypt != null) {
            PasswordDialog(
                onDismiss = {
                    showPasswordDialog = false
                    pdfToDecrypt = null
                },
                onConfirm = { password ->
                    showPasswordDialog = false
                    val (index, pdf) = pdfToDecrypt!!
                    isDecrypting = true
                    scope.launch {
                        val result = FileUtils.decryptPdfToCache(context, pdf.uri, password)
                        isDecrypting = false
                        if (result != null) {
                            val name = FileUtils.getFileName(context, pdf.uri)
                            val pageCount = FileUtils.getPdfPageCount(context, result)
                            val size = FileUtils.getFileSize(context, result)
                            val updatedPdf = PdfInfo(result, name, pageCount, size, isEncrypted = false)
                            
                            val newList = selectedPdfs.toMutableList()
                            newList[index] = updatedPdf
                            selectedPdfs = newList
                            pdfToDecrypt = null
                        } else {
                            Toast.makeText(context, "Incorrect password or decryption failed", Toast.LENGTH_SHORT).show()
                            showPasswordDialog = true
                        }
                    }
                }
            )
        }

        if (isDecrypting) {
            DecryptionProgressDialog(title = "Decrypting", message = "Decrypting PDF...")
        }
    }
}

private suspend fun mergePdfs(
    context: android.content.Context,
    pdfs: List<PdfInfo>,
    customBaseName: String? = null,
    onProgress: (Float, Int, Int) -> Unit
): Uri? {
    return withContext(Dispatchers.IO) {
        var document: ITextDocument? = null
        var outputStream: java.io.OutputStream? = null
        val readersToClose = mutableListOf<ITextPdfReader>()
        
        try {
            val now = Date()
            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(now)
            val resolvedBaseName = customBaseName?.trim()?.takeIf { it.isNotEmpty() }?.let { base ->
                val cleanBase = if (base.lowercase().endsWith(".pdf")) base.substring(0, base.length - 4) else base
                FileUtils.resolveOutputFileName(context, cleanBase, "pdf", "PDF")
            }
            val fileName = if (resolvedBaseName != null) "$resolvedBaseName.pdf" else "Merged_$timeStamp.pdf"

            val uri = FileUtils.getTargetUri(context, fileName, "application/pdf", "PDF")
            if (uri != null) {
                outputStream = context.contentResolver.openOutputStream(uri)
                if (outputStream == null) return@withContext null
                
                document = ITextDocument()
                val copy = ITextPdfCopy(document, outputStream)
                document.open()
                
                pdfs.forEachIndexed { index, pdfInfo ->
                    val currentProgress = (index + 1).toFloat() / pdfs.size
                    withContext(Dispatchers.Main) {
                        onProgress(currentProgress, index + 1, pdfs.size)
                    }
                    
                    try {
                        val inputStream = FileUtils.openInputStream(context, pdfInfo.uri)
                        if (inputStream != null) {
                            val reader = try {
                                ITextPdfReader(inputStream)
                            } catch (e: BadPasswordException) {
                                inputStream.close()
                                throw IOException("PDF '${pdfInfo.name}' is password protected and cannot be merged without unlocking.")
                            } catch (e: Exception) {
                                inputStream.close()
                                throw IOException("Failed to read PDF '${pdfInfo.name}': ${e.message}")
                            }
                            readersToClose.add(reader)
                            
                            for (i in 1..reader.numberOfPages) {
                                copy.addPage(copy.getImportedPage(reader, i))
                            }
                            copy.freeReader(reader)
                        }
                    } catch (e: IOException) {
                        throw e
                    } catch (e: Exception) {
                        throw IOException("Error processing '${pdfInfo.name}': ${e.message}")
                    }
                }
                
                document.close()
                // Safely close all readers after document is closed
                readersToClose.forEach { try { it.close() } catch (e: Exception) {} }
                uri
            } else null
        } catch (e: Exception) {
            e.printStackTrace()
            // Ensure readers are closed even on failure
            readersToClose.forEach { try { it.close() } catch (e: Exception) {} }
            withContext(Dispatchers.Main) {
                val errorMsg = e.message ?: "Unknown error during merge"
                Toast.makeText(context, errorMsg, Toast.LENGTH_LONG).show()
            }
            null
        } finally {
            try {
                if (document?.isOpen == true) {
                    document.close()
                } else {
                    outputStream?.close()
                }
            } catch (e: Exception) {}
        }
    }
}
