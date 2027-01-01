package me.uq.filenest

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Header title component for PDF/Document tools displaying an editable title ("Untitled File")
 * styled like static heading text, with small grey tool subtitle underneath.
 * Clicking opens a dialog text box allowing the user to write, edit, or delete the text (rejecting empty input).
 */
@Composable
fun InlineEditablePdfTitle(
    title: String,
    onTitleChange: (String) -> Unit,
    toolName: String,
    modifier: Modifier = Modifier
) {
    var showEditDialog by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clickable {
                showEditDialog = true
            }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start
        ) {
            Text(
                text = if (title.isBlank()) "Untitled File" else title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Icon(
                imageVector = Icons.Rounded.Edit,
                contentDescription = "Edit title",
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                modifier = Modifier.size(16.dp)
            )
        }
        Text(
            text = toolName,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
            maxLines = 1
        )
    }

    if (showEditDialog) {
        var textState by remember { mutableStateOf(if (title.isBlank()) "Untitled File" else title) }
        val isError = textState.trim().isEmpty()

        AlertDialog(
            onDismissRequest = { showEditDialog = false },
            title = {
                Text(text = "Edit File Name", fontWeight = FontWeight.Bold)
            },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()).imePadding()) {
                    OutlinedTextField(
                        value = textState,
                        onValueChange = { textState = it },
                        label = { Text("File Name") },
                        singleLine = true,
                        isError = isError,
                        trailingIcon = {
                            if (textState.isNotEmpty()) {
                                IconButton(onClick = { textState = "" }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear text")
                                }
                            }
                        },
                        supportingText = {
                            if (isError) {
                                Text("File name cannot be empty", color = MaterialTheme.colorScheme.error)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val trimmed = textState.trim()
                        if (trimmed.isNotEmpty()) {
                            onTitleChange(trimmed)
                            showEditDialog = false
                        }
                    },
                    enabled = !isError,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
