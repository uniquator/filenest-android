@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.content.Context

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import com.shockwave.pdfium.PdfiumCore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.itextpdf.text.Document
import com.itextpdf.text.pdf.PdfCopy
import com.itextpdf.text.pdf.PdfReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PdfSplitActivity : ComponentActivity() {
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
                PdfSplitScreen(
                    onBack = { finish() },
                    initialUri = initialUri
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfSplitScreen(onBack: () -> Unit, initialUri: Uri? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedPdf by remember { mutableStateOf<PdfInfo?>(null) }
    var isSplitting by remember { mutableStateOf(false) }
    var splittingProgress by remember { mutableFloatStateOf(0f) }
    var currentStep by remember { mutableIntStateOf(0) }
    var totalSteps by remember { mutableIntStateOf(0) }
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

    
    var splitSuccess by remember { mutableStateOf(false) }
    var splitUris by remember { mutableStateOf<List<Uri>>(emptySet<Uri>().toList()) }
    var showLowStorageAlert by remember { mutableStateOf(false) }
    var showLimitWarning by remember { mutableStateOf(false) }

    // Formula and Selection State
    var formula by remember { mutableStateOf("") }
    var selectedPages by remember { mutableStateOf<Set<Int>>(emptySet()) }
    var editGraphically by remember { mutableStateOf(false) }
    var lastSplitPages by remember { mutableStateOf<Set<Int>?>(null) }

    val isSelectionChanged = lastSplitPages != null && selectedPages != lastSplitPages

    val pagesToProcess = remember(selectedPages, selectedPdf) {
        selectedPdf?.let { pdf ->
            selectedPages.toList().sorted()
        } ?: emptyList()
    }

    val nativeSelectorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
        onResult = { uri ->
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
                splitSuccess = false
                formula = ""
                selectedPages = emptySet()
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
                        toolName = "PDF Split"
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
                    if (splitSuccess && !isSelectionChanged) {
                        IconButton(onClick = {
                            FileUtils.uploadToGoogleDrive(context, null, splitUris)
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
                            imageVector = Icons.AutoMirrored.Rounded.CallSplit,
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
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PictureAsPdf,
                            contentDescription = null,
                            tint = Color.Red,
                            modifier = Modifier.size(40.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = selectedPdf!!.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                            Row {
                                Text(
                                    text = "${selectedPdf!!.pageCount} Pages",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = FileUtils.formatFileSize(selectedPdf!!.size),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.Gray
                                )
                            }
                        }
                    }
                }

                // Modes Toggle Link
                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (editGraphically && selectedPdf != null) {
                        TextButton(onClick = {
                            if (selectedPages.size == selectedPdf!!.pageCount) {
                                selectedPages = emptySet()
                            } else {
                                selectedPages = (1..selectedPdf!!.pageCount).toSet()
                            }
                            formula = generateFormula(selectedPages)
                        }) {
                            Text(
                                if (selectedPages.size == selectedPdf!!.pageCount) "Deselect All" else "Select All",
                                fontWeight = FontWeight.Bold
                            )
                        }
                    } else {
                        Spacer(modifier = Modifier.width(1.dp))
                    }

                    TextButton(onClick = { editGraphically = !editGraphically }) {
                        Text(
                            if (editGraphically) "Edit with Formula" else "Edit Graphically",
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                if (!editGraphically) {
                    // Formula Input
                    OutlinedTextField(
                        value = formula,
                        onValueChange = {
                            formula = it
                            selectedPdf?.let { pdf ->
                                selectedPages = parseFormula(it, pdf.pageCount)
                            }
                        },
                        label = { Text("Formula (e.g. 1-5, 8, 10-12)") },
                        modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                        shape = RoundedCornerShape(12.dp),
                        singleLine = true
                    )
                    Spacer(modifier = Modifier.weight(1f))
                } else {
                    // Page Selection Grid
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Checked will be kept",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(bottom = 8.dp)
                        )
                        LazyVerticalGrid(
                            columns = GridCells.Fixed(3),
                            modifier = Modifier.fillMaxWidth(),
                            contentPadding = PaddingValues(bottom = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(selectedPdf?.pageCount ?: 0, key = { it }) { index ->
                                val pageNum = index + 1
                                val isSelected = selectedPages.contains(pageNum)
                                PageThumbnail(
                                    context = context,
                                    uri = selectedPdf!!.uri,
                                    pageIndex = index,
                                    isSelected = isSelected,
                                    onToggle = {
                                        val newSelected = if (isSelected) {
                                            selectedPages - pageNum
                                        } else {
                                            selectedPages + pageNum
                                        }
                                        selectedPages = newSelected
                                        formula = generateFormula(newSelected)
                                    }
                                )
                            }
                        }
                    }
                }
            }

            if (!splitSuccess || isSelectionChanged) {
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
                    Text("Change PDF")
                }

                Spacer(modifier = Modifier.height(16.dp))

                Button(
                    onClick = {
                        selectedPdf?.let { pdf ->
                            if (StorageUtils.isStorageLow()) {
                                showLowStorageAlert = true
                                return@let
                            }
                            
                            val pages = pagesToProcess.map { it - 1 }
                            if (pages.isEmpty()) {
                                Toast.makeText(context, "No pages selected to split", Toast.LENGTH_SHORT).show()
                                return@let
                            }

                            val limit = StorageUtils.getPdfLimit(context)
                            val exceedsLimit = pdf.pageCount > limit.maxPages || pdf.size > limit.maxSizeMB * 1024L * 1024L

                            val performSplit = {
                                isSplitting = true
                                operationTimerJob = scope.launch {
                                    kotlinx.coroutines.delay(5000)
                                    if (isSplitting) {
                                        showLongOperationModal = true
                                    }
                                }
                                scope.launch(Dispatchers.IO) {
                                    val uris = splitPdf(context, pdf, pages, customBaseName = pdfTitle.ifEmpty { "Untitled File" }) { progress, step, total ->
                                        splittingProgress = progress
                                        currentStep = step
                                        totalSteps = total
                                    }
                                    withContext(Dispatchers.Main) {
                                        isSplitting = false
                                        showLongOperationModal = false
                                        operationTimerJob?.cancel()
                                        if (uris.isNotEmpty()) {
                                            val validUris = uris.filter { !FileUtils.deleteIfZeroSize(context, it) }
                                            if (validUris.isEmpty()) {
                                                Toast.makeText(context, "Processing failed: Output files are empty", Toast.LENGTH_SHORT).show()
                                                return@withContext
                                            }
                                            splitUris = validUris
                                            splitSuccess = true
                                            lastSplitPages = selectedPages
                                            val folderName = FileUtils.getSavingFolderName(context)
                                            Toast.makeText(context, "PDF saved successfully in $folderName", Toast.LENGTH_LONG).show()
                                        } else {
                                            Toast.makeText(context, "Processing failed", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }

                            if (exceedsLimit) {
                                showLimitWarning = true
                            } else {
                                performSplit()
                            }
                        }
                    },
                    enabled = selectedPdf != null && !isSplitting,
                    modifier = Modifier.align(Alignment.CenterHorizontally).height(60.dp).padding(bottom = 12.dp),
                    shape = RoundedCornerShape(30.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp)
                ) {
                    if (isSplitting) {
                        ContainedLoadingIndicator(modifier = Modifier.size(28.dp))
                    } else {
                        val count = pagesToProcess.size
                        val text = if (isSelectionChanged) "Reprocess PDF" else if (count > 0) "Trim PDF to $count Pages" else "Trim PDF"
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
                    // View PDF Button
                    Button(
                        onClick = {
                            if (splitUris.isNotEmpty()) {
                                val intent = Intent(context, ViewPdfActivity::class.java).apply {
                                    putExtra(Intent.EXTRA_STREAM, splitUris[0])
                                }
                                context.startActivity(intent)
                            }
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
                                Text("View PDF")
                    }

                    // Share Button
                    Button(
                        onClick = {
                            val intent = Intent(if (splitUris.size > 1) Intent.ACTION_SEND_MULTIPLE else Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                if (splitUris.size > 1) {
                                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(splitUris))
                                } else {
                                    putExtra(Intent.EXTRA_STREAM, splitUris[0])
                                }
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share PDF(s)"))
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
                        fileUri = splitUris.firstOrNull(),
                        fileUris = splitUris,
                        mimeType = "application/pdf",
                        toolKey = "PDF_SPLIT"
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
                                val pages = pagesToProcess.map { it - 1 }
                                isSplitting = true
                                operationTimerJob = scope.launch {
                                    kotlinx.coroutines.delay(5000)
                                    if (isSplitting) {
                                        showLongOperationModal = true
                                    }
                                }
                                scope.launch(Dispatchers.IO) {
                                    val uris = splitPdf(context, pdf, pages, customBaseName = pdfTitle.ifEmpty { "Untitled File" }) { progress, step, total ->
                                        splittingProgress = progress
                                        currentStep = step
                                        totalSteps = total
                                    }
                                    withContext(Dispatchers.Main) {
                                        isSplitting = false
                                        showLongOperationModal = false
                                        operationTimerJob?.cancel()
                                        if (uris.isNotEmpty()) {
                                            val validUris = uris.filter { !FileUtils.deleteIfZeroSize(context, it) }
                                            if (validUris.isEmpty()) {
                                                Toast.makeText(context, "Processing failed: Output files are empty", Toast.LENGTH_SHORT).show()
                                                return@withContext
                                            }
                                            splitUris = validUris
                                            splitSuccess = true
                                            lastSplitPages = selectedPages
                                            val folderName = FileUtils.getSavingFolderName(context)
                                            Toast.makeText(context, "PDF saved successfully in $folderName", Toast.LENGTH_LONG).show()
                                        } else {
                                            Toast.makeText(context, "Processing failed", Toast.LENGTH_SHORT).show()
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
                title = "Processing PDF",
                message = "Splitting and trimming the PDF can take some time. Please wait...",
                progress = splittingProgress,
                currentStep = currentStep,
                totalSteps = totalSteps,
                onCancel = {
                    isSplitting = false
                    showLongOperationModal = false
                    operationTimerJob?.cancel()
                    Toast.makeText(context, "Operation cancelled", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}


private suspend fun splitPdf(
    context: android.content.Context,
    pdf: PdfInfo,
    pagesToKeep: List<Int>,
    customBaseName: String? = null,
    onProgress: (Float, Int, Int) -> Unit
): List<Uri> {
    return withContext(Dispatchers.IO) {
        val uris = mutableListOf<Uri>()
        var reader: PdfReader? = null
        try {
            val inputStream = FileUtils.openInputStream(context, pdf.uri) ?: return@withContext emptyList<Uri>()
            reader = PdfReader(inputStream)
            
            val now = Date()
            val timeStamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(now)
            val resolvedBaseName = customBaseName?.trim()?.takeIf { it.isNotEmpty() }?.let { base ->
                val cleanBase = if (base.lowercase().endsWith(".pdf")) base.substring(0, base.length - 4) else base
                FileUtils.resolveOutputFileName(context, cleanBase, "pdf", "PDF")
            }
            val outputFileName = if (resolvedBaseName != null) "$resolvedBaseName.pdf" else "Trim_filenest_${timeStamp}.pdf"
            val outputUri = FileUtils.getTargetUri(context, outputFileName, "application/pdf", "PDF")

            if (outputUri != null) {
                context.contentResolver.openOutputStream(outputUri)?.use { os ->
                    val document = Document()
                    val copy = PdfCopy(document, os)
                    document.open()
                    for ((index, pageIndex) in pagesToKeep.withIndex()) {
                        val currentProgress = (index + 1).toFloat() / pagesToKeep.size
                        withContext(Dispatchers.Main) {
                            onProgress(currentProgress, index + 1, pagesToKeep.size)
                        }
                        val pageNum = pageIndex + 1
                        if (pageNum <= reader.numberOfPages) {
                            val page = copy.getImportedPage(reader, pageNum)
                            copy.addPage(page)
                        }
                    }
                    document.close()
                }
                uris.add(outputUri)
            }
            reader.close()
        } catch (e: Exception) {
            e.printStackTrace()
        } finally {
            try { reader?.close() } catch (e: Exception) {}
        }
        uris
    }
}

@Composable
fun PageThumbnail(
    context: android.content.Context,
    uri: Uri,
    pageIndex: Int,
    isSelected: Boolean,
    onToggle: () -> Unit
) {
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    
    LaunchedEffect(uri, pageIndex) {
        if (bitmap == null) {
            bitmap = getPageThumbnail(context, uri, pageIndex)
        }
    }

    DisposableEffect(uri, pageIndex) {
        onDispose {
            bitmap?.recycle()
            bitmap = null
        }
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(0.75f)
            .clickable { onToggle() },
        shape = RoundedCornerShape(8.dp),
        border = if (isSelected) BorderStroke(2.dp, MaterialTheme.colorScheme.primary) else null,
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap!!.asImageBitmap(),
                    contentDescription = "Page ${pageIndex + 1}",
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
            } else {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    ContainedLoadingIndicator(modifier = Modifier.size(24.dp))
                }
            }
            
            Surface(
                color = Color.Black.copy(alpha = 0.6f),
                shape = RoundedCornerShape(bottomEnd = 8.dp),
                modifier = Modifier.align(Alignment.TopStart)
            ) {
                Text(
                    text = "${pageIndex + 1}",
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    style = MaterialTheme.typography.labelSmall
                )
            }
            
            if (isSelected) {
                Icon(
                    imageVector = Icons.Default.CheckCircle,
                    contentDescription = "Selected",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .background(Color.White, CircleShape)
                        .size(20.dp)
                )
            }
        }
    }
}

private fun parseFormula(formula: String, maxPages: Int): Set<Int> {
    val pages = mutableSetOf<Int>()
    if (formula.isBlank()) return emptySet()
    val parts = formula.split(",").map { it.trim() }
    for (part in parts) {
        try {
            if (part.contains("-")) {
                val range = part.split("-")
                if (range.size == 2) {
                    val start = range[0].toIntOrNull() ?: continue
                    val end = range[1].toIntOrNull() ?: continue
                    val rStart = minOf(start, end)
                    val rEnd = maxOf(start, end)
                    for (i in rStart..rEnd) {
                        if (i in 1..maxPages) pages.add(i)
                    }
                }
            } else {
                val page = part.toIntOrNull() ?: continue
                if (page in 1..maxPages) {
                    pages.add(page)
                }
            }
        } catch (e: Exception) {}
    }
    return pages
}

private fun generateFormula(selectedPages: Set<Int>): String {
    if (selectedPages.isEmpty()) return ""
    val sorted = selectedPages.toList().sorted()
    val result = mutableListOf<String>()
    var i = 0
    while (i < sorted.size) {
        val start = sorted[i]
        var end = start
        while (i + 1 < sorted.size && sorted[i + 1] == end + 1) {
            end = sorted[i + 1]
            i++
        }
        if (start == end) {
            result.add(start.toString())
        } else {
            result.add("$start-$end")
        }
        i++
    }
    return result.joinToString(",")
}

private suspend fun getPageThumbnail(context: android.content.Context, uri: Uri, pageIndex: Int): Bitmap? {
    return withContext(Dispatchers.IO) {
        val pdfiumCore = PdfiumCore(context)
        try {
            FileUtils.openFileDescriptor(context, uri, "r")?.use { pfd ->
                val pdfDocument = try {
                    pdfiumCore.newDocument(pfd)
                } catch (e: Exception) {
                    try {
                        pdfiumCore.newDocument(pfd, "")
                    } catch (e2: Exception) {
                        null
                    }
                } ?: return@withContext null

                try {
                    if (pageIndex < pdfiumCore.getPageCount(pdfDocument)) {
                        pdfiumCore.openPage(pdfDocument, pageIndex)
                        val pageSize = pdfiumCore.getPageSize(pdfDocument, pageIndex)

                        val width = 300
                        val height = if (pageSize.width > 0) (width * pageSize.height / pageSize.width) else 400
                        val bitmap = Bitmap.createBitmap(width, maxOf(1, height), Bitmap.Config.RGB_565)

                        pdfiumCore.renderPageBitmap(pdfDocument, bitmap, pageIndex, 0, 0, width, height, true)

                        bitmap
                    } else {
                        null
                    }
                } finally {
                    pdfiumCore.closeDocument(pdfDocument)
                }
            }
        } catch (e: Exception) {
            null
        }
    }
}

