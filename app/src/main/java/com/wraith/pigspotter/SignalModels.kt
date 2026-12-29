package com.wraith.pigspotter

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import kotlin.math.PI

// Color palette matching PigSpotter hacker/CLI theme (#8400C4, #C400A2, #C40040)
val CRIMSON = Color(0xFFC40040)        // Main color (#C40040)
val CRIMSON_BRIGHT = Color(0xFFFF3870) // High-contrast crimson for small text & radar
val MAGENTA = Color(0xFFC400A2)        // Accent 1 (#C400A2)
val MAGENTA_BRIGHT = Color(0xFFE848C8) // High-contrast magenta for small text & radar
val VIOLET = Color(0xFF8400C4)         // Accent 2 (#8400C4)
val VIOLET_BRIGHT = Color(0xFFB35CFF)  // High-contrast violet for small text & radar

val WHITE = Color(0xFFF2ECF4)          // Crisp primary text
val DIM = Color(0xFFA297A8)            // Legible muted terminal text

var isOledBlack by mutableStateOf(false)
    private set

var BG by mutableStateOf(Color(0xFF101114))
    private set
var CARD_BG by mutableStateOf(Color(0xFF16181D))
    private set
var CARD_ITEM_BG by mutableStateOf(Color(0xFF121418))
    private set
var BORDER by mutableStateOf(Color(0xFF33212B))
    private set

fun applyOledBlackTheme(enabled: Boolean) {
    isOledBlack = enabled
    if (enabled) {
        BG = Color(0xFF000000)
        CARD_BG = Color(0xFF050507)
        CARD_ITEM_BG = Color(0xFF000000)
        BORDER = Color(0xFF3D1928)
    } else {
        BG = Color(0xFF101114)
        CARD_BG = Color(0xFF16181D)
        CARD_ITEM_BG = Color(0xFF121418)
        BORDER = Color(0xFF33212B)
    }
}

data class WifiNetwork(
    val ssid: String,
    val bssid: String,
    val category: String,
    val deviceType: String,
    val vendor: String? = null,
    val isAlert: Boolean = false,
    val rssi: Int,
    val frequency: Int,
    val capabilities: String = "",
    val firstSeenMs: Long,
    val lastSeenMs: Long
)

data class BleDevice(
    val id: String,
    val name: String,
    val rssi: Int,
    val deviceType: String = "BLE Device",
    val manufacturer: String? = null,
    val serviceHint: String? = null,
    val isAlert: Boolean = false,
    val txPower: Int? = null,
    val firstSeenMs: Long,
    val lastSeenMs: Long
)

data class ScannerStatus(
    val hasPermissions: Boolean = false,
    val isLocationEnabled: Boolean = true,
    val isWifiEnabled: Boolean = true,
    val isBluetoothAvailable: Boolean = true,
    val isBluetoothEnabled: Boolean = true,
    val bleScanError: String? = null,
    val wifiScanThrottled: Boolean = false,
    val lastRefreshMs: Long = 0L
)

object RadarMath {
    const val MIN_RSSI = -100
    const val MAX_RSSI = -25

    /**
     * Maps RSSI in dBm to normalized radar radius in [0.08f, 0.94f].
     * Stronger signal -> closer to center; weaker signal -> closer to outer ring.
     * Calibrated so:
     *   -45 dBm -> ~0.31 (inner ring)
     *   -70 dBm -> ~0.60 (middle ring)
     *   -95 dBm -> ~0.88 (outer ring)
     */
    fun rssiToRadiusFraction(rssi: Int): Float {
        val clamped = rssi.coerceIn(MIN_RSSI, MAX_RSSI)
        val normalized = (MAX_RSSI - clamped).toFloat() / (MAX_RSSI - MIN_RSSI).toFloat()
        return (0.08f + normalized * 0.86f)
    }

    /**
     * Computes a deterministic azimuth angle in [0, 2*PI) from a device's hardware identifier
     * (BSSID or BLE MAC address) using FNV-1a hashing so each transmitter holds a stable
     * bearing across refreshes while its radial distance tracks live RSSI changes.
     */
    fun stableAngleRadians(identifier: String): Double {
        var hash = 0x811c9dc5.toInt()
        val normalized = identifier.uppercase()
        for (i in normalized.indices) {
            hash = hash xor normalized[i].code
            hash *= 0x01000193
        }
        hash = hash xor (hash ushr 16)
        hash *= 0x7feb352d
        hash = hash xor (hash ushr 15)
        val unsigned = hash.toLong() and 0xFFFFFFFFL
        return (unsigned.toDouble() / 4294967296.0) * (2.0 * PI)
    }

    fun stableWorldBearingDeg(identifier: String): Double {
        return Math.toDegrees(stableAngleRadians(identifier))
    }

    /**
     * Converts a world bearing (0° = North, 90° = East) and the phone's compass heading
     * (0° = facing North, 90° = facing East) into a Compose Canvas angle in radians
     * where -PI/2 (12 o'clock / top of radar) is directly ahead of the phone.
     */
    fun relativeCanvasAngleRadians(worldBearingDeg: Double, phoneHeadingDeg: Float): Double {
        val relativeDeg = worldBearingDeg - phoneHeadingDeg.toDouble()
        return Math.toRadians(relativeDeg - 90.0)
    }

    /**
     * Calculates initial true compass bearing in [0, 360) from (lat1, lon1) to (lat2, lon2).
     */
    fun geographicBearingDeg(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dLambda = Math.toRadians(lon2 - lon1)
        val y = kotlin.math.sin(dLambda) * kotlin.math.cos(phi2)
        val x = kotlin.math.cos(phi1) * kotlin.math.sin(phi2) -
            kotlin.math.sin(phi1) * kotlin.math.cos(phi2) * kotlin.math.cos(dLambda)
        val deg = Math.toDegrees(kotlin.math.atan2(y, x))
        return (deg + 360.0) % 360.0
    }

    /**
     * Haversine distance in meters between two WGS84 coordinates.
     */
    fun geographicDistanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val phi1 = Math.toRadians(lat1)
        val phi2 = Math.toRadians(lat2)
        val dPhi = Math.toRadians(lat2 - lat1)
        val dLambda = Math.toRadians(lon2 - lon1)
        val a = kotlin.math.sin(dPhi / 2) * kotlin.math.sin(dPhi / 2) +
            kotlin.math.cos(phi1) * kotlin.math.cos(phi2) *
            kotlin.math.sin(dLambda / 2) * kotlin.math.sin(dLambda / 2)
        return r * 2.0 * kotlin.math.atan2(kotlin.math.sqrt(a), kotlin.math.sqrt(1.0 - a))
    }

    fun cardinalLabel(headingDeg: Float): String {
        val dirs = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
        val idx = (((headingDeg + 22.5f) % 360f) / 45f).toInt().coerceIn(0, 7)
        return dirs[idx]
    }

    /**
     * Returns angular proximity in [0f, 1f] (1f when sweep line just passed the target).
     */
    fun sweepPingIntensity(targetAngleRad: Double, sweepAngleDeg: Float, trailDeg: Float = 55f): Float {
        val targetDeg = ((Math.toDegrees(targetAngleRad) % 360.0) + 360.0) % 360.0
        val currentDeg = ((sweepAngleDeg % 360f) + 360f) % 360f
        val delta = ((currentDeg - targetDeg.toFloat()) + 360f) % 360f
        return if (delta <= trailDeg) 1f - (delta / trailDeg) else 0f
    }
}

data class SignalClassification(
    val deviceType: String,
    val vendor: String?,
    val isAlert: Boolean
)

object SignalClassifier {
    private val BUILTIN_OUIS = mapOf(
        "00:25:D7" to "Avon Enterprise",
        "86:50:DD" to "Chevrolet / GM",
        "00:0A:F5" to "Wing Aviation",
        "B4:1E:52" to "Flock Safety",
        // Axon Networks Inc. & Axon Enterprise, Inc.
        "00:C0:D4" to "Axon Networks Inc.",
        "00:58:28" to "Axon Networks Inc.",
        "84:70:03" to "Axon Networks Inc.",
        "00:25:DF" to "Axon Enterprise, Inc.",
        // WatchGuard Video & Motorola Solutions
        "00:1D:96" to "WatchGuard Video",
        "00:04:7D" to "Motorola Solutions Inc.",
        "00:18:85" to "Motorola Solutions Inc.",
        "00:1F:92" to "Motorola Solutions Inc.",
        "4C:CC:34" to "Motorola Solutions Inc.",
        "10:74:6F" to "Motorola Solutions Malaysia",
        "9C:86:2B" to "Motorola Solutions Malaysia",
        "B8:E2:8C" to "Motorola Solutions Malaysia",
        // Cradlepoint
        "00:30:44" to "CradlePoint, Inc.",
        "00:E0:1C" to "CradlePoint, Inc.",
        // Sierra Wireless / AirLink
        "00:A0:D5" to "Sierra Wireless, ULC",
        "28:A3:31" to "Sierra Wireless, ULC",
        "50:13:9D" to "Sierra Wireless, ULC",
        "64:CE:6E" to "Sierra Wireless, ULC",
        "84:DB:2F" to "Sierra Wireless, ULC",
        "CC:93:4A" to "Sierra Wireless, ULC",
        "00:14:3E" to "AirLink Communications, Inc.",
        // Digi / Accelerated Concepts
        "00:40:9D" to "Digi International",
        "00:04:F3" to "Digi International",
        "00:27:04" to "Accelerated Concepts, Inc.",
        // Advantech
        "C4:B1:6B" to "Advantech Czech",
        "00:D0:C9" to "Advantech Co., Ltd.",
        "74:FE:48" to "Advantech Co., Ltd.",
        "00:0B:AB" to "Advantech Technology",
        "28:87:AF" to "Advantech Technology",
        "C4:00:AD" to "Advantech Technology",
        "CC:82:7F" to "Advantech Technology",
        // Cisco Systems, Inc.
        "00:01:96" to "Cisco Systems, Inc.",
        "00:01:97" to "Cisco Systems, Inc.",
        "00:01:C7" to "Cisco Systems, Inc.",
        "00:03:32" to "Cisco Systems, Inc.",
        "00:03:6B" to "Cisco Systems, Inc.",
        "00:04:28" to "Cisco Systems, Inc.",
        "00:04:4D" to "Cisco Systems, Inc.",
        "00:10:79" to "Cisco Systems, Inc.",
        // Cisco Meraki
        "88:15:44" to "Cisco Meraki",
        "AC:17:C8" to "Cisco Meraki",
        "E0:55:3D" to "Cisco Meraki",
        "E4:55:A8" to "Cisco Meraki",
        "F8:9E:28" to "Cisco Meraki",
        "34:56:FE" to "Cisco Meraki",
        "68:3A:1E" to "Cisco Meraki",
        "98:18:88" to "Cisco Meraki",
        "00:84:1E" to "Cisco Meraki",
        "2C:3F:0B" to "Cisco Meraki",
        "6C:DE:A9" to "Cisco Meraki",
        "CC:03:D9" to "Cisco Meraki",
        // Peplink International Ltd.
        "00:11:6E" to "Peplink International Ltd.",
        "10:56:CA" to "Peplink International Ltd.",
        "6C:A3:D3" to "Peplink International Ltd.",
        "D4:13:F8" to "Peplink International Ltd."
    )

    // 28-bit MA-M (7-nibble) built-in prefixes
    private val BUILTIN_OUIS_EXT = mapOf(
        "083C030" to "Federal Signal SSG"
    )

    private fun lookupBuiltinOui(mac: String): String? {
        val hex = mac.replace(":", "").replace("-", "").uppercase().trim()
        if (hex.length >= 7) {
            BUILTIN_OUIS_EXT[hex.substring(0, 7)]?.let { return it }
        }
        if (hex.length >= 6) {
            val formatted = "${hex.substring(0, 2)}:${hex.substring(2, 4)}:${hex.substring(4, 6)}"
            BUILTIN_OUIS[formatted]?.let { return it }
        }
        return null
    }

    private val BUILTIN_BLE_COMPANIES = mapOf(
        0x004C to "Apple, Inc.",
        0x0006 to "Microsoft",
        0x0075 to "Samsung Electronics",
        0x00E0 to "Google",
        0x0059 to "Nordic Semiconductor",
        0x000D to "Texas Instruments",
        0x004F to "Meta Platforms",
        0x0157 to "Anhui Huami",
        0x038F to "Xiaomi",
        0x0087 to "Garmin",
        0x09C8 to "XUNTONG"
    )

    private val FLOCK_OUIS = setOf("B4:1E:52")
    private val FLOCK_GATT_UUID_PREFIXES = listOf("E8CCBB38", "00003100", "00003101", "00003102")

    private val BODY_CAM_KEYWORDS = listOf(
        "axon", "taser", "axonbody", "ab3-", "ab4-", "watchguard", "vista-",
        "digital ally", "reveal", "getac", "si500", "v300-", "v700-"
    )

    private val MOBILE_ROUTER_KEYWORDS = listOf(
        "cradlepoint", "peplink", "pepwave", "sierra wireless", "airlink", "digi international",
        "accelerated concepts", "advantech", "cisco meraki", "inseego", "mifi",
        "nighthawk", "mr1100", "mr5200", "mr6110", "gl.inet", "gl-inet", "teltonika",
        "jetpack", "starlink", "hotspot", "iphone", "galaxy", "androidap"
    )

    private val CAMERA_VENDORS = listOf(
        "axis", "hikvision", "dahua", "verkada", "ring", "arlo", "wyze", "reolink", "hanwha"
    )

    fun isWatched(ssid: String, watchRules: List<String>): Boolean {
        return watchRules.any { rule -> rule.isNotBlank() && ssid.contains(rule, ignoreCase = true) }
    }

    fun classifyWifi(
        ssid: String,
        bssid: String,
        watchRules: List<String>,
        database: SignalDatabase? = null
    ): SignalClassification {
        val oui = bssid.uppercase().take(8)
        val vendor = database?.lookupMacVendor(bssid) ?: lookupBuiltinOui(bssid)
        val ssidLower = ssid.lowercase()
        val vendorLower = vendor?.lowercase().orEmpty()

        val watched = isWatched(ssid, watchRules)

        // 1. Flock Safety / ALPR Surveillance
        if (oui in FLOCK_OUIS ||
            vendorLower.contains("flock safety") ||
            ssidLower.startsWith("flock-") ||
            ssidLower == "flock" ||
            ssidLower.startsWith("raven-")
        ) {
            return SignalClassification("ALPR / Flock Camera", vendor ?: "Flock Safety", true)
        }

        // 2. Body Cameras
        if (BODY_CAM_KEYWORDS.any { ssidLower.contains(it) || vendorLower.contains(it) }) {
            return SignalClassification("Body Camera", vendor, true)
        }

        // 3. Mobile Routers / Hotspots
        if (MOBILE_ROUTER_KEYWORDS.any { ssidLower.contains(it) || vendorLower.contains(it) }) {
            return SignalClassification("Mobile Router", vendor, watched)
        }

        // 4. Apple Devices
        if (vendorLower.contains("apple")) {
            return SignalClassification("Apple Device", vendor, watched)
        }

        // 5. Security / IP Cameras
        if (CAMERA_VENDORS.any { vendorLower.contains(it) || ssidLower.contains(it) }) {
            return SignalClassification("Security Camera", vendor, watched)
        }

        // 6. Wing / Drone Remote ID
        if (ssidLower.contains("wing") ||
            ssidLower.contains("remoteid") ||
            ssidLower.contains("remote_id") ||
            ssidLower.contains("remote-id") ||
            ssidLower.contains("_rid") ||
            ssidLower.contains("-rid") ||
            vendorLower.contains("wing aviation")
        ) {
            return SignalClassification("Drone / Remote ID", vendor, true)
        }

        return SignalClassification(
            deviceType = if (watched) "Priority Signal" else "Wi-Fi AP",
            vendor = vendor,
            isAlert = watched
        )
    }

    fun classifyBle(
        name: String,
        address: String,
        companyId: Int?,
        manufacturerBytes: ByteArray?,
        serviceUuids: List<String>,
        database: SignalDatabase? = null
    ): SignalClassification {
        val vendor = (companyId?.let { database?.lookupBleCompany(it) ?: BUILTIN_BLE_COMPANIES[it] })
            ?: database?.lookupMacVendor(address)
            ?: lookupBuiltinOui(address)
        val nameLower = name.lowercase()
        val vendorLower = vendor?.lowercase().orEmpty()
        val upperUuids = serviceUuids.map { it.uppercase() }

        // 1. Flock / Raven Surveillance BLE signatures
        if (companyId == 0x09C8 ||
            nameLower.startsWith("penguin-") ||
            nameLower.contains("fs ext battery") ||
            upperUuids.any { uuid -> FLOCK_GATT_UUID_PREFIXES.any { uuid.startsWith(it) } }
        ) {
            return SignalClassification("ALPR / Surveillance BLE", vendor ?: "XUNTONG / Flock", true)
        }

        // 2. Body Cameras
        if (BODY_CAM_KEYWORDS.any { nameLower.contains(it) || vendorLower.contains(it) }) {
            return SignalClassification("Body Camera", vendor, true)
        }

        // 3. Apple Devices (Company ID 0x004C + Continuity/FindMy/AirTag/iBeacon)
        if (companyId == 0x004C || vendorLower.contains("apple")) {
            val subType = when {
                upperUuids.any { it.contains("FD6F") } ||
                    (manufacturerBytes != null && manufacturerBytes.size >= 2 && manufacturerBytes[0] == 0x12.toByte()) ->
                    "Apple FindMy / AirTag"
                manufacturerBytes != null && manufacturerBytes.size >= 2 &&
                    manufacturerBytes[0] == 0x07.toByte() ->
                    "Apple AirPods"
                manufacturerBytes != null && manufacturerBytes.size >= 2 &&
                    manufacturerBytes[0] == 0x02.toByte() && manufacturerBytes[1] == 0x15.toByte() ->
                    "Apple iBeacon"
                else -> "Apple Device"
            }
            return SignalClassification(subType, vendor ?: "Apple, Inc.", false)
        }

        // 4. Mobile Routers
        if (MOBILE_ROUTER_KEYWORDS.any { nameLower.contains(it) || vendorLower.contains(it) }) {
            return SignalClassification("Mobile Router", vendor, false)
        }

        return SignalClassification(
            deviceType = "BLE Device",
            vendor = vendor ?: companyId?.let { "Company 0x%04X".format(it) },
            isAlert = false
        )
    }

    fun wifiCategory(
        ssid: String,
        bssid: String,
        capabilities: String,
        frequency: Int,
        watchRules: List<String>,
        database: SignalDatabase? = null
    ): String {
        val classification = classifyWifi(ssid, bssid, watchRules, database)
        if (classification.isAlert) return classification.deviceType

        val security = when {
            capabilities.contains("SAE", ignoreCase = true) ||
                capabilities.contains("WPA3", ignoreCase = true) -> "WPA3"
            capabilities.contains("WPA2", ignoreCase = true) ||
                capabilities.contains("RSN", ignoreCase = true) -> "WPA2"
            capabilities.contains("WPA", ignoreCase = true) -> "WPA"
            capabilities.contains("WEP", ignoreCase = true) -> "WEP"
            else -> "Open"
        }
        val band = when {
            frequency >= 5925 -> "6 GHz"
            frequency >= 4900 -> "5 GHz"
            frequency in 2400..2500 -> "2.4 GHz"
            else -> "$frequency MHz"
        }
        return "$security • $band"
    }

    fun bleManufacturerName(companyId: Int, database: SignalDatabase? = null): String {
        return database?.lookupBleCompany(companyId)
            ?: BUILTIN_BLE_COMPANIES[companyId]
            ?: "ID 0x%04X".format(companyId)
    }
}
