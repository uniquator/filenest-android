@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.uq.filenest.ui.theme.FilenestTheme
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.ui.layout.ContentScale
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Videocam
import androidx.compose.ui.graphics.vector.ImageVector
import java.text.SimpleDateFormat
import java.util.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch

class FilesActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val category = intent.getStringExtra("category")
        val path = intent.getStringExtra("path")
        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            FilenestTheme(themeMode = themeMode) {
                FilesScreen(
                    onBack = { finish() },
                    initialCategory = category,
                    initialPath = path
                )
            }
        }
    }
}

data class FileItem(
    val uri: Uri,
    val name: String,
    val size: String,
    val date: String,
    val mimeType: String,
    val relativePath: String
)

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FilesScreen(onBack: () -> Unit, initialCategory: String? = null, initialPath: String? = null) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedCategory by remember { mutableStateOf<String?>(initialCategory) }
    var files by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(selectedCategory != null) }
    var isDescending by remember { mutableStateOf(true) }
    var searchQuery by remember { mutableStateOf("") }
    var isSearching by remember { mutableStateOf(false) }
    var fileToDelete by remember { mutableStateOf<FileItem?>(null) }
    var filesToDelete by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var playingAudioFile by remember { mutableStateOf<FileItem?>(null) }
    
    var selectedFiles by remember { mutableStateOf<Set<Uri>>(emptySet()) }
    val isSelectionMode by remember { derivedStateOf { selectedFiles.isNotEmpty() } }

    val lifecycleOwner = LocalLifecycleOwner.current

    val refreshFiles: () -> Unit = {
        if (selectedCategory != null) {
            isLoading = true
            scope.launch(Dispatchers.IO) {
                val loaded = loadFilenestFiles(context, selectedCategory, isDescending)
                withContext(Dispatchers.Main) {
                    files = loaded
                    isLoading = false
                }
            }
        }
    }

    // Async category loading trigger - navigates immediately and queries on Dispatchers.IO
    LaunchedEffect(selectedCategory, isDescending) {
        if (selectedCategory != null) {
            isLoading = true
            withContext(Dispatchers.IO) {
                val loaded = loadFilenestFiles(context, selectedCategory, isDescending)
                withContext(Dispatchers.Main) {
                    files = loaded
                    isLoading = false
                }
            }
        }
    }

    val importLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            uris.forEach { uri ->
                FileUtils.importFile(context, uri) { }
            }
            refreshFiles()
        }
    }

    // Reset search when category changes
    LaunchedEffect(selectedCategory) {
        searchQuery = ""
    }

    // Real-time updates via ContentObserver
    DisposableEffect(Unit) {
        val observer = object : android.database.ContentObserver(android.os.Handler(android.os.Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                refreshFiles()
            }
        }
        context.contentResolver.registerContentObserver(
            MediaStore.Files.getContentUri("external"),
            true,
            observer
        )
        onDispose {
            context.contentResolver.unregisterContentObserver(observer)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshFiles()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)

        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Filter files by selected category
    val categoryFiles = remember(files, selectedCategory) {
        if (selectedCategory == null) emptyList()
        else {
            val folderNameLower = FileUtils.getSavingFolderName(context).lowercase()
            val subfolderLower = when (selectedCategory) {
                "PDF" -> "pdf"
                "Images" -> "images"
                "Music", "Audio" -> "audio"
                "QR" -> "qr"
                else -> selectedCategory?.lowercase() ?: ""
            }
            
            files.filter { file ->
                val relPath = file.relativePath.lowercase().replace("\\", "/").trim('/')
                val segments = relPath.split('/')
                
                segments.contains(folderNameLower) && segments.contains(subfolderLower)
            }
        }
    }

    val filteredFiles = remember(categoryFiles, searchQuery) {
        if (searchQuery.isEmpty()) categoryFiles
        else categoryFiles.filter { 
            it.name.contains(searchQuery, ignoreCase = true) || 
            it.date.contains(searchQuery, ignoreCase = true) 
        }
    }

    val isGalleryView = selectedCategory == "Images"

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    if (isSelectionMode) {
                        Text("${selectedFiles.size} selected", fontWeight = FontWeight.Bold)
                    } else if (isSearching) {
                        TextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            placeholder = { Text("Search by name or date...") },
                            modifier = Modifier.fillMaxWidth(),
                            colors = TextFieldDefaults.colors(
                                focusedContainerColor = Color.Transparent,
                                unfocusedContainerColor = Color.Transparent,
                                disabledContainerColor = Color.Transparent,
                                focusedIndicatorColor = Color.Transparent,
                                unfocusedIndicatorColor = Color.Transparent
                            ),
                            singleLine = true,
                            trailingIcon = {
                                IconButton(onClick = { 
                                    searchQuery = ""
                                    isSearching = false
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = "Close Search")
                                }
                            }
                        )
                    } else {
                        val displayName = selectedCategory ?: "My Files"
                        Text(displayName, fontWeight = FontWeight.Bold)
                    }
                },
                navigationIcon = {
                    if (isSelectionMode) {
                        IconButton(onClick = { selectedFiles = emptySet() }) {
                            Icon(Icons.Default.Close, contentDescription = "Cancel Selection")
                        }
                    } else if (!isSearching) {
                        IconButton(onClick = {
                            if (selectedCategory != null) {
                                selectedCategory = null
                            } else {
                                onBack()
                            }
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                },
                actions = {
                    if (isSelectionMode) {
                        IconButton(onClick = {
                            if (selectedFiles.size == filteredFiles.size) {
                                selectedFiles = emptySet()
                            } else {
                                selectedFiles = filteredFiles.map { it.uri }.toSet()
                            }
                        }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "Select All")
                        }
                        IconButton(onClick = {
                            val selectedItems = files.filter { it.uri in selectedFiles }
                            if (selectedItems.isNotEmpty()) {
                                shareFiles(context, selectedItems)
                            }
                        }) {
                            Icon(imageVector = Icons.Rounded.Share, contentDescription = "Share Selected")
                        }

                        IconButton(onClick = {
                            val selectedUris = selectedFiles.toList()
                            if (selectedUris.isNotEmpty()) {
                                val firstFile = files.find { it.uri == selectedUris[0] }
                                val mimeType = if (selectedFiles.size == 1) firstFile?.mimeType ?: "*/*" else "*/*"
                                FileUtils.uploadToGoogleDrive(context, null, selectedUris, mimeType)
                            }
                        }) {
                            Icon(imageVector = Icons.Rounded.CloudUpload, contentDescription = "Upload Selected")
                        }

                        IconButton(onClick = {
                            val selectedItems = files.filter { it.uri in selectedFiles }
                            if (selectedItems.isNotEmpty()) {
                                if (selectedItems.size == 1) {
                                    fileToDelete = selectedItems[0]
                                } else {
                                    filesToDelete = selectedItems
                                }
                            }
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Delete Selected", tint = Color.Red)
                        }
                    } else if (selectedCategory != null && !isSearching) {
                        if (selectedCategory == "UserProducedDocuments") {
                            IconButton(onClick = {
                                importLauncher.launch(arrayOf("*/*"))
                            }) {
                                Icon(Icons.Default.Add, contentDescription = "Import File")
                            }
                        }
                        IconButton(onClick = { isSearching = true }) {
                            Icon(Icons.Default.Search, contentDescription = "Search")
                        }
                        IconButton(onClick = { isDescending = !isDescending }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = "Sort by Date",
                                modifier = Modifier.size(28.dp),
                                tint = if (isDescending) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onBackground
                            )
                        }
                    } else if (selectedCategory == null) {
                        var showMenu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { showMenu = true }) {
                                Icon(
                                    Icons.Default.MoreVert,
                                    contentDescription = "More",
                                    tint = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            DropdownMenu(
                                expanded = showMenu,
                                onDismissRequest = { showMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Refresh Files") },
                                    leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                    onClick = {
                                        showMenu = false
                                        FileUtils.consolidateFiles(context)
                                        refreshFiles()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("User Produced Documents") },
                                    leadingIcon = { 
                                        Icon(
                                            imageVector = Icons.Rounded.Folder,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        ) 
                                    },
                                    onClick = {
                                        showMenu = false
                                        openFolderInFileManager(context, "UserProducedDocuments")
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Bug Reports") },
                                    leadingIcon = { 
                                        Icon(
                                            imageVector = Icons.Rounded.Settings,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp),
                                            tint = MaterialTheme.colorScheme.primary
                                        ) 
                                    },
                                    onClick = {
                                        showMenu = false
                                        openFolderInFileManager(context, "BugReport")
                                    }
                                )
                            }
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
        if (selectedCategory == null) {
            FolderSelectionScreen(innerPadding) { category ->
                // Instant navigation into category screen
                isLoading = true
                selectedCategory = category
                searchQuery = ""
                isSearching = false
            }
        } else {
            if (isLoading) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    ContainedLoadingIndicator()
                }
            } else if (filteredFiles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(80.dp),
                            tint = Color.Gray.copy(alpha = 0.5f)
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Text(
                            text = if (searchQuery.isEmpty()) "No files found" else "No matching files found",
                            color = Color.Gray
                        )
                    }
                }
            } else if (isGalleryView) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(filteredFiles) { item ->
                        ImageGalleryItem(
                            file = item,
                            isSelected = item.uri in selectedFiles,
                            onClick = {
                                if (isSelectionMode) {
                                    selectedFiles = if (item.uri in selectedFiles) {
                                        selectedFiles - item.uri
                                    } else {
                                        selectedFiles + item.uri
                                    }
                                } else {
                                    val intent = Intent(context, ViewImageActivity::class.java).apply {
                                        putExtra(Intent.EXTRA_STREAM, item.uri)
                                    }
                                    context.startActivity(intent)
                                }
                            },
                            onLongClick = {
                                if (!isSelectionMode) {
                                    selectedFiles = setOf(item.uri)
                                }
                            }
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(filteredFiles) { item ->
                        FileCard(
                            file = item,
                            isSelected = item.uri in selectedFiles,
                            onClick = {
                                if (isSelectionMode) {
                                    selectedFiles = if (item.uri in selectedFiles) {
                                        selectedFiles - item.uri
                                    } else {
                                        selectedFiles + item.uri
                                    }
                                } else {
                                    val isAudio = item.mimeType.contains("audio") ||
                                            item.name.lowercase().endsWith(".mp3") ||
                                            item.name.lowercase().endsWith(".wav") ||
                                            item.name.lowercase().endsWith(".m4a") ||
                                            item.name.lowercase().endsWith(".aac") ||
                                            item.name.lowercase().endsWith(".flac") ||
                                            item.name.lowercase().endsWith(".ogg")

                                    if (isAudio) {
                                        playingAudioFile = item
                                    } else if (item.mimeType.contains("pdf")) {
                                        val intent = Intent(context, ViewPdfActivity::class.java).apply {
                                            putExtra(Intent.EXTRA_STREAM, item.uri)
                                        }
                                        context.startActivity(intent)
                                    } else if (item.mimeType.contains("image")) {
                                        val intent = Intent(context, ViewImageActivity::class.java).apply {
                                            putExtra(Intent.EXTRA_STREAM, item.uri)
                                        }
                                        context.startActivity(intent)
                                    } else {
                                        val intent = Intent(Intent.ACTION_VIEW).apply {
                                            setDataAndType(item.uri, item.mimeType)
                                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                        }
                                        context.startActivity(Intent.createChooser(intent, "Open File"))
                                    }
                                }
                            },
                            onLongClick = {
                                if (!isSelectionMode) {
                                    selectedFiles = setOf(item.uri)
                                }
                            },
                            onDelete = {
                                fileToDelete = item
                            }
                        )
                    }
                }
            }
        }
    }

    fileToDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { fileToDelete = null },
            title = { Text("Delete File") },
            text = { Text("Are you sure you want to delete '${file.name}'? This action cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        val deleted = FileUtils.deleteFile(context, file.uri)
                        if (deleted) {
                            android.widget.Toast.makeText(context, "File deleted successfully", android.widget.Toast.LENGTH_SHORT).show()
                            refreshFiles()
                        } else {
                            android.widget.Toast.makeText(context, "Could not delete file", android.widget.Toast.LENGTH_SHORT).show()
                        }
                        fileToDelete = null
                    }
                ) {
                    Text("Delete", color = Color.Red)
                }
            },
            dismissButton = {
                TextButton(onClick = { fileToDelete = null }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (filesToDelete.isNotEmpty()) {
        AlertDialog(
            onDismissRequest = { filesToDelete = emptyList() },
            title = { Text("Delete Files") },
            text = { Text("Are you sure you want to delete ${filesToDelete.size} files? This action cannot be undone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        var count = 0
                        filesToDelete.forEach { file ->
                            if (FileUtils.deleteFile(context, file.uri)) {
                                count++
                            }
                        }
                        selectedFiles = emptySet()
                        refreshFiles()
                        if (count > 0) {
                            android.widget.Toast.makeText(context, "$count file(s) deleted successfully", android.widget.Toast.LENGTH_SHORT).show()
                        } else {
                            android.widget.Toast.makeText(context, "Could not delete files", android.widget.Toast.LENGTH_SHORT).show()
                        }
                        filesToDelete = emptyList()
                    }
                ) {
                    Text("Delete All", color = Color.Red)
                }
            },
            dismissButton = {
                TextButton(onClick = { filesToDelete = emptyList() }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (playingAudioFile != null) {
        AudioPlayerDialog(
            file = playingAudioFile!!,
            onDismiss = { playingAudioFile = null }
        )
    }
}

@Composable
fun FolderSelectionScreen(paddingValues: PaddingValues, onCategorySelect: (String) -> Unit) {
    val categories = listOf(
        CategoryItem("PDF", Icons.Rounded.PictureAsPdf, Color(0xFFFF5252)),
        CategoryItem("Images", Icons.Rounded.Image, Color(0xFF2196F3)),
        CategoryItem("Music", Icons.Rounded.MusicNote, Color(0xFF9C27B0)),
        CategoryItem("QR", Icons.Rounded.QrCode2, Color(0xFF4CAF50))
    )

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(paddingValues),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        items(categories) { category ->
            FolderCard(category) {
                onCategorySelect(category.name)
            }
        }
    }
}

data class CategoryItem(val name: String, val icon: ImageVector, val color: Color)

@Composable
fun FolderCard(category: CategoryItem, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(50.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(category.color.copy(alpha = 0.15f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = category.icon,
                    contentDescription = null,
                    tint = category.color,
                    modifier = Modifier.size(28.dp)
                )
            }
            
            Spacer(modifier = Modifier.width(20.dp))
            
            Column {
                Text(
                    text = category.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "View all ${category.name.lowercase()} files",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            
            Spacer(modifier = Modifier.weight(1f))
            
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
fun SubFolderCard(name: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Rounded.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.weight(1f))
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ImageGalleryItem(file: FileItem, isSelected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = coil.compose.rememberAsyncImagePainter(
                model = coil.request.ImageRequest.Builder(LocalContext.current)
                    .data(file.uri)
                    .size(coil.size.Size.ORIGINAL)
                    .crossfade(true)
                    .build()
            ),
            contentDescription = null,
            modifier = Modifier.fillMaxSize(),
            contentScale = ContentScale.Crop
        )

        val extension = remember(file.name) { file.name.substringAfterLast('.', "").uppercase() }
        if (extension in listOf("PNG", "JPG", "JPEG", "WEBP")) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color.Black.copy(alpha = 0.6f))
                    .padding(horizontal = 4.dp, vertical = 2.dp)
            ) {
                Text(
                    text = if (extension == "JPEG") "JPG" else extension,
                    color = Color.White,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        
        if (isSelected) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.3f))
                    .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(12.dp))
            )
            Icon(
                imageVector = Icons.Default.CheckCircle,
                contentDescription = "Selected",
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .background(Color.White, CircleShape)
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun FileCard(file: FileItem, isSelected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            ),
        shape = RoundedCornerShape(16.dp),
        color = if (isSelected) 
            MaterialTheme.colorScheme.primaryContainer 
        else 
            MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val isPdf = file.mimeType.contains("pdf")
            val iconVector = when {
                isPdf -> Icons.Rounded.PictureAsPdf
                file.mimeType.contains("image") -> Icons.Rounded.Image
                file.mimeType.contains("audio") -> Icons.Rounded.MusicNote
                file.mimeType.contains("video") -> Icons.Rounded.Videocam
                else -> Icons.AutoMirrored.Rounded.InsertDriveFile
            }

            val iconTint = when {
                isPdf -> Color(0xFFFF5252)
                file.mimeType.contains("image") -> MaterialTheme.colorScheme.primary
                file.mimeType.contains("audio") -> MaterialTheme.colorScheme.primary
                file.mimeType.contains("video") -> MaterialTheme.colorScheme.primary
                else -> MaterialTheme.colorScheme.onSurfaceVariant
            }
            
            Box(contentAlignment = Alignment.BottomEnd) {
                Icon(
                    imageVector = iconVector,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = iconTint
                )
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp).background(MaterialTheme.colorScheme.primary, RoundedCornerShape(4.dp)),
                        tint = Color.White
                    )
                }
            }
            
            Spacer(modifier = Modifier.width(16.dp))
            
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = file.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1
                )
                Row {
                    Text(text = file.date, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(text = file.size, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            if (!isSelected) {
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = "Delete",
                        modifier = Modifier.size(24.dp),
                        tint = Color.Red.copy(alpha = 0.7f)
                    )
                }

                IconButton(onClick = {
                    shareFiles(context, listOf(file))
                }) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share",
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

private fun loadFilenestFiles(context: android.content.Context, category: String? = null, isDescending: Boolean = true): List<FileItem> {
    val fileList = mutableListOf<Triple<FileItem, Long, String>>()
    
    // 1. Try to load from Custom Saving URI (SAF)
    val customUri = FileUtils.getSavingFolderUri(context)
    if (customUri != null) {
        try {
            val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, customUri)
            if (root != null && root.exists()) {
                val folderName = FileUtils.getSavingFolderName(context)
                
                val subfoldersToSearch = if (category == null) {
                    listOf("PDF", "Images", "Audio", "QR", "UserProducedDocuments", "BugReport")
                } else {
                    when (category) {
                        "PDF" -> listOf("PDF")
                        "Images" -> listOf("Images")
                        "Music", "Audio" -> listOf("Audio")
                        "QR" -> listOf("QR")
                        "User Produced Documents" -> listOf("UserProducedDocuments")
                        else -> listOf(category)
                    }
                }

                subfoldersToSearch.forEach { subName ->
                    val targetDir = root.findFile(subName)
                    targetDir?.listFiles()?.forEach { file ->
                        if (file.isFile) {
                            val item = FileItem(
                                uri = file.uri,
                                name = file.name ?: "Unknown",
                                size = formatFileSize(file.length()),
                                date = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date(file.lastModified())),
                                mimeType = file.type ?: "*/*",
                                relativePath = "$folderName/$subName"
                            )
                            fileList.add(Triple(item, file.lastModified(), file.name ?: ""))
                        }
                    }
                }
                
                val sorted = if (isDescending) {
                    fileList.sortedByDescending { it.second }
                } else {
                    fileList.sortedBy { it.second }
                }
                return sorted.map { it.first }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    // 2. Fallback to MediaStore
    val finalItems = mutableListOf<Triple<FileItem, Long, String>>()
    val projection = arrayOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.Files.FileColumns.DISPLAY_NAME,
        MediaStore.Files.FileColumns.SIZE,
        MediaStore.Files.FileColumns.DATE_ADDED,
        MediaStore.Files.FileColumns.MIME_TYPE,
        MediaStore.Files.FileColumns.RELATIVE_PATH
    )

    val folderName = FileUtils.getSavingFolderName(context)
    val selection = "${MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ?"
    val selectionArgs = arrayOf("%$folderName%")

    context.contentResolver.query(
        MediaStore.Files.getContentUri("external"),
        projection,
        selection,
        selectionArgs,
        null
    )?.use { cursor ->
        val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
        val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
        val sizeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
        val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
        val mimeColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
        val pathColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.RELATIVE_PATH)

        while (cursor.moveToNext()) {
            val id = cursor.getLong(idColumn)
            val name = cursor.getString(nameColumn) ?: ""
            val size = cursor.getLong(sizeColumn)
            val date = cursor.getLong(dateColumn)
            val mimeType = cursor.getString(mimeColumn) ?: ""
            val relativePath = cursor.getString(pathColumn) ?: ""
            
            val contentUri = ContentUris.withAppendedId(
                MediaStore.Files.getContentUri("external"),
                id
            )
            
            val item = FileItem(
                uri = contentUri,
                name = name,
                size = formatFileSize(size),
                date = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault()).format(Date(date * 1000)),
                mimeType = mimeType,
                relativePath = relativePath
            )
            finalItems.add(Triple(item, date, name))
        }
    }
    
    val sorted = if (isDescending) {
        finalItems.sortedByDescending { it.second }
    } else {
        finalItems.sortedBy { it.second }
    }
    return sorted.map { it.first }
}

private fun openFolderInFileManager(context: Context, subfolder: String) {
    try {
        val folderName = FileUtils.getSavingFolderName(context)
        val customUriString = FileUtils.getSavingFolderUri(context)?.toString() ?: ""
        
        var internalPath = if (customUriString.isNotEmpty()) {
            val decoded = Uri.decode(customUriString)
            val treeId = decoded.substringAfter("tree/", "")
            if (treeId.contains(":")) {
                treeId.replace("/", "%2F") + "%2F" + subfolder
            } else {
                "primary:Documents%2F$folderName%2F$subfolder"
            }
        } else {
            "primary:Documents%2F$folderName%2F$subfolder"
        }

        val uri = Uri.parse("content://com.android.externalstorage.documents/document/$internalPath")
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "vnd.android.document/directory")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (e: Exception) {
        try {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                val uri = Uri.parse("content://com.android.externalstorage.documents/root/primary")
                setDataAndType(uri, "vnd.android.document/root")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (ex: Exception) {
            android.widget.Toast.makeText(context, "Could not open file explorer", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
fun AudioPlayerDialog(file: FileItem, onDismiss: () -> Unit) {
    val context = LocalContext.current
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosition by remember { mutableFloatStateOf(0f) }
    var duration by remember { mutableFloatStateOf(0f) }

    val mediaPlayer = remember {
        android.media.MediaPlayer().apply {
            try {
                setDataSource(context, file.uri)
                prepare()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    DisposableEffect(Unit) {
        duration = mediaPlayer.duration.toFloat().coerceAtLeast(1f)
        mediaPlayer.setOnCompletionListener {
            isPlaying = false
            currentPosition = 0f
            try { mediaPlayer.seekTo(0) } catch (e: Exception) {}
        }

        mediaPlayer.start()
        isPlaying = true

        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        val updateRunnable = object : Runnable {
            override fun run() {
                try {
                    val playing = mediaPlayer.isPlaying
                    isPlaying = playing
                    if (playing) {
                        currentPosition = mediaPlayer.currentPosition.toFloat()
                    }
                    handler.postDelayed(this, 100)
                } catch (e: Exception) {
                    isPlaying = false
                }
            }
        }
        handler.post(updateRunnable)

        onDispose {
            handler.removeCallbacks(updateRunnable)
            try {
                if (mediaPlayer.isPlaying) mediaPlayer.stop()
                mediaPlayer.release()
            } catch (e: Exception) {}
        }
    }

    fun openInSystemPlayer() {
        try {
            if (mediaPlayer.isPlaying) {
                mediaPlayer.pause()
                isPlaying = false
            }
        } catch (e: Exception) {}

        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(file.uri, if (file.mimeType.isNotBlank() && file.mimeType != "*/*") file.mimeType else "audio/*")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(Intent.createChooser(intent, "Open Audio With"))
        } catch (e: Exception) {
            android.widget.Toast.makeText(context, "No music player found", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = file.name,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { openInSystemPlayer() }) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = "Open in External Music Player",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
        },
        text = {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .clickable { openInSystemPlayer() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MusicNote,
                        contentDescription = "Play in System Player",
                        modifier = Modifier.size(40.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }

                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Tap music icon to open in system player",
                    fontSize = 11.sp,
                    color = Color.Gray
                )

                Spacer(modifier = Modifier.height(16.dp))

                Slider(
                    value = currentPosition.coerceIn(0f, duration),
                    onValueChange = { pos ->
                        currentPosition = pos
                        try { mediaPlayer.seekTo(pos.toInt()) } catch (e: Exception) {}
                    },
                    valueRange = 0f..duration,
                    modifier = Modifier.fillMaxWidth()
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(formatMs(currentPosition.toLong()), fontSize = 12.sp, color = Color.Gray)
                    Text(formatMs(duration.toLong()), fontSize = 12.sp, color = Color.Gray)
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = {
                        val target = (currentPosition - 10000f).coerceAtLeast(0f)
                        currentPosition = target
                        try { mediaPlayer.seekTo(target.toInt()) } catch (e: Exception) {}
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Replay10,
                            contentDescription = "Rewind 10s",
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            try {
                                if (mediaPlayer.isPlaying) {
                                    mediaPlayer.pause()
                                    isPlaying = false
                                } else {
                                    if (currentPosition >= duration - 500f) {
                                        mediaPlayer.seekTo(0)
                                        currentPosition = 0f
                                    }
                                    mediaPlayer.start()
                                    isPlaying = true
                                }
                            } catch (e: Exception) {}
                        },
                        modifier = Modifier
                            .size(56.dp)
                            .background(MaterialTheme.colorScheme.primary, CircleShape)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                            contentDescription = if (isPlaying) "Pause" else "Play",
                            tint = Color.White,
                            modifier = Modifier.size(32.dp)
                        )
                    }

                    IconButton(onClick = {
                        val target = (currentPosition + 10000f).coerceAtMost(duration)
                        currentPosition = target
                        try { mediaPlayer.seekTo(target.toInt()) } catch (e: Exception) {}
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.Forward10,
                            contentDescription = "Forward 10s",
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close")
            }
        }
    )
}

fun formatMs(ms: Long): String {
    val totalSec = ms / 1000
    val min = totalSec / 60
    val sec = totalSec % 60
    return String.format(Locale.getDefault(), "%02d:%02d", min, sec)
}

private fun formatFileSize(size: Long): String {
    if (size <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    val digitGroups = (Math.log10(size.toDouble()) / Math.log10(1024.0)).toInt()
    return String.format(Locale.getDefault(), "%.1f %s", size / Math.pow(1024.0, digitGroups.toDouble()), units[digitGroups])
}

fun getShareableUri(context: Context, file: FileItem): Uri {
    val uriString = file.uri.toString()
    val path = file.uri.path ?: ""
    val isMediaFile = path.contains("Android/media", ignoreCase = true) ||
            file.relativePath.contains("Android/media", ignoreCase = true) ||
            uriString.contains("Android/media", ignoreCase = true) ||
            file.uri.scheme == "file"

    if (isMediaFile) {
        val targetFile = when {
            file.uri.scheme == "file" && path.isNotBlank() -> java.io.File(path)
            else -> {
                val mediaDirs = context.getExternalMediaDirs()
                val baseDir = mediaDirs.firstOrNull() ?: java.io.File("/storage/emulated/0/Android/media/${context.packageName}")
                java.io.File(baseDir, file.name)
            }
        }
        if (targetFile.exists()) {
            try {
                return androidx.core.content.FileProvider.getUriForFile(
                    context,
                    "${context.packageName}.fileprovider",
                    targetFile
                )
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
    return file.uri
}

fun shareFiles(context: Context, items: List<FileItem>) {
    if (items.isEmpty()) return
    val shareUris = items.map { getShareableUri(context, it) }
    val mimeType = if (items.all { it.mimeType == items[0].mimeType && it.mimeType.isNotBlank() }) items[0].mimeType else "*/*"
    
    val shareIntent = if (shareUris.size == 1) {
        val uri = shareUris[0]
        Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = android.content.ClipData.newRawUri(items[0].name, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    } else {
        val clipData = android.content.ClipData.newRawUri("Shared Files", shareUris[0])
        for (i in 1 until shareUris.size) {
            clipData.addItem(android.content.ClipData.Item(shareUris[i]))
        }
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = mimeType
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(shareUris))
            this.clipData = clipData
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    val chooser = Intent.createChooser(shareIntent, if (shareUris.size == 1) "Share File" else "Share Files").apply {
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(chooser)
}
