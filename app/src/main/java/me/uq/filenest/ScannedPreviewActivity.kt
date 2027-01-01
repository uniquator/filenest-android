@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Scanner
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

data class ScannedPageItem(
    val id: String = UUID.randomUUID().toString(),
    val uri: Uri
)

class ScannedPreviewActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val initialUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra("EXTRA_SCANNED_URIS", Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>("EXTRA_SCANNED_URIS")
        }

        enableEdgeToEdge()
        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            FilenestTheme(themeMode = themeMode) {
                ScannedPreviewScreen(
                    onBack = { finish() },
                    initialUris = initialUris ?: emptyList()
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScannedPreviewScreen(onBack: () -> Unit, initialUris: List<Uri>) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pages by remember { mutableStateOf<List<ScannedPageItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(false) }

    // Full screen image preview zoom state
    var selectedPreviewPage by remember { mutableStateOf<ScannedPageItem?>(null) }

    // Save as Images Dialog
    var showSaveImagesDialog by remember { mutableStateOf(false) }
    var saveBaseName by remember { mutableStateOf("") }

    // Offline Modal state for "Scan More"
    var showNoInternetModal by remember { mutableStateOf(false) }

    // Helper: Copy URIs to app-private cache directory
    suspend fun copyUrisToCache(uris: List<Uri>): List<ScannedPageItem> {
        return withContext(Dispatchers.IO) {
            val cacheItems = mutableListOf<ScannedPageItem>()
            val timeStamp = SimpleDateFormat("ddMMyy_HHmmss", Locale.getDefault()).format(Date())
            for ((index, uri) in uris.withIndex()) {
                val cacheFile = File(context.cacheDir, "scanned_${timeStamp}_${UUID.randomUUID().toString().take(6)}_${index}.jpg")
                try {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        cacheFile.outputStream().use { output ->
                            input.copyTo(output)
                        }
                    }
                    if (cacheFile.exists() && cacheFile.length() > 0) {
                        cacheItems.add(ScannedPageItem(uri = Uri.fromFile(cacheFile)))
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
            cacheItems
        }
    }

    LaunchedEffect(initialUris) {
        if (initialUris.isNotEmpty()) {
            isLoading = true
            val cachedPages = copyUrisToCache(initialUris)
            pages = cachedPages
            isLoading = false
        }
    }

    // ML Kit Scanner Launcher for "Scan More"
    val scannerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val scanningResult = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
            val newUris = scanningResult?.pages?.mapNotNull { it.imageUri } ?: emptyList()
            if (newUris.isNotEmpty()) {
                scope.launch {
                    isLoading = true
                    val cachedNewPages = copyUrisToCache(newUris)
                    pages = pages + cachedNewPages
                    isLoading = false
                    Toast.makeText(context, "${cachedNewPages.size} page(s) added", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun isNetworkAvailable(): Boolean {
        val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val network = connectivityManager.activeNetwork ?: return false
        val activeNetwork = connectivityManager.getNetworkCapabilities(network) ?: return false
        return activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) ||
                activeNetwork.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }

    fun launchScanMore() {
        if (!DocumentScannerManager.canProceedWithScanner(context)) {
            showNoInternetModal = true
            return
        }

        val gmsAvailability = GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(context)
        if (gmsAvailability != ConnectionResult.SUCCESS) {
            Toast.makeText(context, "Google Play services scanner is not available on this device.", Toast.LENGTH_LONG).show()
            return
        }

        val remainingLimit = (50 - pages.size).coerceIn(1, 50)
        val options = GmsDocumentScannerOptions.Builder()
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .setGalleryImportAllowed(true)
            .setPageLimit(remainingLimit)
            .setResultFormats(
                GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                GmsDocumentScannerOptions.RESULT_FORMAT_PDF
            )
            .build()

        val scanner = GmsDocumentScanning.getClient(options)
        val activity = context as? Activity
        if (activity != null) {
            scanner.getStartScanIntent(activity)
                .addOnSuccessListener { intentSender ->
                    DocumentScannerManager.logScannerOpened(context)
                    scannerLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
                }
                .addOnFailureListener { e ->
                    DocumentScannerManager.logScannerError(e)
                    Toast.makeText(context, "Failed to start scanner: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
                }
        }
    }

    // Drag and Drop state
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var dragOffset by remember { mutableStateOf(Offset.Zero) }
    val gridState = rememberLazyGridState()

    var pdfTitle by remember { mutableStateOf("Untitled File") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    InlineEditablePdfTitle(
                        title = pdfTitle,
                        onTitleChange = { pdfTitle = it },
                        toolName = "Document Scanner"
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                },
                actions = {
                    if (pages.isNotEmpty()) {
                        IconButton(onClick = { pages = emptyList() }) {
                            Icon(
                                imageVector = Icons.Default.Delete,
                                contentDescription = "Clear All",
                                tint = Color.Red,
                                modifier = Modifier.size(24.dp)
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
            if (isLoading) {
                Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        ContainedLoadingIndicator()
                        Spacer(modifier = Modifier.height(16.dp))
                        Text("Processing scanned pages...", color = Color.Gray)
                    }
                }
            } else if (pages.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = Color.Gray.copy(alpha = 0.5f),
                            modifier = Modifier.size(100.dp)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "No scanned pages remaining",
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Tap 'Scan More' below to scan documents",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.Gray
                        )
                    }
                }
            } else {
                Text(
                    text = "Tap thumbnail to view full image. Long press and drag to reorder.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)
                )

                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    state = gridState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 12.dp),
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
                                }
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                                .clickable {
                                    selectedPreviewPage = pageItem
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
                            // Thumbnail Preview
                            AsyncImage(
                                model = coil.request.ImageRequest.Builder(context)
                                    .data(pageItem.uri)
                                    .size(400, 400)
                                    .crossfade(true)
                                    .build(),
                                contentDescription = "Scanned Page ${index + 1}",
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )

                            // Page Number Badge
                            Box(
                                modifier = Modifier
                                    .align(Alignment.BottomStart)
                                    .padding(4.dp)
                                    .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = "${index + 1}",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }

                            // Remove Button (Small circular X)
                            IconButton(
                                onClick = {
                                    pages = pages.filter { it.id != pageItem.id }
                                },
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(24.dp)
                                    .background(Color.Red.copy(alpha = 0.85f), CircleShape)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Remove Page",
                                    tint = Color.White,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Bottom Action Buttons: Save as Images, Convert to PDF, Scan More
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Action 1: Save as Images
                Button(
                    onClick = {
                        if (pages.isNotEmpty()) {
                            val defaultName = "Scanned_Doc_" + SimpleDateFormat("ddMMyy_HHmmss", Locale.getDefault()).format(Date())
                            saveBaseName = defaultName
                            showSaveImagesDialog = true
                        }
                    },
                    enabled = pages.isNotEmpty(),
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(imageVector = Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Save Images", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Action 2: Convert to PDF
                Button(
                    onClick = {
                        if (pages.isNotEmpty()) {
                            val imageUris = ArrayList(pages.map { it.uri })
                            val intent = Intent(context, ImageToPdfActivity::class.java).apply {
                                putParcelableArrayListExtra("INITIAL_URIS", imageUris)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(intent)
                        }
                    },
                    enabled = pages.isNotEmpty(),
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(imageVector = Icons.Default.PictureAsPdf, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Convert to PDF", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Action 3: Scan More
                Button(
                    onClick = { launchScanMore() },
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(imageVector = Icons.Default.Scanner, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("Scan More", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // Full Screen Image Zoom Preview Dialog
        selectedPreviewPage?.let { item ->
            var scale by remember { mutableFloatStateOf(1f) }
            var offset by remember { mutableStateOf(Offset.Zero) }

            Dialog(
                onDismissRequest = { selectedPreviewPage = null },
                properties = DialogProperties(usePlatformDefaultWidth = false)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.92f))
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
                    AsyncImage(
                        model = item.uri,
                        contentDescription = "Full Scanned Image Preview",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp)
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offset.x
                                translationY = offset.y
                            },
                        contentScale = ContentScale.Fit
                    )

                    IconButton(
                        onClick = { selectedPreviewPage = null },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(16.dp)
                            .background(Color.White.copy(alpha = 0.25f), CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Close Preview",
                            tint = Color.White
                        )
                    }
                }
            }
        }

        // Save as Images Filename Dialog
        if (showSaveImagesDialog) {
            AlertDialog(
                onDismissRequest = { showSaveImagesDialog = false },
                title = { Text("Save Scanned Images", fontWeight = FontWeight.Bold) },
                text = {
                    Column {
                        Text("Enter a prefix name for saving ${pages.size} image file(s):", style = MaterialTheme.typography.bodyMedium)
                        Spacer(modifier = Modifier.height(12.dp))
                        OutlinedTextField(
                            value = saveBaseName,
                            onValueChange = { saveBaseName = it },
                            label = { Text("Filename Prefix") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView()
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showSaveImagesDialog = false
                            val prefix = saveBaseName.ifBlank { "Scanned_Image" }
                            scope.launch(Dispatchers.IO) {
                                var savedCount = 0
                                for ((idx, item) in pages.withIndex()) {
                                    val fileName = "${prefix}_${idx + 1}.jpg"
                                    val targetUri = FileUtils.getTargetUri(context, fileName, "image/jpeg", "UserProducedDocuments")
                                    if (targetUri != null) {
                                        try {
                                            context.contentResolver.openInputStream(item.uri)?.use { input ->
                                                context.contentResolver.openOutputStream(targetUri)?.use { output ->
                                                    input.copyTo(output)
                                                }
                                            }
                                            savedCount++
                                        } catch (e: Exception) {
                                            e.printStackTrace()
                                        }
                                    }
                                }
                                withContext(Dispatchers.Main) {
                                    val folderName = FileUtils.getSavingFolderName(context)
                                    if (savedCount > 0) {
                                        Toast.makeText(context, "Saved $savedCount image(s) to $folderName/UserProducedDocuments", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "Failed to save images", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    ) {
                        Text("Save")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showSaveImagesDialog = false }) {
                        Text("Cancel")
                    }
                }
            )
        }

        // Offline Modal for Scan More
        if (showNoInternetModal) {
            ScannerNoInternetModal(
                onDismiss = { showNoInternetModal = false },
                onRetry = {
                    showNoInternetModal = false
                    if (isNetworkAvailable()) {
                        launchScanMore()
                    } else {
                        Toast.makeText(context, "Still offline. Connect to internet and try again.", Toast.LENGTH_SHORT).show()
                    }
                }
            )
        }
    }
}

@Composable
fun ScannerNoInternetModal(onDismiss: () -> Unit, onRetry: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.85f)
                .wrapContentHeight(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(
                modifier = Modifier
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .size(100.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.mipmap.no_internet_foreground),
                        contentDescription = "No Internet",
                        modifier = Modifier.size(80.dp)
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text(
                    text = "Internet Connection Required",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Spacer(modifier = Modifier.height(8.dp))

                Text(
                    text = "Google Play services may need active internet access to download scanner resources. Please connect to the internet and try again.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Cancel")
                    }

                    Button(
                        onClick = onRetry,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Retry")
                    }
                }
            }
        }
    }
}
