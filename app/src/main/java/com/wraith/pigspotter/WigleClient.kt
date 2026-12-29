package com.wraith.pigspotter

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

data class WigleCredentials(
    val apiName: String = "",
    val apiToken: String = "",
    val encodedToken: String = ""
) {
    val isConfigured: Boolean
        get() = encodedToken.isNotBlank() || (apiName.isNotBlank() && apiToken.isNotBlank())

    fun buildAuthHeader(): String? {
        val rawEncoded = encodedToken.trim()
        if (rawEncoded.isNotEmpty()) {
            val cleaned = rawEncoded
                .removePrefixIgnoreCase("Authorization:")
                .trim()
                .removePrefixIgnoreCase("Basic")
                .trim()
            return if (cleaned.contains(":")) {
                "Basic " + java.util.Base64.getEncoder().encodeToString(cleaned.toByteArray(Charsets.UTF_8))
            } else {
                "Basic $cleaned"
            }
        }
        if (apiName.isNotBlank() && apiToken.isNotBlank()) {
            val raw = "${apiName.trim()}:${apiToken.trim()}"
            return "Basic " + java.util.Base64.getEncoder().encodeToString(raw.toByteArray(Charsets.UTF_8))
        }
        return null
    }
}

private fun String.removePrefixIgnoreCase(prefix: String): String {
    return if (startsWith(prefix, ignoreCase = true)) substring(prefix.length) else this
}

data class WigleHit(
    val id: String,          // BSSID or BLE MAC
    val name: String,        // SSID or BLE name
    val isBle: Boolean,
    val encryption: String,
    val channel: Int,
    val lat: Double,
    val lon: Double,
    val lastTime: String,
    val deviceType: String,
    val vendor: String?,
    val isAlert: Boolean
)

data class WiglePulledArea(
    val lat: Double,
    val lon: Double,
    val syncedAtMs: Long
)

data class WigleCacheData(
    val hits: List<WigleHit>,
    val pulledAreas: List<WiglePulledArea>,
    val lastLat: Double?,
    val lastLon: Double?,
    val lastSyncMs: Long
)

data class WigleSyncStatus(
    val isLoading: Boolean = false,
    val wifiCount: Int = 0,
    val bleCount: Int = 0,
    val cachedAreasCount: Int = 0,
    val lastLat: Double? = null,
    val lastLon: Double? = null,
    val lastSyncMs: Long = 0L,
    val verifiedUser: String? = null,
    val infoMessage: String? = null,
    val error: String? = null
)

object WigleResponseParser {
    fun parseNetworkSearch(
        json: String,
        watchRules: List<String>,
        database: SignalDatabase? = null
    ): List<WigleHit> {
        val root = JSONObject(json)
        if (!root.optBoolean("success", false)) {
            val msg = root.optString("message", "WiGLE query failed")
            throw IllegalStateException(msg)
        }
        val results = root.optJSONArray("results") ?: return emptyList()
        val list = ArrayList<WigleHit>(results.length())
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val bssid = obj.optString("netid", "").uppercase().trim()
            if (bssid.isEmpty()) continue
            val ssid = obj.optString("ssid", "").ifBlank { "<hidden>" }
            val encryption = obj.optString("encryption", "unknown")
            val channel = obj.optInt("channel", 0)
            val lat = obj.optDouble("trilat", 0.0)
            val lon = obj.optDouble("trilong", 0.0)
            val lastTime = obj.optString("lasttime", "")
            val classification = SignalClassifier.classifyWifi(ssid, bssid, watchRules, database)
            list.add(
                WigleHit(
                    id = bssid,
                    name = ssid,
                    isBle = false,
                    encryption = encryption,
                    channel = channel,
                    lat = lat,
                    lon = lon,
                    lastTime = lastTime,
                    deviceType = classification.deviceType,
                    vendor = classification.vendor,
                    isAlert = classification.isAlert
                )
            )
        }
        return list
    }

    fun parseBluetoothSearch(
        json: String,
        database: SignalDatabase? = null
    ): List<WigleHit> {
        val root = JSONObject(json)
        if (!root.optBoolean("success", false)) {
            val msg = root.optString("message", "WiGLE BLE query failed")
            throw IllegalStateException(msg)
        }
        val results = root.optJSONArray("results") ?: return emptyList()
        val list = ArrayList<WigleHit>(results.length())
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val mac = obj.optString("netid", "").uppercase().trim()
            if (mac.isEmpty()) continue
            val name = obj.optString("name", "").ifBlank { "<unnamed>" }
            val type = obj.optString("type", "BLE")
            val lat = obj.optDouble("trilat", 0.0)
            val lon = obj.optDouble("trilong", 0.0)
            val lastTime = obj.optString("lasttime", "")
            val classification = SignalClassifier.classifyBle(
                name = name,
                address = mac,
                companyId = null,
                manufacturerBytes = null,
                serviceUuids = emptyList(),
                database = database
            )
            list.add(
                WigleHit(
                    id = mac,
                    name = name,
                    isBle = true,
                    encryption = type,
                    channel = 0,
                    lat = lat,
                    lon = lon,
                    lastTime = lastTime,
                    deviceType = classification.deviceType,
                    vendor = classification.vendor,
                    isAlert = classification.isAlert
                )
            )
        }
        return list
    }

    fun serializeCache(
        hits: List<WigleHit>,
        lastLat: Double?,
        lastLon: Double?,
        lastSyncMs: Long,
        pulledAreas: List<WiglePulledArea> = emptyList()
    ): String {
        val hitsArray = JSONArray()
        hits.forEach { hit ->
            hitsArray.put(
                JSONObject().apply {
                    put("id", hit.id)
                    put("name", hit.name)
                    put("isBle", hit.isBle)
                    put("encryption", hit.encryption)
                    put("channel", hit.channel)
                    put("lat", hit.lat)
                    put("lon", hit.lon)
                    put("lastTime", hit.lastTime)
                    put("deviceType", hit.deviceType)
                    if (hit.vendor != null) put("vendor", hit.vendor)
                    put("isAlert", hit.isAlert)
                }
            )
        }
        val areasArray = JSONArray()
        pulledAreas.forEach { area ->
            areasArray.put(
                JSONObject().apply {
                    put("lat", area.lat)
                    put("lon", area.lon)
                    put("syncedAtMs", area.syncedAtMs)
                }
            )
        }
        return JSONObject().apply {
            if (lastLat != null) put("lastLat", lastLat)
            if (lastLon != null) put("lastLon", lastLon)
            put("lastSyncMs", lastSyncMs)
            put("areas", areasArray)
            put("hits", hitsArray)
        }.toString()
    }

    fun deserializeCache(json: String): WigleCacheData {
        val root = JSONObject(json)
        val lastLat = if (root.has("lastLat")) root.optDouble("lastLat") else null
        val lastLon = if (root.has("lastLon")) root.optDouble("lastLon") else null
        val lastSyncMs = root.optLong("lastSyncMs", 0L)

        val areas = mutableListOf<WiglePulledArea>()
        val areasArray = root.optJSONArray("areas")
        if (areasArray != null) {
            for (i in 0 until areasArray.length()) {
                val obj = areasArray.optJSONObject(i) ?: continue
                areas.add(
                    WiglePulledArea(
                        lat = obj.optDouble("lat", 0.0),
                        lon = obj.optDouble("lon", 0.0),
                        syncedAtMs = obj.optLong("syncedAtMs", lastSyncMs)
                    )
                )
            }
        } else if (lastLat != null && lastLon != null && lastSyncMs > 0L) {
            areas.add(WiglePulledArea(lastLat, lastLon, lastSyncMs))
        }

        val hitsArray = root.optJSONArray("hits")
        val hits = if (hitsArray == null) {
            emptyList()
        } else {
            ArrayList<WigleHit>(hitsArray.length()).apply {
                for (i in 0 until hitsArray.length()) {
                    val obj = hitsArray.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").uppercase().trim()
                    if (id.isEmpty()) continue
                    add(
                        WigleHit(
                            id = id,
                            name = obj.optString("name", "<hidden>"),
                            isBle = obj.optBoolean("isBle", false),
                            encryption = obj.optString("encryption", "unknown"),
                            channel = obj.optInt("channel", 0),
                            lat = obj.optDouble("lat", 0.0),
                            lon = obj.optDouble("lon", 0.0),
                            lastTime = obj.optString("lastTime", ""),
                            deviceType = obj.optString("deviceType", "Wi-Fi AP"),
                            vendor = obj.optString("vendor", "").takeIf { it.isNotEmpty() },
                            isAlert = obj.optBoolean("isAlert", false)
                        )
                    )
                }
            }
        }
        return WigleCacheData(
            hits = hits,
            pulledAreas = areas,
            lastLat = lastLat,
            lastLon = lastLon,
            lastSyncMs = lastSyncMs
        )
    }
}

class WigleClient(
    context: Context,
    private val database: SignalDatabase
) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences("pigspotter_wigle", Context.MODE_PRIVATE)
    private val cacheDir = File(appContext.cacheDir, "wigle").apply { mkdirs() }
    private val cacheFile = File(cacheDir, "wigle_cache.json")
    private val legacyCacheFile = File(File(appContext.filesDir, "intel_repos"), "wigle_cache.json")
    private val locationManager = appContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager

    var credentials by mutableStateOf(loadCredentials())
        private set

    var wigleHits by mutableStateOf<List<WigleHit>>(emptyList())
        private set

    var syncStatus by mutableStateOf(
        WigleSyncStatus(verifiedUser = prefs.getString("verified_user", null))
    )
        private set

    var liveCoordinates by mutableStateOf<Pair<Double, Double>?>(null)
        private set

    private var hitsById: Map<String, WigleHit> = emptyMap()
    private var pulledAreas: List<WiglePulledArea> = emptyList()
    private var locationListener: LocationListener? = null

    companion object {
        private const val AREA_CACHE_RADIUS_METERS = 600.0
        private const val AREA_CACHE_TTL_MS = 7L * 24L * 60L * 60L * 1000L // 7 days
        private const val MAX_CACHED_HITS = 2500
        private const val MAX_CACHED_AREAS = 50
    }

    init {
        migrateLegacyCacheIfNeeded()
        loadFromCache()
    }

    fun saveCredentials(apiName: String, apiToken: String, encodedToken: String = "") {
        val clean = WigleCredentials(
            apiName = apiName.trim(),
            apiToken = apiToken.trim(),
            encodedToken = encodedToken.trim()
        )
        credentials = clean
        prefs.edit()
            .putString("api_name", clean.apiName)
            .putString("api_token", clean.apiToken)
            .putString("encoded_token", clean.encodedToken)
            .apply()
    }

    private fun loadCredentials(): WigleCredentials {
        return WigleCredentials(
            apiName = prefs.getString("api_name", "") ?: "",
            apiToken = prefs.getString("api_token", "") ?: "",
            encodedToken = prefs.getString("encoded_token", "") ?: ""
        )
    }

    private fun migrateLegacyCacheIfNeeded() {
        if (!cacheFile.exists() && legacyCacheFile.exists()) {
            runCatching {
                legacyCacheFile.copyTo(cacheFile, overwrite = true)
                legacyCacheFile.delete()
            }
        }
    }

    private fun loadFromCache() {
        if (!cacheFile.exists()) return
        runCatching {
            val cached = WigleResponseParser.deserializeCache(cacheFile.readText())
            wigleHits = cached.hits
            hitsById = cached.hits.associateBy { it.id }
            pulledAreas = cached.pulledAreas
            syncStatus = syncStatus.copy(
                wifiCount = cached.hits.count { !it.isBle },
                bleCount = cached.hits.count { it.isBle },
                cachedAreasCount = cached.pulledAreas.size,
                lastLat = cached.lastLat,
                lastLon = cached.lastLon,
                lastSyncMs = cached.lastSyncMs,
                infoMessage = if (cached.hits.isNotEmpty()) {
                    "Loaded ${cached.hits.size} cached WiGLE entries from app cache (0 API calls)."
                } else {
                    null
                }
            )
        }
    }

    private fun writeCacheAtomically(
        hits: List<WigleHit>,
        areas: List<WiglePulledArea>,
        lastLat: Double?,
        lastLon: Double?,
        lastSyncMs: Long
    ) {
        val payload = WigleResponseParser.serializeCache(hits, lastLat, lastLon, lastSyncMs, areas)
        val tmpFile = File(cacheDir, "wigle_cache.json.tmp")
        tmpFile.writeText(payload)
        if (!tmpFile.renameTo(cacheFile)) {
            cacheFile.writeText(payload)
            tmpFile.delete()
        }
    }

    fun reclassifyCachedHits(watchRules: List<String>) {
        if (wigleHits.isEmpty()) return
        val updated = wigleHits.map { hit ->
            val cls = if (hit.isBle) {
                SignalClassifier.classifyBle(
                    name = hit.name,
                    address = hit.id,
                    companyId = null,
                    manufacturerBytes = null,
                    serviceUuids = emptyList(),
                    database = database
                )
            } else {
                SignalClassifier.classifyWifi(hit.name, hit.id, watchRules, database)
            }
            hit.copy(
                deviceType = cls.deviceType,
                vendor = cls.vendor ?: hit.vendor,
                isAlert = cls.isAlert
            )
        }.sortedByDescending { it.isAlert }

        wigleHits = updated
        hitsById = updated.associateBy { it.id }
    }

    fun clearCache() {
        if (cacheFile.exists()) cacheFile.delete()
        if (legacyCacheFile.exists()) legacyCacheFile.delete()
        wigleHits = emptyList()
        hitsById = emptyMap()
        pulledAreas = emptyList()
        syncStatus = WigleSyncStatus(
            verifiedUser = syncStatus.verifiedUser,
            infoMessage = "WiGLE app cache cleared."
        )
    }

    fun lookupById(id: String): WigleHit? = hitsById[id.uppercase()]

    @SuppressLint("MissingPermission")
    fun startLocationUpdates() {
        val hasFine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return

        val lm = locationManager ?: return
        if (liveCoordinates == null) {
            liveCoordinates = getCurrentCoordinates()
        }
        if (locationListener != null) return

        val listener = LocationListener { loc ->
            liveCoordinates = loc.latitude to loc.longitude
        }
        locationListener = listener

        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
        for (provider in providers) {
            if (runCatching { lm.isProviderEnabled(provider) }.getOrDefault(false)) {
                runCatching {
                    lm.requestLocationUpdates(
                        provider,
                        1500L,
                        1.0f,
                        listener,
                        Looper.getMainLooper()
                    )
                }
            }
        }
    }

    fun stopLocationUpdates() {
        val listener = locationListener ?: return
        runCatching { locationManager?.removeUpdates(listener) }
        locationListener = null
    }

    @SuppressLint("MissingPermission")
    fun getCurrentCoordinates(): Pair<Double, Double>? {
        val hasFine = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val lm = locationManager ?: return null
        val providers = listOf(
            LocationManager.GPS_PROVIDER,
            LocationManager.NETWORK_PROVIDER,
            LocationManager.PASSIVE_PROVIDER
        )
        var best: Location? = null
        for (provider in providers) {
            val loc = runCatching { lm.getLastKnownLocation(provider) }.getOrNull() ?: continue
            if (best == null || loc.time > best.time) {
                best = loc
            }
        }
        val coords = best?.let { it.latitude to it.longitude }
        if (coords != null && liveCoordinates == null) {
            liveCoordinates = coords
        }
        return liveCoordinates ?: coords
    }

    suspend fun testAuth() {
        if (syncStatus.isLoading) return
        val authHeader = credentials.buildAuthHeader()
        if (authHeader == null) {
            syncStatus = syncStatus.copy(
                verifiedUser = null,
                error = "Paste Encoded token or API Name + Token first."
            )
            return
        }
        syncStatus = syncStatus.copy(isLoading = true, error = null, infoMessage = null)
        var verified: String? = null
        var err: String? = null
        withContext(Dispatchers.IO) {
            try {
                val json = fetchWigleJson("https://api.wigle.net/api/v2/profile/user", authHeader)
                val obj = JSONObject(json)
                if (obj.optBoolean("success", false)) {
                    verified = obj.optString("userid", "verified").ifBlank { "verified" }
                } else {
                    err = obj.optString("message", "WiGLE auth failed")
                }
            } catch (e: Exception) {
                err = e.message ?: "WiGLE auth failed"
            }
        }
        if (verified != null) {
            prefs.edit().putString("verified_user", verified).apply()
        }
        syncStatus = syncStatus.copy(
            isLoading = false,
            verifiedUser = verified ?: syncStatus.verifiedUser,
            error = err
        )
    }

    suspend fun pullNearby(watchRules: List<String>, force: Boolean = false) {
        if (syncStatus.isLoading) return
        val authHeader = credentials.buildAuthHeader()
        if (authHeader == null) {
            syncStatus = syncStatus.copy(
                error = "Add WiGLE Encoded Token or API Name & Token in Rules & API tab."
            )
            return
        }

        val coords = getCurrentCoordinates()
        if (coords == null) {
            syncStatus = syncStatus.copy(
                error = "No GPS fix yet. Enable Location & wait for GPS."
            )
            return
        }

        val (lat, lon) = coords
        val nowMs = System.currentTimeMillis()
        if (!force && wigleHits.isNotEmpty()) {
            val matchingArea = pulledAreas.firstOrNull { area ->
                (nowMs - area.syncedAtMs < AREA_CACHE_TTL_MS) &&
                    RadarMath.geographicDistanceMeters(area.lat, area.lon, lat, lon) < AREA_CACHE_RADIUS_METERS
            }
            if (matchingArea != null) {
                syncStatus = syncStatus.copy(
                    error = null,
                    infoMessage = "Area already in app cache (${wigleHits.size} entries, 0 API calls). Use Force Pull to refresh."
                )
                return
            }
        }

        val delta = 0.008 // ~0.9 km radius around current position
        val lat1 = String.format(Locale.US, "%.5f", lat - delta)
        val lat2 = String.format(Locale.US, "%.5f", lat + delta)
        val lon1 = String.format(Locale.US, "%.5f", lon - delta)
        val lon2 = String.format(Locale.US, "%.5f", lon + delta)

        syncStatus = syncStatus.copy(
            isLoading = true,
            error = null,
            infoMessage = null
        )

        var wifiResults = emptyList<WigleHit>()
        var bleResults = emptyList<WigleHit>()
        var errorMsg: String? = null

        withContext(Dispatchers.IO) {
            try {
                val wifiUrl = "https://api.wigle.net/api/v2/network/search" +
                    "?latrange1=$lat1&latrange2=$lat2&longrange1=$lon1&longrange2=$lon2&resultsPerPage=50"
                val wifiJson = fetchWigleJson(wifiUrl, authHeader)
                wifiResults = WigleResponseParser.parseNetworkSearch(wifiJson, watchRules, database)
            } catch (e: Exception) {
                errorMsg = e.message ?: "WiGLE Wi-Fi query failed"
            }

            if (errorMsg == null) {
                try {
                    val bleUrl = "https://api.wigle.net/api/v2/bluetooth/search" +
                        "?latrange1=$lat1&latrange2=$lat2&longrange1=$lon1&longrange2=$lon2&resultsPerPage=50"
                    val bleJson = fetchWigleJson(bleUrl, authHeader)
                    bleResults = WigleResponseParser.parseBluetoothSearch(bleJson, database)
                } catch (_: Exception) {
                    // Keep Wi-Fi results even if Bluetooth search is empty or rate-limited
                }
            }
        }

        if (errorMsg == null) {
            val mergedMap = LinkedHashMap<String, WigleHit>()
            (wifiResults + bleResults).forEach { hit ->
                mergedMap["${hit.id}:${hit.isBle}"] = hit
            }
            wigleHits.forEach { oldHit ->
                mergedMap.putIfAbsent("${oldHit.id}:${oldHit.isBle}", oldHit)
            }
            val merged = mergedMap.values
                .sortedByDescending { it.isAlert }
                .take(MAX_CACHED_HITS)

            val now = System.currentTimeMillis()
            val updatedAreas = (listOf(WiglePulledArea(lat, lon, now)) +
                pulledAreas.filter {
                    RadarMath.geographicDistanceMeters(it.lat, it.lon, lat, lon) >= AREA_CACHE_RADIUS_METERS
                }).take(MAX_CACHED_AREAS)

            wigleHits = merged
            hitsById = merged.associateBy { it.id }
            pulledAreas = updatedAreas

            var cacheWriteError: String? = null
            withContext(Dispatchers.IO) {
                runCatching {
                    writeCacheAtomically(merged, updatedAreas, lat, lon, now)
                }.onFailure {
                    cacheWriteError = it.message
                }
            }

            syncStatus = syncStatus.copy(
                isLoading = false,
                wifiCount = merged.count { !it.isBle },
                bleCount = merged.count { it.isBle },
                cachedAreasCount = updatedAreas.size,
                lastLat = lat,
                lastLon = lon,
                lastSyncMs = now,
                infoMessage = if (cacheWriteError == null) {
                    "Cached ${merged.size} WiGLE entries (${updatedAreas.size} area${if (updatedAreas.size == 1) "" else "s"}) in app cache."
                } else {
                    "Pulled ${merged.size} entries (cache save failed: $cacheWriteError)."
                },
                error = null
            )
        } else {
            syncStatus = syncStatus.copy(
                isLoading = false,
                error = errorMsg
            )
        }
    }

    private fun fetchWigleJson(urlStr: String, authHeader: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 20_000
            requestMethod = "GET"
            setRequestProperty("Authorization", authHeader)
            setRequestProperty("Accept", "application/json")
            setRequestProperty("User-Agent", "PigSpotter-Android/2.3")
        }
        try {
            val code = conn.responseCode
            if (code == 401 || code == 403) {
                throw IllegalStateException("Invalid WiGLE API Name/Token (HTTP $code)")
            }
            if (code == 429) {
                throw IllegalStateException("WiGLE daily query limit reached (HTTP 429) — using app cache")
            }
            if (code !in 200..299) {
                throw IllegalStateException("WiGLE HTTP $code")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }
}
