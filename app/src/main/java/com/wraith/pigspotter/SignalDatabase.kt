package com.wraith.pigspotter

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

data class RepoSyncStatus(
    val isSyncing: Boolean = false,
    val ouiCount: Int = 0,
    val bleCompanyCount: Int = 0,
    val bleServiceCount: Int = 0,
    val lastSyncMs: Long = 0L,
    val error: String? = null
)

object PublicRepoParsers {
    /**
     * Parses Wireshark's `manuf` text database into:
     *  - oui24: 6-hex-char prefix (e.g. "001310") -> vendor name
     *  - extended: Pair(normalizedHexPrefix, bitMaskLength) -> vendor name for /28, /36 blocks
     */
    fun parseWiresharkManuf(content: String): Pair<Map<String, String>, Map<String, String>> {
        val oui24 = HashMap<String, String>(32768)
        val extended = HashMap<String, String>(8192)

        content.lineSequence().forEach { rawLine ->
            val line = rawLine.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach

            val parts = line.split('\t').filter { it.isNotBlank() }
            if (parts.size < 2) return@forEach

            val prefixToken = parts[0].trim()
            val vendor = (if (parts.size >= 3) parts[2] else parts[1])
                .substringBefore('#')
                .trim()
            if (vendor.isEmpty()) return@forEach

            val slashIdx = prefixToken.indexOf('/')
            if (slashIdx == -1) {
                val hex = prefixToken.replace(":", "").replace("-", "").uppercase()
                if (hex.length == 6) {
                    oui24[hex] = vendor
                }
            } else {
                val macPart = prefixToken.substring(0, slashIdx)
                    .replace(":", "")
                    .replace("-", "")
                    .uppercase()
                val bits = prefixToken.substring(slashIdx + 1).toIntOrNull() ?: return@forEach
                val nibbles = bits / 4
                if (nibbles in 7..12 && macPart.length >= nibbles) {
                    extended[macPart.substring(0, nibbles)] = vendor
                }
            }
        }
        return oui24 to extended
    }

    /**
     * Parses Nordic Semiconductor's `company_ids.json`:
     * `[ { "code": 76, "name": "Apple, Inc." }, ... ]`
     */
    fun parseNordicCompanyIds(json: String): Map<Int, String> {
        val result = HashMap<Int, String>(4096)
        val array = JSONArray(json)
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val code = obj.optInt("code", -1)
            val name = obj.optString("name", "").trim()
            if (code >= 0 && name.isNotEmpty()) {
                result[code] = name
            }
        }
        return result
    }

    /**
     * Parses Nordic Semiconductor's `service_uuids.json`:
     * `[ { "name": "Battery Service", "uuid": "180F", ... }, ... ]`
     */
    fun parseNordicServiceUuids(json: String): Map<String, String> {
        val result = HashMap<String, String>(512)
        val array = JSONArray(json)
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val uuid = obj.optString("uuid", "").uppercase().trim()
            val name = obj.optString("name", "").trim()
            if (uuid.isNotEmpty() && name.isNotEmpty()) {
                result[uuid] = name
            }
        }
        return result
    }
}

class SignalDatabase(context: Context) {
    private val cacheDir = File(context.applicationContext.filesDir, "intel_repos").apply { mkdirs() }
    private val manufFile = File(cacheDir, "manuf.txt")
    private val companyIdsFile = File(cacheDir, "company_ids.json")
    private val serviceUuidsFile = File(cacheDir, "service_uuids.json")

    private val oui24Map = ConcurrentHashMap<String, String>()
    private val ouiExtMap = ConcurrentHashMap<String, String>()
    private val bleCompanyMap = ConcurrentHashMap<Int, String>()
    private val bleServiceMap = ConcurrentHashMap<String, String>()

    var syncStatus by mutableStateOf(RepoSyncStatus())
        private set

    companion object {
        const val WIRESHARK_MANUF_URL =
            "https://www.wireshark.org/download/automated/data/manuf"
        const val NORDIC_COMPANY_IDS_URL =
            "https://raw.githubusercontent.com/nordicsemi/bluetooth-numbers-database/master/v1/company_ids.json"
        const val NORDIC_SERVICE_UUIDS_URL =
            "https://raw.githubusercontent.com/nordicsemi/bluetooth-numbers-database/master/v1/service_uuids.json"
        private const val CACHE_MAX_AGE_MS = 24L * 60L * 60L * 1000L
    }

    suspend fun initializeAndSyncIfNeeded() {
        withContext(Dispatchers.IO) {
            loadFromCache()
        }
        val cacheStale = !manufFile.exists() ||
            !companyIdsFile.exists() ||
            (System.currentTimeMillis() - manufFile.lastModified() > CACHE_MAX_AGE_MS)
        if (cacheStale) {
            syncFromPublicRepos()
        }
    }

    suspend fun syncFromPublicRepos() {
        if (syncStatus.isSyncing) return
        syncStatus = syncStatus.copy(isSyncing = true, error = null)

        val errors = mutableListOf<String>()
        withContext(Dispatchers.IO) {
            try {
                val manufText = downloadText(WIRESHARK_MANUF_URL)
                manufFile.writeText(manufText)
                applyManuf(manufText)
            } catch (e: Exception) {
                errors.add("OUI: ${e.message ?: "failed"}")
            }

            try {
                val companyJson = downloadText(NORDIC_COMPANY_IDS_URL)
                companyIdsFile.writeText(companyJson)
                applyCompanyIds(companyJson)
            } catch (e: Exception) {
                errors.add("BLE IDs: ${e.message ?: "failed"}")
            }

            try {
                val serviceJson = downloadText(NORDIC_SERVICE_UUIDS_URL)
                serviceUuidsFile.writeText(serviceJson)
                applyServiceUuids(serviceJson)
            } catch (e: Exception) {
                errors.add("UUIDs: ${e.message ?: "failed"}")
            }
        }

        syncStatus = RepoSyncStatus(
            isSyncing = false,
            ouiCount = oui24Map.size + ouiExtMap.size,
            bleCompanyCount = bleCompanyMap.size,
            bleServiceCount = bleServiceMap.size,
            lastSyncMs = System.currentTimeMillis(),
            error = errors.takeIf { it.isNotEmpty() }?.joinToString(" | ")
        )
    }

    private fun loadFromCache() {
        var latestModified = 0L
        if (manufFile.exists()) {
            runCatching { applyManuf(manufFile.readText()) }
            latestModified = maxOf(latestModified, manufFile.lastModified())
        }
        if (companyIdsFile.exists()) {
            runCatching { applyCompanyIds(companyIdsFile.readText()) }
            latestModified = maxOf(latestModified, companyIdsFile.lastModified())
        }
        if (serviceUuidsFile.exists()) {
            runCatching { applyServiceUuids(serviceUuidsFile.readText()) }
            latestModified = maxOf(latestModified, serviceUuidsFile.lastModified())
        }
        syncStatus = syncStatus.copy(
            ouiCount = oui24Map.size + ouiExtMap.size,
            bleCompanyCount = bleCompanyMap.size,
            bleServiceCount = bleServiceMap.size,
            lastSyncMs = latestModified
        )
    }

    private fun applyManuf(text: String) {
        val (oui24, ext) = PublicRepoParsers.parseWiresharkManuf(text)
        oui24Map.clear()
        oui24Map.putAll(oui24)
        ouiExtMap.clear()
        ouiExtMap.putAll(ext)
    }

    private fun applyCompanyIds(json: String) {
        val parsed = PublicRepoParsers.parseNordicCompanyIds(json)
        bleCompanyMap.clear()
        bleCompanyMap.putAll(parsed)
    }

    private fun applyServiceUuids(json: String) {
        val parsed = PublicRepoParsers.parseNordicServiceUuids(json)
        bleServiceMap.clear()
        bleServiceMap.putAll(parsed)
    }

    private fun downloadText(urlStr: String): String {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 12_000
            readTimeout = 20_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "PigSpotter-Android/2.2.1")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("HTTP $code")
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    fun lookupMacVendor(mac: String): String? {
        val hex = mac.replace(":", "").replace("-", "").uppercase()
        if (hex.length < 6) return null
        if (hex.length >= 9) {
            ouiExtMap[hex.substring(0, 9)]?.let { return it }
        }
        if (hex.length >= 7) {
            ouiExtMap[hex.substring(0, 7)]?.let { return it }
        }
        return oui24Map[hex.substring(0, 6)]
    }

    fun lookupBleCompany(companyId: Int): String? = bleCompanyMap[companyId]

    fun lookupBleService(uuid: String): String? {
        val normalized = uuid.uppercase().removePrefix("0000").substringBefore("-")
        return bleServiceMap[normalized] ?: bleServiceMap[uuid.uppercase()]
    }
}
