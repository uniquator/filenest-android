package me.uq.filenest

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.documentfile.provider.DocumentFile

sealed class ProcessFolderResult {
    data class Success(val finalUri: Uri, val folderName: String) : ProcessFolderResult()
    data class Warning(val message: String) : ProcessFolderResult()
    data class Error(val message: String) : ProcessFolderResult()
}

object StorageFolderManager {

    val REQUIRED_SUBFOLDERS = listOf("PDF", "Images", "Audio", "QR", "UserProducedDocuments", "BugReport")

    fun isRestrictedFolder(context: Context, uri: Uri): String? {
        val docFile = DocumentFile.fromTreeUri(context, uri)
        val folderName = (docFile?.name ?: "").lowercase()

        // Extract tree document ID (e.g., "primary:Documents", "primary:Android", "primary:Download", "primary:DCIM")
        val treeId = try {
            if (DocumentsContract.isTreeUri(uri)) {
                (DocumentsContract.getTreeDocumentId(uri) ?: "").lowercase()
            } else {
                Uri.decode(uri.toString()).lowercase().substringAfter("/tree/").substringBefore("/document/")
            }
        } catch (e: Exception) {
            Uri.decode(uri.toString()).lowercase().substringAfter("/tree/").substringBefore("/document/")
        }

        // Relative path inside storage root (e.g. "documents", "android/data", "dcim", "download")
        val relativePath = if (treeId.contains(":")) {
            treeId.substringAfter(":")
        } else {
            treeId
        }

        val pathSegments = relativePath.split('/').filter { it.isNotBlank() }
        val firstSegment = pathSegments.firstOrNull() ?: ""

        // 1. Check DCIM
        val isDcim = folderName == "dcim" || firstSegment == "dcim" || pathSegments.contains("dcim")
        if (isDcim) {
            return "The 'DCIM' folder is reserved for camera photos and media. Please select a dedicated folder such as 'Documents' or a custom directory."
        }

        // 2. Check Download / Downloads
        val isDownload = folderName == "download" || folderName == "downloads" ||
                firstSegment == "download" || firstSegment == "downloads" ||
                pathSegments.contains("download") || pathSegments.contains("downloads")
        if (isDownload) {
            return "The 'Download' directory is restricted by system storage policies. Please choose a dedicated directory like 'Documents' or a custom folder."
        }

        // 3. Check Android
        val isAndroid = folderName == "android" || firstSegment == "android" || pathSegments.contains("android")
        if (isAndroid) {
            return "The 'Android' directory is a protected system folder. Please select a dedicated folder such as 'Documents' or a custom directory."
        }

        return null
    }

    fun processAndSaveSelectedFolder(context: Context, uri: Uri): ProcessFolderResult {
        // 1. Validate against restricted folders (DCIM / Download / Android)
        val warningMsg = isRestrictedFolder(context, uri)
        if (warningMsg != null) {
            return ProcessFolderResult.Warning(warningMsg)
        }

        return try {
            val rootDoc = DocumentFile.fromTreeUri(context, uri)
                ?: return ProcessFolderResult.Error("Cannot access the selected folder.")

            if (!rootDoc.exists() || !rootDoc.canWrite()) {
                return ProcessFolderResult.Error("The selected folder is not writable.")
            }

            val selectedName = rootDoc.name ?: "Folder"
            val targetRoot: DocumentFile = if (selectedName.lowercase().contains("filenest")) {
                rootDoc
            } else {
                rootDoc.findFile("Filenest") ?: rootDoc.createDirectory("Filenest") ?: rootDoc
            }

            // Take persistable permission for the granted URI
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (e: Exception) {
                // Ignore if permission taking fails on sub-tree
            }

            try {
                if (targetRoot.uri != uri) {
                    context.contentResolver.takePersistableUriPermission(
                        targetRoot.uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                    )
                }
            } catch (e: Exception) {}

            // Save to shared preferences
            val finalUriStr = targetRoot.uri.toString()
            val finalFolderName = targetRoot.name ?: "Filenest"
            
            val prefs = context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            prefs.edit().apply {
                putString("saf_folder_uri", finalUriStr)
                putString("saving_folder_uri", finalUriStr)
                putString("saving_folder_name", finalFolderName)
                putBoolean("use_saf_folder_only", true)
                putBoolean("use_system_picker_only", true)
                putBoolean("onboarding_complete", true)
                apply()
            }

            // Create standard subfolder directories
            REQUIRED_SUBFOLDERS.forEach { subfolder ->
                if (targetRoot.findFile(subfolder) == null) {
                    try {
                        targetRoot.createDirectory(subfolder)
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }
            }

            ProcessFolderResult.Success(targetRoot.uri, finalFolderName)
        } catch (e: Exception) {
            e.printStackTrace()
            ProcessFolderResult.Error("Failed to configure storage directory: ${e.localizedMessage}")
        }
    }

    fun isStorageFolderConfigured(context: Context): Boolean {
        val uri = FileUtils.getSavingFolderUri(context) ?: return false
        return try {
            val root = DocumentFile.fromTreeUri(context, uri)
            root != null && root.exists() && root.canWrite()
        } catch (e: Exception) {
            false
        }
    }

    fun setupDefaultAppMediaStorage(context: Context) {
        val prefs = context.getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        prefs.edit().apply {
            remove("saf_folder_uri")
            remove("saving_folder_uri")
            putString("saving_folder_name", "Filenest")
            putBoolean("use_default_app_storage", true)
            putBoolean("onboarding_complete", true)
            apply()
        }

        try {
            val mediaDirs = context.externalMediaDirs
            val mediaRoot = mediaDirs.firstOrNull() ?: context.getExternalFilesDir(null)
            if (mediaRoot != null) {
                val filenestDir = java.io.File(mediaRoot, "Filenest")
                if (!filenestDir.exists()) {
                    filenestDir.mkdirs()
                }
                REQUIRED_SUBFOLDERS.forEach { subfolder ->
                    val subDir = java.io.File(filenestDir, subfolder)
                    if (!subDir.exists()) {
                        subDir.mkdirs()
                    }
                }
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }
}
