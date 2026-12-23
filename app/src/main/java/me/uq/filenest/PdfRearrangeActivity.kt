package me.uq.filenest

import android.content.Context

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import com.itextpdf.text.Document
import com.itextpdf.text.pdf.PdfCopy
import com.itextpdf.text.pdf.PdfReader
import com.itextpdf.text.pdf.PdfName
import com.itextpdf.text.pdf.PdfNumber
import com.shockwave.pdfium.PdfiumCore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

data class PdfPageItem(
    val id: String = UUID.randomUUID().toString(),
    val originalIndex: Int,
    val rotation: Int = 0
)

class PdfRearrangeActivity : ComponentActivity() {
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
                PdfRearrangeScreen(
                    onBack = { finish() },
                    initialUri = initialUri
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfRearrangeScreen(onBack: () -> Unit, initialUri: Uri? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedPdf by remember { mutableStateOf<PdfInfo?>(null) }
    var pages by remember { mutableStateOf<List<PdfPageItem>>(emptyList()) }
    var isProcessing by remember { mutableStateOf(false) }
    var showLongOperationModal by remember { mutableStateOf(false) }
    var operationTimerJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    
    var showPasswordDialog by remember { mutableStateOf(false) }
    var isDecrypting by remember { mutableStateOf(false) }
    var decryptedUri by remember { mutableStateOf<Uri?>(null) }
    var currentUri by remember { mutableStateOf(initialUri) }
    var isLoadingPages by remember { mutableStateOf(false) }

    LaunchedEffect(initialUri) {
        if (initialUri != null) {
            withContext(Dispatchers.IO) {
                val cachedUri = FileUtils.copyUriToCache(context, initialUri)
                val encrypted = FileUtils.isPdfEncrypted(context, cachedUri)
                val name = FileUtils.getFileName(context, cachedUri)
                val pageCount = if (encrypted) 0 else FileUtils.getPdfPageCount(context, cachedUri)
                val size = FileUtils.getFileSize(context, cachedUri)
                val pageItems = if (!encrypted && pageCount > 0) {
                    (0 until pageCount).map { PdfPageItem(originalIndex = it) }
                } else emptyList()
                
                withContext(Dispatchers.Main) {
                    currentUri = cachedUri
                    selectedPdf = PdfInfo(cachedUri, name, pageCount, size, isEncrypted = encrypted)
                    if (encrypted) {
                        showPasswordDialog = true
                    } else if (pageCount > 0) {
                        pages = pageItems
                    } else {
                        selectedPdf = null
                        Toast.makeText(context, "Failed to load PDF pages", Toast.LENGTH_SHORT).show()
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
                            
                            isLoadingPages = true
                            if (pageCount > 0) {
                                pages = (0 until pageCount).map { PdfPageItem(originalIndex = it) }
                            } else {
                                selectedPdf = null
                                Toast.makeText(context, "Failed to load PDF pages", Toast.LENGTH_SHORT).show()
                            }
                            isLoadingPages = false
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
    
    var rearrangedFileUri by remember { mutableStateOf<Uri?>(null) }
    var lastProcessedItems by remember { mutableStateOf<List<PdfPageItem>?>(null) }
    var magnifyingPageIndex by remember { mutableStateOf<Int?>(null) }
    var magnifyingPageRotation by remember { mutableStateOf(0) }
    var magnifyingBitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var isMagnifyingLoading by remember { mutableStateOf(false) }
    var showLowStorageAlert by remember { mutableStateOf(false) }
    var showLimitWarning by remember { mutableStateOf(false) }

    var customOutputName by remember { mutableStateOf<String?>(null) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var isRenamingBefore by remember { mutableStateOf(true) }

    val isOrderChanged = remember(pages, lastProcessedItems) {
        lastProcessedItems != null && pages != lastProcessedItems
    }

    // Drag and drop state
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    val gridState = rememberLazyGridState()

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
                    rearrangedFileUri = null
                    lastProcessedItems = null
                    pages = emptyList()

                    if (encrypted) {
                        showPasswordDialog = true
                    } else {
                        isLoadingPages = true
                        if (pageCount > 0) {
                            pages = (0 until pageCount).map { PdfPageItem(originalIndex = it) }
                        } else {
                            selectedPdf = null
                            Toast.makeText(context, "Failed to load PDF pages", Toast.LENGTH_SHORT).show()
                        }
                        isLoadingPages = false
                    }
                }
            }
        }
    )

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Rearrange PDF", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            painter = painterResource(id = R.drawable.back),
                            contentDescription = "Back",
                            modifier = Modifier.size(30.dp)
                        )
                    }
                },
                actions = {
                    IconButton(onClick = {
                        isRenamingBefore = rearrangedFileUri == null || isOrderChanged
                        showRenameDialog = true
                    }) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Rename",
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    if (selectedPdf != null) {
                        IconButton(onClick = {
                            pages = emptyList()
                            selectedPdf = null
                            rearrangedFileUri = null
                            lastProcessedItems = null
                            currentUri = null
                            decryptedUri?.path?.let { File(it).delete() }
                            decryptedUri = null
                        }) {
                            Icon(
                                painter = painterResource(id = R.drawable.delete),
                                contentDescription = "Clear All",
                                modifier = Modifier.size(24.dp),
                                tint = Color.Red
                            )
                        }
                    }
                    if (rearrangedFileUri != null && !isOrderChanged) {
                        IconButton(onClick = {
                            FileUtils.uploadToGoogleDrive(context, rearrangedFileUri)
                        }) {
                            Icon(
                                painter = painterResource(id = R.drawable.upload),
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
                            painter = painterResource(id = R.drawable.rearrange),
                            contentDescription = null,
                            modifier = Modifier.size(120.dp),
                            alpha = 0.5f
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text("No PDF selected", color = Color.Gray)
                    }
                }
            } else if (isLoadingPages) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator()
                        Spacer(modifier = Modifier.height(16.dp))
                        Text("Loading pages...", color = Color.Gray)
                    }
                }
            } else {
                Text(
                    text = "Long press and drag to reorder pages",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    modifier = Modifier.padding(top = 16.dp, bottom = 8.dp)
                )

                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (isSystemInDarkTheme()) Color(0xFF1E1E1E) else Color(0xFFF5F5F5)
                    )
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painter = painterResource(id = R.drawable.pdf),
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
                
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = gridState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(pages, key = { _, item -> item.id }) { index, pageItem ->
                        val isDragging = draggingIndex == index
                        Box(
                            modifier = Modifier
                                .animateItem()
                                .aspectRatio(0.7f)
                                .zIndex(if (isDragging) 1f else 0f)
                                .graphicsLayer {
                                    if (isDragging) {
                                        translationX = dragOffset.x
                                        translationY = dragOffset.y
                                        scaleX = 1.15f
                                        scaleY = 1.15f
                                        shadowElevation = 8.dp.toPx()
                                    }
                                    rotationZ = pageItem.rotation.toFloat()
                                }
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isSystemInDarkTheme()) Color(0xFF1E1E1E) else Color(0xFFF5F5F5))
                                .clickable { 
                                    magnifyingPageIndex = pageItem.originalIndex
                                    magnifyingPageRotation = pageItem.rotation
                                }
                                .pointerInput(pageItem.id) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { 
                                            draggingIndex = pages.indexOfFirst { it.id == pageItem.id } 
                                        },
                                        onDragEnd = {
                                            draggingIndex = null
                                            dragOffset = Offset.Zero
                                        },
                                        onDragCancel = {
                                            draggingIndex = null
                                            dragOffset = Offset.Zero
                                        },
                                        onDrag = { change, dragAmount ->
                                            change.consume()
                                            dragOffset += dragAmount
                                            
                                            val currentIndex = pages.indexOfFirst { it.id == pageItem.id }
                                            if (currentIndex == -1) return@detectDragGesturesAfterLongPress

                                            val itemWidth = size.width.toFloat()
                                            val itemHeight = size.height.toFloat()
                                            val spacing = 8.dp.toPx()
                                            
                                            val colOffset = (dragOffset.x / (itemWidth + spacing)).roundToInt()
                                            val rowOffset = (dragOffset.y / (itemHeight + spacing)).roundToInt()
                                            
                                            if (colOffset != 0 || rowOffset != 0) {
                                                val targetIndex = (currentIndex + colOffset + (rowOffset * 3))
                                                    .coerceIn(0, pages.size - 1)
                                                
                                                if (targetIndex != currentIndex) {
                                                    val newList = pages.toMutableList()
                                                    val item = newList.removeAt(currentIndex)
                                                    newList.add(targetIndex, item)
                                                    pages = newList
                                                    draggingIndex = targetIndex
                                                    
                                                    // Adjust dragOffset so the item stays under the finger after the list reorders
                                                    val actualColMove = (targetIndex % 3) - (currentIndex % 3)
                                                    val actualRowMove = (targetIndex / 3) - (currentIndex / 3)
                                                    dragOffset = Offset(
                                                        dragOffset.x - actualColMove * (itemWidth + spacing),
                                                        dragOffset.y - actualRowMove * (itemHeight + spacing)
                                                    )
                                                }
                                            }
                                        }
                                    )
                                }
                        ) {
                            PageThumbnail(
                                context = context,
                                uri = selectedPdf!!.uri,
                                pageIndex = pageItem.originalIndex,
                                rotation = pageItem.rotation
                            )
                            
                            // Original Page Number
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .padding(bottom = 4.dp)
                                    .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = (pageItem.originalIndex + 1).toString(),
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Remove Button
                            IconButton(
                                onClick = {
                                    pages = pages.filter { it.id != pageItem.id }
                                    rearrangedFileUri = null
                                },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(2.dp)
                                    .size(28.dp)
                                    .background(Color.Red.copy(alpha = 0.8f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Delete,
                                    contentDescription = "Remove",
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                            }

                            // Rotate Button
                            IconButton(
                                onClick = {
                                    pages = pages.map { 
                                        if (it.id == pageItem.id) it.copy(rotation = (it.rotation + 90) % 360) else it 
                                    }
                                    rearrangedFileUri = null
                                },
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(2.dp)
                                    .size(28.dp)
                                    .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.8f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.RotateRight,
                                    contentDescription = "Rotate",
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            if (rearrangedFileUri == null || isOrderChanged) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { nativeSelectorLauncher.launch(arrayOf("application/pdf")) },
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Icon(painter = painterResource(id = R.drawable.pdf), contentDescription = null, modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (!customOutputName.isNullOrEmpty()) "Select PDF ($customOutputName.pdf)" else if (selectedPdf == null) "Select PDF" else "Change PDF")
                    }

                    FilledTonalIconButton(
                        onClick = {
                            isRenamingBefore = true
                            showRenameDialog = true
                        },
                        modifier = Modifier.size(56.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Rename Output File"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = {
                        selectedPdf?.let { pdf ->
                            if (StorageUtils.isStorageLow()) {
                                showLowStorageAlert = true
                                return@let
                            }

                            val performRearrange = {
                                isProcessing = true
                                operationTimerJob = scope.launch {
                                    kotlinx.coroutines.delay(5000)
                                    if (isProcessing) {
                                        showLongOperationModal = true
                                    }
                                }
                                scope.launch(Dispatchers.IO) {
                                    val uri = rearrangePdf(context, pdf, pages, customOutputName)
                                    withContext(Dispatchers.Main) {
                                        isProcessing = false
                                        showLongOperationModal = false
                                        operationTimerJob?.cancel()
                                        if (uri != null) {
                                            rearrangedFileUri = uri
                                            lastProcessedItems = pages.toList()
                                            val folderName = FileUtils.getSavingFolderName(context)
                                            Toast.makeText(context, "PDF saved successfully in $folderName", Toast.LENGTH_LONG).show()
                                        } else {
                                            Toast.makeText(context, "Rearranging failed", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }

                            val limit = StorageUtils.getPdfLimit(context)
                            val exceedsLimit = pdf.pageCount > limit.maxPages || pdf.size > limit.maxSizeMB * 1024L * 1024L

                            if (exceedsLimit) {
                                showLimitWarning = true
                            } else {
                                performRearrange()
                            }
                        }
                    },
                    enabled = selectedPdf != null && !isProcessing && !isLoadingPages && pages.isNotEmpty(),
                    modifier = Modifier.align(Alignment.CenterHorizontally).height(60.dp).padding(bottom = 12.dp),
                    shape = RoundedCornerShape(30.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp)
                ) {
                    if (isProcessing) {
                        CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(24.dp))
                    } else {
                        val text = if (lastProcessedItems != null) "Reprocess PDF" else "Save Rearranged PDF"
                        Text(text, fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            painter = painterResource(id = if (lastProcessedItems != null) R.drawable.update else R.drawable.sign_right_white),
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
                    // View Button
                    Button(
                        onClick = {
                            val intent = Intent(context, ViewPdfActivity::class.java).apply {
                                putExtra(Intent.EXTRA_STREAM, rearrangedFileUri)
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
                        Icon(painter = painterResource(id = R.drawable.pdf), contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("View")
                    }

                    // Share Button
                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(Intent.EXTRA_STREAM, rearrangedFileUri)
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
                        Icon(painter = painterResource(id = R.drawable.share), contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Share")
                    }

                    // Quick Share Button
                    QuickShareButton(
                        fileUri = rearrangedFileUri,
                        mimeType = "application/pdf",
                        toolKey = "PDF_REARRANGE"
                    )

                    FilledTonalIconButton(
                        onClick = {
                            isRenamingBefore = false
                            showRenameDialog = true
                        },
                        modifier = Modifier.size(56.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "Rename File"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = onBack,
                    modifier = Modifier.align(Alignment.CenterHorizontally).height(60.dp).padding(bottom = 12.dp),
                    shape = RoundedCornerShape(30.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp)
                ) {
                    Icon(painter = painterResource(id = R.drawable.done), contentDescription = null, modifier = Modifier.size(24.dp))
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
                                    kotlinx.coroutines.delay(5000)
                                    if (isProcessing) {
                                        showLongOperationModal = true
                                    }
                                }
                                scope.launch(Dispatchers.IO) {
                                    val uri = rearrangePdf(context, pdf, pages, customOutputName)
                                    withContext(Dispatchers.Main) {
                                        isProcessing = false
                                        showLongOperationModal = false
                                        operationTimerJob?.cancel()
                                        if (uri != null) {
                                            rearrangedFileUri = uri
                                            lastProcessedItems = pages.toList()
                                            val folderName = FileUtils.getSavingFolderName(context)
                                            Toast.makeText(context, "PDF saved successfully in $folderName", Toast.LENGTH_LONG).show()
                                        } else {
                                            Toast.makeText(context, "Rearranging failed", Toast.LENGTH_SHORT).show()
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

        if (showRenameDialog) {
            val initial = if (isRenamingBefore) (customOutputName ?: "") else (customOutputName ?: selectedPdf?.name?.substringBeforeLast(".") ?: "RearrangedPDF")
            RenameDialog(
                initialName = initial,
                title = if (isRenamingBefore) "Set Output File Name" else "Rename Output PDF",
                onDismiss = { showRenameDialog = false },
                onConfirm = { requestedName, setError ->
                    val sampleName = "$requestedName.pdf"
                    val exists = FileUtils.checkFileExists(context, sampleName, "PDF")
                    if (isRenamingBefore) {
                        if (exists) {
                            setError("A file with this name already exists. Please choose a different name.")
                        } else {
                            customOutputName = requestedName
                            Toast.makeText(context, "Output name set to $requestedName.pdf", Toast.LENGTH_SHORT).show()
                            showRenameDialog = false
                        }
                    } else {
                        if (exists) {
                            setError("A file with this name already exists. Please choose a different name.")
                        } else {
                            val fileUri = rearrangedFileUri
                            if (fileUri != null) {
                                val renamedUri = FileUtils.renameFile(context, fileUri, "$requestedName.pdf")
                                if (renamedUri != null) {
                                    rearrangedFileUri = renamedUri
                                    selectedPdf = selectedPdf?.copy(name = "$requestedName.pdf")
                                    customOutputName = requestedName
                                    Toast.makeText(context, "Renamed to $requestedName.pdf", Toast.LENGTH_SHORT).show()
                                    showRenameDialog = false
                                } else {
                                    setError("Failed to rename file.")
                                }
                            } else {
                                setError("No output file available to rename.")
                            }
                        }
                    }
                }
            )
        }
    }

    // Magnify Modal
    LaunchedEffect(magnifyingPageIndex) {
        if (magnifyingPageIndex != null && selectedPdf != null) {
            isMagnifyingLoading = true
            magnifyingBitmap = loadSinglePdfPage(context, selectedPdf!!.uri, magnifyingPageIndex!!)
            isMagnifyingLoading = false
        } else {
            magnifyingBitmap = null
        }
    }

    magnifyingPageIndex?.let { _ ->
        var scale by remember { mutableStateOf(1f) }
        var offset by remember { mutableStateOf(Offset.Zero) }

        Dialog(
            onDismissRequest = { magnifyingPageIndex = null },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.9f))
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            scale = (scale * zoom).coerceIn(1f, 5f)
                            if (scale > 1f) {
                                val maxOffsetX = (size.width * (scale - 1)) / 2
                                val maxOffsetY = (size.height * (scale - 1)) / 2
                                offset = Offset(
                                    (offset.x + pan.x).coerceIn(-maxOffsetX, maxOffsetX),
                                    (offset.y + pan.y).coerceIn(-maxOffsetY, maxOffsetY)
                                )
                            } else {
                                offset = Offset.Zero
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1f) {
                                    scale = 1f
                                    offset = Offset.Zero
                                } else {
                                    scale = 3f
                                }
                            }
                        )
                    }
            ) {
                if (isMagnifyingLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.align(Alignment.Center),
                        color = Color.White
                    )
                }

                magnifyingBitmap?.let { bitmap ->
                    Image(
                        bitmap = bitmap,
                        contentDescription = "Magnified Page",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                                rotationZ = magnifyingPageRotation.toFloat()
                            },
                        contentScale = ContentScale.Fit
                    )
                }

                IconButton(
                    onClick = { magnifyingPageIndex = null },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(16.dp)
                        .background(Color.White.copy(alpha = 0.2f), CircleShape)
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Close",
                        tint = Color.White
                    )
                }
            }
        }
    }
}

private suspend fun loadSinglePdfPage(context: android.content.Context, uri: Uri, pageIndex: Int): ImageBitmap? {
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

                if (pageIndex < pdfiumCore.getPageCount(pdfDocument)) {
                    pdfiumCore.openPage(pdfDocument, pageIndex)
                    val pageSize = pdfiumCore.getPageSize(pdfDocument, pageIndex)
                    
                    val targetWidth = 1080 // High res for magnification
                    val aspectRatio = pageSize.width.toFloat() / maxOf(1f, pageSize.height.toFloat())
                    val targetHeight = (targetWidth / maxOf(0.01f, aspectRatio)).toInt().coerceAtLeast(1)
                    
                    val bitmap = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bitmap)
                    canvas.drawColor(android.graphics.Color.WHITE)
                    
                    pdfiumCore.renderPageBitmap(pdfDocument, bitmap, pageIndex, 0, 0, targetWidth, targetHeight, true)
                    
                    pdfiumCore.closeDocument(pdfDocument)
                    return@withContext bitmap.asImageBitmap()
                }
                pdfiumCore.closeDocument(pdfDocument)
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        null
    }
}

@Composable
fun PageThumbnail(
    context: Context,
    uri: Uri,
    pageIndex: Int,
    rotation: Int
) {
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    
    LaunchedEffect(uri, pageIndex) {
        if (bitmap == null) {
            bitmap = getPageThumbnail(context, uri, pageIndex)
        }
    }

    DisposableEffect(uri, pageIndex) {
        onDispose {
            // We don't recycle here because multiple instances might share the same bitmap
            // but in this case they don't. However, recycling can be dangerous if not managed well.
            // For now, let's just null it out.
        }
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit
            )
        } else {
            CircularProgressIndicator(modifier = Modifier.size(24.dp))
        }
    }
}

private suspend fun getPageThumbnail(context: Context, uri: Uri, pageIndex: Int): Bitmap? {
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
                        
                        // Using RGB_565 to save memory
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

private suspend fun rearrangePdf(context: android.content.Context, pdf: PdfInfo, items: List<PdfPageItem>, customBaseName: String? = null): Uri? {
    return withContext(Dispatchers.IO) {
        var reader: PdfReader? = null
        try {
            val now = Date()
            val timeStamp = SimpleDateFormat("ddMMyyyyHHmmss", Locale.getDefault()).format(now)
            val randomSuffix = (10..99).random()

            val resolvedBaseName = customBaseName?.let { base ->
                FileUtils.resolveOutputFileName(context, base, "pdf", "PDF")
            }

            val fileName = if (resolvedBaseName != null) {
                "$resolvedBaseName.pdf"
            } else {
                "Rearranged_${pdf.name.substringBeforeLast(".")}_${timeStamp}_$randomSuffix.pdf"
            }

            val uri = FileUtils.getTargetUri(context, fileName, "application/pdf", "PDF")
            if (uri != null) {
                val inputStream = FileUtils.openInputStream(context, pdf.uri) ?: return@withContext null
                reader = PdfReader(inputStream)
                
                context.contentResolver.openOutputStream(uri)?.use { os ->
                    val document = Document()
                    val copy = PdfCopy(document, os)
                    document.open()
                    
                    items.forEach { item ->
                        val pageNum = item.originalIndex + 1
                        
                        if (item.rotation != 0) {
                            val dict = reader.getPageN(pageNum)
                            val currentRotation = if (dict.contains(PdfName.ROTATE)) dict.getAsNumber(PdfName.ROTATE).intValue() else 0
                            val newRotation = (currentRotation + item.rotation) % 360
                            dict.put(PdfName.ROTATE, PdfNumber(newRotation))
                        }
                        
                        val importedPage = copy.getImportedPage(reader, pageNum)
                        copy.addPage(importedPage)
                    }
                    
                    document.close()
                }
                reader.close()
                return@withContext uri
            }
            null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            try { reader?.close() } catch (e: Exception) {}
        }
    }
}

@Composable
fun RenameDialog(
    initialName: String,
    title: String,
    onDismiss: () -> Unit,
    onConfirm: (String, (String) -> Unit) -> Unit
) {
    var nameInput by remember { mutableStateOf(initialName) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = {
                        nameInput = it
                        errorMessage = null
                    },
                    label = { Text("File Name") },
                    singleLine = true,
                    isError = errorMessage != null,
                    modifier = Modifier.fillMaxWidth()
                )
                if (errorMessage != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = errorMessage!!,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmed = nameInput.trim()
                    if (trimmed.isEmpty()) {
                        errorMessage = "File name cannot be empty"
                    } else {
                        onConfirm(trimmed) { err ->
                            errorMessage = err
                        }
                    }
                }
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

