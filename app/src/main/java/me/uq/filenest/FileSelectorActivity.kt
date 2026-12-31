@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import android.content.Context
import android.app.Activity
import android.content.ContentResolver
import android.content.ContentUris
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.rounded.NoteAdd
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import java.text.SimpleDateFormat
import java.util.*

data class MediaItem(
    val uri: Uri,
    val dateAdded: Long,
    val name: String
)

enum class SortBy {
    DATE_ADDED, DISPLAY_NAME
}

class FileSelectorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        
        val mimeType = intent.getStringExtra("MIME_TYPE") ?: "image/*"
        val targetActivity = intent.getStringExtra("TARGET_ACTIVITY")
        val allowMultiple = intent.getBooleanExtra("ALLOW_MULTIPLE", true)
        
        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            FilenestTheme(themeMode = themeMode) {
                FileSelectorScreen(
                    mimeType = mimeType,
                    allowMultiple = allowMultiple,
                    onFilesSelected = { selectedUris ->
                        if (targetActivity != null) {
                            try {
                                val targetClass = Class.forName(targetActivity)
                                val launchIntent = Intent(this, targetClass).apply {
                                    if (selectedUris.size == 1) {
                                        putExtra(Intent.EXTRA_STREAM, selectedUris[0])
                                    } else {
                                        putParcelableArrayListExtra("INITIAL_URIS", ArrayList(selectedUris))
                                    }
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                startActivity(launchIntent)
                                finish()
                                return@FileSelectorScreen
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }

                        val resultIntent = android.content.Intent().apply {
                            putParcelableArrayListExtra("SELECTED_URIS", ArrayList(selectedUris))
                            if (selectedUris.isNotEmpty()) {
                                clipData = android.content.ClipData.newRawUri("Selected Files", selectedUris[0])
                                for (i in 1 until selectedUris.size) {
                                    clipData?.addItem(android.content.ClipData.Item(selectedUris[i]))
                                }
                            }
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        setResult(RESULT_OK, resultIntent)
                        finish()
                    },
                    onBack = { finish() }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FileSelectorScreen(
    mimeType: String,
    allowMultiple: Boolean = true,
    onFilesSelected: (List<Uri>) -> Unit,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    
    var mediaItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val selectedUris = remember { mutableStateListOf<Uri>() }
    
    var isLoading by remember { mutableStateOf(false) }
    var offset by remember { mutableStateOf(0) }
    var endOfPaginationReached by remember { mutableStateOf(false) }
    
    var sortBy by remember { mutableStateOf(SortBy.DATE_ADDED) }
    var isAscending by remember { mutableStateOf(false) }
    var startDateLimit by remember { mutableStateOf<Long?>(null) }

    val pageSize = 50
    val firstBatchSize = 25
    val gridState = rememberLazyGridState()

    val systemPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
        onResult = { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                val uris = mutableListOf<Uri>()
                result.data?.let { data ->
                    data.data?.let { uris.add(it) }
                    data.clipData?.let { clipData ->
                        for (i in 0 until clipData.itemCount) {
                            uris.add(clipData.getItemAt(i).uri)
                        }
                    }
                }
                if (uris.isNotEmpty()) {
                    scope.launch(Dispatchers.IO) {
                        val cachedUris = uris.distinct().map { FileUtils.copyUriToCache(context, it) }
                        withContext(Dispatchers.Main) {
                            onFilesSelected(cachedUris)
                        }
                    }
                }
            }
        }
    )

    fun launchSystemPicker() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, allowMultiple)
            if (mimeType.contains(",")) {
                type = "*/*"
                putExtra(Intent.EXTRA_MIME_TYPES, mimeType.split(",").map { it.trim() }.toTypedArray())
            } else {
                type = mimeType
            }
        }
        systemPickerLauncher.launch(intent)
    }

    // Handle partial access or system picker only mode
    val prefs = remember { context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE) }
    val useSystemPickerOnly = remember { prefs.getBoolean("use_system_picker_only", false) }

    val hasFullStoragePermission = false
    val forceSystemPicker = true
    val isPartialAccess = false

    var hasAutoLaunched by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(forceSystemPicker, isPartialAccess) {
        if ((forceSystemPicker || isPartialAccess) && !hasAutoLaunched) {
            hasAutoLaunched = true
            launchSystemPicker()
        }
    }

    fun loadMoreItems(reset: Boolean = false) {
        if (isLoading || (endOfPaginationReached && !reset)) return
        
        isLoading = true
        scope.launch {
            val currentOffset = if (reset) 0 else offset
            val limit = if (reset) firstBatchSize else pageSize
            
            val newItems = withContext(Dispatchers.IO) {
                loadMedia(context, mimeType, limit, currentOffset, sortBy, isAscending, startDateLimit)
            }
            
            if (reset) {
                mediaItems = newItems
            } else {
                mediaItems = mediaItems + newItems
            }
            offset = currentOffset + newItems.size
            if (newItems.size < limit) {
                endOfPaginationReached = true
            }
            isLoading = false

            // After first batch, immediately load more in the background to fill the screen/buffer
            if (reset && !endOfPaginationReached) {
                loadMoreItems(reset = false)
            }
        }
    }

    LaunchedEffect(sortBy, isAscending, startDateLimit) {
        endOfPaginationReached = false
        loadMoreItems(reset = true)
    }

    val flatListWithHeaders = remember(mediaItems) {
        val list = mutableListOf<Any>()
        val grouped = mediaItems.groupBy { item ->
            val date = Date(item.dateAdded * 1000)
            SimpleDateFormat("MMMM dd, yyyy", Locale.getDefault()).format(date)
        }
        grouped.forEach { (date, items) ->
            list.add(date)
            list.addAll(items)
        }
        list
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    val titleText = when {
                        mimeType.contains("application/pdf") -> "Select PDF"
                        mimeType.contains("video/") -> "Select Videos"
                        else -> "Select Images"
                    }
                    Text(titleText, fontWeight = FontWeight.Bold)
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
                    IconButton(onClick = { launchSystemPicker() }) {
                        Icon(imageVector = Icons.Rounded.NoteAdd, contentDescription = "Select from device", modifier = Modifier.size(24.dp))
                    }

                    IconButton(onClick = {
                        val calendar = Calendar.getInstance()
                        val datePickerDialog = android.app.DatePickerDialog(
                            context,
                            { _, year, month, dayOfMonth ->
                                val selectedCalendar = Calendar.getInstance()
                                selectedCalendar.set(year, month, dayOfMonth, 23, 59, 59)
                                startDateLimit = selectedCalendar.timeInMillis / 1000
                            },
                            calendar.get(Calendar.YEAR),
                            calendar.get(Calendar.MONTH),
                            calendar.get(Calendar.DAY_OF_MONTH)
                        )
                        datePickerDialog.show()
                    }) {
                        Icon(Icons.Default.DateRange, contentDescription = "Jump to Date")
                    }
                    
                    var showSortMenu by remember { mutableStateOf(false) }
                    Box {
                        IconButton(onClick = { showSortMenu = true }) {
                            Icon(Icons.Default.Sort, contentDescription = "Sort")
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Date (Newest first)") },
                                onClick = { sortBy = SortBy.DATE_ADDED; isAscending = false; showSortMenu = false; startDateLimit = null }
                            )
                            DropdownMenuItem(
                                text = { Text("Date (Oldest first)") },
                                onClick = { sortBy = SortBy.DATE_ADDED; isAscending = true; showSortMenu = false; startDateLimit = null }
                            )
                            DropdownMenuItem(
                                text = { Text("Name (A-Z)") },
                                onClick = { sortBy = SortBy.DISPLAY_NAME; isAscending = true; showSortMenu = false; startDateLimit = null }
                            )
                            DropdownMenuItem(
                                text = { Text("Name (Z-A)") },
                                onClick = { sortBy = SortBy.DISPLAY_NAME; isAscending = false; showSortMenu = false; startDateLimit = null }
                            )
                        }
                    }

                    if (selectedUris.isNotEmpty()) {
                        TextButton(onClick = { onFilesSelected(selectedUris.toList()) }) {
                            Text("Done (${selectedUris.size})", fontWeight = FontWeight.Bold)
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
        if (mediaItems.isEmpty() && isLoading) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                ContainedLoadingIndicator()
            }
        } else if (mediaItems.isEmpty() && !isLoading) {
             Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                val emptyText = when {
                    mimeType.contains("application/pdf") -> "No PDFs found"
                    mimeType.contains("video/") -> "No videos found"
                    else -> "No images found"
                }
                Text(emptyText)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 100.dp),
                state = gridState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(4.dp),
                contentPadding = PaddingValues(4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                itemsIndexed(
                    items = flatListWithHeaders,
                    span = { _, item ->
                        if (item is String) GridItemSpan(maxLineSpan) else GridItemSpan(1)
                    }
                ) { index, item ->
                    if (item is String) {
                        Text(
                            text = item,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(8.dp).padding(top = 8.dp)
                        )
                    } else if (item is MediaItem) {
                        // Pagination check: if 20 items left in the flat list
                        if (index >= flatListWithHeaders.size - 20) {
                            LaunchedEffect(flatListWithHeaders.size) {
                                loadMoreItems()
                            }
                        }
                        
                        val isSelected = selectedUris.contains(item.uri)
                        val isPdf = mimeType == "application/pdf"
                        
                        Box(
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    if (isSelected) {
                                        selectedUris.remove(item.uri)
                                    } else {
                                        if (!allowMultiple) {
                                            selectedUris.clear()
                                        }
                                        selectedUris.add(item.uri)
                                        if (!allowMultiple) {
                                            onFilesSelected(listOf(item.uri))
                                        }
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            if (isPdf) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(MaterialTheme.colorScheme.surfaceVariant),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PictureAsPdf,
                                        contentDescription = null,
                                        modifier = Modifier.size(40.dp),
                                        tint = Color(0xFFFF5252)
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = item.name,
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                }
                            } else {
                                coil.compose.AsyncImage(
                                    model = coil.request.ImageRequest.Builder(context)
                                        .data(item.uri)
                                        .size(coil.size.Size.ORIGINAL)
                                        .crossfade(true)
                                        .build(),
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = ContentScale.Crop
                                )
                            }
                            
                            if (isSelected) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(Color.Black.copy(alpha = 0.3f))
                                        .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(8.dp))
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
                }
                
                if (isLoading && mediaItems.isNotEmpty()) {
                    item(span = { GridItemSpan(maxLineSpan) }) {
                        Box(modifier = Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                            ContainedLoadingIndicator(modifier = Modifier.size(24.dp))
                        }
                    }
                }
            }
        }
    }
}

private fun loadMedia(
    context: android.content.Context,
    mimeType: String,
    limit: Int,
    offset: Int,
    sortBy: SortBy,
    isAscending: Boolean,
    startDateLimit: Long? = null
): List<MediaItem> {
    val itemList = mutableListOf<MediaItem>()
    
    val contentUri = MediaStore.Files.getContentUri("external")

    val projection = arrayOf(
        MediaStore.Files.FileColumns._ID,
        MediaStore.Files.FileColumns.DATE_ADDED,
        MediaStore.Files.FileColumns.DISPLAY_NAME,
        MediaStore.Files.FileColumns.MIME_TYPE
    )
    
    val sortField = if (sortBy == SortBy.DATE_ADDED) MediaStore.Files.FileColumns.DATE_ADDED else MediaStore.Files.FileColumns.DISPLAY_NAME

    val selectionParts = mutableListOf<String>()
    val selectionArgs = mutableListOf<String>()

    if (mimeType.contains(",")) {
        val types = mimeType.split(",").map { it.trim() }
        val subParts = mutableListOf<String>()
        types.forEach { type ->
            if (type.contains("*")) {
                subParts.add("${MediaStore.Files.FileColumns.MIME_TYPE} LIKE ?")
                selectionArgs.add(type.replace("*", "%"))
            } else {
                subParts.add("${MediaStore.Files.FileColumns.MIME_TYPE} = ?")
                selectionArgs.add(type)
            }
        }
        if (subParts.isNotEmpty()) {
            selectionParts.add("(${subParts.joinToString(" OR ")})")
        }
    } else {
        if (mimeType.contains("*")) {
            selectionParts.add("${MediaStore.Files.FileColumns.MIME_TYPE} LIKE ?")
            selectionArgs.add(mimeType.replace("*", "%"))
        } else {
            selectionParts.add("${MediaStore.Files.FileColumns.MIME_TYPE} = ?")
            selectionArgs.add(mimeType)
        }
    }

    if (startDateLimit != null) {
        if (isAscending) {
            selectionParts.add("${MediaStore.Files.FileColumns.DATE_ADDED} >= ?")
        } else {
            selectionParts.add("${MediaStore.Files.FileColumns.DATE_ADDED} <= ?")
        }
        selectionArgs.add(startDateLimit.toString())
    }

    val selection = if (selectionParts.isEmpty()) null else selectionParts.joinToString(" AND ")
    val finalSelectionArgs = if (selectionArgs.isEmpty()) null else selectionArgs.toTypedArray()

    val sortOrder = "$sortField ${if (isAscending) "ASC" else "DESC"}"

    val queryArgs = Bundle().apply {
        putString(ContentResolver.QUERY_ARG_SQL_SELECTION, selection)
        putStringArray(ContentResolver.QUERY_ARG_SQL_SELECTION_ARGS, finalSelectionArgs)
        putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, sortOrder)
        putInt(ContentResolver.QUERY_ARG_OFFSET, offset)
        putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
    }

    try {
        context.contentResolver.query(
            contentUri,
            projection,
            queryArgs,
            null
        )?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val dateColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DATE_ADDED)
            val nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColumn)
                val date = cursor.getLong(dateColumn)
                val name = cursor.getString(nameColumn) ?: ""
                val itemUri = ContentUris.withAppendedId(contentUri, id)
                itemList.add(MediaItem(itemUri, date, name))
            }
        }
    } catch (e: Exception) {
        e.printStackTrace()
    }
    return itemList
}
