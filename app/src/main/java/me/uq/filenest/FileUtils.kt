package me.uq.filenest

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.itextpdf.text.Document
import com.itextpdf.text.pdf.PdfCopy
import com.itextpdf.text.pdf.PdfReader
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream


object FileUtils {
    fun extractUrisFromIntent(intent: android.content.Intent): List<Uri> {
        val uris = LinkedHashSet<Uri>()
        
        try {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                try {
                    intent.getParcelableExtra(android.content.Intent.EXTRA_STREAM, Uri::class.java)?.let { uris.add(it) }
                } catch (e: Exception) {}
                try {
                    intent.getParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, Uri::class.java)?.let { uris.addAll(it) }
                } catch (e: Exception) {}
            } else {
                @Suppress("DEPRECATION")
                try {
                    intent.getParcelableExtra<Uri>(android.content.Intent.EXTRA_STREAM)?.let { uris.add(it) }
                } catch (e: Exception) {}
                @Suppress("DEPRECATION")
                try {
                    intent.getParcelableArrayListExtra<Uri>(android.content.Intent.EXTRA_STREAM)?.let { uris.addAll(it) }
                } catch (e: Exception) {}
            }
        } catch (e: Exception) {}
        
        try {
            intent.clipData?.let { clipData ->
                for (i in 0 until clipData.itemCount) {
                    clipData.getItemAt(i).uri?.let { uris.add(it) }
                }
            }
        } catch (e: Exception) {}
        
        try {
            intent.data?.let { uris.add(it) }
        } catch (e: Exception) {}
        
        return uris.toList()
    }

    fun attachClipData(intent: android.content.Intent, uris: List<Uri>, label: String = "Files"): android.content.Intent {
        val validUris = uris.filterNotNull()
        if (validUris.isNotEmpty()) {
            val clipData = android.content.ClipData.newRawUri(label, validUris.first()).apply {
                for (i in 1 until validUris.size) {
                    addItem(android.content.ClipData.Item(validUris[i]))
                }
            }
            intent.clipData = clipData
        }
        return intent
    }

    fun openInputStream(context: Context, uri: Uri): java.io.InputStream? {
        return try {
            if (uri.scheme == "file") {
                val path = uri.path
                if (path != null && File(path).exists()) {
                    java.io.FileInputStream(File(path))
                } else null
            } else {
                context.contentResolver.openInputStream(uri)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun openFileDescriptor(context: Context, uri: Uri, mode: String = "r"): android.os.ParcelFileDescriptor? {
        return try {
            if (uri.scheme == "file") {
                val path = uri.path
                if (path != null && File(path).exists()) {
                    android.os.ParcelFileDescriptor.open(File(path), android.os.ParcelFileDescriptor.MODE_READ_ONLY)
                } else null
            } else {
                context.contentResolver.openFileDescriptor(uri, mode)
            }
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    suspend fun copyUriToCache(context: Context, uri: Uri): Uri {
        if (uri.scheme == "file") return uri
        return withContext(Dispatchers.IO) {
            try {
                val fileName = getFileName(context, uri)
                val extension = fileName.substringAfterLast('.', "")
                val prefix = if (extension.isNotEmpty()) "shared_" else "shared_file"
                val suffix = if (extension.isNotEmpty()) ".$extension" else ""
                val tempFile = File(context.cacheDir, "${prefix}_${System.currentTimeMillis()}_${(100..999).random()}$suffix")
                
                openInputStream(context, uri)?.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output)
                    }
                }
                if (tempFile.exists() && tempFile.length() > 0) {
                    Uri.fromFile(tempFile)
                } else {
                    uri
                }
            } catch (e: Exception) {
                e.printStackTrace()
                uri
            }
        }
    }

    fun isPdfUri(context: Context, uri: Uri, intentMimeType: String? = null): Boolean {
        if (intentMimeType == "application/pdf" || intentMimeType?.contains("pdf") == true) return true
        val type = try { context.contentResolver.getType(uri)?.lowercase() } catch (e: Exception) { null }
        if (type == "application/pdf" || type?.contains("pdf") == true) return true
        val fileName = getFileName(context, uri).lowercase()
        val path = (uri.path ?: "").lowercase()
        return fileName.endsWith(".pdf") || path.endsWith(".pdf")
    }

    fun getFileName(context: Context, uri: Uri): String {
        var result: String? = null
        if (uri.scheme == "content") {
            try {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (index != -1) result = cursor.getString(index)
                    }
                }
            } catch (e: Exception) {}
        }
        return result ?: uri.path?.substringAfterLast('/') ?: "Document.pdf"
    }

    fun getFileSize(context: Context, uri: Uri): Long {
        if (uri.scheme == "content") {
            try {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                        if (index != -1) return cursor.getLong(index)
                    }
                }
            } catch (e: Exception) {}
        } else if (uri.scheme == "file") {
            uri.path?.let { return File(it).length() }
        }
        return 0
    }

    fun isSupportedImage(context: Context, uri: Uri): Boolean {
        val mimeType = try { context.contentResolver.getType(uri)?.lowercase() } catch (e: Exception) { null }
        val fileName = getFileName(context, uri).lowercase()

        // Reject Videos
        if (mimeType?.startsWith("video/") == true || listOf(".mp4", ".mkv", ".avi", ".mov", ".webm", ".3gp", ".m4v").any { fileName.endsWith(it) }) {
            return false
        }
        // Reject GIFs
        if (mimeType == "image/gif" || fileName.endsWith(".gif")) {
            return false
        }
        // Accept valid image mime types (except gif)
        if (mimeType?.startsWith("image/") == true) {
            return true
        }
        // Fallback file extension check for images
        return listOf(".jpg", ".jpeg", ".png", ".webp", ".bmp", ".heic", ".heif").any { fileName.endsWith(it) }
    }

    fun getPdfPageCount(context: Context, uri: Uri): Int {
        return try {
            openFileDescriptor(context, uri, "r")?.use { pfd ->
                val pdfiumCore = com.shockwave.pdfium.PdfiumCore(context)
                val pdfDocument = try {
                    pdfiumCore.newDocument(pfd)
                } catch (e: Exception) {
                    try {
                        pdfiumCore.newDocument(pfd, "")
                    } catch (e2: Exception) {
                        null
                    }
                }
                
                val pageCount = if (pdfDocument != null) {
                    val count = pdfiumCore.getPageCount(pdfDocument)
                    pdfiumCore.closeDocument(pdfDocument)
                    count
                } else {
                    0
                }
                
                if (pageCount > 0) return pageCount
                
                // Fallback to iText if Pdfium failed
                try {
                    openInputStream(context, uri)?.use { inputStream ->
                        val reader = PdfReader(inputStream)
                        val count = reader.numberOfPages
                        reader.close()
                        count
                    } ?: 0
                } catch (e: Exception) { 0 }
            } ?: 0
        } catch (e: Exception) {
            0
        }
    }

    fun isPdfEncrypted(context: Context, uri: Uri): Boolean {
        // Try built-in PdfRenderer first as it's reliable for "needs password to open"
        try {
            openFileDescriptor(context, uri, "r")?.use { pfd ->
                try {
                    android.graphics.pdf.PdfRenderer(pfd).use { }
                    return false // Opened successfully!
                } catch (e: SecurityException) {
                    return true // Definitely needs a password
                } catch (e: Exception) {
                    // Fall through to iText for other errors
                }
            }
        } catch (e: Exception) {}

        return try {
            openInputStream(context, uri)?.use { inputStream ->
                // Try opening it without a password. 
                // If it succeeds, it doesn't need a password to be READ.
                val reader = PdfReader(inputStream)
                reader.close()
                false 
            } ?: false
        } catch (e: Exception) {
            val msg = e.message?.lowercase() ?: ""
            msg.contains("password") || msg.contains("authorized") || msg.contains("encrypt")
        }
    }

    suspend fun decryptPdfToCache(context: Context, uri: Uri, password: String): Uri? {
        return withContext(Dispatchers.IO) {
            var tempInFile: File? = null
            var reader: PdfReader? = null
            try {
                // 1. Create a temporary physical file for the input
                tempInFile = File(context.cacheDir, "temp_unlock_src_${System.currentTimeMillis()}.pdf")
                openInputStream(context, uri)?.use { input ->
                    tempInFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                } ?: return@withContext null

                // 2. Open the reader using the physical path (more reliable in iTextG)
                reader = PdfReader(tempInFile.absolutePath, password.toByteArray())
                
                val cacheFile = File(context.cacheDir, "temp_decrypted_${System.currentTimeMillis()}.pdf")
                FileOutputStream(cacheFile).use { os ->
                    val document = Document()
                    val copy = PdfCopy(document, os)
                    document.open()
                    for (i in 1..reader.numberOfPages) {
                        copy.addPage(copy.getImportedPage(reader, i))
                    }
                    document.close()
                }
                
                Uri.fromFile(cacheFile)
            } catch (e: Exception) {
                e.printStackTrace()
                null
            } finally {
                try { reader?.close() } catch (e: Exception) {}
                try { tempInFile?.delete() } catch (e: Exception) {}
            }
        }
    }

    fun formatFileSize(size: Long): String {
        if (size <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB", "TB")
        val digitGroups = (Math.log10(size.toDouble()) / Math.log10(1024.0)).toInt()
        return String.format(java.util.Locale.getDefault(), "%.1f %s", size / Math.pow(1024.0, digitGroups.toDouble()), units[digitGroups])
    }

    fun getSavingFolderName(context: Context): String {
        val prefs = context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        return prefs.getString("saving_folder_name", "Filenest") ?: "Filenest"
    }

    fun getSavingFolderUri(context: Context): Uri? {
        val prefs = context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        val uriString = prefs.getString("saving_folder_uri", null)
        return uriString?.let { Uri.parse(it) }
    }

    fun getTargetUri(context: Context, fileName: String, mimeType: String, subfolder: String): Uri? {
        val customUri = getSavingFolderUri(context)
        if (customUri != null) {
            try {
                val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, customUri)
                if (root != null && root.canWrite()) {
                    val targetDir = root.findFile(subfolder) ?: root.createDirectory(subfolder)
                    if (targetDir != null && targetDir.isDirectory) {
                        val newFile = targetDir.createFile(mimeType, fileName)
                        if (newFile != null) return newFile.uri
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        // Fallback to MediaStore (Default behavior)
        val resolver = context.contentResolver
        val folderName = getSavingFolderName(context)
        val contentValues = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(android.provider.MediaStore.MediaColumns.MIME_TYPE, mimeType)
            val subfolderPath = when (subfolder) {
                "PDF" -> "PDF"
                "Images" -> "Images"
                "Audio" -> "Audio"
                "QR" -> "QR"
                "BugReport" -> "BugReport"
                "UserProducedDocuments" -> "UserProducedDocuments"
                else -> subfolder
            }
            val relativePath = "${android.os.Environment.DIRECTORY_DOCUMENTS}/$folderName/$subfolderPath"
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
        }
        
        return try {
            resolver.insert(android.provider.MediaStore.Files.getContentUri("external"), contentValues)
        } catch (e: Exception) {
            e.printStackTrace()
            null
        }
    }

    fun checkFileExists(context: Context, fileName: String, subfolder: String): Boolean {
        val customUri = getSavingFolderUri(context)
        if (customUri != null) {
            try {
                val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, customUri)
                if (root != null) {
                    val targetDir = root.findFile(subfolder)
                    if (targetDir != null && targetDir.isDirectory) {
                        if (targetDir.findFile(fileName) != null) return true
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        // MediaStore check
        val folderName = getSavingFolderName(context)
        val selection = "${android.provider.MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${android.provider.MediaStore.MediaColumns.DISPLAY_NAME} = ?"
        val selectionArgs = arrayOf("%$folderName/$subfolder%", fileName)

        return try {
            context.contentResolver.query(
                android.provider.MediaStore.Files.getContentUri("external"),
                arrayOf(android.provider.MediaStore.MediaColumns.DISPLAY_NAME),
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                cursor.count > 0
            } ?: false
        } catch (e: Exception) {
            false
        }
    }

    fun generateDefaultPdfBaseName(): String {
        val timeStamp = java.text.SimpleDateFormat("ddMMyyyyHHmmss", java.util.Locale.getDefault()).format(java.util.Date())
        val chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val randomSuffix = (1..4).map { chars.random() }.joinToString("")
        return "filenest_${timeStamp}-${randomSuffix}"
    }

    fun resolveOutputFileName(context: Context, baseName: String, extension: String, subfolder: String): String {
        val normalizedBase = if (
            extension.equals("pdf", ignoreCase = true) &&
            (baseName.isBlank() ||
                baseName.trim().equals("Untitled File", ignoreCase = true) ||
                baseName.trim().equals("Untitled", ignoreCase = true))
        ) {
            generateDefaultPdfBaseName()
        } else {
            baseName
        }

        val extWithDot = if (extension.isEmpty() || extension.startsWith(".")) extension else ".$extension"
        val sampleName = if (subfolder == "Images") "${normalizedBase}_page_1$extWithDot" else "$normalizedBase$extWithDot"

        if (!checkFileExists(context, sampleName, subfolder)) {
            return normalizedBase
        }

        var counter = 1
        while (true) {
            val suffix = String.format(java.util.Locale.US, "-%02d", counter)
            val candidateBase = "$normalizedBase$suffix"
            val candidateSample = if (subfolder == "Images") "${candidateBase}_page_1$extWithDot" else "$candidateBase$extWithDot"
            if (!checkFileExists(context, candidateSample, subfolder)) {
                return candidateBase
            }
            counter++
        }
    }

    fun renameFile(context: Context, uri: Uri, newFileName: String): Uri? {
        try {
            val docFile = androidx.documentfile.provider.DocumentFile.fromSingleUri(context, uri)
            if (docFile != null && docFile.exists()) {
                if (docFile.renameTo(newFileName)) {
                    return docFile.uri
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        try {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.MediaColumns.DISPLAY_NAME, newFileName)
            }
            val count = context.contentResolver.update(uri, values, null, null)
            if (count > 0) return uri
        } catch (e: Exception) {
            e.printStackTrace()
        }

        if (uri.scheme == "file" && uri.path != null) {
            try {
                val oldFile = java.io.File(uri.path!!)
                val newFile = java.io.File(oldFile.parentFile, newFileName)
                if (oldFile.renameTo(newFile)) {
                    return Uri.fromFile(newFile)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        return null
    }

    fun uploadToGoogleDrive(context: Context, uri: android.net.Uri?, uris: List<android.net.Uri>? = null, mimeType: String = "application/pdf") {
        val intent = if (uris != null && uris.size > 1) {
            android.content.Intent(android.content.Intent.ACTION_SEND_MULTIPLE).apply {
                putParcelableArrayListExtra(android.content.Intent.EXTRA_STREAM, java.util.ArrayList(uris))
            }
        } else {
            android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                putExtra(android.content.Intent.EXTRA_STREAM, uri ?: uris?.firstOrNull())
            }
        }

        intent.apply {
            type = mimeType
            `package` = "com.google.android.apps.docs"
            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        try {
            context.startActivity(intent)
        } catch (e: Exception) {
            try {
                val launchIntent = context.packageManager.getLaunchIntentForPackage("com.google.android.apps.docs")
                context.startActivity(launchIntent)
            } catch (ex: Exception) {
                android.widget.Toast.makeText(context, "Google Drive not installed", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun importFile(context: Context, uri: Uri, onCompleteWithUri: ((Uri?) -> Unit)? = null, onComplete: (() -> Unit)? = null) {
        val fileName = getFileName(context, uri)
        val mimeType = context.contentResolver.getType(uri) ?: "*/*"
        val isAppProduced = fileName.contains("filenest", ignoreCase = true) || fileName.startsWith("TTS_", ignoreCase = true) || fileName.contains("qr", ignoreCase = true)

        val subfolder = if (fileName.contains("qr", ignoreCase = true)) {
            "QR"
        } else if (mimeType.contains("audio") || fileName.lowercase().endsWith(".mp3") || fileName.lowercase().endsWith(".wav") || fileName.lowercase().endsWith(".m4a") || fileName.lowercase().endsWith(".aac")) {
            "Audio"
        } else if (mimeType.contains("pdf") || fileName.lowercase().endsWith(".pdf")) {
            "PDF"
        } else if (fileName.lowercase().endsWith(".filenest")) {
            "BugReport"
        } else if (!isAppProduced) {
            "UserProducedDocuments"
        } else {
            "Images"
        }

        val targetUri = getTargetUri(context, fileName, mimeType, subfolder)
        if (targetUri != null) {
            try {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    context.contentResolver.openOutputStream(targetUri)?.use { output ->
                        input.copyTo(output)
                    }
                }
                onCompleteWithUri?.invoke(targetUri)
                onComplete?.invoke()
            } catch (e: Exception) {
                e.printStackTrace()
                onCompleteWithUri?.invoke(null)
                onComplete?.invoke()
            }
        } else {
            onCompleteWithUri?.invoke(null)
            onComplete?.invoke()
        }
    }

    fun importFile(context: Context, uri: Uri, onComplete: () -> Unit) {
        importFile(context, uri, null, onComplete)
    }

    fun moveFileToUserProduced(context: Context, uri: Uri): Boolean {
        return moveFileToFolder(context, uri, "UserProducedDocuments")
    }

    private fun moveFileToFolder(context: Context, uri: Uri, subfolder: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return false

        val resolver = context.contentResolver
        val folderName = getSavingFolderName(context)
        val contentValues = android.content.ContentValues().apply {
            put(android.provider.MediaStore.MediaColumns.RELATIVE_PATH, "${android.os.Environment.DIRECTORY_DOCUMENTS}/$folderName/$subfolder")
        }
        return try {
            resolver.update(uri, contentValues, null, null) > 0
        } catch (e: Exception) {
            false
        }
    }

    fun consolidateFiles(context: Context) {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return
        try {
            val projection = arrayOf(
                android.provider.MediaStore.Files.FileColumns._ID,
                android.provider.MediaStore.Files.FileColumns.DISPLAY_NAME,
                android.provider.MediaStore.Files.FileColumns.RELATIVE_PATH,
                android.provider.MediaStore.Files.FileColumns.MIME_TYPE
            )

            val folderName = getSavingFolderName(context)
            val selection = "${android.provider.MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf("%$folderName%")

            context.contentResolver.query(
                android.provider.MediaStore.Files.getContentUri("external"),
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Files.FileColumns._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Files.FileColumns.DISPLAY_NAME)
                val pathColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Files.FileColumns.RELATIVE_PATH)
                val mimeColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Files.FileColumns.MIME_TYPE)

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val name = cursor.getString(nameColumn) ?: ""
                    val relativePath = cursor.getString(pathColumn) ?: ""
                    val mimeType = cursor.getString(mimeColumn) ?: ""

                    val extension = name.substringAfterLast('.', "").lowercase()
                    
                    val targetSubfolder = when {
                        name.contains("qr", ignoreCase = true) -> "QR"
                        extension == "pdf" -> "PDF"
                        extension in listOf("jpg", "jpeg", "png", "webp", "heic", "heif") -> "Images"
                        extension in listOf("mp3", "wav", "m4a", "aac", "flac", "ogg") -> "Audio"
                        extension == "filenest" -> "BugReport"
                        else -> "UserProducedDocuments"
                    }

                    val currentSubfolder = relativePath.trim('/').split('/').lastOrNull() ?: ""

                    // Check if it's already in the correct folder structure
                    val pathLower = relativePath.lowercase().replace("\\", "/").trim('/')
                    val segments = pathLower.split('/')
                    val isInCorrectParent = segments.contains(folderName.lowercase())
                    
                    // If it's already in BugReport, leave it there
                    if (currentSubfolder == "BugReport") continue

                    // If it's already in the correct hierarchy and correct subfolder, skip
                    if (isInCorrectParent && currentSubfolder.equals(targetSubfolder, ignoreCase = true)) {
                        continue
                    }

                    // If it's not in the correct folder, move it
                    if (currentSubfolder != targetSubfolder) {
                        val contentUri = android.content.ContentUris.withAppendedId(
                            android.provider.MediaStore.Files.getContentUri("external"),
                            id
                        )
                        moveFileToFolder(context, contentUri, targetSubfolder)
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun createMissingFolders(context: Context) {
        val customUri = getSavingFolderUri(context)
        if (customUri != null) {
            try {
                val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, customUri)
                if (root != null && root.exists()) {
                    val subfolders = listOf("PDF", "Images", "Audio", "QR", "UserProducedDocuments", "BugReport")
                    subfolders.forEach {
                        if (root.findFile(it) == null) {
                            root.createDirectory(it)
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            return
        }

        // Always ensure MediaStore folders exist as well or at least the logic handles them
        try {
            val folderName = getSavingFolderName(context)
            val documents = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOCUMENTS)
            val filenest = File(documents, folderName)
            val subfolders = listOf("PDF", "Images", "Audio", "QR", "UserProducedDocuments", "BugReport")
            subfolders.forEach {
                val folder = File(filenest, it)
                if (!folder.exists()) {
                    folder.mkdirs()
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    fun getFileDate(context: Context, uri: Uri): String {
        return try {
            if (uri.scheme == "content") {
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val indexMod = cursor.getColumnIndex(android.provider.MediaStore.MediaColumns.DATE_MODIFIED)
                        val indexSAF = cursor.getColumnIndex(android.provider.DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                        val timestamp = when {
                            indexSAF != -1 -> cursor.getLong(indexSAF)
                            indexMod != -1 -> cursor.getLong(indexMod) * 1000
                            else -> 0L
                        }
                        if (timestamp > 0) {
                            return java.text.SimpleDateFormat("MMM dd, yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(timestamp))
                        }
                    }
                }
            } else if (uri.scheme == "file") {
                uri.path?.let {
                    val file = File(it)
                    return java.text.SimpleDateFormat("MMM dd, yyyy HH:mm", java.util.Locale.getDefault()).format(java.util.Date(file.lastModified()))
                }
            }
            "Unknown Date"
        } catch (e: Exception) {
            "Unknown Date"
        }
    }

    fun getFilePath(context: Context, uri: Uri): String {
        return try {
            if (uri.scheme == "content") {
                val decoded = Uri.decode(uri.toString())
                if (decoded.contains("primary:")) {
                    decoded.substringAfter("primary:").substringBefore(":")
                } else if (uri.path?.contains("tree") == true) {
                    uri.path?.substringAfter("tree/")?.substringBefore(":") ?: uri.path ?: "Internal Storage"
                } else {
                    "Internal Storage"
                }
            } else {
                uri.path ?: "Unknown"
            }
        } catch (e: Exception) {
            "Unknown"
        }
    }

    fun getSubfolderForFile(fileName: String): String {
        val extension = fileName.substringAfterLast('.', "").lowercase()
        return when {
            fileName.contains("qr", ignoreCase = true) -> "QR"
            extension == "pdf" -> "PDF"
            extension in listOf("jpg", "jpeg", "png", "webp", "heic", "heif") -> "Images"
            extension == "filenest" -> "BugReport"
            else -> "UserProducedDocuments"
        }
    }

    fun getAllFilenestFiles(context: Context): List<Pair<Uri, String>> {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.Q) return emptyList()
        val files = mutableListOf<Pair<Uri, String>>()
        try {
            val projection = arrayOf(
                android.provider.MediaStore.Files.FileColumns._ID,
                android.provider.MediaStore.Files.FileColumns.DISPLAY_NAME,
                android.provider.MediaStore.Files.FileColumns.RELATIVE_PATH
            )

            val folderName = getSavingFolderName(context)
            val selection = "${android.provider.MediaStore.Files.FileColumns.RELATIVE_PATH} LIKE ?"
            val selectionArgs = arrayOf("%$folderName%")

            context.contentResolver.query(
                android.provider.MediaStore.Files.getContentUri("external"),
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val idColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Files.FileColumns._ID)
                val nameColumn = cursor.getColumnIndexOrThrow(android.provider.MediaStore.Files.FileColumns.DISPLAY_NAME)
                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idColumn)
                    val name = cursor.getString(nameColumn) ?: "file"
                    val contentUri = android.content.ContentUris.withAppendedId(
                        android.provider.MediaStore.Files.getContentUri("external"),
                        id
                    )
                    files.add(contentUri to name)
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return files
    }

    fun deleteFile(context: Context, uri: Uri): Boolean {
        // 1. Try DocumentFile deletion (for SAF Tree / Document URIs)
        try {
            val docFile = androidx.documentfile.provider.DocumentFile.fromSingleUri(context, uri)
            if (docFile != null && docFile.exists()) {
                if (docFile.delete()) return true
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // 2. Try DocumentsContract.deleteDocument directly
        try {
            if (android.provider.DocumentsContract.isDocumentUri(context, uri) || uri.toString().contains("documents")) {
                if (android.provider.DocumentsContract.deleteDocument(context.contentResolver, uri)) {
                    return true
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // 3. Try ContentResolver.delete (for MediaStore URIs)
        try {
            val rows = context.contentResolver.delete(uri, null, null)
            if (rows > 0) return true
        } catch (e: Exception) {
            e.printStackTrace()
        }

        // 4. Try File.delete for file:// URIs
        if (uri.scheme == "file" && uri.path != null) {
            try {
                val file = java.io.File(uri.path!!)
                if (file.exists()) return file.delete()
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        return false
    }

    fun deleteIfZeroSize(context: Context, uri: Uri): Boolean {
        try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                if (pfd.statSize <= 0) {
                    context.contentResolver.delete(uri, null, null)
                    return true
                }
            }
        } catch (e: Exception) {
            try {
                context.contentResolver.delete(uri, null, null)
                return true
            } catch (ex: Exception) {}
        }
        return false
    }

    suspend fun migrateFiles(
        context: Context,
        newBaseUri: Uri,
        onProgress: (Int, Int, String) -> Unit,
        onCancelled: () -> Boolean
    ): Boolean {
        return withContext(Dispatchers.IO) {
            val allFiles = getAllFilenestFiles(context)
            val total = allFiles.size
            var current = 0
            var success = true

            val root = androidx.documentfile.provider.DocumentFile.fromTreeUri(context, newBaseUri) ?: return@withContext false

            for ((uri, name) in allFiles) {
                if (onCancelled()) return@withContext false
                
                current++
                onProgress(current, total, name)

                val subfolderName = getSubfolderForFile(name)
                val targetDir = root.findFile(subfolderName) ?: root.createDirectory(subfolderName) ?: root
                
                // Avoid duplicates
                var targetName = name
                var count = 1
                while (targetDir.findFile(targetName) != null) {
                    val base = name.substringBeforeLast('.')
                    val ext = name.substringAfterLast('.', "")
                    targetName = if (ext.isNotEmpty()) "$base ($count).$ext" else "$name ($count)"
                    count++
                }

                val mimeType = context.contentResolver.getType(uri) ?: "application/octet-stream"
                val newFile = targetDir.createFile(mimeType, targetName)
                
                if (newFile != null) {
                    var retryCount = 0
                    var moved = false
                    while (retryCount < 3 && !moved) {
                        try {
                            context.contentResolver.openInputStream(uri)?.use { input ->
                                context.contentResolver.openOutputStream(newFile.uri)?.use { output ->
                                    input.copyTo(output)
                                }
                            }
                            // Delete old file after successful copy
                            context.contentResolver.delete(uri, null, null)
                            moved = true
                        } catch (e: Exception) {
                            retryCount++
                            if (retryCount >= 3) {
                                e.printStackTrace()
                                success = false
                            } else {
                                kotlinx.coroutines.delay(500)
                            }
                        }
                    }
                } else {
                    success = false
                }
            }
            success
        }
    }
}
