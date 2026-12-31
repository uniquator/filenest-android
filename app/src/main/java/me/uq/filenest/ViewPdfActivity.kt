@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.app.Activity
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.CallSplit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Reorder
import androidx.compose.material.icons.rounded.Share
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.itextpdf.text.pdf.parser.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class ViewPdfActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val extracted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
        } ?: intent.data ?: FileUtils.extractUrisFromIntent(intent).firstOrNull()

        if (extracted == null) {
            finish()
            return
        }
        val uri = extracted
        
        val fromSharesheet = intent.getBooleanExtra("FROM_SHARESHEET", false)
        
        enableEdgeToEdge()
        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            FilenestTheme(themeMode = themeMode) {
                ViewPdfScreen(uri, onBack = { finish() }, fromSharesheet = fromSharesheet)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewPdfScreen(uri: Uri, onBack: () -> Unit, fromSharesheet: Boolean = false) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pageCount by remember { mutableIntStateOf(0) }
    val bitmapCache = remember { ConcurrentHashMap<Int, Bitmap>() }
    var pdfRenderer by remember { mutableStateOf<PdfRenderer?>(null) }
    var pfd by remember { mutableStateOf<ParcelFileDescriptor?>(null) }
    var showToolDialog by remember { mutableStateOf(false) }
    var showMenu by remember { mutableStateOf(false) }

    var isProtected by remember { mutableStateOf(false) }
    var showPasswordDialog by remember { mutableStateOf(false) }
    var isDecrypting by remember { mutableStateOf(false) }
    var decryptedUri by remember { mutableStateOf<Uri?>(null) }
    var currentUri by remember { mutableStateOf(uri) }
    
    var showAboutDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()

    var showPermissionModal by remember { mutableStateOf(false) }
    var isPermanentDenial by remember { mutableStateOf(false) }
    var missingPermissionsList by remember { mutableStateOf<List<String>>(emptyList()) }

    val loadPdf: suspend (Uri) -> Unit = { targetUri ->
        withContext(Dispatchers.IO) {
            try {
                pfd?.close()
                pdfRenderer?.close()
                bitmapCache.values.forEach { it.recycle() }
                bitmapCache.clear()

                val parcelFileDescriptor = FileUtils.openFileDescriptor(context, targetUri, "r")
                if (parcelFileDescriptor != null) {
                    pfd = parcelFileDescriptor
                    pdfRenderer = PdfRenderer(parcelFileDescriptor)
                    pageCount = pdfRenderer?.pageCount ?: 0
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun getRequiredStoragePermissions(): List<String> {
        return emptyList()
    }

    fun hasStoragePermissions(): Boolean {
        return true
    }

    LaunchedEffect(uri) {
        withContext(Dispatchers.IO) {
            val cachedUri = FileUtils.copyUriToCache(context, uri)
            val protected = FileUtils.isPdfEncrypted(context, cachedUri)
            withContext(Dispatchers.Main) {
                currentUri = cachedUri
                if (protected) {
                    isProtected = true
                    showPasswordDialog = true
                } else {
                    loadPdf(cachedUri)
                    if (fromSharesheet) {
                        showToolDialog = true
                    }
                }
            }
        }
    }

    DisposableEffect(uri) {
        onDispose {
            bitmapCache.values.forEach { it.recycle() }
            bitmapCache.clear()
            try {
                pdfRenderer?.close()
                pfd?.close()
                // Clean up cached decrypted file if any
                decryptedUri?.path?.let { File(it).delete() }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    if (showPasswordDialog) {
        PasswordDialog(
            onDismiss = {
                showPasswordDialog = false
                if (!isProtected || decryptedUri == null) onBack()
            },
            message = "This PDF is password protected. Please enter the password to view it.",
            onConfirm = { password ->
                showPasswordDialog = false
                isDecrypting = true
                scope.launch {
                    val result = FileUtils.decryptPdfToCache(context, uri, password)
                    isDecrypting = false
                    if (result != null) {
                        decryptedUri?.path?.let { File(it).delete() }
                        decryptedUri = result
                        currentUri = result
                        loadPdf(result)
                        if (fromSharesheet) {
                            showToolDialog = true
                        }
                    } else {
                        Toast.makeText(context, "Incorrect password or decryption failed", Toast.LENGTH_SHORT).show()
                        showPasswordDialog = true
                    }
                }
            }
        )
    }

    if (isDecrypting) {
        DecryptionProgressDialog()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { 
                    Text("View PDF", fontWeight = FontWeight.Bold) 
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
                    // D: Drive
                    IconButton(onClick = {
                        FileUtils.uploadToGoogleDrive(context, currentUri, null, "application/pdf")
                    }) {
                        Icon(
                            imageVector = Icons.Rounded.CloudUpload,
                            contentDescription = "Upload to Drive",
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    // P: Tools
                    IconButton(onClick = { showToolDialog = true }) {
                        Icon(
                            imageVector = Icons.Rounded.PictureAsPdf,
                            contentDescription = "PDF Tools",
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    // 3 Dots Menu
                    Box {
                        IconButton(onClick = { showMenu = true }) {
                            Icon(
                                Icons.Default.MoreVert,
                                contentDescription = "More",
                                modifier = Modifier.size(26.dp)
                            )
                        }
                        DropdownMenu(
                            expanded = showMenu,
                            onDismissRequest = { showMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Open With") },
                                leadingIcon = { Icon(imageVector = Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(20.dp)) },
                                onClick = {
                                    showMenu = false
                                    val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                                        setDataAndType(currentUri, "application/pdf")
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(viewIntent, "Open with..."))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Delete from Storage") },
                                leadingIcon = { Icon(imageVector = Icons.Rounded.Delete, contentDescription = null, modifier = Modifier.size(20.dp), tint = Color.Red) },
                                onClick = {
                                    showMenu = false
                                    showDeleteConfirm = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Share") },
                                leadingIcon = { Icon(imageVector = Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(20.dp)) },
                                onClick = {
                                    showMenu = false
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/pdf"
                                        putExtra(Intent.EXTRA_STREAM, currentUri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, "Share PDF"))
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("About") },
                                leadingIcon = { Icon(imageVector = Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(20.dp)) },
                                onClick = {
                                    showMenu = false
                                    showAboutDialog = true
                                }
                            )
                        }
                    }
                }
            )
        }
    ) { innerPadding ->
        if (pageCount == 0) {
            Box(modifier = Modifier.fillMaxSize().padding(innerPadding), contentAlignment = Alignment.Center) {
                ContainedLoadingIndicator()
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .background(Color.Gray.copy(alpha = 0.1f)),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(pageCount) { index ->
                    PdfPageItem(pdfRenderer, index, bitmapCache)
                }
            }
        }
    }

    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About PDF", fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    InfoRow("Name", FileUtils.getFileName(context, currentUri))
                    InfoRow("Location", FileUtils.getFilePath(context, currentUri))
                    InfoRow("Size", FileUtils.formatFileSize(FileUtils.getFileSize(context, currentUri)))
                    InfoRow("Date", FileUtils.getFileDate(context, currentUri))
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) { Text("Close") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete PDF") },
            text = { Text("Are you sure you want to delete this PDF from storage? This action cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    val deleted = FileUtils.deleteFile(context, currentUri)
                    if (deleted) {
                        Toast.makeText(context, "File deleted successfully", Toast.LENGTH_SHORT).show()
                        onBack()
                    } else {
                        Toast.makeText(context, "Delete failed", Toast.LENGTH_SHORT).show()
                    }
                }) {
                    Text("Delete", color = Color.Red)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

        if (showToolDialog) {
            PdfToolSelectorDialog(
                uri = currentUri,
                pageCount = pageCount,
                onDismiss = { showToolDialog = false },
                onToolSelected = { toolIntent ->
                    context.startActivity(toolIntent)
                    if (fromSharesheet) {
                        onBack() // Finish ViewPdfActivity if we came from Sharesheet and selected a tool
                    }
                }
            )
        }


    }

@Composable
fun InfoRow(label: String, value: String) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
fun PdfToolSelectorDialog(
    uri: Uri,
    pageCount: Int,
    onDismiss: () -> Unit,
    onToolSelected: (Intent) -> Unit
) {
    val context = LocalContext.current
    val pdfTools = remember(pageCount) {
        listOfNotNull(
            PdfTool("PDF to Image", Icons.Rounded.Image, PdfToImageActivity::class.java),
            if (pageCount > 1) PdfTool("Split PDF", Icons.AutoMirrored.Rounded.CallSplit, PdfSplitActivity::class.java) else null,
            if (pageCount > 1) PdfTool("Rearrange Pages", Icons.Rounded.Reorder, PdfRearrangeActivity::class.java) else null,
            PdfTool("Protect PDF", Icons.Rounded.Lock, PdfProtectActivity::class.java),
            PdfTool("Unlock PDF", Icons.Rounded.LockOpen, PdfUnlockActivity::class.java)
        )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select PDF Tool", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                pdfTools.forEach { tool ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val intent = Intent(context, tool.activityClass).apply {
                                    putExtra(Intent.EXTRA_STREAM, uri)
                                    putParcelableArrayListExtra("INITIAL_URIS", arrayListOf(uri))
                                    clipData = ClipData.newRawUri("PDF", uri)
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                onToolSelected(intent)
                                onDismiss()
                            }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = tool.icon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Text(tool.name, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

data class PdfTool(val name: String, val icon: ImageVector, val activityClass: Class<out ComponentActivity>)

@Composable
fun PdfPageItem(renderer: PdfRenderer?, pageIndex: Int, cache: ConcurrentHashMap<Int, Bitmap>) {
    var bitmap by remember { mutableStateOf(cache[pageIndex]) }

    if (bitmap == null && renderer != null) {
        LaunchedEffect(pageIndex) {
            withContext(Dispatchers.IO) {
                try {
                    synchronized(renderer) {
                        renderer.openPage(pageIndex).use { page ->
                            val width = 1080
                            val height = (width * page.height / page.width)
                            val newBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                            page.render(newBitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            cache[pageIndex] = newBitmap
                            bitmap = newBitmap
                        }
                    }
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap!!.asImageBitmap(),
                contentDescription = "Page ${pageIndex + 1}",
                modifier = Modifier.fillMaxWidth().wrapContentHeight(),
                contentScale = ContentScale.FillWidth
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(400.dp),
                contentAlignment = Alignment.Center
            ) {
                ContainedLoadingIndicator()
            }
        }
    }
}
