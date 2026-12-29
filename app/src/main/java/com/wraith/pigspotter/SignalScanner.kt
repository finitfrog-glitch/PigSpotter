package com.wraith.pigspotter

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.ScanResult as WifiScanResult
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.core.util.isNotEmpty
import kotlin.math.roundToInt

class SignalScanner(
    context: Context,
    private val database: SignalDatabase
) {
    companion object {
        const val DEFAULT_BLE_MAX_AGE_MS = 5_000L
        // Must exceed Android's 2-minute Wi-Fi foreground scan throttle window (4 scans / 2 min).
        const val DEFAULT_WIFI_MAX_AGE_MS = 150_000L
    }

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val wifiManager = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
    private val bluetoothManager = appContext.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    var wifiNetworks by mutableStateOf<List<WifiNetwork>>(emptyList())
        private set

    var bleDevices by mutableStateOf<List<BleDevice>>(emptyList())
        private set

    var status by mutableStateOf(ScannerStatus())
        private set

    private var watchRules: List<String> = listOf("WING_AC_RID", "jetbridge")
    private val wifiFirstSeenMap = mutableMapOf<String, Long>()
    private val bleDevicesMap = mutableMapOf<String, BleDevice>()

    private var isStarted = false
    private var bleScanningDesired = true
    private var isBleScanningActive = false
    private var activeBleScanner: BluetoothLeScanner? = null

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                WifiManager.SCAN_RESULTS_AVAILABLE_ACTION -> {
                    val updated = intent.getBooleanExtra(WifiManager.EXTRA_RESULTS_UPDATED, false)
                    status = status.copy(wifiScanThrottled = !updated)
                    readWifiScanResults()
                }
                WifiManager.WIFI_STATE_CHANGED_ACTION -> {
                    refreshStatus()
                    if (wifiManager?.isWifiEnabled == true) {
                        triggerWifiScan()
                    }
                }
                BluetoothAdapter.ACTION_STATE_CHANGED -> {
                    refreshStatus()
                    val btState = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (btState == BluetoothAdapter.STATE_ON && isStarted && bleScanningDesired) {
                        startBleScanInternal()
                    } else if (btState != BluetoothAdapter.STATE_ON) {
                        stopBleScanInternal()
                    }
                }
                LocationManager.MODE_CHANGED_ACTION -> {
                    refreshStatus()
                    if (isLocationEnabled()) {
                        readWifiScanResults()
                        if (isStarted && bleScanningDesired) {
                            startBleScanInternal()
                        }
                    }
                }
            }
        }
    }

    private val bleScanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            mainHandler.post { handleBleResult(result) }
        }

        override fun onBatchScanResults(results: MutableList<ScanResult>) {
            mainHandler.post { results.forEach(::handleBleResult) }
        }

        override fun onScanFailed(errorCode: Int) {
            mainHandler.post {
                isBleScanningActive = false
                status = status.copy(bleScanError = "BLE scan failed (code $errorCode)")
            }
        }
    }

    fun updateWatchRules(rules: List<String>) {
        watchRules = rules
        reclassifyDiscoveredSignals()
    }

    fun reclassifyDiscoveredSignals() {
        readWifiScanResults()
        if (bleDevicesMap.isNotEmpty()) {
            bleDevices = bleDevicesMap.values.map { device ->
                val classification = SignalClassifier.classifyBle(
                    name = device.name,
                    address = device.id,
                    companyId = null,
                    manufacturerBytes = null,
                    serviceUuids = emptyList(),
                    database = database
                )
                device.copy(
                    deviceType = if (device.deviceType != "BLE Device") device.deviceType else classification.deviceType,
                    manufacturer = device.manufacturer ?: classification.vendor,
                    isAlert = device.isAlert || classification.isAlert
                )
            }.sortedByDescending { it.rssi }
        }
    }

    fun requiredPermissions(): Array<String> {
        return buildList {
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                add(Manifest.permission.BLUETOOTH_SCAN)
                add(Manifest.permission.BLUETOOTH_CONNECT)
            }
        }.toTypedArray()
    }

    fun hasAllPermissions(): Boolean {
        return hasWifiPermission() && hasBleScanPermission() && hasBleConnectPermission()
    }

    fun hasWifiPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun hasBleScanPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_SCAN
            ) == PackageManager.PERMISSION_GRANTED && hasWifiPermission()
        } else {
            hasWifiPermission()
        }
    }

    fun hasBleConnectPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun isLocationEnabled(): Boolean {
        val lm = locationManager ?: return false
        return LocationManagerCompat.isLocationEnabled(lm)
    }

    fun refreshStatus() {
        val adapter = bluetoothAdapter
        status = status.copy(
            hasPermissions = hasAllPermissions(),
            isLocationEnabled = isLocationEnabled(),
            isWifiEnabled = wifiManager?.isWifiEnabled ?: false,
            isBluetoothAvailable = adapter != null,
            isBluetoothEnabled = adapter?.isEnabled == true
        )
    }

    fun start(bleEnabled: Boolean) {
        bleScanningDesired = bleEnabled
        refreshStatus()
        if (!isStarted) {
            val filter = IntentFilter().apply {
                addAction(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION)
                addAction(WifiManager.WIFI_STATE_CHANGED_ACTION)
                addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
                addAction(LocationManager.MODE_CHANGED_ACTION)
            }
            ContextCompat.registerReceiver(
                appContext,
                systemReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED
            )
            isStarted = true
        }
        readWifiScanResults()
        triggerWifiScan()
        if (bleScanningDesired) {
            startBleScanInternal()
        }
    }

    fun stop() {
        stopBleScanInternal()
        if (isStarted) {
            try {
                appContext.unregisterReceiver(systemReceiver)
            } catch (_: IllegalArgumentException) {
            }
            isStarted = false
        }
    }

    fun setBleScanning(enabled: Boolean) {
        bleScanningDesired = enabled
        if (enabled) {
            startBleScanInternal()
        } else {
            stopBleScanInternal()
        }
    }

    @SuppressLint("MissingPermission")
    fun triggerWifiScan() {
        refreshStatus()
        if (!hasWifiPermission() || wifiManager?.isWifiEnabled != true || !isLocationEnabled()) {
            return
        }
        try {
            @Suppress("DEPRECATION")
            val started = wifiManager.startScan()
            status = status.copy(wifiScanThrottled = !started)
        } catch (_: SecurityException) {
        }
        readWifiScanResults()
    }

    @SuppressLint("MissingPermission")
    fun readWifiScanResults() {
        if (!hasWifiPermission()) {
            wifiNetworks = emptyList()
            return
        }
        val results = try {
            wifiManager?.scanResults.orEmpty()
        } catch (_: SecurityException) {
            emptyList()
        }

        val nowMs = System.currentTimeMillis()
        val elapsedMicros = SystemClock.elapsedRealtime() * 1000L

        val mapped = results
            .filter { !it.BSSID.isNullOrBlank() }
            .groupBy { it.BSSID.uppercase() }
            .mapNotNull { (bssid, group) ->
                val best: WifiScanResult = group.maxByOrNull { it.level } ?: return@mapNotNull null
                val ssid = extractSsid(best)
                val ageMs = if (best.timestamp in 1L..elapsedMicros) {
                    (elapsedMicros - best.timestamp) / 1000L
                } else {
                    0L
                }
                if (ageMs > DEFAULT_WIFI_MAX_AGE_MS) return@mapNotNull null
                val lastSeenMs = (nowMs - ageMs).coerceAtMost(nowMs)
                val firstSeenMs = wifiFirstSeenMap.getOrPut(bssid) { lastSeenMs }
                val caps = best.capabilities ?: ""
                val classification = SignalClassifier.classifyWifi(
                    ssid = ssid,
                    bssid = bssid,
                    watchRules = watchRules,
                    database = database
                )
                WifiNetwork(
                    ssid = ssid,
                    bssid = bssid,
                    category = SignalClassifier.wifiCategory(
                        ssid = ssid,
                        bssid = bssid,
                        capabilities = caps,
                        frequency = best.frequency,
                        watchRules = watchRules,
                        database = database
                    ),
                    deviceType = classification.deviceType,
                    vendor = classification.vendor,
                    isAlert = classification.isAlert,
                    rssi = best.level,
                    frequency = best.frequency,
                    capabilities = caps,
                    firstSeenMs = firstSeenMs,
                    lastSeenMs = lastSeenMs
                )
            }
            .sortedByDescending { it.rssi }

        wifiNetworks = mapped
        status = status.copy(lastRefreshMs = nowMs)
    }

    @SuppressLint("MissingPermission")
    private fun extractSsid(result: WifiScanResult): String {
        val raw = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            result.wifiSsid?.toString()?.removeSurrounding("\"")
        } else {
            @Suppress("DEPRECATION")
            result.SSID
        }
        return raw?.takeIf { it.isNotBlank() && it != "<unknown ssid>" } ?: "<hidden>"
    }

    @SuppressLint("MissingPermission")
    private fun startBleScanInternal() {
        refreshStatus()
        if (isBleScanningActive) return
        val adapter = bluetoothAdapter ?: return
        if (!adapter.isEnabled || !hasBleScanPermission() || !isLocationEnabled()) return

        val scanner = adapter.bluetoothLeScanner ?: return
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            scanner.startScan(null, settings, bleScanCallback)
            activeBleScanner = scanner
            isBleScanningActive = true
            status = status.copy(bleScanError = null)
        } catch (e: SecurityException) {
            status = status.copy(bleScanError = e.message ?: "Missing Bluetooth scan permission")
        } catch (e: IllegalStateException) {
            status = status.copy(bleScanError = e.message ?: "Bluetooth adapter unavailable")
        }
    }

    @SuppressLint("MissingPermission")
    private fun stopBleScanInternal() {
        if (!isBleScanningActive) return
        try {
            if (hasBleScanPermission()) {
                activeBleScanner?.stopScan(bleScanCallback)
            }
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
        } finally {
            isBleScanningActive = false
            activeBleScanner = null
        }
    }

    @SuppressLint("MissingPermission")
    private fun handleBleResult(result: ScanResult) {
        val device = result.device ?: return
        val address = device.address?.uppercase() ?: return
        val nowMs = System.currentTimeMillis()

        val recordName = result.scanRecord?.deviceName?.takeIf { it.isNotBlank() }
        val deviceName = if (recordName == null && hasBleConnectPermission()) {
            try {
                device.name?.takeIf { it.isNotBlank() }
            } catch (_: SecurityException) {
                null
            }
        } else {
            null
        }

        val manufacturerData = result.scanRecord?.manufacturerSpecificData
        val companyId = if (manufacturerData != null && manufacturerData.isNotEmpty()) {
            manufacturerData.keyAt(0)
        } else {
            null
        }
        val manufacturerBytes = if (companyId != null) {
            manufacturerData?.get(companyId)
        } else {
            null
        }
        val serviceUuids = result.scanRecord?.serviceUuids
            ?.map { it.uuid.toString().uppercase() }
            .orEmpty()
        val serviceHint = serviceUuids.firstNotNullOfOrNull { database.lookupBleService(it) }

        val txPower = result.txPower.takeIf { it != ScanResult.TX_POWER_NOT_PRESENT }
        val existing = bleDevicesMap[address]
        val resolvedName = recordName ?: deviceName ?: existing?.name ?: "<unnamed>"
        val classification = SignalClassifier.classifyBle(
            name = resolvedName,
            address = address,
            companyId = companyId,
            manufacturerBytes = manufacturerBytes,
            serviceUuids = serviceUuids,
            database = database
        )
        val smoothedRssi = if (existing != null) {
            ((existing.rssi * 0.35f) + (result.rssi * 0.65f)).roundToInt()
        } else {
            result.rssi
        }

        val updated = BleDevice(
            id = address,
            name = resolvedName,
            rssi = smoothedRssi,
            deviceType = classification.deviceType,
            manufacturer = classification.vendor ?: existing?.manufacturer,
            serviceHint = serviceHint ?: existing?.serviceHint,
            isAlert = classification.isAlert || (existing?.isAlert == true),
            txPower = txPower ?: existing?.txPower,
            firstSeenMs = existing?.firstSeenMs ?: nowMs,
            lastSeenMs = nowMs
        )
        bleDevicesMap[address] = updated
        bleDevices = bleDevicesMap.values.sortedByDescending { it.rssi }
        status = status.copy(lastRefreshMs = nowMs, bleScanError = null)
    }

    fun pruneStaleBleDevices(maxAgeMs: Long = DEFAULT_BLE_MAX_AGE_MS) {
        if (!isBleScanningActive) return
        val nowMs = System.currentTimeMillis()
        val iterator = bleDevicesMap.entries.iterator()
        var removed = false
        while (iterator.hasNext()) {
            val entry = iterator.next()
            if (nowMs - entry.value.lastSeenMs > maxAgeMs) {
                iterator.remove()
                removed = true
            }
        }
        if (removed) {
            bleDevices = bleDevicesMap.values.sortedByDescending { it.rssi }
        }
    }

    fun pruneStaleWifiNetworks(maxAgeMs: Long = DEFAULT_WIFI_MAX_AGE_MS) {
        if (wifiNetworks.isEmpty()) return
        val nowMs = System.currentTimeMillis()
        val filtered = wifiNetworks.filter { nowMs - it.lastSeenMs <= maxAgeMs }
        if (filtered.size != wifiNetworks.size) {
            wifiNetworks = filtered
        }
    }
}
