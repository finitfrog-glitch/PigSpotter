package com.wraith.pigspotter

import android.bluetooth.BluetoothAdapter
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Duration.Companion.seconds

private enum class MainTab { RADAR, SIGNALS, RULES }
private enum class SignalFilter { ALL, ALERTS, WIFI, BLE, WIGLE }

@Composable
fun NetworkCard(
    network: WifiNetwork,
    safeMode: Boolean,
    watchRules: List<String>,
    nowMs: Long,
    wigleKnown: Boolean = false
) {
    val isWatched = network.isAlert || SignalClassifier.isWatched(network.ssid, watchRules)
    val firstSeenAgo = ((nowMs - network.firstSeenMs).coerceAtLeast(0L)) / 1000L
    val lastSeenAgo = ((nowMs - network.lastSeenMs).coerceAtLeast(0L)) / 1000L

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        shape = RoundedCornerShape(2.dp),
        colors = CardDefaults.cardColors(containerColor = CARD_ITEM_BG),
        border = BorderStroke(1.dp, if (isWatched) CRIMSON else BORDER)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = network.ssid,
                    color = if (isWatched) CRIMSON_BRIGHT else MAGENTA_BRIGHT,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = network.deviceType,
                    color = if (isWatched) CRIMSON_BRIGHT else DIM,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }

            val bssidText = if (safeMode) "BSSID: <redacted>" else "BSSID: ${network.bssid}"
            Text(
                text = bssidText,
                color = WHITE,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )

            if (network.vendor != null) {
                Text(
                    text = "Vendor: ${if (safeMode) "<redacted>" else network.vendor}",
                    color = VIOLET_BRIGHT,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Category: ${network.category}",
                    color = if (isWatched) CRIMSON_BRIGHT else MAGENTA_BRIGHT,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
                if (wigleKnown) {
                    Text(
                        text = "[WIGLE]",
                        color = WHITE,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "RSSI: ${network.rssi} dBm",
                    color = WHITE,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
                val freqText = if (safeMode) "Freq: <redacted>" else "Freq: ${network.frequency} MHz"
                Text(
                    text = freqText,
                    color = WHITE,
                    fontSize = 12.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "First: ${firstSeenAgo}s ago",
                    color = DIM,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Last: ${lastSeenAgo}s ago",
                    color = DIM,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
fun BleCard(
    device: BleDevice,
    safeMode: Boolean,
    nowMs: Long,
    wigleKnown: Boolean = false
) {
    val lastSeenAgo = ((nowMs - device.lastSeenMs).coerceAtLeast(0L)) / 1000L

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        shape = RoundedCornerShape(2.dp),
        colors = CardDefaults.cardColors(containerColor = CARD_ITEM_BG),
        border = BorderStroke(1.dp, if (device.isAlert) CRIMSON else BORDER)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            val nameText = if (safeMode) "<redacted>" else device.name
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = nameText,
                    color = if (device.isAlert) CRIMSON_BRIGHT else VIOLET_BRIGHT,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = device.deviceType,
                    color = if (device.isAlert) CRIMSON_BRIGHT else DIM,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }

            val macText = if (safeMode) "MAC: <redacted>" else "MAC: ${device.id}"
            Text(
                text = macText,
                color = WHITE,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )

            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "RSSI: ${device.rssi} dBm",
                    color = WHITE,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "Seen: ${lastSeenAgo}s ago",
                    color = DIM,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                if (device.manufacturer != null) {
                    Text(
                        text = "Vendor: ${if (safeMode) "<redacted>" else device.manufacturer}",
                        color = MAGENTA_BRIGHT,
                        fontSize = 12.sp,
                        fontFamily = FontFamily.Monospace
                    )
                }
                if (wigleKnown) {
                    Text(
                        text = "[WIGLE]",
                        color = WHITE,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace
                    )
                }
            }
            if (device.serviceHint != null) {
                Text(
                    text = "Service: ${if (safeMode) "<redacted>" else device.serviceHint}",
                    color = DIM,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

@Composable
fun WigleHitCard(hit: WigleHit, safeMode: Boolean) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        shape = RoundedCornerShape(2.dp),
        colors = CardDefaults.cardColors(containerColor = CARD_ITEM_BG),
        border = BorderStroke(1.dp, if (hit.isAlert) CRIMSON else VIOLET.copy(alpha = 0.85f))
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (safeMode) "<redacted>" else hit.name,
                    color = if (hit.isAlert) CRIMSON_BRIGHT else WHITE,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "WIGLE • ${if (hit.isBle) "BLE" else "WI-FI"}",
                    color = VIOLET_BRIGHT,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            Text(
                text = if (safeMode) "ID: <redacted>" else "ID: ${hit.id}",
                color = WHITE,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = "Class: ${hit.deviceType}${hit.vendor?.let { " ($it)" } ?: ""}",
                color = if (hit.isAlert) CRIMSON_BRIGHT else MAGENTA_BRIGHT,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = if (safeMode) {
                    "Enc: ${hit.encryption}"
                } else {
                    "Enc: ${hit.encryption} • Loc: ${"%.4f".format(hit.lat)}, ${"%.4f".format(hit.lon)}"
                },
                color = DIM,
                fontSize = 11.sp,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
fun ActiveAlertBanner(
    alertTitle: String,
    alertDetail: String,
    alertCount: Int,
    muted: Boolean,
    onToggleMute: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .background(CRIMSON.copy(alpha = 0.18f))
            .border(2.dp, CRIMSON)
            .padding(10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "!! ACTIVE ALERT${if (alertCount > 1) " ($alertCount)" else ""}",
                color = CRIMSON_BRIGHT,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = alertTitle,
                color = WHITE,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = alertDetail,
                color = MAGENTA_BRIGHT,
                fontSize = 12.sp,
                fontFamily = FontFamily.Monospace
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Button(
            onClick = onToggleMute,
            shape = RoundedCornerShape(2.dp),
            colors = ButtonDefaults.buttonColors(containerColor = if (muted) BORDER else CRIMSON),
            modifier = Modifier.height(42.dp)
        ) {
            Text(
                text = if (muted) "UNMUTE" else "MUTE",
                color = WHITE,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }
    }
}

@Composable
fun ScannerAlertBanner(
    status: ScannerStatus,
    onRequestPermissions: () -> Unit,
    onOpenLocationSettings: () -> Unit,
    onOpenWifiSettings: () -> Unit,
    onEnableBluetooth: () -> Unit
) {
    val message: String
    val actionLabel: String?
    val onAction: (() -> Unit)?

    when {
        !status.hasPermissions -> {
            message = "Location & Nearby Device permissions are required to scan Wi-Fi & BLE signals."
            actionLabel = "GRANT PERMISSIONS"
            onAction = onRequestPermissions
        }
        !status.isLocationEnabled -> {
            message = "System Location is OFF. Enable Location for Wi-Fi, BLE, and WiGLE GPS."
            actionLabel = "ENABLE LOCATION"
            onAction = onOpenLocationSettings
        }
        !status.isWifiEnabled -> {
            message = "Wi-Fi radio is OFF. Enable Wi-Fi to detect nearby networks."
            actionLabel = "WI-FI SETTINGS"
            onAction = onOpenWifiSettings
        }
        status.isBluetoothAvailable && !status.isBluetoothEnabled -> {
            message = "Bluetooth radio is OFF. Enable Bluetooth to detect nearby BLE beacons."
            actionLabel = "ENABLE BLUETOOTH"
            onAction = onEnableBluetooth
        }
        status.bleScanError != null -> {
            message = status.bleScanError
            actionLabel = null
            onAction = null
        }
        else -> return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .background(CARD_BG)
            .border(1.dp, MAGENTA)
            .padding(10.dp)
    ) {
        Text(
            text = "> $message",
            color = MAGENTA_BRIGHT,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace
        )
        if (actionLabel != null && onAction != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Button(
                onClick = onAction,
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MAGENTA),
                modifier = Modifier.height(40.dp)
            ) {
                Text(
                    text = actionLabel,
                    color = WHITE,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Keep dashboard awake for car / passenger use
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            val context = LocalContext.current
            val lifecycleOwner = LocalLifecycleOwner.current
            val coroutineScope = rememberCoroutineScope()
            val database = remember { SignalDatabase(context) }
            val scanner = remember { SignalScanner(context, database) }
            val wigleClient = remember { WigleClient(context, database) }
            val compass = remember { CompassTracker(context) }
            val directionEstimator = remember { RssiDirectionEstimator() }
            val ruleRepo = remember { RuleRepository(context) }
            val soundPlayer = remember { SoundAlertPlayer(context) }
            val settingsPrefs = remember {
                context.applicationContext.getSharedPreferences("pigspotter_settings", Context.MODE_PRIVATE)
            }

            LaunchedEffect(Unit) {
                applyOledBlackTheme(settingsPrefs.getBoolean("oled_black", false))
            }

            var killSwitchTarget by remember {
                mutableStateOf(
                    KillSwitchTarget.fromPref(settingsPrefs.getString(KillSwitchTarget.PREF_KEY, null))
                )
            }

            var activeTab by remember { mutableStateOf(MainTab.RADAR) }
            var signalFilter by remember { mutableStateOf(SignalFilter.ALL) }
            var rules by remember { mutableStateOf(ruleRepo.loadRules()) }
            var selectedTarget by remember { mutableStateOf<RadarTarget?>(null) }
            var quickRuleNotice by remember { mutableStateOf<String?>(null) }
            var pendingSoundCallback by remember { mutableStateOf<((String, String) -> Unit)?>(null) }

            var safeMode by remember { mutableStateOf(false) }
            var muted by remember { mutableStateOf(false) }
            val watchRules = remember { listOf("WING_AC_RID", "jetbridge", "flock", "axon") }
            var scanning by remember { mutableStateOf(true) }
            var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

            val customSoundLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.OpenDocument()
            ) { uri ->
                if (uri != null) {
                    val imported = soundPlayer.importCustomSound(uri)
                    if (imported != null) {
                        pendingSoundCallback?.invoke(imported.first, imported.second)
                    }
                }
                pendingSoundCallback = null
            }

            val permissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) {
                scanner.refreshStatus()
                scanner.start(bleEnabled = scanning)
            }

            val bluetoothEnableLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) {
                scanner.refreshStatus()
                if (scanning) scanner.setBleScanning(true)
            }

            var pendingUpdate by remember { mutableStateOf<UpdateCheckResult.UpdateReady?>(null) }

            val unknownSourcesLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.StartActivityForResult()
            ) {
                val update = pendingUpdate
                if (update != null && AppUpdater.canInstallPackages(context)) {
                    AppUpdater.installApk(context, update.apkFile)
                    pendingUpdate = null
                }
            }

            LaunchedEffect(Unit) {
                val result = AppUpdater.checkAndDownloadUpdate(context)
                if (result is UpdateCheckResult.UpdateReady) {
                    if (!AppUpdater.installApk(context, result.apkFile)) {
                        pendingUpdate = result
                    }
                }
            }

            LaunchedEffect(Unit) {
                database.initializeAndSyncIfNeeded()
                scanner.reclassifyDiscoveredSignals()
                wigleClient.reclassifyCachedHits(watchRules)
            }

            LaunchedEffect(Unit) {
                scanner.updateWatchRules(watchRules)
                if (!scanner.hasAllPermissions()) {
                    permissionLauncher.launch(scanner.requiredPermissions())
                }
            }

            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    when (event) {
                        Lifecycle.Event.ON_START -> {
                            scanner.start(bleEnabled = scanning)
                            compass.start()
                            wigleClient.startLocationUpdates()
                        }
                        Lifecycle.Event.ON_STOP -> {
                            scanner.stop()
                            compass.stop()
                            wigleClient.stopLocationUpdates()
                        }
                        else -> Unit
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose {
                    lifecycleOwner.lifecycle.removeObserver(observer)
                    scanner.stop()
                    compass.stop()
                    wigleClient.stopLocationUpdates()
                    soundPlayer.release()
                }
            }

            LaunchedEffect(scanning) {
                scanner.setBleScanning(scanning)
            }

            LaunchedEffect(Unit) {
                while (true) {
                    delay(5.seconds)
                    scanner.triggerWifiScan()
                }
            }

            LaunchedEffect(Unit) {
                while (true) {
                    delay(1.seconds)
                    nowMs = System.currentTimeMillis()
                    scanner.pruneStaleBleDevices(maxAgeMs = SignalScanner.DEFAULT_BLE_MAX_AGE_MS)
                    scanner.pruneStaleWifiNetworks(maxAgeMs = SignalScanner.DEFAULT_WIFI_MAX_AGE_MS)
                }
            }

            val wifiFiltered = remember(scanner.wifiNetworks, rules) {
                RuleEngine.applyWifiRules(scanner.wifiNetworks, rules)
            }
            val bleFiltered = remember(scanner.bleDevices, rules) {
                RuleEngine.applyBleRules(scanner.bleDevices, rules)
            }

            val allTriggers = remember(wifiFiltered.triggeredAlerts, bleFiltered.triggeredAlerts) {
                wifiFiltered.triggeredAlerts + bleFiltered.triggeredAlerts
            }
            val sweepAlertSounds = remember(allTriggers) {
                allTriggers
                    .filter { it.repeatMode == AlertRepeatMode.EVERY_SWEEP }
                    .associate { it.deviceKey to it.soundId }
            }

            LaunchedEffect(allTriggers, muted) {
                soundPlayer.syncActiveDevices(allTriggers.map { it.deviceKey }.toSet())
                if (!muted) {
                    allTriggers
                        .filter { it.repeatMode == AlertRepeatMode.ONCE }
                        .forEach { trigger ->
                            soundPlayer.playOnceIfNew(trigger.deviceKey, trigger.soundId)
                        }
                }
            }

            val wifiNetworks = wifiFiltered.visible
            val bleDevices = bleFiltered.visible
            val wigleHits = wigleClient.wigleHits
            val hiddenCount = wifiFiltered.hiddenCount + bleFiltered.hiddenCount
            val status = scanner.status
            val wigleStatus = wigleClient.syncStatus

            val alertWifi = wifiNetworks.filter { it.isAlert || SignalClassifier.isWatched(it.ssid, watchRules) }
            val alertBle = bleDevices.filter { it.isAlert }
            val totalAlertCount = alertWifi.size + alertBle.size

            MaterialTheme {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(BG)
                        .statusBarsPadding()
                        .navigationBarsPadding()
                        .padding(10.dp)
                ) {
                    // Top Car HUD Header
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = "> PigSpotter",
                                color = CRIMSON_BRIGHT,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace
                            )
                            val appVersion = remember(context) {
                                AppUpdater.currentVersionName(context) ?: "2.5.2"
                            }
                            Text(
                                text = "v$appVersion",
                                color = DIM,
                                fontSize = 10.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                modifier = Modifier
                                    .height(38.dp)
                                    .border(1.dp, if (muted) MAGENTA else CRIMSON)
                                    .background(if (muted) MAGENTA.copy(alpha = 0.2f) else CRIMSON.copy(alpha = 0.16f))
                                    .clickable {
                                        muted = !muted
                                        if (muted) soundPlayer.release()
                                    }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (muted) "MUTED" else "SOUND ON",
                                    color = if (muted) MAGENTA_BRIGHT else CRIMSON_BRIGHT,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .height(38.dp)
                                    .border(1.dp, if (safeMode) VIOLET_BRIGHT else BORDER)
                                    .background(if (safeMode) VIOLET.copy(alpha = 0.24f) else CARD_BG)
                                    .clickable { safeMode = !safeMode }
                                    .padding(horizontal = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = if (safeMode) "SAFE: ON" else "SAFE: OFF",
                                    color = if (safeMode) VIOLET_BRIGHT else DIM,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    // Large Car-Friendly Navigation Tabs
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        HudTabButton(
                            label = "[RADAR]",
                            selected = activeTab == MainTab.RADAR,
                            accent = CRIMSON_BRIGHT,
                            modifier = Modifier.weight(1f),
                            onClick = { activeTab = MainTab.RADAR }
                        )
                        val totalSignals = wifiNetworks.size + bleDevices.size + wigleHits.size
                        HudTabButton(
                            label = "[SIGNALS:$totalSignals]",
                            selected = activeTab == MainTab.SIGNALS,
                            accent = MAGENTA_BRIGHT,
                            modifier = Modifier.weight(1f),
                            onClick = { activeTab = MainTab.SIGNALS }
                        )
                        HudTabButton(
                            label = "[CFG & RULES]",
                            selected = activeTab == MainTab.RULES,
                            accent = VIOLET_BRIGHT,
                            modifier = Modifier.weight(1f),
                            onClick = { activeTab = MainTab.RULES }
                        )
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    when (activeTab) {
                        MainTab.RADAR -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                ScannerAlertBanner(
                                    status = status,
                                    onRequestPermissions = {
                                        permissionLauncher.launch(scanner.requiredPermissions())
                                    },
                                    onOpenLocationSettings = {
                                        context.startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS))
                                    },
                                    onOpenWifiSettings = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                            context.startActivity(Intent(Settings.Panel.ACTION_WIFI))
                                        } else {
                                            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                                        }
                                    },
                                    onEnableBluetooth = {
                                        bluetoothEnableLauncher.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
                                    }
                                )

                                if (totalAlertCount > 0) {
                                    val topWifi = alertWifi.firstOrNull()
                                    val topBle = alertBle.firstOrNull()
                                    val title = topWifi?.ssid ?: topBle?.name ?: "Flagged Signal"
                                    val detail = if (topWifi != null) {
                                        "${topWifi.deviceType} • ${topWifi.rssi} dBm"
                                    } else {
                                        "${topBle?.deviceType} • ${topBle?.rssi} dBm"
                                    }
                                    ActiveAlertBanner(
                                        alertTitle = if (safeMode) "<redacted>" else title,
                                        alertDetail = detail,
                                        alertCount = totalAlertCount,
                                        muted = muted,
                                        onToggleMute = {
                                            muted = !muted
                                            if (muted) soundPlayer.release()
                                        }
                                    )
                                }

                                val coords = wigleClient.liveCoordinates ?: remember(nowMs, wigleHits) {
                                    wigleClient.getCurrentCoordinates()
                                }
                                LaunchedEffect(coords) {
                                    coords?.let { (lat, lon) ->
                                        compass.updateDeclination(lat, lon)
                                    }
                                }
                                var estimatedBearings by remember { mutableStateOf<Map<String, Double>>(emptyMap()) }
                                LaunchedEffect(wifiNetworks, bleDevices, coords) {
                                    val (lat, lon) = coords ?: return@LaunchedEffect
                                    val now = System.currentTimeMillis()
                                    val updated = HashMap<String, Double>()
                                    wifiNetworks.forEach { net ->
                                        directionEstimator.recordSample(net.bssid, lat, lon, net.rssi, now)
                                        directionEstimator.estimateBearingDeg(net.bssid, lat, lon, now)?.let {
                                            updated[net.bssid.uppercase()] = it
                                        }
                                    }
                                    bleDevices.forEach { dev ->
                                        directionEstimator.recordSample(dev.id, lat, lon, dev.rssi, now)
                                        directionEstimator.estimateBearingDeg(dev.id, lat, lon, now)?.let {
                                            updated[dev.id.uppercase()] = it
                                        }
                                    }
                                    estimatedBearings = updated
                                }
                                // Clear isolation if the isolated device disappeared after 5s timeout
                                val visibleKeys = remember(wifiNetworks, bleDevices, wigleHits) {
                                    buildSet {
                                        wifiNetworks.forEach { add("wifi:${it.bssid}") }
                                        bleDevices.forEach { add("ble:${it.id}") }
                                        wigleHits.forEach { add("wigle:${it.id}:${it.isBle}") }
                                    }
                                }
                                LaunchedEffect(visibleKeys, selectedTarget) {
                                    val sel = selectedTarget
                                    if (sel != null && sel.key !in visibleKeys) {
                                        selectedTarget = null
                                        quickRuleNotice = null
                                    }
                                }

                                Radar(
                                    wifiPoints = wifiNetworks,
                                    blePoints = bleDevices,
                                    watchRules = watchRules,
                                    lastRefreshMs = status.lastRefreshMs,
                                    nowMs = nowMs,
                                    headingDeg = compass.headingDeg,
                                    isCompassAvailable = compass.isCompassAvailable,
                                    wiglePoints = wigleHits,
                                    estimatedBearings = estimatedBearings,
                                    userLat = coords?.first,
                                    userLon = coords?.second,
                                    selectedKey = selectedTarget?.key,
                                    onSelectTarget = { target ->
                                        selectedTarget = target
                                        quickRuleNotice = null
                                    },
                                    onSweepPassAlert = { target ->
                                        if (!muted) {
                                            sweepAlertSounds[target.key]?.let { soundId ->
                                                soundPlayer.playOnSweep(soundId)
                                            }
                                        }
                                    }
                                )

                                selectedTarget?.let { target ->
                                    Spacer(modifier = Modifier.height(8.dp))
                                    IsolatedTargetCard(
                                        target = target,
                                        safeMode = safeMode,
                                        notice = quickRuleNotice,
                                        onClear = {
                                            selectedTarget = null
                                            quickRuleNotice = null
                                        },
                                        onHideByName = {
                                            val newRule = SignalRule(
                                                matchType = RuleMatchType.UNIQUE_ID,
                                                pattern = target.hardwareId,
                                                action = RuleAction.HIDE
                                            )
                                            rules = listOf(newRule) + rules
                                            ruleRepo.saveRules(rules)
                                            selectedTarget = null
                                            quickRuleNotice = null
                                        },
                                        onHideByType = {
                                            val newRule = SignalRule(
                                                matchType = RuleMatchType.CLASSIFICATION,
                                                pattern = target.deviceType,
                                                action = RuleAction.HIDE
                                            )
                                            rules = listOf(newRule) + rules
                                            ruleRepo.saveRules(rules)
                                            selectedTarget = null
                                            quickRuleNotice = null
                                        },
                                        onFlagWithSound = {
                                            val newRule = SignalRule(
                                                matchType = RuleMatchType.UNIQUE_ID,
                                                pattern = target.hardwareId,
                                                action = RuleAction.ALERT_SOUND,
                                                soundId = "uniden_alert_1",
                                                soundLabel = "Alert 1",
                                                repeatMode = AlertRepeatMode.ONCE
                                            )
                                            rules = listOf(newRule) + rules
                                            ruleRepo.saveRules(rules)
                                            quickRuleNotice = "Flagged '${target.ruleNamePattern}' (${target.hardwareId})"
                                        },
                                        onOpenRules = {
                                            activeTab = MainTab.RULES
                                        }
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // Large Car-Friendly Action Controls
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Button(
                                        onClick = { scanner.triggerWifiScan() },
                                        shape = RoundedCornerShape(2.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = CRIMSON),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                    ) {
                                        Text(
                                            text = "SCAN WI-FI",
                                            color = WHITE,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                    Button(
                                        onClick = { scanning = !scanning },
                                        shape = RoundedCornerShape(2.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = if (scanning) VIOLET else BORDER
                                        ),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                    ) {
                                        Text(
                                            text = if (scanning) "BLE: ON" else "BLE: OFF",
                                            color = WHITE,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                Button(
                                    onClick = {
                                        executeKillSwitch(
                                            activity = this@MainActivity,
                                            target = killSwitchTarget,
                                            onCleanup = {
                                                soundPlayer.release()
                                                scanner.stop()
                                                compass.stop()
                                                wigleClient.stopLocationUpdates()
                                            }
                                        )
                                    },
                                    shape = RoundedCornerShape(2.dp),
                                    border = BorderStroke(1.dp, CRIMSON_BRIGHT),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = CRIMSON.copy(alpha = 0.25f)
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(48.dp)
                                ) {
                                    Text(
                                        text = if (killSwitchTarget == KillSwitchTarget.NONE) {
                                            "KILL SWITCH"
                                        } else {
                                            "KILL SWITCH -> ${killSwitchTarget.label}"
                                        },
                                        color = CRIMSON_BRIGHT,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold,
                                        fontFamily = FontFamily.Monospace
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                // Glanceable Priority & Strongest Nearby summary
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, BORDER)
                                        .background(CARD_BG)
                                        .padding(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "> NEARBY_HIGHLIGHTS${if (hiddenCount > 0) " ($hiddenCount hidden)" else ""}",
                                            color = CRIMSON_BRIGHT,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        Text(
                                            text = "VIEW ALL ->",
                                            color = MAGENTA_BRIGHT,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier
                                                .clickable { activeTab = MainTab.SIGNALS }
                                                .padding(4.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(6.dp))

                                    val topWifi = wifiNetworks
                                        .sortedByDescending { if (it.isAlert) 1000 + it.rssi else it.rssi }
                                        .take(2)
                                    val topBle = bleDevices
                                        .sortedByDescending { if (it.isAlert) 1000 + it.rssi else it.rssi }
                                        .take(2)

                                    if (topWifi.isEmpty() && topBle.isEmpty()) {
                                        Text(
                                            text = "Scanning nearby RF environment...",
                                            color = DIM,
                                            fontSize = 12.sp,
                                            fontFamily = FontFamily.Monospace,
                                            modifier = Modifier.padding(vertical = 8.dp)
                                        )
                                    } else {
                                        topWifi.forEach { net ->
                                            NetworkCard(
                                                network = net,
                                                safeMode = safeMode,
                                                watchRules = watchRules,
                                                nowMs = nowMs,
                                                wigleKnown = wigleClient.lookupById(net.bssid) != null
                                            )
                                        }
                                        topBle.forEach { dev ->
                                            BleCard(
                                                device = dev,
                                                safeMode = safeMode,
                                                nowMs = nowMs,
                                                wigleKnown = wigleClient.lookupById(dev.id) != null
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        MainTab.SIGNALS -> {
                            Column(modifier = Modifier.fillMaxSize()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    SignalFilterChip(
                                        label = "ALL (${wifiNetworks.size + bleDevices.size + wigleHits.size})",
                                        selected = signalFilter == SignalFilter.ALL,
                                        accent = CRIMSON_BRIGHT,
                                        onClick = { signalFilter = SignalFilter.ALL }
                                    )
                                    SignalFilterChip(
                                        label = "ALERTS ($totalAlertCount)",
                                        selected = signalFilter == SignalFilter.ALERTS,
                                        accent = CRIMSON_BRIGHT,
                                        onClick = { signalFilter = SignalFilter.ALERTS }
                                    )
                                    SignalFilterChip(
                                        label = "WI-FI (${wifiNetworks.size})",
                                        selected = signalFilter == SignalFilter.WIFI,
                                        accent = MAGENTA_BRIGHT,
                                        onClick = { signalFilter = SignalFilter.WIFI }
                                    )
                                    SignalFilterChip(
                                        label = "BLE (${bleDevices.size})",
                                        selected = signalFilter == SignalFilter.BLE,
                                        accent = VIOLET_BRIGHT,
                                        onClick = { signalFilter = SignalFilter.BLE }
                                    )
                                    SignalFilterChip(
                                        label = "WIGLE (${wigleHits.size})",
                                        selected = signalFilter == SignalFilter.WIGLE,
                                        accent = WHITE,
                                        onClick = { signalFilter = SignalFilter.WIGLE }
                                    )
                                }

                                Spacer(modifier = Modifier.height(8.dp))

                                val shownWifi = when (signalFilter) {
                                    SignalFilter.ALL, SignalFilter.WIFI -> wifiNetworks
                                    SignalFilter.ALERTS -> alertWifi
                                    else -> emptyList()
                                }
                                val shownBle = when (signalFilter) {
                                    SignalFilter.ALL, SignalFilter.BLE -> bleDevices
                                    SignalFilter.ALERTS -> alertBle
                                    else -> emptyList()
                                }
                                val shownWigle = when (signalFilter) {
                                    SignalFilter.ALL, SignalFilter.WIGLE -> wigleHits
                                    SignalFilter.ALERTS -> wigleHits.filter { it.isAlert }
                                    else -> emptyList()
                                }

                                LazyColumn(modifier = Modifier.fillMaxSize()) {
                                    items(shownWifi, key = { "w:${it.bssid}" }) { network ->
                                        NetworkCard(
                                            network = network,
                                            safeMode = safeMode,
                                            watchRules = watchRules,
                                            nowMs = nowMs,
                                            wigleKnown = wigleClient.lookupById(network.bssid) != null
                                        )
                                    }
                                    items(shownBle, key = { "b:${it.id}" }) { device ->
                                        BleCard(
                                            device = device,
                                            safeMode = safeMode,
                                            nowMs = nowMs,
                                            wigleKnown = wigleClient.lookupById(device.id) != null
                                        )
                                    }
                                    items(shownWigle, key = { "g:${it.id}:${it.isBle}" }) { hit ->
                                        WigleHitCard(hit = hit, safeMode = safeMode)
                                    }
                                }
                            }
                        }

                        MainTab.RULES -> {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .verticalScroll(rememberScrollState())
                            ) {
                                DisplaySettingsCard(
                                    oledBlack = isOledBlack,
                                    onToggleOledBlack = { enabled ->
                                        applyOledBlackTheme(enabled)
                                        settingsPrefs.edit().putBoolean("oled_black", enabled).apply()
                                    }
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                KillSwitchSettingsCard(
                                    target = killSwitchTarget,
                                    onSelectTarget = { selected ->
                                        killSwitchTarget = selected
                                        settingsPrefs.edit()
                                            .putString(KillSwitchTarget.PREF_KEY, selected.prefValue)
                                            .apply()
                                    }
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                IntelRepoCard(
                                    syncStatus = database.syncStatus,
                                    onSyncNow = {
                                        coroutineScope.launch {
                                            database.syncFromPublicRepos()
                                            scanner.reclassifyDiscoveredSignals()
                                            wigleClient.reclassifyCachedHits(watchRules)
                                        }
                                    }
                                )

                                Spacer(modifier = Modifier.height(10.dp))

                                RulesPage(
                                    rules = rules,
                                    onAddRule = { newRule ->
                                        rules = listOf(newRule) + rules
                                        ruleRepo.saveRules(rules)
                                    },
                                    onToggleRule = { id ->
                                        rules = rules.map {
                                            if (it.id == id) it.copy(enabled = !it.enabled) else it
                                        }
                                        ruleRepo.saveRules(rules)
                                    },
                                    onDeleteRule = { id ->
                                        rules = rules.filterNot { it.id == id }
                                        ruleRepo.saveRules(rules)
                                    },
                                    onUpdateRuleSound = { ruleId, soundId, soundLabel ->
                                        rules = rules.map {
                                            if (it.id == ruleId) {
                                                it.copy(soundId = soundId, soundLabel = soundLabel)
                                            } else {
                                                it
                                            }
                                        }
                                        ruleRepo.saveRules(rules)
                                    },
                                    onToggleRepeatMode = { ruleId ->
                                        rules = rules.map {
                                            if (it.id == ruleId) {
                                                val next = if (it.repeatMode == AlertRepeatMode.ONCE) {
                                                    AlertRepeatMode.EVERY_SWEEP
                                                } else {
                                                    AlertRepeatMode.ONCE
                                                }
                                                it.copy(repeatMode = next)
                                            } else {
                                                it
                                            }
                                        }
                                        ruleRepo.saveRules(rules)
                                    },
                                    onPickCustomSound = { callback ->
                                        pendingSoundCallback = callback
                                        customSoundLauncher.launch(arrayOf("audio/*"))
                                    },
                                    onTestSound = { soundId ->
                                        soundPlayer.playPreview(soundId)
                                    }
                                )

                                Spacer(modifier = Modifier.height(16.dp))

                                WigleConfigCard(
                                    credentials = wigleClient.credentials,
                                    syncStatus = wigleStatus,
                                    onSaveCredentials = { name, token, encoded ->
                                        wigleClient.saveCredentials(name, token, encoded)
                                    },
                                    onTestAuth = {
                                        coroutineScope.launch {
                                            wigleClient.testAuth()
                                        }
                                    },
                                    onPullNearby = { force ->
                                        coroutineScope.launch {
                                            wigleClient.pullNearby(watchRules, force = force)
                                        }
                                    },
                                    onClearCache = {
                                        wigleClient.clearCache()
                                    }
                                )
                            }
                        }
                    }
                }

                pendingUpdate?.let { update ->
                    AlertDialog(
                        onDismissRequest = { pendingUpdate = null },
                        containerColor = CARD_BG,
                        titleContentColor = CRIMSON_BRIGHT,
                        textContentColor = WHITE,
                        title = {
                            Text(
                                text = "UPDATE READY (${update.version})",
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp
                            )
                        },
                        text = {
                            Text(
                                text = "Allow PigSpotter to install app updates to install ${update.version}.",
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp
                            )
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    unknownSourcesLauncher.launch(
                                        AppUpdater.unknownSourcesSettingsIntent(context)
                                    )
                                }
                            ) {
                                Text(
                                    text = "INSTALL",
                                    color = CRIMSON_BRIGHT,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        },
                        dismissButton = {
                            TextButton(onClick = { pendingUpdate = null }) {
                                Text(
                                    text = "LATER",
                                    color = DIM,
                                    fontFamily = FontFamily.Monospace
                                )
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun HudTabButton(
    label: String,
    selected: Boolean,
    accent: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Box(
        modifier = modifier
            .height(44.dp)
            .border(1.dp, if (selected) accent else BORDER)
            .background(if (selected) accent.copy(alpha = 0.2f) else CARD_BG)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) accent else DIM,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun SignalFilterChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .height(38.dp)
            .border(1.dp, if (selected) accent else BORDER)
            .background(if (selected) accent.copy(alpha = 0.2f) else CARD_BG)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (selected) accent else DIM,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            fontFamily = FontFamily.Monospace
        )
    }
}

@Composable
private fun IsolatedTargetCard(
    target: RadarTarget,
    safeMode: Boolean,
    notice: String?,
    onClear: () -> Unit,
    onHideByName: () -> Unit,
    onHideByType: () -> Unit,
    onFlagWithSound: () -> Unit,
    onOpenRules: () -> Unit
) {
    val accent = if (target.isAlert) CRIMSON_BRIGHT else MAGENTA_BRIGHT
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .border(2.dp, accent)
            .background(CARD_BG)
            .padding(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "> ISOLATED_TARGET",
                    color = accent,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = if (safeMode) "<redacted>" else target.title,
                    color = WHITE,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            Button(
                onClick = onClear,
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(containerColor = BORDER),
                contentPadding = PaddingValues(horizontal = 10.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text(
                    text = "CLEAR",
                    color = WHITE,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "${target.deviceType}${target.vendor?.let { if (safeMode) "" else " • $it" } ?: ""}",
            color = VIOLET_BRIGHT,
            fontSize = 12.sp,
            fontFamily = FontFamily.Monospace
        )
        Text(
            text = "${target.detailLine} • ${if (safeMode) "<redacted>" else target.hardwareId}",
            color = DIM,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace
        )

        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "QUICK RULE",
            color = DIM,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
        Spacer(modifier = Modifier.height(4.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Button(
                onClick = onHideByName,
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(containerColor = VIOLET),
                contentPadding = PaddingValues(horizontal = 6.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
            ) {
                Text(
                    text = "HIDE ID",
                    color = WHITE,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            Button(
                onClick = onHideByType,
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(containerColor = VIOLET),
                contentPadding = PaddingValues(horizontal = 6.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
            ) {
                Text(
                    text = "HIDE TYPE",
                    color = WHITE,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
            Button(
                onClick = onFlagWithSound,
                shape = RoundedCornerShape(2.dp),
                colors = ButtonDefaults.buttonColors(containerColor = CRIMSON),
                contentPadding = PaddingValues(horizontal = 6.dp),
                modifier = Modifier
                    .weight(1f)
                    .height(42.dp)
            ) {
                Text(
                    text = "FLAG + SOUND",
                    color = WHITE,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace
                )
            }
        }

        if (notice != null) {
            Spacer(modifier = Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "> $notice",
                    color = MAGENTA_BRIGHT,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "CUSTOMIZE ->",
                    color = CRIMSON_BRIGHT,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier
                        .clickable(onClick = onOpenRules)
                        .padding(4.dp)
                )
            }
        }
    }
}
