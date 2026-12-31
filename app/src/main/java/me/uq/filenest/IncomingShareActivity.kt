package me.uq.filenest

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.uq.filenest.ui.theme.FilenestTheme

class IncomingShareActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val sharedUris = FileUtils.extractUrisFromIntent(intent)

        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            FilenestTheme(themeMode = themeMode) {
                IncomingShareScreen(
                    sharedUris = sharedUris,
                    onBackToHome = {
                        val homeIntent = Intent(this, HomeActivity::class.java).apply {
                            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                        }
                        startActivity(homeIntent)
                        finish()
                    }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IncomingShareScreen(
    sharedUris: List<Uri>,
    onBackToHome: () -> Unit
) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE) }

    BackHandler {
        onBackToHome()
    }

    var isExpanded by remember { mutableStateOf(false) }
    var isPrivateFile by remember { mutableStateOf(prefs.getBoolean("is_private_file", false)) }

    val filesInfo = remember(sharedUris) {
        sharedUris.map { uri ->
            val fileName = FileUtils.getFileName(context, uri)
            val fileSize = FileUtils.getFileSize(context, uri)
            val isPdf = FileUtils.isPdfUri(context, uri)
            val isImage = FileUtils.isSupportedImage(context, uri)
            Triple(fileName, FileUtils.formatFileSize(fileSize), if (isPdf) "PDF" else if (isImage) "Image" else "File")
        }
    }

    val displayTitle = remember(filesInfo) {
        if (filesInfo.isEmpty()) {
            "No files shared"
        } else if (filesInfo.size == 1) {
            filesInfo[0].first
        } else {
            "${filesInfo[0].first} +${filesInfo.size - 1} others"
        }
    }

    val hasPdf = remember(sharedUris) { sharedUris.any { FileUtils.isPdfUri(context, it) } }
    val hasImage = remember(sharedUris) { sharedUris.any { FileUtils.isSupportedImage(context, it) } }

    val compatibleTools = remember(hasPdf, hasImage, sharedUris.size) {
        val tools = mutableListOf<ToolItem>()
        if (hasImage) {
            ToolRegistry.findById("img_to_pdf")?.let { tools.add(it) }
            if (sharedUris.size == 1) {
                ToolRegistry.findById("img_compress")?.let { tools.add(it) }
            }
            ToolRegistry.findById("img_converter")?.let { tools.add(it) }
        }
        if (hasPdf) {
            if (sharedUris.size > 1) {
                ToolRegistry.findById("pdf_merge")?.let { tools.add(it) }
            } else {
                ToolRegistry.findById("pdf_split")?.let { tools.add(it) }
                ToolRegistry.findById("pdf_protect")?.let { tools.add(it) }
                ToolRegistry.findById("pdf_unlock")?.let { tools.add(it) }
                ToolRegistry.findById("pdf_rearrange")?.let { tools.add(it) }
                ToolRegistry.findById("pdf_to_img")?.let { tools.add(it) }
            }
        }
        if (tools.isEmpty()) {
            ToolRegistry.ALL_TOOLS.take(6).forEach { tools.add(it) }
        }
        tools.distinctBy { it.id }
    }

    fun launchToolWithSharedUris(tool: ToolItem) {
        ToolUsageManager.trackToolUsage(context, tool.id)
        val uris = ArrayList(sharedUris)
        val targetActivity = when (tool.id) {
            "img_to_pdf" -> ImageToPdfActivity::class.java
            "pdf_to_img" -> PdfToImageActivity::class.java
            "pdf_merge" -> PdfMergeActivity::class.java
            "pdf_split" -> PdfSplitActivity::class.java
            "pdf_protect" -> PdfProtectActivity::class.java
            "pdf_unlock" -> PdfUnlockActivity::class.java
            "pdf_rearrange" -> PdfRearrangeActivity::class.java
            "img_compress" -> ImageCompressActivity::class.java
            "img_converter" -> ImageConverterActivity::class.java
            else -> null
        }

        if (targetActivity != null) {
            val intent = Intent(context, targetActivity).apply {
                putParcelableArrayListExtra("INITIAL_URIS", uris)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            FileUtils.attachClipData(intent, uris, tool.title)
            context.startActivity(intent)
        } else {
            Toast.makeText(context, "Opening ${tool.title}...", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Share to Filenest", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBackToHome) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back to Home",
                            modifier = Modifier.size(28.dp)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Spacer(modifier = Modifier.height(4.dp))
                
                // Shared Files Header Card with Expand/Collapse Dropdown
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .clickable { isExpanded = !isExpanded }
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.PictureAsPdf,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = displayTitle,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${sharedUris.size} file(s) received",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            IconButton(onClick = { isExpanded = !isExpanded }) {
                                Icon(
                                    imageVector = if (isExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                                    contentDescription = if (isExpanded) "Collapse" else "Expand",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        AnimatedVisibility(visible = isExpanded) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                                filesInfo.forEachIndexed { idx, (name, size, type) ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${idx + 1}. $name",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text(
                                            text = "$size ($type)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Private File ON/OFF Toggle Card
            item {
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (isPrivateFile) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerLow),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Security,
                                    contentDescription = null,
                                    tint = if (isPrivateFile) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Private File",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "Disable AI Features",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Switch(
                            checked = isPrivateFile,
                            onCheckedChange = { checked ->
                                isPrivateFile = checked
                                prefs.edit().putBoolean("is_private_file", checked).apply()
                            }
                        )
                    }
                }
            }

            // Compatible Tools Section
            item {
                Text(
                    text = "Compatible Tools",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(vertical = 4.dp)
                )
            }

            items(compatibleTools) { tool ->
                ExpressiveToolCard(tool = tool) {
                    launchToolWithSharedUris(tool)
                }
            }

            item {
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}
