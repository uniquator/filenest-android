@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)
package me.uq.filenest

import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.net.wifi.p2p.WifiP2pDevice
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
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
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.uq.filenest.ui.theme.FilenestTheme
import me.uq.filenest.ui.theme.LocalDarkTheme

enum class ShareMode {
    SEND, RECEIVE
}

class NearbyShareActivity : ComponentActivity() {

    private lateinit var wifiDirectManager: WifiDirectManager
    private lateinit var transferEngine: NearbyShareTransferEngine

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        wifiDirectManager = WifiDirectManager(this)
        transferEngine = NearbyShareTransferEngine(this)

        val initialUris = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableArrayListExtra("INITIAL_URIS", Uri::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableArrayListExtra<Uri>("INITIAL_URIS")
        }

        setContent {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            val themeMode = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"

            FilenestTheme(themeMode = themeMode) {
                NearbyShareScreen(
                    wifiDirectManager = wifiDirectManager,
                    transferEngine = transferEngine,
                    initialUris = initialUris ?: emptyList(),
                    onBack = { finish() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        wifiDirectManager.register()
    }

    override fun onPause() {
        super.onPause()
        wifiDirectManager.unregister()
    }

    override fun onDestroy() {
        super.onDestroy()
        wifiDirectManager.stopDiscovery()
        wifiDirectManager.disconnect()
        transferEngine.stopAll()
    }
}

fun checkWifiEnabled(context: Context): Boolean {
    val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    return wifiManager?.isWifiEnabled == true
}

fun checkBluetoothEnabled(context: Context): Boolean {
    val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val adapter = bluetoothManager?.adapter ?: @Suppress("DEPRECATION") BluetoothAdapter.getDefaultAdapter()
    return adapter?.isEnabled == true
}

fun checkLocationEnabled(context: Context): Boolean {
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager ?: return false
    return locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
            locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NearbyShareScreen(
    wifiDirectManager: WifiDirectManager,
    transferEngine: NearbyShareTransferEngine,
    initialUris: List<Uri>,
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val isDarkMode = LocalDarkTheme.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var isWifiOn by remember { mutableStateOf(checkWifiEnabled(context)) }
    var isBtOn by remember { mutableStateOf(checkBluetoothEnabled(context)) }
    var isLocOn by remember { mutableStateOf(checkLocationEnabled(context)) }

    var activeTab by remember { mutableStateOf(if (initialUris.isNotEmpty()) ShareMode.SEND else ShareMode.SEND) }
    var selectedUris by remember { mutableStateOf(initialUris) }

    // PIN & QR code for receiver mode
    val pinCode = remember { NearbyShareUtils.generate6DigitPin() }
    val isWifiEnabled by wifiDirectManager.isEnabled.collectAsState()
    val peers by wifiDirectManager.peers.collectAsState()
    val connectionInfo by wifiDirectManager.connectionInfo.collectAsState()
    val deviceName by wifiDirectManager.deviceName.collectAsState()

    val progressState by transferEngine.progress.collectAsState()

    var showPinDialog by remember { mutableStateOf(false) }
    var selectedDevice by remember { mutableStateOf<WifiP2pDevice?>(null) }
    var enteredPin by remember { mutableStateOf("") }
    var showQrScannerDialog by remember { mutableStateOf(false) }
    var scannedPayload by remember { mutableStateOf<NearbyConnectionPayload?>(null) }

    // Received files list
    val receivedFiles = remember { mutableStateListOf<Uri>() }

    // File selection launcher
    val filePickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetMultipleContents()
    ) { uris ->
        if (uris.isNotEmpty()) {
            selectedUris = (selectedUris + uris).distinct()
        }
    }

    // Required permissions check
    fun checkPermissions(): List<String> {
        val permissions = mutableListOf(
            Manifest.permission.ACCESS_FINE_LOCATION,
            Manifest.permission.ACCESS_COARSE_LOCATION
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissions.add(Manifest.permission.NEARBY_WIFI_DEVICES)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            permissions.add(Manifest.permission.BLUETOOTH_SCAN)
            permissions.add(Manifest.permission.BLUETOOTH_CONNECT)
            permissions.add(Manifest.permission.BLUETOOTH_ADVERTISE)
        } else {
            permissions.add(Manifest.permission.BLUETOOTH)
            permissions.add(Manifest.permission.BLUETOOTH_ADMIN)
        }
        return permissions
    }

    var missingPermissions by remember {
        mutableStateOf(
            checkPermissions().filter {
                ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
            }
        )
    }

    fun checkAllServices() {
        isWifiOn = checkWifiEnabled(context)
        isBtOn = checkBluetoothEnabled(context)
        isLocOn = checkLocationEnabled(context)
        missingPermissions = checkPermissions().filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                checkAllServices()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        checkAllServices()
        if (missingPermissions.isEmpty() && isWifiOn && isBtOn && isLocOn) {
            wifiDirectManager.startDiscovery()
        }
    }

    val hasAllServices = isWifiOn && isBtOn && isLocOn && missingPermissions.isEmpty()

    // Active discoverability: device is ONLY discoverable as receiver on RECEIVE screen
    LaunchedEffect(activeTab, hasAllServices) {
        if (hasAllServices) {
            if (activeTab == ShareMode.RECEIVE) {
                wifiDirectManager.startDiscovery()
                transferEngine.startServer(pinCode) { receivedUri ->
                    receivedFiles.add(receivedUri)
                }
            } else {
                transferEngine.stopAll()
                wifiDirectManager.startDiscovery()
            }
        } else {
            transferEngine.stopAll()
            wifiDirectManager.stopDiscovery()
        }
    }

    fun startTransferToHost(hostIp: String, targetPin: String) {
        if (selectedUris.isEmpty()) {
            Toast.makeText(context, "Please select at least one file to send", Toast.LENGTH_SHORT).show()
            return
        }

        scope.launch {
            val fileItems = withContext(Dispatchers.IO) {
                selectedUris.map { uri ->
                    val name = FileUtils.getFileName(context, uri)
                    val size = FileUtils.getFileSize(context, uri)
                    val md5 = NearbyShareUtils.calculateMd5(context, uri)
                    val chunks = NearbyShareUtils.calculateTotalChunks(size)
                    NearbyFileItem(uri, md5, name, size, chunks)
                }
            }

            transferEngine.startClient(
                hostAddress = hostIp,
                pin = targetPin,
                deviceName = deviceName,
                files = fileItems
            )
        }
    }

    // Connect when Wi-Fi Direct connection info is available
    LaunchedEffect(connectionInfo) {
        val info = connectionInfo
        if (info != null && info.groupFormed) {
            val hostIp = info.groupOwnerAddress.hostAddress ?: ""
            if (activeTab == ShareMode.SEND && hostIp.isNotEmpty()) {
                if (scannedPayload != null) {
                    startTransferToHost(scannedPayload!!.ipAddress.ifEmpty { hostIp }, scannedPayload!!.pin)
                } else if (enteredPin.length == 6) {
                    startTransferToHost(hostIp, enteredPin)
                }
            }
        }
    }

    if (!hasAllServices) {
        RequiredServicesScreen(
            isWifiOn = isWifiOn,
            isBtOn = isBtOn,
            isLocOn = isLocOn,
            hasPermissions = missingPermissions.isEmpty(),
            onEnableWifi = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    try {
                        context.startActivity(Intent(Settings.Panel.ACTION_WIFI))
                    } catch (e: Exception) {
                        context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                    }
                } else {
                    context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                }
            },
            onEnableBluetooth = {
                try {
                    context.startActivity(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                } catch (e: Exception) {
                    context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
                }
            },
            onEnableLocation = {
                context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
            },
            onRequestPermissions = {
                permissionLauncher.launch(missingPermissions.toTypedArray())
            },
            onRefresh = { checkAllServices() },
            onBack = onBack
        )
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Nearby Share", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
                .padding(horizontal = 20.dp)
                .imePadding()
        ) {
            // Mode Selector Tabs (Send / Receive)
            TabRow(
                selectedTabIndex = if (activeTab == ShareMode.SEND) 0 else 1,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
            ) {
                Tab(
                    selected = activeTab == ShareMode.SEND,
                    onClick = { activeTab = ShareMode.SEND },
                    text = { Text("Send", fontWeight = FontWeight.Bold) },
                    icon = { Icon(Icons.Default.Upload, contentDescription = null) }
                )
                Tab(
                    selected = activeTab == ShareMode.RECEIVE,
                    onClick = { activeTab = ShareMode.RECEIVE },
                    text = { Text("Receive", fontWeight = FontWeight.Bold) },
                    icon = { Icon(Icons.Default.Download, contentDescription = null) }
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Radio / Wireless status bar
            WirelessStatusCard()

            Spacer(modifier = Modifier.height(16.dp))

            if (progressState.state == NearbyTransferState.TRANSFERRING ||
                progressState.state == NearbyTransferState.HANDSHAKE ||
                progressState.state == NearbyTransferState.CONNECTING ||
                progressState.state == NearbyTransferState.COMPLETED ||
                progressState.state == NearbyTransferState.FAILED
            ) {
                TransferProgressView(
                    progress = progressState,
                    onCancel = { transferEngine.stopAll() },
                    onRetry = {
                        if (activeTab == ShareMode.RECEIVE) {
                            transferEngine.startServer(pinCode) { receivedFiles.add(it) }
                        } else if (connectionInfo?.groupOwnerAddress != null) {
                            startTransferToHost(connectionInfo!!.groupOwnerAddress.hostAddress ?: "", enteredPin)
                        }
                    }
                )
            } else {
                if (activeTab == ShareMode.SEND) {
                    SendModeContent(
                        selectedUris = selectedUris,
                        peers = peers,
                        onAddFiles = { filePickerLauncher.launch("*/*") },
                        onRemoveFile = { uri -> selectedUris = selectedUris.filter { it != uri } },
                        onScanQr = { showQrScannerDialog = true },
                        onSelectDevice = { device ->
                            selectedDevice = device
                            showPinDialog = true
                            wifiDirectManager.connect(
                                deviceAddress = device.deviceAddress,
                                onSuccess = {},
                                onFailure = { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
                            )
                        }
                    )
                } else {
                    ReceiveModeContent(
                        pinCode = pinCode,
                        deviceName = deviceName,
                        ipAddress = connectionInfo?.groupOwnerAddress?.hostAddress ?: "",
                        receivedFiles = receivedFiles
                    )
                }
            }
        }
    }

    // Enter PIN Modal
    if (showPinDialog && selectedDevice != null) {
        AlertDialog(
            onDismissRequest = { showPinDialog = false },
            title = { Text("Authenticate Device") },
            text = {
                Column {
                    Text("Enter the 6-digit PIN shown on ${selectedDevice!!.deviceName.ifEmpty { "Device" }}'s screen to authenticate and connect:")
                    Spacer(modifier = Modifier.height(16.dp))
                    OutlinedTextField(
                        value = enteredPin,
                        onValueChange = { if (it.length <= 6 && it.all { char -> char.isDigit() }) enteredPin = it },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().bringFocusedFieldIntoView(),
                        placeholder = { Text("123456") }
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (enteredPin.length == 6) {
                            showPinDialog = false
                            val ip = connectionInfo?.groupOwnerAddress?.hostAddress ?: ""
                            if (ip.isNotEmpty()) {
                                startTransferToHost(ip, enteredPin)
                            } else {
                                wifiDirectManager.connect(
                                    deviceAddress = selectedDevice!!.deviceAddress,
                                    onSuccess = {
                                        connectionInfo?.groupOwnerAddress?.hostAddress?.let { hostIp ->
                                            startTransferToHost(hostIp, enteredPin)
                                        }
                                    },
                                    onFailure = { err ->
                                        Toast.makeText(context, "Connection failed: $err", Toast.LENGTH_SHORT).show()
                                    }
                                )
                            }
                        } else {
                            Toast.makeText(context, "Please enter a valid 6-digit PIN", Toast.LENGTH_SHORT).show()
                        }
                    }
                ) {
                    Text("Authenticate & Connect")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPinDialog = false }) { Text("Cancel") }
            }
        )
    }

    // QR Code Scanner Dialog
    if (showQrScannerDialog) {
        QrScannerDialog(
            onDismiss = { showQrScannerDialog = false },
            onBarcodeDetected = { barcode ->
                val rawValue = barcode.rawValue ?: ""
                val payload = NearbyShareUtils.parsePayload(rawValue)
                if (payload != null) {
                    scannedPayload = payload
                    enteredPin = payload.pin
                    showQrScannerDialog = false
                    Toast.makeText(context, "Scanned QR for ${payload.deviceName}. Connecting...", Toast.LENGTH_SHORT).show()

                    val matchingPeer = peers.find { it.deviceName == payload.deviceName }
                    if (matchingPeer != null) {
                        wifiDirectManager.connect(
                            deviceAddress = matchingPeer.deviceAddress,
                            onSuccess = {
                                connectionInfo?.groupOwnerAddress?.hostAddress?.let { ip ->
                                    startTransferToHost(ip, payload.pin)
                                }
                            },
                            onFailure = {
                                if (payload.ipAddress.isNotEmpty()) {
                                    startTransferToHost(payload.ipAddress, payload.pin)
                                }
                            }
                        )
                    } else if (payload.ipAddress.isNotEmpty()) {
                        startTransferToHost(payload.ipAddress, payload.pin)
                    }
                } else {
                    Toast.makeText(context, "Invalid Nearby Share QR Code", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}

@Composable
fun WirelessStatusCard() {
    val context = LocalContext.current
    val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
    val bluetoothAdapter = BluetoothAdapter.getDefaultAdapter()
    val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as LocationManager

    var isWifiOn by remember { mutableStateOf(wifiManager.isWifiEnabled) }
    var isBtOn by remember { mutableStateOf(bluetoothAdapter?.isEnabled == true) }
    var isLocationOn by remember { mutableStateOf(locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusChip(
                label = "Wi-Fi",
                isActive = isWifiOn,
                icon = Icons.Default.Wifi,
                onClick = {
                    val intent = Intent(Settings.ACTION_WIFI_SETTINGS)
                    context.startActivity(intent)
                }
            )
            StatusChip(
                label = "Bluetooth",
                isActive = isBtOn,
                icon = Icons.Default.Bluetooth,
                onClick = {
                    val intent = Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
                    context.startActivity(intent)
                }
            )
            StatusChip(
                label = "Location",
                isActive = isLocationOn,
                icon = Icons.Default.LocationOn,
                onClick = {
                    val intent = Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                    context.startActivity(intent)
                }
            )
        }
    }
}

@Composable
fun StatusChip(label: String, isActive: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (isActive) Color(0xFF4CAF50).copy(alpha = 0.15f) else Color.Red.copy(alpha = 0.15f))
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isActive) Color(0xFF4CAF50) else Color.Red,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = if (isActive) Color(0xFF4CAF50) else Color.Red
        )
    }
}

@Composable
fun SendModeContent(
    selectedUris: List<Uri>,
    peers: List<WifiP2pDevice>,
    onAddFiles: () -> Unit,
    onRemoveFile: (Uri) -> Unit,
    onScanQr: () -> Unit,
    onSelectDevice: (WifiP2pDevice) -> Unit
) {
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        // Files Section Card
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
                    Text("Selected Files (${selectedUris.size})", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Button(
                        onClick = onAddFiles,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Add Files")
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                if (selectedUris.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(100.dp)
                            .border(1.dp, Color.Gray.copy(alpha = 0.3f), RoundedCornerShape(12.dp))
                            .clickable { onAddFiles() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text("Tap here to choose files to send", color = Color.Gray)
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        selectedUris.take(5).forEach { uri ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                                    .padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.InsertDriveFile, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = FileUtils.getFileName(context, uri),
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 14.sp,
                                        maxLines = 1
                                    )
                                }
                                IconButton(onClick = { onRemoveFile(uri) }) {
                                    Icon(Icons.Default.Close, contentDescription = "Remove", tint = Color.Gray)
                                }
                            }
                        }
                        if (selectedUris.size > 5) {
                            Text("+ ${selectedUris.size - 5} more files selected", style = MaterialTheme.typography.bodySmall, color = Color.Gray)
                        }
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Scan QR Shortcut Button
        Button(
            onClick = onScanQr,
            modifier = Modifier.fillMaxWidth().height(50.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
        ) {
            Icon(Icons.Default.QrCodeScanner, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Scan Receiver's QR Code", fontWeight = FontWeight.Bold)
        }

        Spacer(modifier = Modifier.height(20.dp))

        // Discovered Devices Section
        Text("Nearby Discovered Devices", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Spacer(modifier = Modifier.height(8.dp))

        if (peers.isEmpty()) {
            Card(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    ContainedLoadingIndicator(modifier = Modifier.size(40.dp))
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Searching for nearby devices...", color = Color.Gray)
                    Spacer(modifier = Modifier.height(4.dp))
                    Text("Make sure the receiver device has Nearby Share opened", fontSize = 12.sp, color = Color.Gray)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                peers.forEach { device ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectDevice(device) },
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Default.Devices, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(32.dp))
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(device.deviceName.ifEmpty { "Unknown Device" }, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                Text("Tap to connect", fontSize = 12.sp, color = Color.Gray)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = null)
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ReceiveModeContent(
    pinCode: String,
    deviceName: String,
    ipAddress: String,
    receivedFiles: List<Uri>
) {
    val context = LocalContext.current

    val qrContent = remember(pinCode, deviceName, ipAddress) {
        NearbyShareUtils.encodePayload(pin = pinCode, deviceName = deviceName, ipAddress = ipAddress)
    }

    val qrBitmap = remember(qrContent) {
        QrUtils.generateQrBitmap(qrContent, 400)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Scan QR or Enter PIN on Sender Device", fontWeight = FontWeight.Bold, fontSize = 16.sp, textAlign = TextAlign.Center)
                Spacer(modifier = Modifier.height(16.dp))

                qrBitmap?.let { bitmap ->
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "QR Code Payload",
                        modifier = Modifier
                            .size(200.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(2.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                    )
                }

                Spacer(modifier = Modifier.height(20.dp))

                Text("6-Digit Code", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    pinCode.forEach { char ->
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(char.toString(), fontWeight = FontWeight.Bold, fontSize = 20.sp, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))
                Text("Discoverable as \"$deviceName\"", fontSize = 14.sp, color = Color.Gray)
            }
        }

        Spacer(modifier = Modifier.height(24.dp))

        if (receivedFiles.isNotEmpty()) {
            Text("Received Files", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.align(Alignment.Start))
            Spacer(modifier = Modifier.height(8.dp))

            receivedFiles.forEach { uri ->
                Card(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.CheckCircle, contentDescription = null, tint = Color(0xFF4CAF50))
                        Spacer(modifier = Modifier.width(12.dp))
                        Text(FileUtils.getFileName(context, uri), fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            val intent = Intent(context, FilesActivity::class.java)
                            context.startActivity(intent)
                        }) {
                            Text("View Files")
                        }
                    }
                }
            }
        }
    }
}

private fun formatFileSize(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val kb = bytes / 1024.0
    val mb = kb / 1024.0
    val gb = mb / 1024.0
    return when {
        gb >= 1.0 -> String.format(java.util.Locale.getDefault(), "%.2f GB", gb)
        mb >= 1.0 -> String.format(java.util.Locale.getDefault(), "%.2f MB", mb)
        kb >= 1.0 -> String.format(java.util.Locale.getDefault(), "%.1f KB", kb)
        else -> "$bytes B"
    }
}

@Composable
fun TransferProgressView(
    progress: NearbyProgress,
    onCancel: () -> Unit,
    onRetry: () -> Unit
) {
    val progressPercent = if (progress.totalBytes > 0) {
        (progress.transferredBytes.toFloat() / progress.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val speedMbStr = String.format("%.1f MB/s", progress.speedBytesPerSec / (1024.0 * 1024.0))

    val fileSharingSummary = if (progress.totalFiles > 0 && progress.totalBytes > 0) {
        val fileWord = if (progress.totalFiles == 1) "File" else "Files"
        "${progress.totalFiles} $fileWord Sharing • ${formatFileSize(progress.totalBytes)}"
    } else if (progress.totalBytes > 0) {
        "Sharing • ${formatFileSize(progress.totalBytes)}"
    } else ""

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
    ) {
        Column(
            modifier = Modifier.padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(
                imageVector = when (progress.state) {
                    NearbyTransferState.COMPLETED -> Icons.Default.CheckCircle
                    NearbyTransferState.FAILED -> Icons.Default.Error
                    else -> Icons.Default.SwapHoriz
                },
                contentDescription = null,
                tint = when (progress.state) {
                    NearbyTransferState.COMPLETED -> Color(0xFF4CAF50)
                    NearbyTransferState.FAILED -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                },
                modifier = Modifier.size(56.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = when (progress.state) {
                    NearbyTransferState.COMPLETED -> "Transfer Complete!"
                    NearbyTransferState.FAILED -> "Transfer Failed"
                    NearbyTransferState.CONNECTING -> "Connecting..."
                    NearbyTransferState.HANDSHAKE -> "Handshake..."
                    else -> progress.currentFileName.ifEmpty { "Transferring Files..." }
                },
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                textAlign = TextAlign.Center
            )

            if (fileSharingSummary.isNotEmpty()) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = fileSharingSummary,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    textAlign = TextAlign.Center
                )
            }

            Spacer(modifier = Modifier.height(8.dp))
            Text(progress.message, fontSize = 14.sp, color = Color.Gray, textAlign = TextAlign.Center)

            Spacer(modifier = Modifier.height(20.dp))

            if (progress.state == NearbyTransferState.TRANSFERRING) {
                LinearProgressIndicator(
                    progress = { progressPercent },
                    modifier = Modifier.fillMaxWidth().height(10.dp).clip(RoundedCornerShape(5.dp))
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("${(progressPercent * 100).toInt()}%", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text(speedMbStr, fontSize = 14.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(24.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (progress.state == NearbyTransferState.FAILED) {
                    Button(onClick = onRetry, shape = RoundedCornerShape(12.dp)) {
                        Text("Retry / Resume")
                    }
                }
                OutlinedButton(onClick = onCancel, shape = RoundedCornerShape(12.dp)) {
                    Text(if (progress.state == NearbyTransferState.COMPLETED) "Done" else "Cancel")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RequiredServicesScreen(
    isWifiOn: Boolean,
    isBtOn: Boolean,
    isLocOn: Boolean,
    hasPermissions: Boolean,
    onEnableWifi: () -> Unit,
    onEnableBluetooth: () -> Unit,
    onEnableLocation: () -> Unit,
    onRequestPermissions: () -> Unit,
    onRefresh: () -> Unit,
    onBack: () -> Unit
) {
    val allEnabled = isWifiOn && isBtOn && isLocOn && hasPermissions

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Setup Nearby Share", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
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
                .padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(modifier = Modifier.height(16.dp))

            Box(
                modifier = Modifier
                    .size(80.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Radar,
                    contentDescription = null,
                    modifier = Modifier.size(44.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            Spacer(modifier = Modifier.height(16.dp))

            Text(
                text = "Enable Required Services",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = "To discover nearby devices and transfer files securely, please turn on Wi-Fi, Bluetooth, and Location.",
                style = MaterialTheme.typography.bodyMedium,
                color = Color.Gray,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Service Card 1: Wi-Fi
            ServiceItemCard(
                title = "Wi-Fi",
                subtitle = "Required for direct high-speed file transfer",
                icon = Icons.Default.Wifi,
                isEnabled = isWifiOn,
                onAction = onEnableWifi,
                actionLabel = "Turn On"
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Service Card 2: Bluetooth
            ServiceItemCard(
                title = "Bluetooth",
                subtitle = "Required to discover nearby devices",
                icon = Icons.Default.Bluetooth,
                isEnabled = isBtOn,
                onAction = onEnableBluetooth,
                actionLabel = "Turn On"
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Service Card 3: Location
            ServiceItemCard(
                title = "Location Services",
                subtitle = "Required by Android for Wi-Fi & Bluetooth scanning",
                icon = Icons.Default.LocationOn,
                isEnabled = isLocOn,
                onAction = onEnableLocation,
                actionLabel = "Turn On"
            )

            if (!hasPermissions) {
                Spacer(modifier = Modifier.height(12.dp))
                // Service Card 4: Permissions
                ServiceItemCard(
                    title = "Device Permissions",
                    subtitle = "Nearby Wi-Fi and Location permissions",
                    icon = Icons.Default.Security,
                    isEnabled = false,
                    onAction = onRequestPermissions,
                    actionLabel = "Grant"
                )
            }

            Spacer(modifier = Modifier.height(32.dp))

            Button(
                onClick = onRefresh,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                enabled = allEnabled,
                shape = RoundedCornerShape(14.dp)
            ) {
                Text(
                    text = if (allEnabled) "Continue to Nearby Share" else "Turn On All Services to Continue",
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            TextButton(onClick = onRefresh) {
                Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Refresh Status")
            }

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
fun ServiceItemCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    isEnabled: Boolean,
    onAction: () -> Unit,
    actionLabel: String
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(
                        if (isEnabled) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f)
                        else MaterialTheme.colorScheme.error.copy(alpha = 0.15f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (isEnabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
                    modifier = Modifier.size(24.dp)
                )
            }

            Spacer(modifier = Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp
                )
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = Color.Gray
                )
            }

            Spacer(modifier = Modifier.width(8.dp))

            if (isEnabled) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(20.dp))
                        .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "ON",
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Button(
                    onClick = onAction,
                    shape = RoundedCornerShape(12.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                ) {
                    Text(text = actionLabel, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
