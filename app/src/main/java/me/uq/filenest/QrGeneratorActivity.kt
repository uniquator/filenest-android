package me.uq.filenest

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Bundle
import android.widget.Toast
import java.util.Locale
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.FileProvider
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme
import java.io.File
import java.io.FileOutputStream

enum class QrType(val title: String) {
    TEXT("Text"),
    URL("URL"),
    VCARD("Contact"),
    UPI("UPI"),
    WHATSAPP("WhatsApp"),
    INSTAGRAM("Instagram"),
    YOUTUBE("YouTube"),
    WIFI("Wi-Fi")
}

class QrGeneratorActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            FilenestTheme(themeMode = themeMode) {
                QrGeneratorScreen(onBack = { finish() })
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrGeneratorScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val isDarkMode = LocalDarkTheme.current
    val prefs = remember { context.getSharedPreferences("qr_prefs", Context.MODE_PRIVATE) }

    // State
    var selectedType by remember { 
        mutableStateOf(QrType.valueOf(prefs.getString("last_type", QrType.TEXT.name) ?: QrType.TEXT.name)) 
    }
    
    // Modals State
    var showSaveModal by remember { mutableStateOf(false) }
    var showMandatoryFolderPicker by remember { mutableStateOf(false) }
    var pendingSaveAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun checkFolderAndRun(action: () -> Unit) {
        if (!StorageFolderManager.isStorageFolderConfigured(context)) {
            pendingSaveAction = action
            showMandatoryFolderPicker = true
        } else {
            action()
        }
    }

    // Inputs
    var textInput by remember { mutableStateOf("") }
    var urlInput by remember { mutableStateOf("") }
    
    // vCard Inputs
    var vCardName by remember { mutableStateOf("") }
    var vCardCompany by remember { mutableStateOf("") }
    var vCardTitle by remember { mutableStateOf("") }
    var vCardMobile by remember { mutableStateOf("") }
    var vCardEmail by remember { mutableStateOf("") }
    var vCardWebsite by remember { mutableStateOf("") }
    var vCardAddress by remember { mutableStateOf("") }
    
    // UPI Inputs
    var upiId by remember { mutableStateOf("") }
    var upiName by remember { mutableStateOf("") }
    var upiAmount by remember { mutableStateOf("") }
    var upiNote by remember { mutableStateOf("") }
    
    // WhatsApp Inputs
    var wsPhone by remember { mutableStateOf("") }
    var wsMessage by remember { mutableStateOf("") }
    
    val defaultCountry = remember {
        val deviceCountryIso = context.resources.configuration.locales.get(0).country
        countries.find { it.name.lowercase() == Locale("", deviceCountryIso).displayCountry.lowercase() } 
            ?: countries.find { it.name == "India" } 
            ?: countries[0]
    }
    var selectedCountry by remember { mutableStateOf(defaultCountry) }
    var showCountryDialog by remember { mutableStateOf(false) }
    
    // Instagram
    var igUsername by remember { mutableStateOf("") }
    
    // YouTube
    var ytHandle by remember { mutableStateOf("") }
    
    // Wi-Fi Inputs
    var wifiSsid by remember { mutableStateOf("") }
    var wifiPassword by remember { mutableStateOf("") }
    var wifiSecurity by remember { mutableStateOf("WPA") }
    var wifiIsHidden by remember { mutableStateOf(false) }
    
    // Validation
    val isUrlValid = remember(urlInput) { 
        urlInput.isEmpty() || android.util.Patterns.WEB_URL.matcher(if (urlInput.startsWith("http", ignoreCase = true)) urlInput else "https://$urlInput").matches() 
    }
    val isUpiValid = remember(upiId) { 
        upiId.isEmpty() || (upiId.substringBeforeLast("@", "").isNotBlank() && upiId.count { it == '@' } == 1 && upiId.substringAfterLast("@").isNotBlank()) 
    }
    val isPhoneValid = remember(wsPhone) { 
        wsPhone.isEmpty() || (wsPhone.startsWith("+") && wsPhone.length >= 10) || wsPhone.length >= 10 
    }
    val isVCardMobileValid = remember(vCardMobile) {
        vCardMobile.isEmpty() || (vCardMobile.startsWith("+") && vCardMobile.length >= 10) || vCardMobile.length >= 10
    }

    val isValid = when (selectedType) {
        QrType.TEXT -> textInput.isNotEmpty()
        QrType.URL -> urlInput.isNotEmpty() && isUrlValid
        QrType.VCARD -> vCardName.isNotEmpty() && vCardMobile.isNotEmpty() && isVCardMobileValid
        QrType.UPI -> upiId.isNotEmpty() && upiName.isNotEmpty() && isUpiValid
        QrType.WHATSAPP -> wsPhone.isNotEmpty() && isPhoneValid
        QrType.INSTAGRAM -> igUsername.isNotEmpty()
        QrType.YOUTUBE -> ytHandle.isNotEmpty()
        QrType.WIFI -> wifiSsid.isNotEmpty()
    }

    // Customization
    var qrSize by remember { mutableIntStateOf(512) }
    val sizes = listOf(128, 256, 384, 512, 768, 1024)
    
    var errorLevel by remember { mutableStateOf(ErrorCorrectionLevel.M) }
    val levels = listOf(ErrorCorrectionLevel.L, ErrorCorrectionLevel.M, ErrorCorrectionLevel.Q, ErrorCorrectionLevel.H)

    // Derived QR Content
    val qrContent = remember(
        selectedType, textInput, urlInput, 
        vCardName, vCardCompany, vCardTitle, vCardMobile, vCardEmail, vCardWebsite, vCardAddress,
        upiId, upiName, upiAmount, upiNote,
        wsPhone, wsMessage, selectedCountry,
        igUsername, ytHandle,
        wifiSsid, wifiPassword, wifiSecurity, wifiIsHidden
    ) {
        when (selectedType) {
            QrType.TEXT -> textInput
            QrType.URL -> if (urlInput.isNotEmpty() && !urlInput.startsWith("http")) "https://$urlInput" else urlInput
            QrType.VCARD -> if (vCardName.isNotEmpty() && vCardMobile.isNotEmpty()) {
                val mobileWithCode = if (vCardMobile.startsWith("+")) {
                    vCardMobile
                } else {
                    "+${selectedCountry.code}$vCardMobile"
                }
                QrUtils.generateVCard(
                    fullName = vCardName,
                    mobile = mobileWithCode,
                    company = vCardCompany,
                    title = vCardTitle,
                    email = vCardEmail,
                    website = vCardWebsite,
                    address = vCardAddress
                )
            } else ""
            QrType.UPI -> if (upiId.isNotEmpty() && upiName.isNotEmpty()) QrUtils.generateUpiUrl(upiId, upiName, upiAmount, upiNote) else ""
            QrType.WHATSAPP -> if (wsPhone.isNotEmpty()) {
                val phoneWithCode = if (wsPhone.startsWith("+")) {
                    wsPhone
                } else {
                    "+${selectedCountry.code}$wsPhone"
                }
                QrUtils.generateWhatsAppUrl(phoneWithCode, wsMessage)
            } else ""
            QrType.INSTAGRAM -> if (igUsername.isNotEmpty()) "https://instagram.com/${igUsername.trim().removePrefix("@").trimEnd('/')}" else ""
            QrType.YOUTUBE -> if (ytHandle.isNotEmpty()) "https://youtube.com/@${ytHandle.trim().removePrefix("@").trimEnd('/')}" else ""
            QrType.WIFI -> if (wifiSsid.isNotEmpty()) QrUtils.generateWifiUrl(wifiSsid, wifiPassword, wifiSecurity, wifiIsHidden) else ""
        }
    }

    val qrBitmap = remember(qrContent, qrSize, errorLevel, isValid) {
        if (isValid && qrContent.isNotEmpty()) QrUtils.generateQrBitmap(qrContent, qrSize, errorLevel) else null
    }

    // Save last selected type
    LaunchedEffect(selectedType) {
        prefs.edit().putString("last_type", selectedType.name).apply()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("QR Code Generator", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(imageVector = Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back", modifier = Modifier.size(28.dp))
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // QR Preview Card
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .padding(vertical = 16.dp),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (qrBitmap != null) {
                        Image(
                            bitmap = qrBitmap.asImageBitmap(),
                            contentDescription = "QR Code Preview",
                            modifier = Modifier
                                .fillMaxSize(0.8f)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(
                                imageVector = Icons.Default.QrCode,
                                contentDescription = null,
                                modifier = Modifier.size(80.dp),
                                tint = Color.Gray.copy(alpha = 0.5f)
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                "No data entered",
                                color = Color.Gray,
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }
            }

            // Type Selector
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(vertical = 8.dp)
            ) {
                items(QrType.entries.toTypedArray()) { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { selectedType = type },
                        label = { Text(type.title) },
                        leadingIcon = {
                            when (type) {
                                QrType.TEXT -> Icon(Icons.Default.Notes, contentDescription = null, modifier = Modifier.size(18.dp))
                                QrType.URL -> Icon(Icons.Default.Language, contentDescription = null, modifier = Modifier.size(18.dp))
                                QrType.VCARD -> Icon(Icons.Default.AccountCircle, contentDescription = null, modifier = Modifier.size(18.dp))
                                QrType.UPI -> Icon(painterResource(R.drawable.upi), contentDescription = null, modifier = Modifier.size(18.dp))
                                QrType.WHATSAPP -> Icon(painterResource(R.drawable.whatsapp), contentDescription = null, modifier = Modifier.size(18.dp))
                                QrType.INSTAGRAM -> Icon(painterResource(R.drawable.instagram), contentDescription = null, modifier = Modifier.size(18.dp))
                                QrType.YOUTUBE -> Icon(painterResource(R.drawable.youtube), contentDescription = null, modifier = Modifier.size(18.dp))
                                QrType.WIFI -> Icon(Icons.Default.Wifi, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                        },
                        shape = RoundedCornerShape(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Inputs based on type
            Column(modifier = Modifier.fillMaxWidth()) {
                when (selectedType) {
                    QrType.TEXT -> {
                        OutlinedTextField(
                            value = textInput,
                            onValueChange = { textInput = it },
                            modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                            label = { Text("Plain Text") },
                            maxLines = 6,
                            placeholder = { Text("Enter your text here...") },
                            shape = RoundedCornerShape(12.dp),
                            minLines = 3,
                            supportingText = { Text("${textInput.length} characters") }
                        )
                    }
                    QrType.URL -> {
                        OutlinedTextField(
                            value = urlInput,
                            onValueChange = { urlInput = it },
                            modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                            label = { Text("Website URL") },
                            placeholder = { Text("example.com") },
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                            isError = !isUrlValid,
                            supportingText = { if (!isUrlValid) Text("Please enter a valid URL") }
                        )
                    }
                    QrType.VCARD -> {
                        vCardInputs(
                            name = vCardName, onNameChange = { vCardName = it },
                            company = vCardCompany, onCompanyChange = { vCardCompany = it },
                            title = vCardTitle, onTitleChange = { vCardTitle = it },
                            mobile = vCardMobile, onMobileChange = { vCardMobile = it },
                            email = vCardEmail, onEmailChange = { vCardEmail = it },
                            website = vCardWebsite, onWebsiteChange = { vCardWebsite = it },
                            address = vCardAddress, onAddressChange = { vCardAddress = it },
                            isMobileError = !isVCardMobileValid,
                            country = selectedCountry,
                            onCountryClick = { showCountryDialog = true }
                        )
                    }
                    QrType.UPI -> {
                        upiInputs(
                            id = upiId, onIdChange = { upiId = it },
                            name = upiName, onNameChange = { upiName = it },
                            amount = upiAmount, onAmountChange = { upiAmount = it },
                            note = upiNote, onNoteChange = { upiNote = it },
                            isIdError = !isUpiValid
                        )
                    }
                    QrType.WHATSAPP -> {
                        whatsappInputs(
                            phone = wsPhone, onPhoneChange = { wsPhone = it },
                            message = wsMessage, onMessageChange = { wsMessage = it },
                            country = selectedCountry, onCountryClick = { showCountryDialog = true },
                            isPhoneError = !isPhoneValid
                        )
                    }
                    QrType.INSTAGRAM -> {
                        OutlinedTextField(
                            value = igUsername,
                            onValueChange = { igUsername = it },
                            modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                            label = { Text("Instagram Username") },
                            placeholder = { Text("username") },
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            leadingIcon = { Text("@ ", modifier = Modifier.padding(start = 12.dp), fontWeight = FontWeight.Bold) }
                        )
                    }
                    QrType.YOUTUBE -> {
                        OutlinedTextField(
                            value = ytHandle,
                            onValueChange = { ytHandle = it },
                            modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                            label = { Text("YouTube Channel Handle") },
                            placeholder = { Text("handle") },
                            shape = RoundedCornerShape(12.dp),
                            singleLine = true,
                            leadingIcon = { Text("@ ", modifier = Modifier.padding(start = 12.dp), fontWeight = FontWeight.Bold) }
                        )
                    }
                    QrType.WIFI -> {
                        wifiInputs(
                            ssid = wifiSsid, onSsidChange = { wifiSsid = it },
                            password = wifiPassword, onPasswordChange = { wifiPassword = it },
                            security = wifiSecurity, onSecurityChange = { wifiSecurity = it },
                            isHidden = wifiIsHidden, onHiddenChange = { wifiIsHidden = it }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Customization Section
            Text(
                "Customization",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.fillMaxWidth()
            )
            
            Spacer(modifier = Modifier.height(16.dp))

            // Size Slider
            Column {
                Text("Size: ${qrSize}px", style = MaterialTheme.typography.bodyMedium)
                Slider(
                    value = sizes.indexOf(qrSize).toFloat(),
                    onValueChange = { qrSize = sizes[it.toInt()] },
                    valueRange = 0f..(sizes.size - 1).toFloat(),
                    steps = sizes.size - 2
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Error Correction
            Column {
                Text("Error Correction", style = MaterialTheme.typography.bodyMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    levels.forEach { level ->
                        val label = when (level) {
                            ErrorCorrectionLevel.L -> "L (7%)"
                            ErrorCorrectionLevel.M -> "M (15%)"
                            ErrorCorrectionLevel.Q -> "Q (25%)"
                            ErrorCorrectionLevel.H -> "H (30%)"
                            else -> level.name
                        }
                        FilterChip(
                            selected = errorLevel == level,
                            onClick = { errorLevel = level },
                            label = { Text(label, fontSize = 10.sp) }
                        )
                    }
                }
                Text(
                    text = when (errorLevel) {
                        ErrorCorrectionLevel.L -> "Best for simplicity and small QR codes."
                        ErrorCorrectionLevel.M -> "Standard default for most uses."
                        ErrorCorrectionLevel.Q -> "Good reliability for slightly damaged codes."
                        ErrorCorrectionLevel.H -> "High reliability, complex but robust."
                        else -> ""
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color.Gray,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            // Primary Actions: Save (Direct) vs Save as Page (Modal)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Button 1: Save (Just saves the QR code image directly)
                Button(
                    onClick = {
                        if (qrBitmap != null) {
                            checkFolderAndRun {
                                saveQr(context, qrBitmap, "qr_${System.currentTimeMillis()}.png", "image/png")
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    enabled = qrBitmap != null
                ) {
                    Icon(Icons.Default.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save")
                }
                
                // Button 2: Save as Page (Opens the Page Layout Customization Modal)
                OutlinedButton(
                    onClick = {
                        if (qrBitmap != null) {
                            checkFolderAndRun {
                                showSaveModal = true
                            }
                        }
                    },
                    modifier = Modifier.weight(1.2f),
                    shape = RoundedCornerShape(12.dp),
                    enabled = qrBitmap != null
                ) {
                    Icon(Icons.Default.PictureAsPdf, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Save as Page")
                }
            }
            
            Spacer(modifier = Modifier.height(12.dp))
            
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        val svg = QrUtils.generateQrSvg(qrContent, errorLevel)
                        if (svg != null) {
                            checkFolderAndRun {
                                saveSvg(context, svg, "qr_${System.currentTimeMillis()}.svg")
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    enabled = qrBitmap != null
                ) {
                    Icon(Icons.Default.Code, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("SVG")
                }

                OutlinedButton(
                    onClick = { 
                        if (qrBitmap != null) copyToClipboard(context, qrBitmap)
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    enabled = qrBitmap != null
                ) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Copy")
                }
                
                OutlinedButton(
                    onClick = { 
                        if (qrBitmap != null) shareQr(context, qrBitmap)
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    enabled = qrBitmap != null
                ) {
                    Icon(Icons.Default.Share, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Share")
                }
            }
            
            Spacer(modifier = Modifier.height(24.dp))
            
            TextButton(
                onClick = {
                    textInput = ""; urlInput = ""; vCardName = ""; vCardCompany = ""; vCardTitle = ""; vCardMobile = ""; vCardEmail = ""; vCardWebsite = ""; vCardAddress = ""; upiId = ""; upiName = ""; upiAmount = ""; upiNote = ""; wsPhone = ""; wsMessage = ""; igUsername = ""; ytHandle = ""; wifiSsid = ""; wifiPassword = ""
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Reset All Fields", color = MaterialTheme.colorScheme.error)
            }
            
            Spacer(modifier = Modifier.height(40.dp))
        }
    }

    if (showCountryDialog) {
        CountryPickerDialog(
            onDismiss = { showCountryDialog = false },
            onSelect = {
                selectedCountry = it
                showCountryDialog = false
            }
        )
    }

    if (showMandatoryFolderPicker) {
        MandatoryFolderPickerModal(
            onFolderConfigured = {
                showMandatoryFolderPicker = false
                val action = pendingSaveAction
                pendingSaveAction = null
                action?.invoke()
            }
        )
    }

    if (showSaveModal && qrBitmap != null) {
        SaveQrModalDialog(
            qrBitmap = qrBitmap,
            onDismiss = { showSaveModal = false },
            onSaveOnlyQr = {
                checkFolderAndRun {
                    saveQr(context, qrBitmap, "qr_${System.currentTimeMillis()}.png", "image/png")
                    showSaveModal = false
                }
            },
            onSaveEditedQr = { pageSize, title, subtitle, description, format ->
                checkFolderAndRun {
                    if (format == "PDF") {
                        val uri = QrUtils.generateEditedQrPdf(
                            context = context,
                            qrBitmap = qrBitmap,
                            pageSize = pageSize,
                            title = title,
                            subtitle = subtitle,
                            description = description,
                            fileName = "qr_doc_${System.currentTimeMillis()}.pdf"
                        )
                        if (uri != null) {
                            Toast.makeText(context, "Edited QR PDF saved successfully!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(context, "Failed to save PDF", Toast.LENGTH_SHORT).show()
                        }
                    } else {
                        val editedBitmap = QrUtils.generateEditedQrBitmap(
                            qrBitmap = qrBitmap,
                            pageSize = pageSize,
                            title = title,
                            subtitle = subtitle,
                            description = description
                        )
                        if (editedBitmap != null) {
                            saveQr(context, editedBitmap, "qr_doc_${System.currentTimeMillis()}.png", "image/png")
                        } else {
                            Toast.makeText(context, "Failed to save Image", Toast.LENGTH_SHORT).show()
                        }
                    }
                    showSaveModal = false
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveQrModalDialog(
    qrBitmap: Bitmap,
    onDismiss: () -> Unit,
    onSaveOnlyQr: () -> Unit,
    onSaveEditedQr: (pageSize: QrPageSize, title: String, subtitle: String, description: String, exportFormat: String) -> Unit
) {
    var selectedPageSize by remember { mutableStateOf(QrPageSize.A4) }
    var titleInput by remember { mutableStateOf("") }
    var subtitleInput by remember { mutableStateOf("") }
    var descriptionInput by remember { mutableStateOf("") }
    var exportFormat by remember { mutableStateOf("PDF") }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 16.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
                    .verticalScroll(rememberScrollState())
                    .imePadding(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            text = "Save QR Code Page",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Select page size & customize text layout",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.Gray
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Page Size Selector
                Text(
                    text = "Page Size",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    QrPageSize.entries.forEach { size ->
                        FilterChip(
                            selected = selectedPageSize == size,
                            onClick = { selectedPageSize = size },
                            label = { Text(size.displayName, fontSize = 11.sp) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Text Customization
                Text(
                    text = "Page Text",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))

                OutlinedTextField(
                    value = titleInput,
                    onValueChange = { titleInput = it },
                    label = { Text("Title (Top, Main Heading)") },
                    placeholder = { Text("e.g. Scan to Pay") },
                    modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = subtitleInput,
                    onValueChange = { subtitleInput = it },
                    label = { Text("Subtitle (Under Title)") },
                    placeholder = { Text("e.g. Store Name / Contact") },
                    modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedTextField(
                    value = descriptionInput,
                    onValueChange = { descriptionInput = it },
                    label = { Text("Description (Under QR Code)") },
                    placeholder = { Text("e.g. Thank you for scanning!") },
                    modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                    minLines = 2,
                    shape = RoundedCornerShape(12.dp)
                )

                Spacer(modifier = Modifier.height(16.dp))

                // Format Selector (PDF vs PNG for Edited QR)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Page Document Format",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = exportFormat == "PDF",
                            onClick = { exportFormat = "PDF" },
                            label = { Text("PDF") }
                        )
                        FilterChip(
                            selected = exportFormat == "PNG",
                            onClick = { exportFormat = "PNG" },
                            label = { Text("PNG") }
                        )
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Live Page Layout Preview
                Text(
                    text = "Layout Preview",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(6.dp))

                Card(
                    modifier = Modifier
                        .fillMaxWidth(0.85f)
                        .aspectRatio(selectedPageSize.aspectRatio),
                    shape = RoundedCornerShape(12.dp),
                    colors = CardDefaults.cardColors(containerColor = Color.White),
                    border = BorderStroke(1.dp, Color.LightGray)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        // Top Titles Area
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (titleInput.isNotEmpty()) {
                                Text(
                                    text = titleInput,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.Black,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 22.sp
                                )
                            } else {
                                Text(
                                    text = "Title",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = Color.LightGray,
                                    textAlign = TextAlign.Center
                                )
                            }

                            if (subtitleInput.isNotEmpty()) {
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = subtitleInput,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.DarkGray,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 16.sp
                                )
                            } else if (titleInput.isEmpty()) {
                                Text(
                                    text = "Subtitle",
                                    fontSize = 13.sp,
                                    color = Color.LightGray,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        // Center QR Code
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                bitmap = qrBitmap.asImageBitmap(),
                                contentDescription = "QR Code Preview",
                                modifier = Modifier
                                    .fillMaxHeight(0.75f)
                                    .aspectRatio(1f)
                            )
                        }

                        // Bottom Description Area
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (descriptionInput.isNotEmpty()) {
                                Text(
                                    text = descriptionInput,
                                    fontSize = 11.sp,
                                    color = Color.DarkGray,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 14.sp
                                )
                            } else {
                                Text(
                                    text = "Description",
                                    fontSize = 11.sp,
                                    color = Color.LightGray,
                                    textAlign = TextAlign.Center
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Save Action Buttons
                Button(
                    onClick = {
                        onSaveEditedQr(selectedPageSize, titleInput, subtitleInput, descriptionInput, exportFormat)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.Download, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Page Layout ($exportFormat)")
                }

                Spacer(modifier = Modifier.height(8.dp))

                OutlinedButton(
                    onClick = onSaveOnlyQr,
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Icon(Icons.Default.QrCode, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Save Only QR (PNG)")
                }
            }
        }
    }
}

@Composable
fun vCardInputs(
    name: String, onNameChange: (String) -> Unit,
    company: String, onCompanyChange: (String) -> Unit,
    title: String, onTitleChange: (String) -> Unit,
    mobile: String, onMobileChange: (String) -> Unit,
    email: String, onEmailChange: (String) -> Unit,
    website: String, onWebsiteChange: (String) -> Unit,
    address: String, onAddressChange: (String) -> Unit,
    isMobileError: Boolean,
    country: Country,
    onCountryClick: () -> Unit
) {
    val isDarkMode = LocalDarkTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(value = name, onValueChange = onNameChange, label = { Text("Full Name*") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), singleLine = true)
        
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                onClick = onCountryClick,
                modifier = Modifier.height(56.dp).width(100.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, Color.Gray.copy(alpha = 0.3f))
            ) {
                Row(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Text(country.flag)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("+${country.code}", fontWeight = FontWeight.Bold)
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            OutlinedTextField(
                value = mobile, 
                onValueChange = { if (it.all { c -> c.isDigit() || c == '+' }) onMobileChange(it) }, 
                label = { Text("Mobile Number*") }, 
                modifier = Modifier.weight(1f).bringFocusedFieldIntoView(), 
                shape = RoundedCornerShape(12.dp), 
                singleLine = true, 
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                isError = isMobileError,
                supportingText = { if (isMobileError) Text("Minimum 10 digits required") }
            )
        }
        
        OutlinedTextField(value = company, onValueChange = onCompanyChange, label = { Text("Company") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), singleLine = true)
        OutlinedTextField(value = title, onValueChange = onTitleChange, label = { Text("Job Title") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), singleLine = true)
        OutlinedTextField(value = email, onValueChange = onEmailChange, label = { Text("Email Address") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email))
        OutlinedTextField(value = website, onValueChange = onWebsiteChange, label = { Text("Website") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        OutlinedTextField(value = address, onValueChange = onAddressChange, label = { Text("Address") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), minLines = 2, maxLines = 4)
    }
}

@Composable
fun upiInputs(
    id: String, onIdChange: (String) -> Unit,
    name: String, onNameChange: (String) -> Unit,
    amount: String, onAmountChange: (String) -> Unit,
    note: String, onNoteChange: (String) -> Unit,
    isIdError: Boolean
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
            value = id, 
            onValueChange = onIdChange, 
            label = { Text("UPI ID*") }, 
            modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), 
            shape = RoundedCornerShape(12.dp), 
            singleLine = true,
            isError = isIdError,
            supportingText = { if (isIdError) Text("Invalid UPI ID") else Text("e.g. name@bank") }
        )
        OutlinedTextField(value = name, onValueChange = onNameChange, label = { Text("Payee Name*") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), singleLine = true)
        OutlinedTextField(value = amount, onValueChange = onAmountChange, label = { Text("Amount (Optional)") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
        OutlinedTextField(value = note, onValueChange = onNoteChange, label = { Text("Transaction Note (Optional)") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), singleLine = true)
    }
}

@Composable
fun whatsappInputs(
    phone: String, onPhoneChange: (String) -> Unit,
    message: String, onMessageChange: (String) -> Unit,
    country: Country, onCountryClick: () -> Unit,
    isPhoneError: Boolean
) {
    val isDarkMode = LocalDarkTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Surface(
                onClick = onCountryClick,
                modifier = Modifier.height(56.dp).width(100.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant,
                border = BorderStroke(1.dp, Color.Gray.copy(alpha = 0.3f))
            ) {
                Row(modifier = Modifier.fillMaxSize().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Text(country.flag)
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("+${country.code}", fontWeight = FontWeight.Bold)
                    Icon(Icons.Default.ArrowDropDown, contentDescription = null)
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            OutlinedTextField(
                value = phone,
                onValueChange = { if (it.all { c -> c.isDigit() || c == '+' }) onPhoneChange(it) },
                modifier = Modifier.weight(1f).bringFocusedFieldIntoView(),
                label = { Text("Phone Number") },
                shape = RoundedCornerShape(12.dp),
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                isError = isPhoneError,
                supportingText = { if (isPhoneError) Text("Minimum 10 digits required") }
            )
        }
        OutlinedTextField(value = message, onValueChange = onMessageChange, label = { Text("Pre-filled Message (Optional)") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), minLines = 2, maxLines = 4)
    }
}

@Composable
fun wifiInputs(
    ssid: String, onSsidChange: (String) -> Unit,
    password: String, onPasswordChange: (String) -> Unit,
    security: String, onSecurityChange: (String) -> Unit,
    isHidden: Boolean, onHiddenChange: (Boolean) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(value = ssid, onValueChange = onSsidChange, label = { Text("Network SSID (Name)*") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), singleLine = true)
        
        OutlinedTextField(value = password, onValueChange = onPasswordChange, label = { Text("Password") }, modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(), shape = RoundedCornerShape(12.dp), singleLine = true)
        
        Text("Security Type", style = MaterialTheme.typography.bodyMedium)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("WPA", "WEP", "nopass").forEach { type ->
                FilterChip(
                    selected = security == type,
                    onClick = { onSecurityChange(type) },
                    label = { Text(if (type == "nopass") "None" else type) },
                    modifier = Modifier.weight(1f)
                )
            }
        }
        
        Row(verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = isHidden, onCheckedChange = onHiddenChange)
            Text("Hidden Network", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

private fun saveQr(context: Context, bitmap: Bitmap, fileName: String, mimeType: String) {
    val targetUri = FileUtils.getTargetUri(context, fileName, mimeType, "QR")
    if (targetUri != null) {
        try {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            }
            Toast.makeText(context, "QR Code saved successfully!", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "Failed to save QR Code", Toast.LENGTH_SHORT).show()
        }
    }
}

private fun saveSvg(context: Context, svg: String, fileName: String) {
    val targetUri = FileUtils.getTargetUri(context, fileName, "image/svg+xml", "QR")
    if (targetUri != null) {
        try {
            context.contentResolver.openOutputStream(targetUri)?.use { out ->
                out.write(svg.toByteArray())
            }
            Toast.makeText(context, "SVG saved successfully!", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) {
            Toast.makeText(context, "Failed to save SVG", Toast.LENGTH_SHORT).show()
        }
    }
}

private fun copyToClipboard(context: Context, bitmap: Bitmap) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    try {
        val cacheFile = File(context.cacheDir, "shared_qr.png")
        FileOutputStream(cacheFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheFile)
        val clip = ClipData.newUri(context.contentResolver, "QR Code", uri)
        clipboard.setPrimaryClip(clip)
        Toast.makeText(context, "QR Code image copied to clipboard", Toast.LENGTH_SHORT).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Failed to copy image", Toast.LENGTH_SHORT).show()
    }
}

private fun shareQr(context: Context, bitmap: Bitmap) {
    try {
        val cacheFile = File(context.cacheDir, "shared_qr.png")
        FileOutputStream(cacheFile).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", cacheFile)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "Share QR Code"))
    } catch (e: Exception) {
        Toast.makeText(context, "Failed to share QR Code", Toast.LENGTH_SHORT).show()
    }
}
