package me.uq.filenest

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.GnssStatus
import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import com.google.android.gms.location.*
import me.uq.filenest.ui.theme.FilenestTheme
import java.util.*
import kotlin.math.roundToInt

data class SatelliteInfo(
    val svid: Int,
    val constellation: String,
    val flag: String,
    val cn0: Float,
    val usedInFix: Boolean,
    val signalStrength: String
)

class LocationActivity : ComponentActivity() {
    private lateinit var fusedLocationClient: FusedLocationProviderClient
    private lateinit var locationManager: LocationManager
    private var gnssStatusCallback: GnssStatus.Callback? = null

    private val themeModeState = mutableStateOf("SYSTEM")

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[Manifest.permission.ACCESS_FINE_LOCATION] == true) {
            checkGpsAndStart()
        } else {
            _errorState.value = "Please allow permission for location"
        }
    }

    private var _currentLocation = mutableStateOf<Location?>(null)
    private var _addressInfo = mutableStateOf<String>("Fetching address...")
    private var _satellites = mutableStateListOf<SatelliteInfo>()
    private var _errorState = mutableStateOf<String?>(null)

    private var _showPermissionModal = mutableStateOf(false)
    private var _isPermanentDenial = mutableStateOf(false)
    private var _missingPermissionsList = mutableStateOf<List<String>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)
        locationManager = getSystemService(Context.LOCATION_SERVICE) as LocationManager

        val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        themeModeState.value = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"

        setContent {
            FilenestTheme(themeMode = themeModeState.value) {
                Box(modifier = Modifier.fillMaxSize()) {
                    LocationScreen(
                        location = _currentLocation.value,
                        address = _addressInfo.value,
                        satellites = _satellites,
                        error = _errorState.value,
                        onBack = { finish() },
                        onShare = { shareLocation() },
                        onRetry = { checkPermissionsAndStart() }
                    )

                    if (_showPermissionModal.value) {
                        PermissionModal(
                            onDismiss = {
                                _showPermissionModal.value = false
                                _errorState.value = "Please allow permission for location"
                            },
                            onGrant = {
                                val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
                                val permissions = arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                                permissions.forEach { prefs.edit().putBoolean("permission_requested_$it", true).apply() }
                                _showPermissionModal.value = false
                                permissionLauncher.launch(permissions)
                            },
                            onSettings = {
                                val intent = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = android.net.Uri.fromParts("package", packageName, null)
                                }
                                startActivity(intent)
                            },
                            isPermanentDenial = _isPermanentDenial.value,
                            missingPermissions = _missingPermissionsList.value
                        )
                    }
                }
            }
        }

        checkPermissionsAndStart()
    }

    override fun onResume() {
        super.onResume()
        val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        themeModeState.value = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"
        checkPermissionsAndStart()
    }

    private fun checkPermissionsAndStart() {
        _errorState.value = null
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            _missingPermissionsList.value = listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            _isPermanentDenial.value = !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) &&
                    prefs.getBoolean("permission_requested_${Manifest.permission.ACCESS_FINE_LOCATION}", false)
            _showPermissionModal.value = true
        } else {
            checkGpsAndStart()
        }
    }

    private fun checkGpsAndStart() {
        if (!locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER)) {
            _errorState.value = "Please turn on the location (GPS)"
        } else {
            startLocationUpdates()
            startGnssStatusUpdates()
        }
    }

    private fun startLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return

        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 5000)
            .setWaitForAccurateLocation(false)
            .setMinUpdateIntervalMillis(2000)
            .setMaxUpdateDelayMillis(10000)
            .build()

        val locationCallback = object : LocationCallback() {
            override fun onLocationResult(locationResult: LocationResult) {
                for (location in locationResult.locations) {
                    _currentLocation.value = location
                    updateAddress(location)
                }
            }
        }

        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, null)
    }

    private fun updateAddress(location: Location) {
        val geocoder = Geocoder(this, Locale.getDefault())
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                geocoder.getFromLocation(location.latitude, location.longitude, 1) { addresses ->
                    if (addresses.isNotEmpty()) {
                        val addr = addresses[0]
                        _addressInfo.value = "${addr.locality ?: ""}, ${addr.adminArea ?: ""}, ${addr.countryName ?: ""}"
                    }
                }
            } else {
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocation(location.latitude, location.longitude, 1)
                if (!addresses.isNullOrEmpty()) {
                    val addr = addresses[0]
                    _addressInfo.value = "${addr.locality ?: ""}, ${addr.adminArea ?: ""}, ${addr.countryName ?: ""}"
                }
            }
        } catch (e: Exception) {
            _addressInfo.value = "Address not available"
        }
    }

    private fun startGnssStatusUpdates() {
        if (ActivityCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) return

        gnssStatusCallback = object : GnssStatus.Callback() {
            override fun onSatelliteStatusChanged(status: GnssStatus) {
                val newList = mutableListOf<SatelliteInfo>()
                for (i in 0 until status.satelliteCount) {
                    val constellationType = status.getConstellationType(i)
                    val (constName, flag) = getConstellationInfo(constellationType)
                    val cn0 = status.getCn0DbHz(i)
                    newList.add(
                        SatelliteInfo(
                            svid = status.getSvid(i),
                            constellation = constName,
                            flag = flag,
                            cn0 = cn0,
                            usedInFix = status.usedInFix(i),
                            signalStrength = getSignalDescription(cn0)
                        )
                    )
                }
                _satellites.clear()
                _satellites.addAll(newList.sortedByDescending { it.cn0 })
            }
        }
        gnssStatusCallback?.let {
            locationManager.registerGnssStatusCallback(it, null)
        }
    }

    private fun getSignalDescription(cn0: Float): String {
        return when {
            cn0 >= 35f -> "Excellent"
            cn0 >= 28f -> "Good"
            cn0 >= 20f -> "Fair"
            cn0 >= 10f -> "Weak"
            else -> "Poor"
        }
    }

    private fun getConstellationInfo(type: Int): Pair<String, String> {
        return when (type) {
            GnssStatus.CONSTELLATION_GPS -> "GPS" to "🇺🇸"
            GnssStatus.CONSTELLATION_SBAS -> "SBAS" to "🌐"
            GnssStatus.CONSTELLATION_GLONASS -> "GLONASS" to "🇷🇺"
            GnssStatus.CONSTELLATION_QZSS -> "QZSS" to "🇯🇵"
            GnssStatus.CONSTELLATION_BEIDOU -> "BEIDOU" to "🇨🇳"
            GnssStatus.CONSTELLATION_GALILEO -> "GALILEO" to "🇪🇺"
            GnssStatus.CONSTELLATION_IRNSS -> "NavIC" to "🇮🇳"
            else -> "Unknown" to "🛰️"
        }
    }

    private fun shareLocation() {
        val loc = _currentLocation.value ?: return
        val text = "My Current Location:\n" +
                "Latitude: ${loc.latitude}\n" +
                "Longitude: ${loc.longitude}\n" +
                "Address: ${_addressInfo.value}\n" +
                "Google Maps: https://www.google.com/maps/search/?api=1&query=${loc.latitude},${loc.longitude}"
        
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        startActivity(Intent.createChooser(intent, "Share Location via"))
    }

    override fun onDestroy() {
        super.onDestroy()
        gnssStatusCallback?.let {
            locationManager.unregisterGnssStatusCallback(it)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LocationScreen(
    location: Location?,
    address: String,
    satellites: List<SatelliteInfo>,
    error: String?,
    onBack: () -> Unit,
    onShare: () -> Unit,
    onRetry: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Location Tool") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    IconButton(onClick = onShare, enabled = location != null) {
                        Icon(Icons.Default.Share, contentDescription = "Share")
                    }
                }
            )
        }
    ) { innerPadding ->
        if (error != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.LocationOff,
                        contentDescription = null,
                        modifier = Modifier.size(64.dp),
                        tint = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Text(
                        text = error,
                        style = MaterialTheme.typography.titleMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.error
                    )
                    Spacer(modifier = Modifier.height(24.dp))
                    Button(onClick = onRetry) {
                        Text("Retry")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(horizontal = 20.dp)
            ) {
                item {
                    Spacer(modifier = Modifier.height(16.dp))
                    LocationInfoCard(location, address)
                    Spacer(modifier = Modifier.height(24.dp))
                    Text(
                        text = "Satellites in View (${satellites.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
                
                items(satellites) { sat ->
                    SatelliteItem(sat)
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp), thickness = 0.5.dp, color = Color.Gray.copy(alpha = 0.2f))
                }
                
                item {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }
        }
    }
}

@Composable
fun LocationInfoCard(location: Location?, address: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = "Coordinates",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = if (location != null) "Lat: ${String.format(Locale.US, "%.6f", location.latitude)}\nLong: ${String.format(Locale.US, "%.6f", location.longitude)}" else "Locating...",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = "Current Address",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = address,
                style = MaterialTheme.typography.bodyLarge
            )
            if (location != null) {
                Spacer(modifier = Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    InfoSmallItem("Accuracy", "${location.accuracy.roundToInt()}m")
                    InfoSmallItem("Altitude", "${location.altitude.roundToInt()}m")
                    InfoSmallItem("Speed", "${(location.speed * 3.6).roundToInt()}km/h")
                }
            }
        }
    }
}

@Composable
fun InfoSmallItem(label: String, value: String) {
    Column {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        Text(text = value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun SatelliteItem(sat: SatelliteInfo) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = sat.flag, fontSize = 24.sp)
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = "${sat.constellation} (SVID: ${sat.svid})", fontWeight = FontWeight.Bold)
        }
        if (sat.usedInFix) {
            Badge(containerColor = Color(0xFF4CAF50)) {
                Text("Fixed", color = Color.White)
            }
        }
    }
}

@Composable
fun getSignalColor(cn0: Float): Color {
    return when {
        cn0 >= 35f -> Color(0xFF2E7D32) // Dark Green
        cn0 >= 28f -> Color(0xFF4CAF50) // Green
        cn0 >= 20f -> Color(0xFFFBC02D) // Yellow/Amber
        cn0 >= 10f -> Color(0xFFEF6C00) // Orange
        else -> Color(0xFFC62828) // Red
    }
}
