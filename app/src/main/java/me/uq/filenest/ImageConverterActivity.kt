@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import java.text.SimpleDateFormat
import java.util.*

enum class ConvertedImageFormat(val extension: String, val mimeType: String, val compressFormat: Bitmap.CompressFormat) {
    JPG("jpg", "image/jpeg", Bitmap.CompressFormat.JPEG),
    PNG("png", "image/png", Bitmap.CompressFormat.PNG),
    WEBP("webp", "image/webp", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSLESS else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP)
}

class ImageConverterActivity : ComponentActivity() {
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
            val prefs = getSharedPreferences("filenest_prefs", MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            FilenestTheme(themeMode = themeMode) {
                ImageConverterScreen(
                    onBack = { finish() },
                    initialUris = initialUris
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageConverterScreen(onBack: () -> Unit, initialUris: List<Uri>? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedImages by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var targetFormat by remember { mutableStateOf(ConvertedImageFormat.JPG) }

    LaunchedEffect(initialUris) {
        if (!initialUris.isNullOrEmpty()) {
            withContext(Dispatchers.IO) {
                val cachedUris = initialUris.map { FileUtils.copyUriToCache(context, it) }
                withContext(Dispatchers.Main) {
                    selectedImages = cachedUris
                }
            }
        }
    }

    var isConverting by remember { mutableStateOf(false) }
    var conversionJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var conversionProgress by remember { mutableFloatStateOf(0f) }
    var currentStep by remember { mutableIntStateOf(0) }
    var totalSteps by remember { mutableIntStateOf(0) }
    var showLongOperationModal by remember { mutableStateOf(false) }
    var operationTimerJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    
    var convertedFiles by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showLowStorageAlert by remember { mutableStateOf(false) }

    val selectorLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val data = result.data ?: return@rememberLauncherForActivityResult
                val uris = mutableListOf<Uri>()

                val appUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    data.getParcelableArrayListExtra("SELECTED_URIS", Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    data.getParcelableArrayListExtra("SELECTED_URIS")
                }
                
                if (appUris != null) {
                    uris.addAll(appUris)
                } else {
                    data.clipData?.let { clipData ->
                        for (i in 0 until clipData.itemCount) {
                            uris.add(clipData.getItemAt(i).uri)
                        }
                    } ?: data.data?.let { uri ->
                        uris.add(uri)
                    }
                }

                if (uris.isNotEmpty()) {
                    scope.launch(Dispatchers.IO) {
                        val cachedUris = uris.map { FileUtils.copyUriToCache(context, it) }
                        withContext(Dispatchers.Main) {
                            selectedImages = selectedImages + cachedUris
                            convertedFiles = emptyList()
                        }
                    }
                }
            }
        }
    )

    fun launchFileSelector() {
        val prefs = context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        val imageSelector = prefs.getString("image_selector", "APP") ?: "APP"

        if (imageSelector == "NATIVE") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                type = "image/*"
            }
            selectorLauncher.launch(intent)
        } else {
            val intent = Intent(context, FileSelectorActivity::class.java).apply {
                putExtra("MIME_TYPE", "image/*")
            }
            selectorLauncher.launch(intent)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Image Converter", fontWeight = FontWeight.Bold) },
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
                    IconButton(onClick = { launchFileSelector() }) {
                        Icon(imageVector = Icons.Rounded.NoteAdd, contentDescription = "Select Images", modifier = Modifier.size(24.dp))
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
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(
                            imageVector = Icons.Rounded.Transform,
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
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(vertical = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    itemsIndexed(selectedImages) { index, uri ->
                        Card(
                            modifier = Modifier.fillMaxWidth().height(80.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxSize().padding(8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AsyncImage(
                                    model = uri,
                                    contentDescription = null,
                                    modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)),
                                    contentScale = ContentScale.Crop
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                val fileName = remember(uri) { FileUtils.getFileName(context, uri) }
                                Text(
                                    text = fileName,
                                    maxLines = 1,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = {
                                    selectedImages = selectedImages.filterIndexed { i, _ -> i != index }
                                }) {
                                    Icon(imageVector = Icons.Rounded.Delete, contentDescription = "Remove", tint = Color.Red)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Target Format",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(8.dp))
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ConvertedImageFormat.entries.forEach { format ->
                    val isSelected = targetFormat == format
                    FilterChip(
                        selected = isSelected,
                        onClick = { targetFormat = format },
                        label = { Text(format.name) },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (convertedFiles.isEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { launchFileSelector() },
                        modifier = Modifier.weight(1f).height(56.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant,
                            contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    ) {
                        Icon(imageVector = Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Select Images")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Button(
                    onClick = {
                        if (selectedImages.isNotEmpty()) {
                            if (StorageUtils.isStorageLow()) {
                                showLowStorageAlert = true
                                return@Button
                            }
                            isConverting = true
                            operationTimerJob = scope.launch {
                                kotlinx.coroutines.delay(5000)
                                if (isConverting) {
                                    showLongOperationModal = true
                                }
                            }
                            conversionJob = scope.launch(Dispatchers.IO) {
                                val results = convertImages(context, selectedImages, targetFormat) { progress, step, total ->
                                    conversionProgress = progress
                                    currentStep = step
                                    totalSteps = total
                                }
                                withContext(Dispatchers.Main) {
                                    isConverting = false
                                    showLongOperationModal = false
                                    operationTimerJob?.cancel()
                                    conversionJob = null
                                    if (results.isNotEmpty()) {
                                        convertedFiles = results
                                        val folderName = FileUtils.getSavingFolderName(context)
                                        Toast.makeText(context, "Images converted and saved in $folderName/Images", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "Conversion failed", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                        }
                    },
                    enabled = selectedImages.isNotEmpty() && !isConverting,
                    modifier = Modifier.align(Alignment.CenterHorizontally).height(60.dp).padding(bottom = 12.dp),
                    shape = RoundedCornerShape(30.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp)
                ) {
                    if (isConverting) {
                        ContainedLoadingIndicator(modifier = Modifier.size(28.dp))
                    } else {
                        Text("Convert Images", fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(20.dp))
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
                            if (convertedFiles.size > 2) {
                                val intent = Intent(context, FilesActivity::class.java).apply {
                                    putExtra("category", "Images")
                                }
                                context.startActivity(intent)
                            } else {
                                val intent = Intent(context, ViewImageActivity::class.java).apply {
                                    putExtra(Intent.EXTRA_STREAM, convertedFiles.first())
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
                        Icon(imageVector = Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (convertedFiles.size > 2) "View Images" else "View First")
                    }

                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                type = targetFormat.mimeType
                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(convertedFiles))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share Converted Images"))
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

                    // Quick Share Button
                    QuickShareButton(
                        fileUri = convertedFiles.firstOrNull(),
                        fileUris = convertedFiles,
                        mimeType = targetFormat.mimeType,
                        toolKey = "IMAGE_CONVERTER"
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

                Spacer(modifier = Modifier.height(8.dp))

                TextButton(
                    onClick = {
                        selectedImages = emptyList()
                        convertedFiles = emptyList()
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Icon(imageVector = Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Select Different Images")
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

        if (showLongOperationModal) {
            LongOperationModal(
                title = "Converting Images",
                message = "Converting images can take some time. Please wait...",
                progress = conversionProgress,
                currentStep = currentStep,
                totalSteps = totalSteps,
                onCancel = {
                    conversionJob?.cancel()
                    isConverting = false
                    showLongOperationModal = false
                    operationTimerJob?.cancel()
                    Toast.makeText(context, "Operation cancelled", Toast.LENGTH_SHORT).show()
                }
            )
        }
    }
}

private suspend fun convertImages(
    context: Context,
    uris: List<Uri>,
    format: ConvertedImageFormat,
    onProgress: (Float, Int, Int) -> Unit
): List<Uri> {
    return withContext(Dispatchers.IO) {
        val results = mutableListOf<Uri>()
        val total = uris.size
        
        // Initial progress: 0%
        withContext(Dispatchers.Main) {
            onProgress(0f, 0, total)
        }
        
        for ((index, uri) in uris.withIndex()) {
            // Check for cancellation
            if (!coroutineContext.isActive) break
            
            val currentStep = index + 1
            
            try {
                // 1. Get orientation and dimensions without loading full bitmap
                val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                FileUtils.openInputStream(context, uri)?.use { inputStream ->
                    BitmapFactory.decodeStream(inputStream, null, options)
                }

                val rotation = try {
                    FileUtils.openInputStream(context, uri)?.use { exifStream ->
                        val exif = ExifInterface(exifStream)
                        when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                            else -> 0f
                        }
                    } ?: 0f
                } catch (_: Exception) { 0f }

                // 2. Calculate inSampleSize to avoid massive memory usage (cap at 3072px)
                val maxDim = 3072
                var inSampleSize = 1
                while (options.outWidth / inSampleSize > maxDim || options.outHeight / inSampleSize > maxDim) {
                    inSampleSize *= 2
                }

                // 3. Decode with sample size and efficient config
                val decodeOptions = BitmapFactory.Options().apply {
                    this.inSampleSize = inSampleSize
                    // Use RGB_565 for JPEG to save 50% memory if transparency isn't needed
                    if (format == ConvertedImageFormat.JPG) {
                        inPreferredConfig = Bitmap.Config.RGB_565
                    }
                }

                val bitmap = FileUtils.openInputStream(context, uri)?.use { inputStream ->
                    val originalBitmap = BitmapFactory.decodeStream(inputStream, null, decodeOptions)
                    
                    if (rotation != 0f && originalBitmap != null) {
                        val matrix = android.graphics.Matrix().apply { postRotate(rotation) }
                        val rotated = Bitmap.createBitmap(originalBitmap, 0, 0, originalBitmap.width, originalBitmap.height, matrix, true)
                        originalBitmap.recycle()
                        rotated
                    } else {
                        originalBitmap
                    }
                }

                if (bitmap != null) {
                    val timeStamp = SimpleDateFormat("ddMMyyyyHHmmss", Locale.getDefault()).format(Date())
                    val randomSuffix = (10..99).random()
                    val fileName = "Filenest_Converted_${timeStamp}-${randomSuffix}.${format.extension}"
                    val targetUri = FileUtils.getTargetUri(context, fileName, format.mimeType, "Images")

                    if (targetUri != null) {
                        context.contentResolver.openOutputStream(targetUri)?.use { outputStream ->
                            // Use 90 quality for better speed/size balance
                            val quality = if (format == ConvertedImageFormat.PNG) 100 else 90
                            bitmap.compress(format.compressFormat, quality, outputStream)
                        }
                        results.add(targetUri)
                    }
                    bitmap.recycle()
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            
            // Update progress AFTER each image is processed
            val progress = currentStep.toFloat() / total
            withContext(Dispatchers.Main) {
                onProgress(progress, currentStep, total)
            }
        }
        results
    }
}
