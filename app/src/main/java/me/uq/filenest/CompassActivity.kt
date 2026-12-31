package me.uq.filenest

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.Path
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CompassCalibration
import androidx.compose.material.icons.filled.LocationOff
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Speed
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import com.google.android.gms.location.*
import me.uq.filenest.ui.theme.FilenestTheme
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

class CompassActivity : ComponentActivity(), SensorEventListener {
    private lateinit var sensorManager: SensorManager
    private lateinit var locationManager: LocationManager
    private var rotationSensor: Sensor? = null
    private var accelerometer: Sensor? = null
    private var magnetometer: Sensor? = null
    private var stepDetector: Sensor? = null

    private lateinit var fusedLocationClient: FusedLocationProviderClient

    // Filter and detectors
    private val compassFilter = CompassFilter(alpha = 0.18f, thresholdDegrees = 0.15f)
    private val motionDetector = MotionDetector(windowSize = 20)

    // UI States
    private val _rawAzimuth = mutableFloatStateOf(0f)
    val rawAzimuth: State<Float> = _rawAzimuth

    private val _motionState = mutableStateOf(MotionState.STATIONARY)
    val motionState: State<MotionState> = _motionState

    private val _currentSpeedKmh = mutableFloatStateOf(0f)
    val currentSpeedKmh: State<Float> = _currentSpeedKmh

    private val _declination = mutableFloatStateOf(0f)
    val declination: State<Float> = _declination

    private val _isTrueNorth = mutableStateOf(false)
    val isTrueNorth: State<Boolean> = _isTrueNorth

    private val _currentLocation = mutableStateOf<Location?>(null)
    val currentLocation: State<Location?> = _currentLocation

    private val _isGpsEnabled = mutableStateOf(true)
    val isGpsEnabled: State<Boolean> = _isGpsEnabled

    private val _sensorAccuracy = mutableIntStateOf(SensorManager.SENSOR_STATUS_ACCURACY_HIGH)
    val sensorAccuracy: State<Int> = _sensorAccuracy

    private val _errorState = mutableStateOf<String?>(null)
    private val themeModeState = mutableStateOf("SYSTEM")

    private var _showPermissionModal = mutableStateOf(false)
    private var _isPermanentDenial = mutableStateOf(false)
    private var _missingPermissionsList = mutableStateOf<List<String>>(emptyList())

    private var gravity = FloatArray(3)
    private var geomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasGeomagnetic = false

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        if (results[Manifest.permission.ACCESS_FINE_LOCATION] == true ||
            results[Manifest.permission.ACCESS_COARSE_LOCATION] == true
        ) {
            checkGpsStatusAndStart()
        }
    }

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(locationResult: LocationResult) {
            val location = locationResult.lastLocation ?: return
            _currentLocation.value = location

            // Update Geomagnetic Declination
            val dec = GeomagneticHelper.getDeclination(
                location.latitude,
                location.longitude,
                location.altitude
            )
            _declination.floatValue = dec

            // Update Motion State with GPS speed
            val (state, speed) = motionDetector.evaluateMotionState(
                gpsSpeedMps = location.speed,
                gpsHasSpeed = location.hasSpeed()
            )
            _motionState.value = state
            _currentSpeedKmh.floatValue = speed
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        sensorManager = getSystemService(SENSOR_SERVICE) as SensorManager
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
        accelerometer = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        magnetometer = sensorManager.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        stepDetector = sensorManager.getDefaultSensor(Sensor.TYPE_STEP_DETECTOR)

        fusedLocationClient = LocationServices.getFusedLocationProviderClient(this)

        val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        themeModeState.value = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"

        setContent {
            FilenestTheme(themeMode = themeModeState.value) {
                val effectiveAzimuth = if (isTrueNorth.value) {
                    GeomagneticHelper.getTrueNorthAzimuth(rawAzimuth.value, declination.value)
                } else {
                    rawAzimuth.value
                }

                Box(modifier = Modifier.fillMaxSize()) {
                    CompassScreen(
                        azimuth = effectiveAzimuth,
                        isTrueNorth = isTrueNorth.value,
                        declination = declination.value,
                        motionState = motionState.value,
                        speedKmh = currentSpeedKmh.value,
                        location = currentLocation.value,
                        isGpsEnabled = isGpsEnabled.value,
                        sensorAccuracy = sensorAccuracy.value,
                        error = _errorState.value,
                        onToggleTrueNorth = { _isTrueNorth.value = !_isTrueNorth.value },
                        onBack = { finish() },
                        onRetry = { checkPermissionsAndStart(force = true) }
                    )

                    if (_showPermissionModal.value) {
                        PermissionModal(
                            onDismiss = {
                                _showPermissionModal.value = false
                                val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
                                prefs.edit().putBoolean("compass_perm_modal_dismissed", true).apply()
                            },
                            onGrant = {
                                val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
                                val perms = arrayOf(
                                    Manifest.permission.ACCESS_FINE_LOCATION,
                                    Manifest.permission.ACCESS_COARSE_LOCATION
                                )
                                perms.forEach { prefs.edit().putBoolean("permission_requested_$it", true).apply() }
                                _showPermissionModal.value = false
                                permissionLauncher.launch(perms)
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

    private fun checkPermissionsAndStart(force: Boolean = false) {
        _errorState.value = null
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED &&
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED
        ) {
            val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
            if (force) {
                prefs.edit().putBoolean("compass_perm_modal_dismissed", false).apply()
            }
            val isDismissed = prefs.getBoolean("compass_perm_modal_dismissed", false)
            if (!isDismissed) {
                _missingPermissionsList.value = listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                _isPermanentDenial.value = !shouldShowRequestPermissionRationale(Manifest.permission.ACCESS_FINE_LOCATION) &&
                        prefs.getBoolean("permission_requested_${Manifest.permission.ACCESS_FINE_LOCATION}", false)
                _showPermissionModal.value = true
            }
        } else {
            checkGpsStatusAndStart()
        }
    }

    private fun checkGpsStatusAndStart() {
        val gpsEnabled = locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        _isGpsEnabled.value = gpsEnabled
        if (gpsEnabled) {
            startLocationUpdates()
        }
    }

    private fun startLocationUpdates() {
        if (ActivityCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_FINE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED &&
            ActivityCompat.checkSelfPermission(
                this,
                Manifest.permission.ACCESS_COARSE_LOCATION
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }

        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, 2000)
            .setMinUpdateIntervalMillis(1000)
            .build()

        fusedLocationClient.requestLocationUpdates(locationRequest, locationCallback, mainLooper)
    }

    override fun onResume() {
        super.onResume()
        val prefs = getSharedPreferences("filenest_prefs", Context.MODE_PRIVATE)
        themeModeState.value = prefs.getString("theme_mode", "SYSTEM") ?: "SYSTEM"

        checkGpsStatusAndStart()
        compassFilter.reset()

        rotationSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        } ?: run {
            accelerometer?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            }
            magnetometer?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
            }
        }

        stepDetector?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_NORMAL)
        }
    }

    override fun onPause() {
        super.onPause()
        sensorManager.unregisterListener(this)
        fusedLocationClient.removeLocationUpdates(locationCallback)
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                val rotationMatrix = FloatArray(9)
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                val orientation = FloatArray(3)
                SensorManager.getOrientation(rotationMatrix, orientation)
                val azimuthInDegrees = Math.toDegrees(orientation[0].toDouble()).toFloat()
                _rawAzimuth.floatValue = compassFilter.update(azimuthInDegrees)
            }
            Sensor.TYPE_ACCELEROMETER -> {
                // Low-pass filter for gravity vector
                val alpha = 0.15f
                gravity[0] += alpha * (event.values[0] - gravity[0])
                gravity[1] += alpha * (event.values[1] - gravity[1])
                gravity[2] += alpha * (event.values[2] - gravity[2])
                hasGravity = true

                // Feed accelerometer to motion detector
                motionDetector.onAccelerometerEvent(event.values[0], event.values[1], event.values[2])

                // Evaluate motion state if no recent GPS speed update
                val loc = currentLocation.value
                val (state, speed) = motionDetector.evaluateMotionState(
                    gpsSpeedMps = loc?.speed,
                    gpsHasSpeed = loc?.hasSpeed() == true
                )
                _motionState.value = state
                _currentSpeedKmh.floatValue = speed
            }
            Sensor.TYPE_MAGNETIC_FIELD -> {
                val alpha = 0.15f
                geomagnetic[0] += alpha * (event.values[0] - geomagnetic[0])
                geomagnetic[1] += alpha * (event.values[1] - geomagnetic[1])
                geomagnetic[2] += alpha * (event.values[2] - geomagnetic[2])
                hasGeomagnetic = true
            }
            Sensor.TYPE_STEP_DETECTOR -> {
                motionDetector.onStepDetected()
                val loc = currentLocation.value
                val (state, speed) = motionDetector.evaluateMotionState(
                    gpsSpeedMps = loc?.speed,
                    gpsHasSpeed = loc?.hasSpeed() == true
                )
                _motionState.value = state
                _currentSpeedKmh.floatValue = speed
            }
        }

        if (rotationSensor == null && hasGravity && hasGeomagnetic) {
            val r = FloatArray(9)
            val i = FloatArray(9)
            if (SensorManager.getRotationMatrix(r, i, gravity, geomagnetic)) {
                val orientation = FloatArray(3)
                SensorManager.getOrientation(r, orientation)
                val azimuthInDegrees = Math.toDegrees(orientation[0].toDouble()).toFloat()
                _rawAzimuth.floatValue = compassFilter.update(azimuthInDegrees)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
        if (sensor?.type == Sensor.TYPE_MAGNETIC_FIELD || sensor?.type == Sensor.TYPE_ROTATION_VECTOR) {
            _sensorAccuracy.intValue = accuracy
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CompassScreen(
    azimuth: Float,
    isTrueNorth: Boolean,
    declination: Float,
    motionState: MotionState,
    speedKmh: Float,
    location: Location?,
    isGpsEnabled: Boolean,
    sensorAccuracy: Int,
    error: String?,
    onToggleTrueNorth: () -> Unit,
    onBack: () -> Unit,
    onRetry: () -> Unit
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Compass & Sensors") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    FilterChip(
                        selected = isTrueNorth,
                        onClick = onToggleTrueNorth,
                        label = {
                            Text(
                                text = if (isTrueNorth) "True North" else "Magnetic",
                                style = MaterialTheme.typography.labelSmall
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Navigation,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                        },
                        modifier = Modifier.padding(end = 12.dp)
                    )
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
                        imageVector = Icons.Default.CompassCalibration,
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
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Heading Display
                val displayAngle = (azimuth.roundToInt() % 360 + 360) % 360
                val directionLabel = CompassFilter.getDirectionLabel(azimuth)

                Text(
                    text = "$displayAngle°",
                    style = MaterialTheme.typography.displayLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = directionLabel,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (isTrueNorth) "(True N)" else "(Mag N)",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                // Optimized Canvas Compass
                CompassView(azimuth = azimuth)

                Spacer(modifier = Modifier.height(24.dp))

                // Calibration Warning Card (If accuracy is low/unreliable)
                if (sensorAccuracy == SensorManager.SENSOR_STATUS_UNRELIABLE ||
                    sensorAccuracy == SensorManager.SENSOR_STATUS_ACCURACY_LOW
                ) {
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = "Compass accuracy is low. Wave your phone in a figure-8 pattern to calibrate.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }

                // Motion & Speed Card
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(text = motionState.icon, fontSize = 28.sp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(
                                    text = "Motion Status",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = motionState.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Default.Speed,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "Speed",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = String.format(Locale.US, "%.1f km/h", speedKmh),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }

                // GPS & Location Details Card
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = if (isGpsEnabled && location != null) Icons.Default.LocationOn else Icons.Default.LocationOff,
                                contentDescription = null,
                                tint = if (isGpsEnabled) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = "GPS & Location Info",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }

                        Spacer(modifier = Modifier.height(10.dp))

                        val context = LocalContext.current
                        val hasLocPerm = remember(context) {
                            context.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED ||
                            context.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        }

                        if (!hasLocPerm) {
                            Column {
                                Text(
                                    text = "Location Permission Not Granted",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.error
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Button(
                                    onClick = onRetry,
                                    shape = RoundedCornerShape(8.dp),
                                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.LocationOn, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Allow Location Access", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        } else if (location != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column {
                                    Text(
                                        text = "Latitude",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.5f°", location.latitude),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Longitude",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                                    )
                                    Text(
                                        text = String.format(Locale.US, "%.5f°", location.longitude),
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                Column {
                                    Text(
                                        text = "Altitude",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                                    )
                                    Text(
                                        text = "${location.altitude.roundToInt()}m",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Magnetic Declination: " + String.format(
                                        Locale.US,
                                        "%.1f°",
                                        declination
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                                Text(
                                    text = "Accuracy: ±${location.accuracy.roundToInt()}m",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer
                                )
                            }
                        } else if (!isGpsEnabled) {
                            Text(
                                text = "GPS Turned off",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.error
                            )
                        } else {
                            Text(
                                text = "Acquiring GPS fix...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
            }
        }
    }
}

/**
 * Optimized Compose Canvas Compass View with zero per-frame object allocations.
 */
@Composable
fun CompassView(azimuth: Float) {
    val onSurface = MaterialTheme.colorScheme.onSurface
    val primary = MaterialTheme.colorScheme.primary
    val secondary = MaterialTheme.colorScheme.secondary

    // Re-usable cached Paint objects to avoid allocations inside canvas draw frame
    val majorTickPaint = remember {
        Paint().apply {
            isAntiAlias = true
            strokeWidth = 8f
        }
    }
    val minorTickPaint = remember {
        Paint().apply {
            isAntiAlias = true
            strokeWidth = 4f
        }
    }
    val textPaint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
        }
    }
    val northArrowPaint = remember {
        Paint().apply {
            isAntiAlias = true
            color = android.graphics.Color.RED
            style = Paint.Style.FILL
        }
    }
    val southArrowPaint = remember {
        Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
        }
    }
    val indicatorPaint = remember {
        Paint().apply {
            isAntiAlias = true
            style = Paint.Style.FILL
        }
    }

    val northPath = remember { Path() }
    val southPath = remember { Path() }
    val indicatorPath = remember { Path() }

    Canvas(modifier = Modifier.size(280.dp)) {
        val center = Offset(size.width / 2, size.height / 2)
        val radius = size.width / 2

        // Update paint colors based on theme without re-instantiating
        majorTickPaint.color = primary.toArgb()
        minorTickPaint.color = onSurface.copy(alpha = 0.4f).toArgb()
        southArrowPaint.color = secondary.toArgb()
        indicatorPaint.color = primary.toArgb()

        // Draw Outer Ring
        drawCircle(
            color = onSurface.copy(alpha = 0.08f),
            radius = radius,
            center = center
        )

        rotate(-azimuth, pivot = center) {
            // Draw Ticks and Labels
            for (i in 0 until 360 step 10) {
                val angleRad = Math.toRadians(i.toDouble() - 90)
                val isMajor = i % 90 == 0

                val tickLength = if (isMajor) 22f else 12f
                val startX = (center.x + (radius - tickLength) * cos(angleRad)).toFloat()
                val startY = (center.y + (radius - tickLength) * sin(angleRad)).toFloat()
                val endX = (center.x + radius * cos(angleRad)).toFloat()
                val endY = (center.y + radius * sin(angleRad)).toFloat()

                val paint = if (isMajor) majorTickPaint else minorTickPaint
                drawContext.canvas.nativeCanvas.drawLine(startX, startY, endX, endY, paint)

                if (i % 30 == 0) {
                    val label = when (i) {
                        0 -> "N"
                        90 -> "E"
                        180 -> "S"
                        270 -> "W"
                        else -> i.toString()
                    }

                    val textRadius = radius - 45f
                    val textX = (center.x + textRadius * cos(angleRad)).toFloat()
                    val textY = (center.y + textRadius * sin(angleRad)).toFloat()

                    textPaint.color = if (isMajor) primary.toArgb() else onSurface.copy(alpha = 0.7f).toArgb()
                    textPaint.textSize = if (isMajor) 38f else 26f
                    textPaint.isFakeBoldText = isMajor

                    drawContext.canvas.nativeCanvas.drawText(
                        label,
                        textX,
                        textY + (textPaint.textSize / 3f),
                        textPaint
                    )
                }
            }

            // Draw North Arrow Needles (Re-use paths)
            northPath.reset()
            northPath.moveTo(center.x, center.y - radius + 35f)
            northPath.lineTo(center.x - 16f, center.y)
            northPath.lineTo(center.x + 16f, center.y)
            northPath.close()
            drawContext.canvas.nativeCanvas.drawPath(northPath, northArrowPaint)

            southPath.reset()
            southPath.moveTo(center.x, center.y + radius - 35f)
            southPath.lineTo(center.x - 16f, center.y)
            southPath.lineTo(center.x + 16f, center.y)
            southPath.close()
            drawContext.canvas.nativeCanvas.drawPath(southPath, southArrowPaint)
        }

        // Fixed Center Pin
        drawCircle(
            color = primary,
            radius = 8f,
            center = center
        )

        // Fixed Top Heading Pointer
        indicatorPath.reset()
        indicatorPath.moveTo(center.x, center.y - radius - 5f)
        indicatorPath.lineTo(center.x - 14f, center.y - radius - 28f)
        indicatorPath.lineTo(center.x + 14f, center.y - radius - 28f)
        indicatorPath.close()
        drawContext.canvas.nativeCanvas.drawPath(indicatorPath, indicatorPaint)
    }
}
