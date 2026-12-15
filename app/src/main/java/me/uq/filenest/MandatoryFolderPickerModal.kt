package me.uq.filenest

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

@Composable
fun MandatoryFolderPickerModal(
    onFolderConfigured: () -> Unit
) {
    val context = LocalContext.current
    var warningMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    val folderPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri: Uri? ->
        if (uri != null) {
            when (val result = StorageFolderManager.processAndSaveSelectedFolder(context, uri)) {
                is ProcessFolderResult.Success -> {
                    Toast.makeText(context, "Storage folder set to '${result.folderName}'", Toast.LENGTH_SHORT).show()
                    onFolderConfigured()
                }
                is ProcessFolderResult.Warning -> {
                    warningMessage = result.message
                }
                is ProcessFolderResult.Error -> {
                    errorMessage = result.message
                }
            }
        }
    }

    Dialog(
        onDismissRequest = { /* Mandatory: Cannot dismiss without selecting a folder */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false
        )
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .wrapContentHeight(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(64.dp)
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Storage Folder Required",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = "Filenest requires a designated folder on your device to safely save and organize your QR codes, PDFs, images, and documents. Please select a folder (e.g. Documents).",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.Gray,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(24.dp))

                Button(
                    onClick = { folderPickerLauncher.launch(null) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(imageVector = Icons.Default.Folder, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Select Storage Folder")
                }
            }
        }
    }

    // Warning Alert Dialog if restricted directory (Download / Android) selected
    warningMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { warningMessage = null },
            icon = {
                Icon(
                    imageVector = Icons.Default.Warning,
                    contentDescription = null,
                    tint = Color(0xFFFF9800),
                    modifier = Modifier.size(40.dp)
                )
            },
            title = { Text("Restricted Folder Selected", fontWeight = FontWeight.Bold) },
            text = { Text(msg) },
            confirmButton = {
                Button(
                    onClick = {
                        warningMessage = null
                        folderPickerLauncher.launch(null)
                    }
                ) {
                    Text("Choose Different Folder")
                }
            }
        )
    }

    // Error Alert Dialog if folder selection failed
    errorMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("Folder Setup Error") },
            text = { Text(msg) },
            confirmButton = {
                Button(
                    onClick = {
                        errorMessage = null
                        folderPickerLauncher.launch(null)
                    }
                ) {
                    Text("Try Again")
                }
            }
        )
    }
}
