@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme
import java.io.File
import java.util.Locale

data class TtsLanguage(val name: String, val locale: Locale)

class TtsActivity : ComponentActivity(), TextToSpeech.OnInitListener {

    private var tts: TextToSpeech? = null
    private val isTtsInitialized = mutableStateOf(false)
    private val isSpeakingState = mutableStateOf(false)

    private var pendingSaveTempFile: File? = null
    private var pendingSaveFileName: String? = null
    private val isSavingAudioState = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        tts = TextToSpeech(this, this)

        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"

            FilenestTheme(themeMode = themeMode) {
                TtsScreen(
                    tts = tts,
                    isInitialized = isTtsInitialized.value,
                    isSpeaking = isSpeakingState.value,
                    isSavingAudio = isSavingAudioState.value,
                    onBack = { finish() },
                    onSpeakingStateChanged = { speaking -> isSpeakingState.value = speaking },
                    onPrepareSaveAudio = { tempFile, fileName ->
                        pendingSaveTempFile = tempFile
                        pendingSaveFileName = fileName
                        isSavingAudioState.value = true
                    },
                    onSavingAudioStateChanged = { saving -> isSavingAudioState.value = saving }
                )
            }
        }
    }

    override fun onInit(status: Int) {
        if (status == TextToSpeech.SUCCESS) {
            isTtsInitialized.value = true
            tts?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    if (utteranceId?.startsWith("FILENEST_TTS_SAVE") == true) {
                        isSavingAudioState.value = true
                    } else {
                        isSpeakingState.value = true
                    }
                }

                override fun onDone(utteranceId: String?) {
                    if (utteranceId?.startsWith("FILENEST_TTS_SAVE") == true) {
                        isSavingAudioState.value = false
                        val fileToImport = pendingSaveTempFile
                        val fileNameToReport = pendingSaveFileName ?: "TTS_Audio.mp3"
                        pendingSaveTempFile = null
                        pendingSaveFileName = null

                        runOnUiThread {
                            if (fileToImport != null && fileToImport.exists() && fileToImport.length() > 0) {
                                FileUtils.importFile(this@TtsActivity, Uri.fromFile(fileToImport)) {
                                    Toast.makeText(
                                        this@TtsActivity,
                                        "Saved audio as $fileNameToReport (${FileUtils.formatFileSize(fileToImport.length())})",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            } else {
                                Toast.makeText(
                                    this@TtsActivity,
                                    "Failed to save audio file (empty file generated)",
                                    Toast.LENGTH_SHORT
                                ).show()
                            }
                        }
                    } else {
                        isSpeakingState.value = false
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (utteranceId?.startsWith("FILENEST_TTS_SAVE") == true) {
                        isSavingAudioState.value = false
                        pendingSaveTempFile = null
                        pendingSaveFileName = null
                        runOnUiThread {
                            Toast.makeText(this@TtsActivity, "Failed to generate audio file", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        isSpeakingState.value = false
                    }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (utteranceId?.startsWith("FILENEST_TTS_SAVE") == true) {
                        isSavingAudioState.value = false
                        pendingSaveTempFile = null
                        pendingSaveFileName = null
                        runOnUiThread {
                            Toast.makeText(this@TtsActivity, "Failed to generate audio file (Code $errorCode)", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        isSpeakingState.value = false
                    }
                }
            })
        } else {
            isTtsInitialized.value = false
            Toast.makeText(this, "Text-to-Speech initialization failed", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        tts?.stop()
        tts?.shutdown()
        super.onDestroy()
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TtsScreen(
    tts: TextToSpeech?,
    isInitialized: Boolean,
    isSpeaking: Boolean,
    isSavingAudio: Boolean,
    onBack: () -> Unit,
    onSpeakingStateChanged: (Boolean) -> Unit,
    onPrepareSaveAudio: (File, String) -> Unit,
    onSavingAudioStateChanged: (Boolean) -> Unit
) {
    val context = LocalContext.current
    val isDarkMode = LocalDarkTheme.current

    val languages = remember {
        listOf(
            TtsLanguage("Hindi (India)", Locale("hi", "IN")),
            TtsLanguage("English (India)", Locale("en", "IN")),
            TtsLanguage("English (US)", Locale.US),
            TtsLanguage("English (UK)", Locale.UK),
            TtsLanguage("Spanish (Spain)", Locale("es", "ES")),
            TtsLanguage("French (France)", Locale.FRANCE),
            TtsLanguage("German (Germany)", Locale.GERMANY),
            TtsLanguage("Italian (Italy)", Locale.ITALY),
            TtsLanguage("Japanese (Japan)", Locale.JAPAN)
        )
    }

    var selectedLanguage by remember { mutableStateOf(languages[0]) }
    var textToRead by remember { mutableStateOf("") }
    var speechRate by remember { mutableFloatStateOf(1.0f) }
    var pitch by remember { mutableFloatStateOf(1.0f) }

    var expandedLangDropdown by remember { mutableStateOf(false) }

    val maxCharLimit = 5000

    // Check language availability
    val langStatus = remember(selectedLanguage, isInitialized) {
        if (!isInitialized || tts == null) {
            TextToSpeech.LANG_NOT_SUPPORTED
        } else {
            tts.isLanguageAvailable(selectedLanguage.locale)
        }
    }

    val isLangAvailable = langStatus == TextToSpeech.LANG_AVAILABLE ||
            langStatus == TextToSpeech.LANG_COUNTRY_AVAILABLE ||
            langStatus == TextToSpeech.LANG_COUNTRY_VAR_AVAILABLE

    val filePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        uri?.let {
            try {
                context.contentResolver.openInputStream(it)?.use { stream ->
                    val text = stream.bufferedReader().use { reader -> reader.readText() }
                    if (text.isNotEmpty()) {
                        if (text.length > maxCharLimit) {
                            textToRead = text.take(maxCharLimit)
                            Toast.makeText(context, "Loaded text file (truncated to 5000 character limit)", Toast.LENGTH_LONG).show()
                        } else {
                            textToRead = text
                            Toast.makeText(context, "Loaded text file", Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Failed to read file: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun speakText() {
        if (textToRead.isBlank()) {
            Toast.makeText(context, "Please enter some text to speak", Toast.LENGTH_SHORT).show()
            return
        }
        if (tts == null || !isInitialized) {
            Toast.makeText(context, "TTS Engine not ready", Toast.LENGTH_SHORT).show()
            return
        }

        val result = tts.setLanguage(selectedLanguage.locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            Toast.makeText(context, "Voice pack missing for ${selectedLanguage.name}", Toast.LENGTH_SHORT).show()
            return
        }

        tts.setSpeechRate(speechRate)
        tts.setPitch(pitch)

        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, "FILENEST_TTS")
        }

        val speakText = if (textToRead.length > maxCharLimit) textToRead.take(maxCharLimit) else textToRead
        val speakResult = tts.speak(speakText, TextToSpeech.QUEUE_FLUSH, params, "FILENEST_TTS")
        if (speakResult == TextToSpeech.ERROR) {
            Toast.makeText(context, "Error playing audio", Toast.LENGTH_SHORT).show()
        }
    }

    fun stopSpeaking() {
        tts?.stop()
        onSpeakingStateChanged(false)
        onSavingAudioStateChanged(false)
    }

    fun saveAudioToFile() {
        if (textToRead.isBlank()) {
            Toast.makeText(context, "Please enter text to save audio", Toast.LENGTH_SHORT).show()
            return
        }
        if (tts == null || !isInitialized) {
            Toast.makeText(context, "TTS Engine not ready", Toast.LENGTH_SHORT).show()
            return
        }

        val result = tts.setLanguage(selectedLanguage.locale)
        if (result == TextToSpeech.LANG_MISSING_DATA || result == TextToSpeech.LANG_NOT_SUPPORTED) {
            Toast.makeText(context, "Voice pack missing for ${selectedLanguage.name}", Toast.LENGTH_SHORT).show()
            return
        }

        tts.setSpeechRate(speechRate)
        tts.setPitch(pitch)

        val timeStamp = java.text.SimpleDateFormat("ddMMyy_HHmmss", Locale.getDefault()).format(java.util.Date())
        val fileName = "TTS_${selectedLanguage.locale.language.uppercase()}_${timeStamp}.mp3"
        val tempFile = File(context.cacheDir, fileName)

        val utteranceId = "FILENEST_TTS_SAVE_${System.currentTimeMillis()}"
        val params = Bundle().apply {
            putString(TextToSpeech.Engine.KEY_PARAM_UTTERANCE_ID, utteranceId)
        }

        onPrepareSaveAudio(tempFile, fileName)

        val textToSynthesize = if (textToRead.length > maxCharLimit) textToRead.take(maxCharLimit) else textToRead
        val synthResult = tts.synthesizeToFile(textToSynthesize, params, tempFile, utteranceId)
        if (synthResult == TextToSpeech.ERROR) {
            onSavingAudioStateChanged(false)
            Toast.makeText(context, "Failed to start audio synthesis", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Text to Speech", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = {
                        stopSpeaking()
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        },
        containerColor = MaterialTheme.colorScheme.background
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .consumeWindowInsets(innerPadding)
                .imePadding()
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Spacer(modifier = Modifier.height(8.dp))

            // Language Selection Card
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Select Voice Language", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(modifier = Modifier.height(10.dp))

                    Box(modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { expandedLangDropdown = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(selectedLanguage.name, fontWeight = FontWeight.SemiBold)
                                Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                            }
                        }

                        DropdownMenu(
                            expanded = expandedLangDropdown,
                            onDismissRequest = { expandedLangDropdown = false }
                        ) {
                            languages.forEach { lang ->
                                DropdownMenuItem(
                                    text = { Text(lang.name) },
                                    onClick = {
                                        selectedLanguage = lang
                                        expandedLangDropdown = false
                                    }
                                )
                            }
                        }
                    }

                    if (isInitialized && !isLangAvailable) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Default.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                                Spacer(modifier = Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        "Voice data missing for ${selectedLanguage.name}",
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                    Text(
                                        "Install the voice pack to listen offline.",
                                        fontSize = 11.sp,
                                        color = MaterialTheme.colorScheme.onErrorContainer
                                    )
                                }
                                TextButton(
                                    onClick = {
                                        try {
                                            val installIntent = Intent(TextToSpeech.Engine.ACTION_INSTALL_TTS_DATA)
                                            context.startActivity(installIntent)
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Cannot open TTS settings", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                ) {
                                    Text("Install", fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Audio Controls (Speed & Pitch)
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Voice Controls", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Spacer(modifier = Modifier.height(12.dp))

                    // Speed Rate Slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Speech Speed Rate", fontSize = 14.sp)
                        Text(String.format(Locale.getDefault(), "%.1fx", speechRate), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = speechRate,
                        onValueChange = { speechRate = it },
                        valueRange = 0.5f..2.0f,
                        steps = 15
                    )

                    Spacer(modifier = Modifier.height(8.dp))

                    // Pitch Slider
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Voice Pitch", fontSize = 14.sp)
                        Text(String.format(Locale.getDefault(), "%.1fx", pitch), fontWeight = FontWeight.Bold, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary)
                    }
                    Slider(
                        value = pitch,
                        onValueChange = { pitch = it },
                        valueRange = 0.5f..2.0f,
                        steps = 15
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Text Input Box
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Text Input", fontWeight = FontWeight.Bold, fontSize = 16.sp)

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { filePickerLauncher.launch("text/*") }) {
                                Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Import File", fontSize = 12.sp)
                            }
                            if (textToRead.isNotEmpty()) {
                                TextButton(onClick = { textToRead = "" }) {
                                    Text("Clear", fontSize = 12.sp, color = Color.Red)
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(4.dp))

                    // Live Character Counter
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        Text(
                            text = "${textToRead.length} / $maxCharLimit characters",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = if (textToRead.length >= maxCharLimit) MaterialTheme.colorScheme.error else Color.Gray
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    OutlinedTextField(
                        value = textToRead,
                        onValueChange = { input ->
                            if (input.length <= maxCharLimit) {
                                textToRead = input
                            } else {
                                textToRead = input.take(maxCharLimit)
                                Toast.makeText(context, "Maximum 5000 characters allowed", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(180.dp)
                            .bringFocusedFieldIntoView(),
                        placeholder = { Text("Type or paste text here (up to 5000 characters), or import a text file to read aloud...") },
                        shape = RoundedCornerShape(14.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Action Buttons (Play / Stop / Save Audio)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (isSpeaking) {
                    Button(
                        onClick = { stopSpeaking() },
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Stop Audio", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    }
                } else {
                    Button(
                        onClick = { speakText() },
                        modifier = Modifier
                            .weight(1f)
                            .height(54.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
                    ) {
                        Icon(Icons.Default.VolumeUp, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Speak Text", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }

                OutlinedButton(
                    onClick = { saveAudioToFile() },
                    enabled = !isSavingAudio,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    if (isSavingAudio) {
                        ContainedLoadingIndicator(modifier = Modifier.size(24.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Saving...", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    } else {
                        Icon(Icons.Default.Download, contentDescription = null)
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Save MP3", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                    }
                }
            }

            Spacer(modifier = Modifier.height(32.dp))
        }

        if (isSavingAudio) {
            AlertDialog(
                onDismissRequest = { },
                title = { Text("Generating Audio File") },
                text = {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        ContainedLoadingIndicator()
                        Text("Synthesizing audio... Please wait while the file is generated.")
                    }
                },
                confirmButton = {}
            )
        }
    }
}
