package me.uq.filenest

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

data class CompatibleApp(
    val packageName: String,
    val appName: String,
    val icon: Drawable
)

enum class QuickShareCategory {
    PDF,
    IMAGES
}

data class ToolQuickShareMeta(
    val key: String,
    val title: String,
    val mimeType: String,
    val category: QuickShareCategory
)

val ALL_TOOLS_META = listOf(
    ToolQuickShareMeta("IMAGE_TO_PDF", "Image to PDF", "application/pdf", QuickShareCategory.PDF),
    ToolQuickShareMeta("PDF_MERGE", "PDF Merge", "application/pdf", QuickShareCategory.PDF),
    ToolQuickShareMeta("PDF_SPLIT", "PDF Split", "application/pdf", QuickShareCategory.PDF),
    ToolQuickShareMeta("PDF_PROTECT", "PDF Protect", "application/pdf", QuickShareCategory.PDF),
    ToolQuickShareMeta("PDF_UNLOCK", "PDF Unlock", "application/pdf", QuickShareCategory.PDF),
    ToolQuickShareMeta("PDF_REARRANGE", "PDF Rearrange", "application/pdf", QuickShareCategory.PDF),
    ToolQuickShareMeta("IMAGE_COMPRESS", "Image Compress", "image/jpeg", QuickShareCategory.IMAGES),
    ToolQuickShareMeta("IMAGE_CONVERTER", "Image Converter", "image/*", QuickShareCategory.IMAGES),
    ToolQuickShareMeta("PDF_TO_IMAGE", "PDF to Image", "image/jpeg", QuickShareCategory.IMAGES)
)

object QuickShareManager {
    private const val PREFS_NAME = "filenest_prefs"
    private const val KEY_GLOBAL_PACKAGE = "quick_share_global_package"
    private const val KEY_PDF_CATEGORY_PACKAGE = "quick_share_category_pdf_package"
    private const val KEY_IMAGES_CATEGORY_PACKAGE = "quick_share_category_images_package"

    private fun getToolPackageKey(toolKey: String) = "quick_share_package_$toolKey"

    fun getToolCategory(toolKey: String): QuickShareCategory {
        return ALL_TOOLS_META.firstOrNull { it.key == toolKey }?.category ?: QuickShareCategory.PDF
    }

    fun isPackageInstalled(context: Context, packageName: String): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(packageName, 0)
            }
            true
        } catch (e: Exception) {
            false
        }
    }

    fun getQuickSharePackage(context: Context, toolKey: String): String? {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

        // 1. Tool-specific override
        val toolPackage = prefs.getString(getToolPackageKey(toolKey), null)
        if (!toolPackage.isNullOrEmpty() && isPackageInstalled(context, toolPackage)) {
            return toolPackage
        }

        // 2. Category-specific setting (PDF vs IMAGES)
        val category = getToolCategory(toolKey)
        val categoryKey = if (category == QuickShareCategory.PDF) KEY_PDF_CATEGORY_PACKAGE else KEY_IMAGES_CATEGORY_PACKAGE
        val categoryPackage = prefs.getString(categoryKey, null)
        if (!categoryPackage.isNullOrEmpty() && isPackageInstalled(context, categoryPackage)) {
            return categoryPackage
        }

        // 3. Fallback to global package
        val globalPackage = prefs.getString(KEY_GLOBAL_PACKAGE, null)
        if (!globalPackage.isNullOrEmpty() && isPackageInstalled(context, globalPackage)) {
            return globalPackage
        }

        // 4. Fallback to WhatsApp
        if (isPackageInstalled(context, "com.whatsapp")) {
            return "com.whatsapp"
        }

        return null
    }

    fun setCategoryPackage(context: Context, category: QuickShareCategory, packageName: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        val categoryKey = if (category == QuickShareCategory.PDF) KEY_PDF_CATEGORY_PACKAGE else KEY_IMAGES_CATEGORY_PACKAGE
        editor.putString(categoryKey, packageName)

        // Clear tool-specific overrides for all tools in this category so category package applies
        for (meta in ALL_TOOLS_META) {
            if (meta.category == category) {
                editor.remove(getToolPackageKey(meta.key))
            }
        }
        editor.apply()
    }

    fun setQuickSharePackageGlobal(context: Context, packageName: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val editor = prefs.edit()
        editor.putString(KEY_GLOBAL_PACKAGE, packageName)
        editor.remove(KEY_PDF_CATEGORY_PACKAGE)
        editor.remove(KEY_IMAGES_CATEGORY_PACKAGE)
        for (meta in ALL_TOOLS_META) {
            editor.remove(getToolPackageKey(meta.key))
        }
        editor.apply()
    }

    fun setQuickSharePackageForTool(context: Context, toolKey: String, packageName: String) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putString(getToolPackageKey(toolKey), packageName).apply()
    }

    fun getCategoryCommonPackage(context: Context, category: QuickShareCategory): String? {
        val categoryTools = ALL_TOOLS_META.filter { it.category == category }
        if (categoryTools.isEmpty()) return null
        val firstPackage = getQuickSharePackage(context, categoryTools.first().key) ?: return null
        for (meta in categoryTools) {
            if (getQuickSharePackage(context, meta.key) != firstPackage) {
                return null
            }
        }
        return firstPackage
    }

    fun getCompatibleApps(context: Context, mimeType: String): List<CompatibleApp> {
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
        }
        val pm = context.packageManager
        val resolveInfoList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
        } else {
            @Suppress("DEPRECATION")
            pm.queryIntentActivities(intent, PackageManager.MATCH_DEFAULT_ONLY)
        }

        val apps = mutableListOf<CompatibleApp>()
        for (info in resolveInfoList) {
            val pkg = info.activityInfo.packageName
            val name = info.loadLabel(pm).toString()
            val icon = info.loadIcon(pm)
            if (pkg != context.packageName && apps.none { it.packageName == pkg }) {
                apps.add(CompatibleApp(packageName = pkg, appName = name, icon = icon))
            }
        }
        return apps.sortedBy { it.appName }
    }
}

fun drawableToBitmap(drawable: Drawable): Bitmap {
    if (drawable is BitmapDrawable && drawable.bitmap != null) {
        return drawable.bitmap
    }
    val bitmap = if (drawable.intrinsicWidth <= 0 || drawable.intrinsicHeight <= 0) {
        Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    } else {
        Bitmap.createBitmap(drawable.intrinsicWidth, drawable.intrinsicHeight, Bitmap.Config.ARGB_8888)
    }
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
}

@Composable
fun SlantedLineCircleIcon(modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant) {
    Canvas(modifier = modifier.size(32.dp)) {
        val center = Offset(size.width / 2, size.height / 2)
        val radius = (size.width / 2) - 4f
        drawCircle(
            color = color,
            radius = radius,
            center = center,
            style = Stroke(width = 3f)
        )
        // Slanted line
        val offsetVal = radius * 0.707f
        drawLine(
            color = color,
            start = Offset(center.x - offsetVal, center.y + offsetVal),
            end = Offset(center.x + offsetVal, center.y - offsetVal),
            strokeWidth = 3f,
            cap = StrokeCap.Round
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun QuickShareButton(
    fileUri: Uri?,
    fileUris: List<Uri>? = null,
    mimeType: String,
    toolKey: String,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var currentPackage by remember { mutableStateOf(QuickShareManager.getQuickSharePackage(context, toolKey)) }

    var showAppPickerDialog by remember { mutableStateOf(false) }
    var selectedAppForScope by remember { mutableStateOf<CompatibleApp?>(null) }

    fun shareToFile(packageName: String) {
        val targetUri = fileUri ?: fileUris?.firstOrNull() ?: return
        val intent = if (fileUris != null && fileUris.size > 1) {
            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mimeType
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(fileUris))
                `package` = packageName
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        } else {
            Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, targetUri)
                `package` = packageName
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }

        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            val appLabel = try {
                context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(packageName, 0)).toString()
            } catch (ex: Exception) { "App" }
            Toast.makeText(context, "Failed to launch $appLabel. Please select another app.", Toast.LENGTH_SHORT).show()
            showAppPickerDialog = true
        }
    }

    val isWhatsApp = currentPackage == "com.whatsapp"

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = if (isWhatsApp) Color(0xFF25D366) else MaterialTheme.colorScheme.secondaryContainer,
        contentColor = if (isWhatsApp) Color.White else MaterialTheme.colorScheme.onSecondaryContainer,
        modifier = modifier
            .size(56.dp)
            .combinedClickable(
                onClick = {
                    val pkg = currentPackage
                    if (pkg != null) {
                        shareToFile(pkg)
                    } else {
                        showAppPickerDialog = true
                    }
                },
                onLongClick = {
                    showAppPickerDialog = true
                }
            )
    ) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            val pkg = currentPackage
            if (pkg == "com.whatsapp") {
                Icon(
                    painter = painterResource(id = R.drawable.whatsapp),
                    contentDescription = "WhatsApp Quick Share",
                    tint = Color.White,
                    modifier = Modifier.size(28.dp)
                )
            } else if (pkg != null) {
                val appIconBitmap = remember(pkg) {
                    try {
                        val drawable = context.packageManager.getApplicationIcon(pkg)
                        drawableToBitmap(drawable).asImageBitmap()
                    } catch (e: Exception) { null }
                }

                if (appIconBitmap != null) {
                    Image(
                        bitmap = appIconBitmap,
                        contentDescription = "Quick Share App",
                        modifier = Modifier.size(28.dp)
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = "Quick Share App",
                        modifier = Modifier.size(28.dp)
                    )
                }
            } else {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = "Quick Share App",
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    }

    if (showAppPickerDialog) {
        CompatibleAppsDialog(
            mimeType = mimeType,
            onDismiss = { showAppPickerDialog = false },
            onAppSelected = { app ->
                showAppPickerDialog = false
                selectedAppForScope = app
            }
        )
    }

    selectedAppForScope?.let { app ->
        val category = QuickShareManager.getToolCategory(toolKey)
        QuickShareScopeModal(
            app = app,
            category = category,
            onDismiss = { selectedAppForScope = null },
            onApplyAllForCategory = {
                QuickShareManager.setCategoryPackage(context, category, app.packageName)
                currentPackage = QuickShareManager.getQuickSharePackage(context, toolKey)
                selectedAppForScope = null
                val catLabel = if (category == QuickShareCategory.PDF) "PDF Tools" else "Image Tools"
                Toast.makeText(context, "Quick Share set to ${app.appName} for all $catLabel", Toast.LENGTH_SHORT).show()
            },
            onApplyThisToolOnly = {
                QuickShareManager.setQuickSharePackageForTool(context, toolKey, app.packageName)
                currentPackage = QuickShareManager.getQuickSharePackage(context, toolKey)
                selectedAppForScope = null
                Toast.makeText(context, "Quick Share set to ${app.appName} for this tool", Toast.LENGTH_SHORT).show()
            }
        )
    }
}

@Composable
fun CompatibleAppsDialog(
    mimeType: String,
    onDismiss: () -> Unit,
    onAppSelected: (CompatibleApp) -> Unit
) {
    val context = LocalContext.current
    val apps = remember(mimeType) { QuickShareManager.getCompatibleApps(context, mimeType) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Select Quick Share App", fontWeight = FontWeight.Bold) },
        text = {
            if (apps.isEmpty()) {
                Text(
                    text = "No compatible apps found on your device for this file format.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(apps, key = { it.packageName }) { app ->
                        Surface(
                            onClick = { onAppSelected(app) },
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val bitmap = remember(app.packageName) { drawableToBitmap(app.icon).asImageBitmap() }
                                Image(
                                    bitmap = bitmap,
                                    contentDescription = null,
                                    modifier = Modifier.size(36.dp)
                                )
                                Spacer(modifier = Modifier.width(16.dp))
                                Column {
                                    Text(
                                        text = app.appName,
                                        fontWeight = FontWeight.Bold,
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                    Text(
                                        text = app.packageName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.Gray
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun QuickShareScopeModal(
    app: CompatibleApp,
    category: QuickShareCategory,
    onDismiss: () -> Unit,
    onApplyAllForCategory: () -> Unit,
    onApplyThisToolOnly: () -> Unit
) {
    val categoryLabel = if (category == QuickShareCategory.PDF) "PDF Tools" else "Image Tools"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Save Quick Share Setting") },
        text = {
            Text("Set ${app.appName} as the quick share app for all $categoryLabel or for this tool only?")
        },
        confirmButton = {
            Button(
                onClick = onApplyAllForCategory,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Apply to All $categoryLabel")
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onApplyThisToolOnly,
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Apply Only For This")
            }
        }
    )
}

@Composable
fun QuickShareSettingsModal(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var refreshKey by remember { mutableIntStateOf(0) }

    val pdfCommonPkg = remember(refreshKey) { QuickShareManager.getCategoryCommonPackage(context, QuickShareCategory.PDF) }
    val imageCommonPkg = remember(refreshKey) { QuickShareManager.getCategoryCommonPackage(context, QuickShareCategory.IMAGES) }

    var categorySelectingApp by remember { mutableStateOf<QuickShareCategory?>(null) }
    var toolSelectingApp by remember { mutableStateOf<ToolQuickShareMeta?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Quick Share App Settings", fontWeight = FontWeight.Bold) },
        text = {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item {
                    Text("Category Defaults", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(4.dp))

                    // PDF Tools Default Row
                    Surface(
                        onClick = { categorySelectingApp = QuickShareCategory.PDF },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (pdfCommonPkg != null) {
                                val isWhatsApp = pdfCommonPkg == "com.whatsapp"
                                if (isWhatsApp) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.whatsapp),
                                        contentDescription = null,
                                        tint = Color(0xFF25D366),
                                        modifier = Modifier.size(32.dp)
                                    )
                                } else {
                                    val iconBitmap = remember(pdfCommonPkg) {
                                        try {
                                            drawableToBitmap(context.packageManager.getApplicationIcon(pdfCommonPkg)).asImageBitmap()
                                        } catch (e: Exception) { null }
                                    }
                                    if (iconBitmap != null) {
                                        Image(bitmap = iconBitmap, contentDescription = null, modifier = Modifier.size(32.dp))
                                    } else {
                                        Icon(imageVector = Icons.Default.Share, contentDescription = null, modifier = Modifier.size(32.dp))
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    val appName = try {
                                        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pdfCommonPkg, 0)).toString()
                                    } catch (e: Exception) { pdfCommonPkg }
                                    Text("PDF Tools Default", fontWeight = FontWeight.Bold)
                                    Text(appName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            } else {
                                SlantedLineCircleIcon(modifier = Modifier.size(32.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("PDF Tools Default (Mixed)", fontWeight = FontWeight.Bold)
                                    Text("Click to set app for all PDF tools", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Image Tools Default Row
                    Surface(
                        onClick = { categorySelectingApp = QuickShareCategory.IMAGES },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (imageCommonPkg != null) {
                                val isWhatsApp = imageCommonPkg == "com.whatsapp"
                                if (isWhatsApp) {
                                    Icon(
                                        painter = painterResource(id = R.drawable.whatsapp),
                                        contentDescription = null,
                                        tint = Color(0xFF25D366),
                                        modifier = Modifier.size(32.dp)
                                    )
                                } else {
                                    val iconBitmap = remember(imageCommonPkg) {
                                        try {
                                            drawableToBitmap(context.packageManager.getApplicationIcon(imageCommonPkg)).asImageBitmap()
                                        } catch (e: Exception) { null }
                                    }
                                    if (iconBitmap != null) {
                                        Image(bitmap = iconBitmap, contentDescription = null, modifier = Modifier.size(32.dp))
                                    } else {
                                        Icon(imageVector = Icons.Default.Share, contentDescription = null, modifier = Modifier.size(32.dp))
                                    }
                                }

                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    val appName = try {
                                        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(imageCommonPkg, 0)).toString()
                                    } catch (e: Exception) { imageCommonPkg }
                                    Text("Image Tools Default", fontWeight = FontWeight.Bold)
                                    Text(appName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                            } else {
                                SlantedLineCircleIcon(modifier = Modifier.size(32.dp))
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text("Image Tools Default (Mixed)", fontWeight = FontWeight.Bold)
                                    Text("Click to set app for all Image tools", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSecondaryContainer)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))
                    HorizontalDivider()
                    Spacer(modifier = Modifier.height(8.dp))
                    Text("Per Tool Quick Share", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(4.dp))
                }

                items(ALL_TOOLS_META, key = { it.key }) { tool ->
                    val pkg = remember(refreshKey) { QuickShareManager.getQuickSharePackage(context, tool.key) }
                    Surface(
                        onClick = { toolSelectingApp = tool },
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (pkg == "com.whatsapp") {
                                Icon(
                                    painter = painterResource(id = R.drawable.whatsapp),
                                    contentDescription = null,
                                    tint = Color(0xFF25D366),
                                    modifier = Modifier.size(28.dp)
                                )
                            } else if (pkg != null) {
                                val iconBitmap = remember(pkg) {
                                    try {
                                        drawableToBitmap(context.packageManager.getApplicationIcon(pkg)).asImageBitmap()
                                    } catch (e: Exception) { null }
                                }
                                if (iconBitmap != null) {
                                    Image(bitmap = iconBitmap, contentDescription = null, modifier = Modifier.size(28.dp))
                                } else {
                                    Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(28.dp))
                                }
                            } else {
                                Icon(imageVector = Icons.Default.Add, contentDescription = null, modifier = Modifier.size(28.dp))
                            }

                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(tool.title, fontWeight = FontWeight.Bold)
                                val appName = if (pkg != null) {
                                    try {
                                        context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString()
                                    } catch (e: Exception) { pkg }
                                } else "No app set (+)"
                                Text(appName, style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )

    categorySelectingApp?.let { category ->
        val mimeType = if (category == QuickShareCategory.PDF) "application/pdf" else "image/*"
        val label = if (category == QuickShareCategory.PDF) "PDF Tools" else "Image Tools"
        CompatibleAppsDialog(
            mimeType = mimeType,
            onDismiss = { categorySelectingApp = null },
            onAppSelected = { app ->
                QuickShareManager.setCategoryPackage(context, category, app.packageName)
                categorySelectingApp = null
                refreshKey++
                Toast.makeText(context, "Set ${app.appName} for all $label", Toast.LENGTH_SHORT).show()
            }
        )
    }

    toolSelectingApp?.let { tool ->
        CompatibleAppsDialog(
            mimeType = tool.mimeType,
            onDismiss = { toolSelectingApp = null },
            onAppSelected = { app ->
                QuickShareManager.setQuickSharePackageForTool(context, tool.key, app.packageName)
                toolSelectingApp = null
                refreshKey++
                Toast.makeText(context, "Set ${app.appName} for ${tool.title}", Toast.LENGTH_SHORT).show()
            }
        )
    }
}
