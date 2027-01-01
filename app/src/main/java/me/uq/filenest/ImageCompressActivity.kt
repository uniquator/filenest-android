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
import androidx.activity.result.PickVisualMediaRequest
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
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material.icons.rounded.Share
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import java.io.ByteArrayOutputStream
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import java.text.SimpleDateFormat
import java.util.*

class ImageCompressActivity : ComponentActivity() {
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
                ImageCompressScreen(
                    onBack = { finish() },
                    initialUris = initialUris
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImageCompressScreen(onBack: () -> Unit, initialUris: List<Uri>? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var selectedImages by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var compressionQuality by remember { mutableFloatStateOf(70f) }

    var compressionMode by remember { mutableStateOf("QUALITY") } // QUALITY or TARGET_SIZE
    var targetSizeText by remember { mutableStateOf("") }
    var targetUnit by remember { mutableStateOf("KB") }

    var originalSize by remember { mutableLongStateOf(0L) }
    var compressedSize by remember { mutableLongStateOf(0L) }
    var reachedTarget by remember { mutableStateOf(true) }

    LaunchedEffect(initialUris) {
        if (!initialUris.isNullOrEmpty()) {
            withContext(Dispatchers.IO) {
                val cachedUri = FileUtils.copyUriToCache(context, initialUris.first())
                val size = FileUtils.getFileSize(context, cachedUri)
                withContext(Dispatchers.Main) {
                    selectedImages = listOf(cachedUri)
                    originalSize = size
                }
            }
        }
    }

    var isCompressing by remember { mutableStateOf(false) }
    var compressedFiles by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var showLowStorageAlert by remember { mutableStateOf(false) }

    val singleVisualMediaLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                if (FileUtils.isSupportedImage(context, uri)) {
                    val cachedUri = FileUtils.copyUriToCache(context, uri)
                    val size = FileUtils.getFileSize(context, cachedUri)
                    withContext(Dispatchers.Main) {
                        selectedImages = listOf(cachedUri)
                        compressedFiles = emptyList()
                        originalSize = size
                    }
                } else {
                    withContext(Dispatchers.Main) {
                        Toast.makeText(context, "Unsupported Files Selected. Only select Images", Toast.LENGTH_SHORT).show()
                    }
                }
            }
        }
    }

    fun launchFileSelector() {
        singleVisualMediaLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Image Compress", fontWeight = FontWeight.Bold) },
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
                .imePadding()
        ) {
            if (selectedImages.isEmpty()) {
                Box(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Image(
                            imageVector = Icons.Rounded.Compress,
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

            // Compression Mode Toggle
            TabRow(
                selectedTabIndex = if (compressionMode == "QUALITY") 0 else 1,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)),
                containerColor = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Tab(
                    selected = compressionMode == "QUALITY",
                    onClick = { compressionMode = "QUALITY" },
                    text = { Text("Quality") }
                )
                Tab(
                    selected = compressionMode == "TARGET_SIZE",
                    onClick = { compressionMode = "TARGET_SIZE" },
                    text = { Text("Required Size") }
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (compressionMode == "QUALITY") {
                Text(
                    text = "Compression Quality: ${compressionQuality.toInt()}%",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Slider(
                    value = compressionQuality,
                    onValueChange = { compressionQuality = it },
                    valueRange = 10f..100f,
                    steps = 8
                )
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = targetSizeText,
                        onValueChange = { 
                            if (it.all { char -> char.isDigit() }) targetSizeText = it 
                        },
                        label = { Text("Target Size") },
                        modifier = Modifier.weight(1f).bringFocusedFieldIntoView(),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Number,
                            imeAction = ImeAction.Done
                        ),
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp)
                    )

                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        OutlinedButton(
                            onClick = { expanded = true },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.height(56.dp)
                        ) {
                            Text(targetUnit)
                            Icon(imageVector = Icons.Rounded.Reorder, contentDescription = null, modifier = Modifier.size(16.dp).padding(start = 4.dp))
                        }
                        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                            DropdownMenuItem(text = { Text("KB") }, onClick = { targetUnit = "KB"; expanded = false })
                            DropdownMenuItem(text = { Text("MB") }, onClick = { targetUnit = "MB"; expanded = false })
                        }
                    }
                }
                
                val hintText = if (targetUnit == "KB") "Min 50 KB, Max 999 KB" else "Min 1 MB, Max ${FileUtils.formatFileSize(originalSize)}"
                Text(
                    text = hintText,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray,
                    modifier = Modifier.padding(top = 4.dp, start = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            if (compressedFiles.isEmpty()) {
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
                        Text("Select Image")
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

                            val targetBytes = if (compressionMode == "TARGET_SIZE") {
                                val size = targetSizeText.toLongOrNull() ?: 0L
                                if (targetUnit == "KB") {
                                    if (size < 50 || size > 999) {
                                        Toast.makeText(context, "KB must be between 50 and 999", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    size * 1024L
                                } else {
                                    if (size < 1 || size * 1024L * 1024L > originalSize) {
                                        Toast.makeText(context, "MB must be between 1 and ${originalSize / (1024 * 1024)}", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    size * 1024L * 1024L
                                }
                            } else 0L

                            isCompressing = true
                            scope.launch(Dispatchers.IO) {
                                if (compressionMode == "QUALITY") {
                                    val result = compressImageWithQuality(context, selectedImages.first(), compressionQuality.toInt())
                                    withContext(Dispatchers.Main) {
                                        isCompressing = false
                                        if (result != null) {
                                            compressedFiles = listOf(result.first)
                                            compressedSize = result.second
                                            reachedTarget = true
                                            val folderName = FileUtils.getSavingFolderName(context)
                                            Toast.makeText(context, "Image saved in $folderName/Images", Toast.LENGTH_LONG).show()
                                        } else {
                                            Toast.makeText(context, "Compression failed", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                } else {
                                    val result = compressImageWithTargetSize(context, selectedImages.first(), targetBytes)
                                    withContext(Dispatchers.Main) {
                                        isCompressing = false
                                        if (result != null) {
                                            compressedFiles = listOf(result.first)
                                            compressedSize = result.second
                                            reachedTarget = result.third
                                            val folderName = FileUtils.getSavingFolderName(context)
                                            Toast.makeText(context, "Image saved in $folderName/Images", Toast.LENGTH_LONG).show()
                                        } else {
                                            Toast.makeText(context, "Compression failed", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }
                            }
                        }
                    },
                    enabled = selectedImages.isNotEmpty() && !isCompressing,
                    modifier = Modifier.align(Alignment.CenterHorizontally).height(60.dp).padding(bottom = 12.dp),
                    shape = RoundedCornerShape(30.dp),
                    contentPadding = PaddingValues(horizontal = 24.dp)
                ) {
                    if (isCompressing) {
                        ContainedLoadingIndicator(modifier = Modifier.size(28.dp))
                    } else {
                        Text("Compress Image", fontWeight = FontWeight.Bold)
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(20.dp))
                    }
                }
            } else {
                // Success Header with Size Comparison
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Original", style = MaterialTheme.typography.labelSmall)
                            Text(FileUtils.formatFileSize(originalSize), fontWeight = FontWeight.Bold)
                        }
                        Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = null, modifier = Modifier.size(20.dp))
                        Column(horizontalAlignment = Alignment.End) {
                            Text("Compressed", style = MaterialTheme.typography.labelSmall)
                            Text(FileUtils.formatFileSize(compressedSize), fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                            if (compressionMode == "TARGET_SIZE" && !reachedTarget) {
                                Text("Compressed to Possible Lowest size", style = MaterialTheme.typography.labelSmall, color = Color.Red)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = {
                            val intent = Intent(context, ViewImageActivity::class.java).apply {
                                putExtra(Intent.EXTRA_STREAM, compressedFiles.first())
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
                        Icon(imageVector = Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("View")
                    }

                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "image/jpeg"
                                putExtra(Intent.EXTRA_STREAM, compressedFiles.first())
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share Compressed Image"))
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
                        fileUri = compressedFiles.firstOrNull(),
                        mimeType = "image/jpeg",
                        toolKey = "IMAGE_COMPRESS"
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
                        compressedFiles = emptyList()
                        originalSize = 0L
                        compressedSize = 0L
                        targetSizeText = ""
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Icon(imageVector = Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Select Different Image")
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
    }
}

private suspend fun compressImageWithQuality(
    context: Context,
    uri: Uri,
    quality: Int
): Pair<Uri, Long>? {
    return withContext(Dispatchers.IO) {
        try {
            val bitmap = loadRotatedBitmap(context, uri)
            if (bitmap != null) {
                val stream = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, quality, stream)
                val bytes = stream.toByteArray()
                val size = bytes.size.toLong()

                val timeStamp = SimpleDateFormat("ddMMyyyyHHmmss", Locale.getDefault()).format(Date())
                val randomSuffix = (10..99).random()
                val fileName = "Filenest_Compressed_${timeStamp}-${randomSuffix}.jpg"
                val targetUri = FileUtils.getTargetUri(context, fileName, "image/jpeg", "Images")

                if (targetUri != null) {
                    context.contentResolver.openOutputStream(targetUri)?.use { outputStream ->
                        outputStream.write(bytes)
                    }
                    Pair(targetUri, size)
                } else null
            } else null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}

private suspend fun compressImageWithTargetSize(
    context: Context,
    uri: Uri,
    targetBytes: Long
): Triple<Uri, Long, Boolean>? {
    return withContext(Dispatchers.IO) {
        try {
            val bitmap = loadRotatedBitmap(context, uri)
            if (bitmap != null) {
                var optimalQuality = 1
                var reachedTarget = false
                
                // Binary search for optimal quality
                var low = 1
                var high = 100
                while (low <= high) {
                    val mid = (low + high) / 2
                    val stream = ByteArrayOutputStream()
                    bitmap.compress(Bitmap.CompressFormat.JPEG, mid, stream)
                    val size = stream.toByteArray().size.toLong()
                    
                    if (size <= targetBytes) {
                        optimalQuality = mid
                        reachedTarget = true
                        low = mid + 1
                    } else {
                        high = mid - 1
                    }
                }
                
                val finalStream = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, optimalQuality, finalStream)
                val finalBytes = finalStream.toByteArray()
                val finalSize = finalBytes.size.toLong()

                val timeStamp = SimpleDateFormat("ddMMyyyyHHmmss", Locale.getDefault()).format(Date())
                val randomSuffix = (10..99).random()
                val fileName = "Filenest_Compressed_${timeStamp}-${randomSuffix}.jpg"
                val targetUri = FileUtils.getTargetUri(context, fileName, "image/jpeg", "Images")

                if (targetUri != null) {
                    context.contentResolver.openOutputStream(targetUri)?.use { outputStream ->
                        outputStream.write(finalBytes)
                    }
                    Triple(targetUri, finalSize, reachedTarget)
                } else null
            } else null
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }
}

private fun loadRotatedBitmap(context: Context, uri: Uri): Bitmap? {
    return try {
        FileUtils.openInputStream(context, uri)?.use { inputStream ->
            val bytes = inputStream.readBytes()
            val originalBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            
            val rotation = try {
                val exif = ExifInterface(java.io.ByteArrayInputStream(bytes))
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } catch (_: Exception) { 0f }

            if (rotation != 0f && originalBitmap != null) {
                val matrix = android.graphics.Matrix().apply { postRotate(rotation) }
                val rotated = Bitmap.createBitmap(originalBitmap, 0, 0, originalBitmap.width, originalBitmap.height, matrix, true)
                originalBitmap.recycle()
                rotated
            } else {
                originalBitmap
            }
        }
    } catch (e: Exception) {
        null
    }
}
