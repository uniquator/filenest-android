package me.uq.filenest

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.ContactsContract
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme
import java.util.concurrent.Executors

class QrScannerActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        
        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
            FilenestTheme(themeMode = themeMode) {
                QrScannerScreen(
                    onBack = { finish() }
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrScannerScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val isDarkMode = LocalDarkTheme.current
    
    val requiredPermissions = arrayOf(Manifest.permission.CAMERA)
    var hasPermissions by remember {
        mutableStateOf(requiredPermissions.all {
            ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED
        })
    }

    var showQrScanner by remember { mutableStateOf(hasPermissions) }
    var scannedBarcode by remember { mutableStateOf<Barcode?>(null) }
    
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasPermissions = results.values.all { it }
        if (hasPermissions) {
            showQrScanner = true
        } else {
            Toast.makeText(context, "Camera permission is required to scan QR codes", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("QR Code Scanner", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = "Back")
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
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = if (scannedBarcode == null) Arrangement.Center else Arrangement.Top
        ) {
            if (!hasPermissions) {
                PermissionRequiredView { permissionLauncher.launch(requiredPermissions) }
            } else {
                if (scannedBarcode == null) {
                    Spacer(modifier = Modifier.height(48.dp))
                    Icon(
                        imageVector = Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(120.dp),
                        tint = MaterialTheme.colorScheme.primary
                    )
                    
                    Spacer(modifier = Modifier.height(32.dp))
                    
                    Text(
                        text = "Scan a QR code to see its content and take actions",
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        color = if (isDarkMode) Color.LightGray else Color.DarkGray
                    )
                    
                    Spacer(modifier = Modifier.height(48.dp))
                    
                    Button(
                        onClick = { showQrScanner = true },
                        modifier = Modifier.fillMaxWidth().height(56.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Text("Start Scanner", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    }
                } else {
                    Spacer(modifier = Modifier.height(24.dp))
                    BarcodeResultCard(barcode = scannedBarcode!!, onRescan = { showQrScanner = true })
                }
            }
        }
    }

    if (showQrScanner) {
        QrScannerDialog(
            onDismiss = { showQrScanner = false },
            onBarcodeDetected = { barcode ->
                scannedBarcode = barcode
                showQrScanner = false
            }
        )
    }
}

@Composable
fun PermissionRequiredView(onGrant: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Default.CameraAlt,
            contentDescription = null,
            modifier = Modifier.size(80.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Camera Permission Required",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "To scan QR codes, we need access to your camera.",
            textAlign = TextAlign.Center,
            color = Color.Gray
        )
        Spacer(modifier = Modifier.height(32.dp))
        Button(
            onClick = onGrant,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Grant Permission")
        }
    }
}

@Composable
fun BarcodeResultCard(barcode: Barcode, onRescan: () -> Unit) {
    val context = LocalContext.current
    val isDarkMode = LocalDarkTheme.current
    
    val barcodeType = barcode.valueType
    val rawValue = barcode.rawValue ?: ""
    
    val isUpi = rawValue.startsWith("upi://", ignoreCase = true)
    val isWhatsApp = rawValue.startsWith("whatsapp://", ignoreCase = true) || 
                   rawValue.contains("wa.me", ignoreCase = true) ||
                   (barcodeType == Barcode.TYPE_URL && rawValue.contains("whatsapp.com", ignoreCase = true))

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isDarkMode) Color(0xFF1E1E1E) else Color(0xFFF5F5F5)
        )
    ) {
        Column(modifier = Modifier.padding(24.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when {
                        isUpi -> Icons.Default.Payments
                        isWhatsApp -> Icons.Default.Sms
                        barcodeType == Barcode.TYPE_URL -> Icons.Default.Language
                        barcodeType == Barcode.TYPE_CONTACT_INFO -> Icons.Default.ContactPage
                        barcodeType == Barcode.TYPE_PHONE -> Icons.Default.Phone
                        barcodeType == Barcode.TYPE_EMAIL -> Icons.Default.Email
                        barcodeType == Barcode.TYPE_WIFI -> Icons.Default.Wifi
                        else -> Icons.Default.TextSnippet
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(28.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = when {
                        isUpi -> "UPI Payment"
                        isWhatsApp -> "WhatsApp Chat"
                        barcodeType == Barcode.TYPE_URL -> "Website Link"
                        barcodeType == Barcode.TYPE_CONTACT_INFO -> "Contact Information"
                        barcodeType == Barcode.TYPE_PHONE -> "Phone Number"
                        barcodeType == Barcode.TYPE_EMAIL -> "Email Address"
                        barcodeType == Barcode.TYPE_WIFI -> "Wi-Fi Network"
                        else -> "Plain Text"
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            
            Spacer(modifier = Modifier.height(16.dp))
            
            if (isUpi) {
                UpiResultView(rawValue)
            } else if (isWhatsApp) {
                WhatsAppResultView(rawValue)
            } else {
                SelectionContainer {
                    Text(
                        text = rawValue,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            
            Spacer(modifier = Modifier.height(24.dp))
            
            // Actions
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (isUpi) {
                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rawValue))
                            val chooser = Intent.createChooser(intent, "Pay with...")
                            try {
                                context.startActivity(chooser)
                            } catch (e: Exception) {
                                Toast.makeText(context, "No UPI app found", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF4CAF50))
                    ) {
                        Icon(Icons.Default.Payments, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Pay via UPI")
                    }
                } else if (isWhatsApp) {
                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rawValue))
                            val chooser = Intent.createChooser(intent, "Open WhatsApp with...")
                            try {
                                context.startActivity(chooser)
                            } catch (e: Exception) {
                                Toast.makeText(context, "WhatsApp not installed", Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF25D366))
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Chat, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Open WhatsApp")
                    }
                } else {
                    if (barcodeType == Barcode.TYPE_URL || rawValue.startsWith("http")) {
                        Button(
                            onClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(rawValue))
                                context.startActivity(intent)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.OpenInNew, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Open Website")
                        }
                    }
                    
                    if (barcodeType == Barcode.TYPE_CONTACT_INFO) {
                        Button(
                            onClick = {
                                val contact = barcode.contactInfo
                                val intent = Intent(Intent.ACTION_INSERT).apply {
                                    type = ContactsContract.Contacts.CONTENT_TYPE
                                    putExtra(ContactsContract.Intents.Insert.NAME, contact?.name?.formattedName)
                                    putExtra(ContactsContract.Intents.Insert.PHONE, contact?.phones?.firstOrNull()?.number)
                                    putExtra(ContactsContract.Intents.Insert.EMAIL, contact?.emails?.firstOrNull()?.address)
                                    putExtra(ContactsContract.Intents.Insert.POSTAL, contact?.addresses?.firstOrNull()?.addressLines?.joinToString("\n"))
                                    putExtra(ContactsContract.Intents.Insert.COMPANY, contact?.organization)
                                    putExtra(ContactsContract.Intents.Insert.JOB_TITLE, contact?.title)
                                }
                                context.startActivity(intent)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Save Contact")
                        }
                    }
                    
                    if (barcodeType == Barcode.TYPE_PHONE) {
                        Button(
                            onClick = {
                                val intent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:${barcode.phone?.number}"))
                                context.startActivity(intent)
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Default.Call, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Call Number")
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            val clip = android.content.ClipData.newPlainText("Scanned QR", rawValue)
                            clipboard.setPrimaryClip(clip)
                            Toast.makeText(context, "Copied to clipboard", Toast.LENGTH_SHORT).show()
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Copy")
                    }
                    
                    OutlinedButton(
                        onClick = onRescan,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Rescan")
                    }
                }
            }
        }
    }
}

@Composable
fun UpiResultView(uriString: String) {
    val uri = Uri.parse(uriString)
    val pa = uri.getQueryParameter("pa") ?: "Unknown"
    val pn = uri.getQueryParameter("pn")
    val am = uri.getQueryParameter("am")
    val tn = uri.getQueryParameter("tn")

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (pn != null) {
            ResultField("Payee Name", pn)
        }
        ResultField("UPI ID", pa)
        if (am != null) {
            ResultField("Amount", "₹$am")
        }
        if (tn != null) {
            ResultField("Note", tn)
        }
    }
}

@Composable
fun WhatsAppResultView(uriString: String) {
    val uri = Uri.parse(uriString)
    var phone = ""
    var text = ""

    if (uriString.startsWith("whatsapp://", ignoreCase = true)) {
        phone = uri.getQueryParameter("phone") ?: ""
        text = uri.getQueryParameter("text") ?: ""
    } else if (uriString.contains("wa.me", ignoreCase = true)) {
        phone = uri.path?.trim('/') ?: ""
        text = uri.getQueryParameter("text") ?: ""
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (phone.isNotEmpty()) {
            ResultField("WhatsApp Number", phone)
        }
        if (text.isNotEmpty()) {
            ResultField("Pre-filled Text", text)
        }
        if (phone.isEmpty() && text.isEmpty()) {
            Text(text = "WhatsApp Link", style = MaterialTheme.typography.bodyLarge)
        }
    }
}

@Composable
fun ResultField(label: String, value: String) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = Color.Gray)
        SelectionContainer {
            Text(text = value, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
        }
    }
}

@SuppressLint("UnsafeOptInUsageError")
@Composable
fun QrScannerDialog(onDismiss: () -> Unit, onBarcodeDetected: (Barcode) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    val cameraExecutor = remember { Executors.newSingleThreadExecutor() }
    
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Scan QR Code") },
        text = {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black)
            ) {
                AndroidView(
                    factory = { ctx ->
                        val previewView = PreviewView(ctx)
                        val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                        
                        cameraProviderFuture.addListener({
                            val cameraProvider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.setSurfaceProvider(previewView.surfaceProvider)
                            }
                            
                            val imageAnalysis = ImageAnalysis.Builder()
                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                .build()
                            
                            val barcodeScanner = BarcodeScanning.getClient()
                            
                            imageAnalysis.setAnalyzer(cameraExecutor) { imageProxy ->
                                val mediaImage = imageProxy.image
                                if (mediaImage != null) {
                                    val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                                    barcodeScanner.process(image)
                                        .addOnSuccessListener { barcodes ->
                                            for (barcode in barcodes) {
                                                onBarcodeDetected(barcode)
                                                break // Only handle first one
                                            }
                                        }
                                        .addOnCompleteListener {
                                            imageProxy.close()
                                        }
                                } else {
                                    imageProxy.close()
                                }
                            }
                            
                            val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                            
                            try {
                                cameraProvider.unbindAll()
                                cameraProvider.bindToLifecycle(
                                    lifecycleOwner,
                                    cameraSelector,
                                    preview,
                                    imageAnalysis
                                )
                            } catch (e: Exception) {
                                e.printStackTrace()
                            }
                        }, ContextCompat.getMainExecutor(ctx))
                        
                        previewView
                    },
                    modifier = Modifier.fillMaxSize()
                )
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
