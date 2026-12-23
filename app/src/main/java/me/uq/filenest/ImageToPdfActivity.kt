package me.uq.filenest

import android.content.Context
import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.exifinterface.media.ExifInterface
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.itextpdf.text.pdf.PdfWriter
import com.itextpdf.text.Image as ITextImage
import com.itextpdf.text.Rectangle as ITextRectangle
import com.itextpdf.text.Document as ITextDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import java.io.File
import java.text.SimpleDateFormat
import java.util.Collections
import java.util.Date
import java.util.Locale

enum class PageSize(val width: Int, val height: Int) {
    A4(595, 842),
    A3(842, 1191),
    LEGAL(612, 1008),
    LETTER(612, 792),
    FIT_TO_IMAGE(0, 0)
}

enum class Orientation {
    PORTRAIT, LANDSCAPE
}

enum class QualityPreset(
    val label: String,
    val mpText: String,
    val maxPixels: Long,
    val maxSizeBytes: Long
) {
    HI("HI", "12 MP", 12_000_000L, 2_097_152L),   // Max 2.0 MB per image
    MI("MI", "10 MP", 10_000_000L, 1_572_864L),   // Max 1.5 MB per image
    LO("LO", "8 MP", 8_000_000L, 1_048_576L)      // Max 1.0 MB per image
}

fun getDefaultQualityPreset(context: Context): QualityPreset {
    return try {
        val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
        val memInfo = android.app.ActivityManager.MemoryInfo()
        actManager?.getMemoryInfo(memInfo)
        // Devices with 4 GB+ RAM will have totalMem >= 3.8 GB (accounting for OS overhead)
        if (memInfo.totalMem >= 3_800_000_000L) {
            QualityPreset.MI // 10 MP default for 4 GB+ RAM
        } else {
            QualityPreset.LO // 8 MP default for < 4 GB RAM
        }
    } catch (e: Exception) {
        QualityPreset.LO
    }
}

data class ImageItem(
    val uri: Uri,
    val orientation: Orientation
)

class ImageToPdfActivity : ComponentActivity() {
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
                ImageToPdfScreen(
                    onBack = { finish() },
                    initialUris = initialUris
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageToPdfScreen(onBack: () -> Unit, initialUris: List<Uri>? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedImages by remember { mutableStateOf<List<ImageItem>>(emptyList()) }

    LaunchedEffect(initialUris) {
        if (!initialUris.isNullOrEmpty()) {
            withContext(Dispatchers.IO) {
                val cachedUris = initialUris.map { FileUtils.copyUriToCache(context, it) }
                val nextOrientation = Orientation.PORTRAIT
                val newImages = cachedUris.map { ImageItem(it, nextOrientation) }
                withContext(Dispatchers.Main) {
                    selectedImages = newImages
                }
            }
        }
    }
    var isConverting by remember { mutableStateOf(false) }
    var showLongOperationModal by remember { mutableStateOf(false) }
    var currentProgressStep by remember { mutableIntStateOf(0) }
    var totalProgressSteps by remember { mutableIntStateOf(0) }
    var operationTimerJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    
    var selectedPageSize by remember { mutableStateOf(PageSize.A4) }
    var selectedOrientation by remember { mutableStateOf(Orientation.PORTRAIT) }
    var convertedFileUri by remember { mutableStateOf<Uri?>(null) }
    var hasConvertedAtLeastOnce by remember { mutableStateOf(false) }
    var showLowStorageAlert by remember { mutableStateOf(false) }

    val defaultQualityPreset = remember { getDefaultQualityPreset(context) }
    var selectedQualityPreset by remember { mutableStateOf(defaultQualityPreset) }

    var showPermissionModal by remember { mutableStateOf(false) }
    var isPermanentDenial by remember { mutableStateOf(false) }
    var missingPermissionsList by remember { mutableStateOf<List<String>>(emptyList()) }

    var lastImages by remember { mutableStateOf<List<ImageItem>?>(null) }
    var lastPageSize by remember { mutableStateOf<PageSize?>(null) }
    var lastOrientation by remember { mutableStateOf<Orientation?>(null) }
    var lastPassword by remember { mutableStateOf<String?>(null) }
    var lastQualityPreset by remember { mutableStateOf<QualityPreset?>(null) }
    var lastOutputFileName by remember { mutableStateOf<String?>(null) }

    var pdfPassword by remember { mutableStateOf("") }
    var showPasswordModal by remember { mutableStateOf(false) }

    var outputFileName by remember { mutableStateOf("") }
    var showOutputNameModal by remember { mutableStateOf(false) }

    val isChanged = lastImages != null && (
        selectedImages != lastImages || 
        selectedPageSize != lastPageSize || 
        selectedOrientation != lastOrientation || 
        pdfPassword != (lastPassword ?: "") ||
        selectedQualityPreset != lastQualityPreset ||
        outputFileName != (lastOutputFileName ?: "")
    )

    var tempCameraUri by remember { mutableStateOf<Uri?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
        onResult = { success ->
            if (success) {
                tempCameraUri?.let { uri ->
                    selectedImages = selectedImages + ImageItem(uri, selectedOrientation)
                    convertedFileUri = null
                    hasConvertedAtLeastOnce = false
                    lastImages = null
                    lastPageSize = null
                    lastOrientation = null
                    lastQualityPreset = null
                    lastOutputFileName = null
                }
            }
        }
    )

    fun launchCamera() {
        val now = Date()
        val timeStamp = SimpleDateFormat("ddMMyy_HHmmss", Locale.getDefault()).format(now)
        val ms = String.format(Locale.getDefault(), "%02d", (now.time % 1000) / 10)
        val file = File(context.cacheDir, "IMG_${timeStamp}${ms}.jpg")
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        tempCameraUri = uri
        cameraLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            if (granted) {
                launchCamera()
            } else {
                val prefs = context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
                prefs.edit().putBoolean("permission_requested_${android.Manifest.permission.CAMERA}", true).apply()
                
                isPermanentDenial = (context as Activity).shouldShowRequestPermissionRationale(android.Manifest.permission.CAMERA).not()
                if (isPermanentDenial) {
                    missingPermissionsList = listOf(android.Manifest.permission.CAMERA)
                    showPermissionModal = true
                } else {
                    Toast.makeText(context, "Camera permission is required to take photos", Toast.LENGTH_SHORT).show()
                }
            }
        }
    )

    val multipleVisualMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch(Dispatchers.IO) {
                val supportedUris = uris.filter { FileUtils.isSupportedImage(context, it) }
                val unsupportedCount = uris.size - supportedUris.size
                val cachedUris = supportedUris.map { FileUtils.copyUriToCache(context, it) }

                withContext(Dispatchers.Main) {
                    if (unsupportedCount > 0 && supportedUris.isNotEmpty()) {
                        val msg = if (unsupportedCount == 1) "1 unsupported file omitted" else "$unsupportedCount unsupported files omitted"
                        Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                    } else if (supportedUris.isEmpty() && unsupportedCount > 0) {
                        Toast.makeText(context, "Unsupported Files Selected. Only select Images", Toast.LENGTH_SHORT).show()
                    }
                    if (cachedUris.isNotEmpty()) {
                        selectedImages = selectedImages + cachedUris.map { ImageItem(it, selectedOrientation) }
                        convertedFileUri = null
                        hasConvertedAtLeastOnce = false
                        lastImages = null
                        lastPageSize = null
                        lastOrientation = null
                        lastQualityPreset = null
                        lastOutputFileName = null
                    }
                }
            }
        }
    }

    fun launchFileSelector() {
        multipleVisualMediaLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
        )
    }

    // Drag and Drop state
    var draggingIndex by remember { mutableStateOf<Int?>(null) }
    var deltaY by remember { mutableStateOf(0f) }
    val listState = rememberLazyListState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Image to PDF", fontWeight = FontWeight.Bold) },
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
                    IconButton(onClick = { launchFileSelector() }) {
                        Icon(painter = painterResource(id = R.drawable.select_file), contentDescription = "Select Images", modifier = Modifier.size(24.dp))
                    }
                    if (convertedFileUri != null && !isChanged) {
                        IconButton(onClick = {
                            FileUtils.uploadToGoogleDrive(context, convertedFileUri, mimeType = "application/pdf")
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
            if (selectedImages.isEmpty()) {
                // Empty State
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(
                            painter = painterResource(id = R.drawable.image),
                            contentDescription = null,
                            modifier = Modifier.size(120.dp),
                            alpha = 0.5f
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = "No images selected",
                            style = MaterialTheme.typography.bodyLarge,
                            color = Color.Gray
                        )
                    }
                }
            } else {
                // Selected Images List
                Text(
                    "Long press and drag to reorder",
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    modifier = Modifier.padding(top = 8.dp)
                )
                LazyColumn(
                    state = listState,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(selectedImages, key = { index, item -> "${item.uri}_$index" }) { index, item ->
                        val isDragging = draggingIndex == index
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(80.dp)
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
                                            if (deltaY > threshold && index < selectedImages.size - 1) {
                                                val newList = selectedImages.toMutableList()
                                                Collections.swap(newList, index, index + 1)
                                                selectedImages = newList
                                                draggingIndex = index + 1
                                                deltaY -= threshold * 1.5f
                                            } else if (deltaY < -threshold && index > 0) {
                                                val newList = selectedImages.toMutableList()
                                                Collections.swap(newList, index, index - 1)
                                                selectedImages = newList
                                                draggingIndex = index - 1
                                                deltaY += threshold * 1.5f
                                            }
                                        }
                                    )
                                },
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.surfaceVariant
                            )
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize().padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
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
                                Spacer(modifier = Modifier.width(8.dp))
                                AsyncImage(
                                    model = coil.request.ImageRequest.Builder(context)
                                        .data(item.uri)
                                        .size(1000, 1000)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = null,
                                    modifier = Modifier
                                        .size(64.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                val fileName = remember(item.uri) { FileUtils.getFileName(context, item.uri) }
                                Text(
                                    text = fileName,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = {
                                    selectedImages = selectedImages.toMutableList().apply {
                                        this[index] = item.copy(
                                            orientation = if (item.orientation == Orientation.PORTRAIT) 
                                                Orientation.LANDSCAPE else Orientation.PORTRAIT
                                        )
                                    }
                                }) {
                                    Icon(
                                        painter = painterResource(id = if (item.orientation == Orientation.PORTRAIT) R.drawable.portraito else R.drawable.landscapeo),
                                        contentDescription = "Toggle Orientation",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                IconButton(onClick = {
                                    selectedImages = selectedImages.filterIndexed { i, _ -> i != index }
                                    if (selectedImages.isEmpty()) {
                                        hasConvertedAtLeastOnce = false
                                        lastImages = null
                                        lastOutputFileName = null
                                    }
                                }) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.about),
                                        contentDescription = "Remove",
                                        tint = Color.Red
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Settings Section
            Text(
                text = "Page Settings",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Page Size Selection
                OutlinedCard(
                    onClick = {
                        val sizes = PageSize.entries
                        val nextIndex = (selectedPageSize.ordinal + 1) % sizes.size
                        selectedPageSize = sizes[nextIndex]
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Size", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        Text(
                            if (selectedPageSize == PageSize.FIT_TO_IMAGE) "Fit to Image" else selectedPageSize.name,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                // Orientation Selection
                OutlinedCard(
                    onClick = {
                        val nextOrientation = if (selectedOrientation == Orientation.PORTRAIT) Orientation.LANDSCAPE else Orientation.PORTRAIT
                        selectedOrientation = nextOrientation
                        // Update all items to match global selection
                        selectedImages = selectedImages.map { it.copy(orientation = nextOrientation) }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text("Orientation", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                        Text(selectedOrientation.name.lowercase().replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString() }, fontWeight = FontWeight.Medium)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Action Buttons
            if (convertedFileUri == null || isChanged) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = {
                            launchFileSelector()
                        },
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Icon(painter = painterResource(id = R.drawable.image), contentDescription = null, modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Select Images")
                    }

                    Button(
                        onClick = {
                            if (context.checkSelfPermission(android.Manifest.permission.CAMERA) == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                launchCamera()
                            } else {
                                missingPermissionsList = listOf(android.Manifest.permission.CAMERA)
                                val prefs = context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
                                isPermanentDenial = (context as Activity).shouldShowRequestPermissionRationale(android.Manifest.permission.CAMERA).not() &&
                                    prefs.getBoolean("permission_requested_${android.Manifest.permission.CAMERA}", false)
                                showPermissionModal = true
                            }
                        },
                        modifier = Modifier.size(56.dp).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(Icons.Default.PhotoCamera, contentDescription = "Take Photo", modifier = Modifier.size(24.dp))
                    }

                    Button(
                        onClick = { showOutputNameModal = true },
                        modifier = Modifier.size(56.dp).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (outputFileName.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (outputFileName.isNotEmpty()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(Icons.Default.Edit, contentDescription = "Output File Name", modifier = Modifier.size(24.dp))
                    }

                    Button(
                        onClick = { showPasswordModal = true },
                        modifier = Modifier.size(56.dp).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (pdfPassword.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (pdfPassword.isNotEmpty()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(Icons.Default.Lock, contentDescription = "Set Password", modifier = Modifier.size(24.dp))
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Small Quality Switch Button on Left of Convert
                    OutlinedButton(
                        onClick = {
                            selectedQualityPreset = when (selectedQualityPreset) {
                                QualityPreset.HI -> QualityPreset.MI
                                QualityPreset.MI -> QualityPreset.LO
                                QualityPreset.LO -> QualityPreset.HI
                            }
                        },
                        enabled = !isConverting,
                        modifier = Modifier.height(56.dp),
                        shape = RoundedCornerShape(28.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = selectedQualityPreset.label,
                                fontWeight = FontWeight.Bold,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = selectedQualityPreset.mpText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f)
                            )
                        }
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Button(
                        onClick = {
                            if (selectedImages.isNotEmpty()) {
                                if (StorageUtils.isStorageLow()) {
                                    showLowStorageAlert = true
                                    return@Button
                                }
                                convertedFileUri = null
                                isConverting = true
                                currentProgressStep = 0
                                totalProgressSteps = selectedImages.size
                                operationTimerJob = scope.launch {
                                    kotlinx.coroutines.delay(10000)
                                    if (isConverting) {
                                        showLongOperationModal = true
                                    }
                                }
                                scope.launch(Dispatchers.IO) {
                                    val uri = convertImagesToPdf(
                                        context, 
                                        selectedImages, 
                                        selectedPageSize, 
                                        pdfPassword.ifEmpty { null },
                                        selectedQualityPreset,
                                        customBaseName = outputFileName.ifEmpty { null },
                                        onProgress = { step ->
                                            currentProgressStep = step
                                        }
                                    )
                                    withContext(Dispatchers.Main) {
                                        isConverting = false
                                        showLongOperationModal = false
                                        operationTimerJob?.cancel()
                                        if (uri != null) {
                                            convertedFileUri = uri
                                            hasConvertedAtLeastOnce = true
                                            lastImages = selectedImages.toList()
                                            lastPageSize = selectedPageSize
                                            lastOrientation = selectedOrientation
                                            lastPassword = pdfPassword
                                            lastQualityPreset = selectedQualityPreset
                                            lastOutputFileName = outputFileName
                                            val folderName = FileUtils.getSavingFolderName(context)
                                            Toast.makeText(context, "PDF saved successfully in $folderName", Toast.LENGTH_LONG).show()
                                        } else {
                                            Toast.makeText(context, "Conversion failed", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        },
                        enabled = selectedImages.isNotEmpty() && !isConverting,
                        modifier = Modifier.height(56.dp),
                        shape = RoundedCornerShape(28.dp),
                        contentPadding = PaddingValues(horizontal = 24.dp)
                    ) {
                        if (isConverting) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(24.dp))
                        } else {
                            val isReprocessing = hasConvertedAtLeastOnce
                            Text(if (isReprocessing) "Reprocess" else "Convert to PDF", fontWeight = FontWeight.Bold)
                            if (pdfPassword.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(4.dp))
                                Icon(Icons.Default.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Icon(
                                painter = painterResource(id = if (isReprocessing) R.drawable.update else R.drawable.sign_right_white),
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                        }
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
                                putExtra(Intent.EXTRA_STREAM, convertedFileUri)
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
                            val intent = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                                type = "application/pdf"
                                putExtra(android.content.Intent.EXTRA_STREAM, convertedFileUri)
                                addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(android.content.Intent.createChooser(intent, "Share PDF"))
                        },
                        modifier = Modifier.size(56.dp).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer,
                            contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                        ),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(painter = painterResource(id = R.drawable.share), contentDescription = "Share", modifier = Modifier.size(24.dp))
                    }

                    // Quick Share Button
                    QuickShareButton(
                        fileUri = convertedFileUri,
                        mimeType = "application/pdf",
                        toolKey = "IMAGE_TO_PDF"
                    )

                    // Lock Icon Button
                    Button(
                        onClick = { showPasswordModal = true },
                        modifier = Modifier.size(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (pdfPassword.isNotEmpty()) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = if (pdfPassword.isNotEmpty()) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        contentPadding = PaddingValues(0.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Set Password",
                            modifier = Modifier.size(24.dp)
                        )
                    }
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
                    TextButton(onClick = { showLowStorageAlert = false }) {
                        Text("OK")
                    }
                }
            )
        }

        if (showLongOperationModal) {
            LongOperationModal(
                title = "Converting Images",
                message = "This operation is taking longer than expected. Please wait...",
                totalSteps = totalProgressSteps,
                currentStep = currentProgressStep,
                stepLabel = "Page",
                progress = if (totalProgressSteps > 0) currentProgressStep.toFloat() / totalProgressSteps else null,
                onCancel = {
                    isConverting = false
                    showLongOperationModal = false
                    operationTimerJob?.cancel()
                    Toast.makeText(context, "Operation cancelled", Toast.LENGTH_SHORT).show()
                }
            )
        }

        if (showPermissionModal) {
            PermissionModal(
                onDismiss = { showPermissionModal = false },
                onGrant = {
                    val prefs = context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
                    prefs.edit().putBoolean("permission_requested_${android.Manifest.permission.CAMERA}", true).apply()
                    showPermissionModal = false
                    cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
                },
                onSettings = {
                    val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        data = Uri.fromParts("package", context.packageName, null)
                    }
                    context.startActivity(intent)
                },
                isPermanentDenial = isPermanentDenial,
                missingPermissions = missingPermissionsList
            )
        }

        if (showPasswordModal) {
            SetPasswordDialog(
                currentPassword = pdfPassword,
                onDismiss = { showPasswordModal = false },
                onConfirm = { 
                    pdfPassword = it
                    showPasswordModal = false
                }
            )
        }

        if (showOutputNameModal) {
            SetOutputFileNameDialog(
                currentName = outputFileName,
                onDismiss = { showOutputNameModal = false },
                onConfirm = { 
                    outputFileName = it
                    showOutputNameModal = false
                }
            )
        }
    }
}

@Composable
fun SetOutputFileNameDialog(currentName: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var nameInput by remember { mutableStateOf(currentName) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Output File Name", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("Enter a custom output name for the generated PDF (optional).", style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    label = { Text("File Name") },
                    placeholder = { Text("e.g. MyDocument") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(nameInput.trim()) }) {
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

@Composable
fun SetPasswordDialog(currentPassword: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var password by remember { mutableStateOf(currentPassword) }
    var passwordVisible by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Set PDF Password") },
        text = {
            Column {
                Text("Enter a password to protect your PDF. Leave blank for no password.", style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(16.dp))
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text("Password") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                    visualTransformation = if (passwordVisible) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        val image = if (passwordVisible) Icons.Default.Visibility else Icons.Default.VisibilityOff
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(imageVector = image, contentDescription = null)
                        }
                    }
                )
            }
        },
        confirmButton = {
            Button(onClick = { onConfirm(password) }) {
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

private suspend fun convertImagesToPdf(
    context: android.content.Context,
    items: List<ImageItem>,
    pageSize: PageSize,
    password: String? = null,
    qualityPreset: QualityPreset = QualityPreset.MI,
    customBaseName: String? = null,
    onProgress: (Int) -> Unit = {}
): Uri? {
    return withContext(Dispatchers.IO) {
        val timeStamp = SimpleDateFormat("ddMMyyyyHHmmss", Locale.getDefault()).format(Date())
        val randomSuffix = (10..99).random()

        val resolvedBaseName = customBaseName?.trim()?.takeIf { it.isNotEmpty() }?.let { base ->
            val cleanBase = if (base.lowercase().endsWith(".pdf")) base.substring(0, base.length - 4) else base
            FileUtils.resolveOutputFileName(context, cleanBase, "pdf", "PDF")
        }

        val fileName = if (resolvedBaseName != null) {
            "$resolvedBaseName.pdf"
        } else {
            "Filenest_${timeStamp}-${randomSuffix}.pdf"
        }
        
        val tempFile = File(context.cacheDir, "temp_image_to_pdf.pdf")

        try {
            java.io.FileOutputStream(tempFile).use { os ->
                val document = ITextDocument()
                val writer = PdfWriter.getInstance(document, os)
                
                if (!password.isNullOrEmpty()) {
                    writer.setEncryption(
                        password.toByteArray(),
                        password.toByteArray(),
                        PdfWriter.ALLOW_PRINTING,
                        PdfWriter.STANDARD_ENCRYPTION_128
                    )
                }

                document.open()
                var pagesAdded = 0

                for ((index, item) in items.withIndex()) {
                    onProgress(index + 1)
                    var bitmapToProcess: Bitmap? = null
                    try {
                        val options = BitmapFactory.Options().apply {
                            inJustDecodeBounds = true
                        }
                        FileUtils.openInputStream(context, item.uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream, null, options)
                        }

                        if (options.outWidth <= 0 || options.outHeight <= 0) continue

                        val rawWidth = options.outWidth
                        val rawHeight = options.outHeight
                        val maxPixels = qualityPreset.maxPixels

                        var inSampleSize = 1
                        while ((rawWidth / inSampleSize).toLong() * (rawHeight / inSampleSize) > maxPixels) {
                            inSampleSize *= 2
                        }

                        if (pageSize != PageSize.FIT_TO_IMAGE) {
                            val targetSize = 2000
                            while (rawWidth / inSampleSize > targetSize || rawHeight / inSampleSize > targetSize) {
                                inSampleSize *= 2
                            }
                        }

                        val decodeOptions = BitmapFactory.Options().apply {
                            this.inSampleSize = inSampleSize
                            this.inPreferredConfig = Bitmap.Config.RGB_565
                        }

                        val initialBitmap = FileUtils.openInputStream(context, item.uri)?.use { stream ->
                            BitmapFactory.decodeStream(stream, null, decodeOptions)
                        } ?: continue

                        // Precise Megapixel downscaling if pixel count still exceeds maxPixels
                        val currentPixels = initialBitmap.width.toLong() * initialBitmap.height.toLong()
                        var scaledBitmap = if (currentPixels > maxPixels) {
                            val scale = Math.sqrt(maxPixels.toDouble() / currentPixels)
                            val targetW = (initialBitmap.width * scale).toInt().coerceAtLeast(1)
                            val targetH = (initialBitmap.height * scale).toInt().coerceAtLeast(1)
                            val scaled = Bitmap.createScaledBitmap(initialBitmap, targetW, targetH, true)
                            if (scaled != initialBitmap) {
                                initialBitmap.recycle()
                            }
                            scaled
                        } else {
                            initialBitmap
                        }

                        // Apply EXIF rotation after downscaling to minimize RAM usage
                        val rotation = try {
                            FileUtils.openInputStream(context, item.uri)?.use { exifStream ->
                                val exif = ExifInterface(exifStream)
                                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                                    else -> 0f
                                }
                            } ?: 0f
                        } catch (e: Exception) { 0f }

                        if (rotation != 0f) {
                            val matrix = android.graphics.Matrix().apply { postRotate(rotation) }
                            val rotated = Bitmap.createBitmap(scaledBitmap, 0, 0, scaledBitmap.width, scaledBitmap.height, matrix, true)
                            if (rotated != scaledBitmap) {
                                scaledBitmap.recycle()
                            }
                            scaledBitmap = rotated
                        }

                        bitmapToProcess = scaledBitmap

                        val pageWidth: Float
                        val pageHeight: Float

                        if (pageSize == PageSize.FIT_TO_IMAGE) {
                            pageWidth = bitmapToProcess.width.toFloat()
                            pageHeight = bitmapToProcess.height.toFloat()
                        } else {
                            pageWidth = if (item.orientation == Orientation.PORTRAIT) pageSize.width.toFloat() else pageSize.height.toFloat()
                            pageHeight = if (item.orientation == Orientation.PORTRAIT) pageSize.height.toFloat() else pageSize.width.toFloat()
                        }

                        document.setPageSize(ITextRectangle(pageWidth, pageHeight))
                        document.newPage()

                        // Multi-pass compression to guarantee image stream respects maxSizeBytes
                        var currentBmp = bitmapToProcess
                        val maxSizeBytes = qualityPreset.maxSizeBytes
                        var quality = 90
                        var compressedBytes: ByteArray? = null

                        while (currentBmp != null) {
                            val baos = java.io.ByteArrayOutputStream()
                            currentBmp.compress(Bitmap.CompressFormat.JPEG, quality, baos)
                            val bytes = baos.toByteArray()
                            baos.close()

                            if (bytes.size <= maxSizeBytes || quality <= 30) {
                                if (bytes.size > maxSizeBytes && currentBmp.width > 300 && currentBmp.height > 300) {
                                    val newW = (currentBmp.width * 0.8).toInt().coerceAtLeast(1)
                                    val newH = (currentBmp.height * 0.8).toInt().coerceAtLeast(1)
                                    val scaledDown = Bitmap.createScaledBitmap(currentBmp, newW, newH, true)
                                    if (scaledDown != currentBmp) {
                                        currentBmp.recycle()
                                    }
                                    currentBmp = scaledDown
                                    bitmapToProcess = scaledDown
                                    quality = 80
                                    continue
                                }
                                compressedBytes = bytes
                                break
                            } else {
                                quality -= 15
                            }
                        }

                        val itextImage = ITextImage.getInstance(compressedBytes ?: ByteArray(0))

                        itextImage.scaleToFit(pageWidth, pageHeight)
                        val x = (pageWidth - itextImage.scaledWidth) / 2
                        val y = (pageHeight - itextImage.scaledHeight) / 2
                        itextImage.setAbsolutePosition(x, y)

                        document.add(itextImage)
                        pagesAdded++
                    } finally {
                        bitmapToProcess?.recycle()
                        System.gc()
                    }
                }
                if (pagesAdded > 0) {
                    try {
                        document.close()
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                } else {
                    try { document.close() } catch (_: Exception) {}
                    return@withContext null
                }
            }

            val uri = FileUtils.getTargetUri(context, fileName, "application/pdf", "PDF")
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { finalOs ->
                    tempFile.inputStream().use { input ->
                        input.copyTo(finalOs)
                    }
                }
                uri
            } else {
                null
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }
}
