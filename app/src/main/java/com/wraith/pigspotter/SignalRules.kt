package com.wraith.pigspotter

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class RuleMatchType {
    CLASSIFICATION, // Device classification (e.g. "ALPR / Flock Camera", "Body Camera", "Apple Device")
    UNIQUE_ID,      // Exact MAC / BSSID, OUI prefix, or exact SSID / BLE name
    GENERAL_ID      // General substring across SSID, BLE name, vendor, category, or service
}

enum class RuleAction {
    HIDE,
    ALERT_SOUND
}

enum class AlertRepeatMode {
    ONCE,
    EVERY_SWEEP
}

data class SignalRule(
    val id: String = UUID.randomUUID().toString(),
    val matchType: RuleMatchType,
    val pattern: String,
    val action: RuleAction,
    val soundId: String = "uniden_alert_1",
    val soundLabel: String = "Alert 1",
    val repeatMode: AlertRepeatMode = AlertRepeatMode.ONCE,
    val enabled: Boolean = true
)

data class SoundOption(
    val id: String,
    val label: String,
    val rawResId: Int
)

object SoundCatalog {
    val builtinSounds: List<SoundOption> = listOf(
        SoundOption("uniden_alert_1", "Alert 1", R.raw.uniden_alert_1),
        SoundOption("uniden_alert_2", "Alert 2", R.raw.uniden_alert_2),
        SoundOption("uniden_alert_3", "Alert 3", R.raw.uniden_alert_3),
        SoundOption("uniden_alert_4", "Alert 4", R.raw.uniden_alert_4),
        SoundOption("uniden_alert_5", "Alert 5", R.raw.uniden_alert_5),
        SoundOption("uniden_alert_6", "Alert 6", R.raw.uniden_alert_6),
        SoundOption("uniden_alert_7", "Alert 7", R.raw.uniden_alert_7),
        SoundOption("uniden_alert_8", "Alert 8", R.raw.uniden_alert_8),
        SoundOption("uniden_alert_9", "Alert 9", R.raw.uniden_alert_9),
        SoundOption("uniden_alert_10", "Alert 10", R.raw.uniden_alert_10),
        SoundOption("uniden_alert_11", "Alert 11", R.raw.uniden_alert_11),
        SoundOption("uniden_alert_12", "Alert 12", R.raw.uniden_alert_12),
        SoundOption("uniden_bogey_1", "Bogey 1", R.raw.uniden_bogey_1),
        SoundOption("uniden_bogey_2", "Bogey 2", R.raw.uniden_bogey_2),
        SoundOption("uniden_bogey_3", "Bogey 3", R.raw.uniden_bogey_3),
        SoundOption("uniden_bogey_4", "Bogey 4", R.raw.uniden_bogey_4),
        SoundOption("uniden_bogey_5", "Bogey 5", R.raw.uniden_bogey_5),
        SoundOption("uniden_voice_laser", "Voice: Laser", R.raw.uniden_voice_laser),
        SoundOption("uniden_voice_ka_band", "Voice: Ka Band", R.raw.uniden_voice_ka_band),
        SoundOption("uniden_voice_k_band", "Voice: K Band", R.raw.uniden_voice_k_band),
        SoundOption("uniden_voice_x_band", "Voice: X Band", R.raw.uniden_voice_x_band)
    )

    val knownClassifications: List<String> = listOf(
        "ALPR / Flock Camera",
        "ALPR / Surveillance BLE",
        "Body Camera",
        "Drone / Remote ID",
        "Mobile Router",
        "Apple Device",
        "Apple FindMy / AirTag",
        "Apple AirPods",
        "Apple iBeacon",
        "Security Camera",
        "Wi-Fi AP",
        "BLE Device"
    )

    fun findBuiltin(soundId: String): SoundOption? = builtinSounds.find { it.id == soundId }
}

data class AlertTrigger(
    val deviceKey: String,
    val soundId: String,
    val repeatMode: AlertRepeatMode
)

data class FilteredWifiResult(
    val visible: List<WifiNetwork>,
    val hiddenCount: Int,
    val triggeredAlerts: List<AlertTrigger>
)

data class FilteredBleResult(
    val visible: List<BleDevice>,
    val hiddenCount: Int,
    val triggeredAlerts: List<AlertTrigger>
)

object RuleEngine {
    private fun normalizeMac(value: String): String =
        value.replace(":", "").replace("-", "").uppercase().trim()

    fun matchesWifi(rule: SignalRule, network: WifiNetwork): Boolean {
        if (!rule.enabled || rule.pattern.isBlank()) return false
        val p = rule.pattern.trim()
        return when (rule.matchType) {
            RuleMatchType.CLASSIFICATION ->
                network.deviceType.equals(p, ignoreCase = true) ||
                    network.deviceType.contains(p, ignoreCase = true)

            RuleMatchType.UNIQUE_ID -> {
                val pNorm = normalizeMac(p)
                val bssidNorm = normalizeMac(network.bssid)
                (pNorm.length >= 6 && bssidNorm.startsWith(pNorm)) ||
                    network.bssid.equals(p, ignoreCase = true) ||
                    (network.ssid != "<hidden>" && network.ssid.equals(p, ignoreCase = true))
            }

            RuleMatchType.GENERAL_ID ->
                network.ssid.contains(p, ignoreCase = true) ||
                    network.category.contains(p, ignoreCase = true) ||
                    (network.vendor?.contains(p, ignoreCase = true) == true)
        }
    }

    fun matchesBle(rule: SignalRule, device: BleDevice): Boolean {
        if (!rule.enabled || rule.pattern.isBlank()) return false
        val p = rule.pattern.trim()
        return when (rule.matchType) {
            RuleMatchType.CLASSIFICATION ->
                device.deviceType.equals(p, ignoreCase = true) ||
                    device.deviceType.contains(p, ignoreCase = true)

            RuleMatchType.UNIQUE_ID -> {
                val pNorm = normalizeMac(p)
                val idNorm = normalizeMac(device.id)
                (pNorm.length >= 6 && idNorm.startsWith(pNorm)) ||
                    device.id.equals(p, ignoreCase = true) ||
                    (device.name != "<unnamed>" && device.name.equals(p, ignoreCase = true))
            }

            RuleMatchType.GENERAL_ID ->
                device.name.contains(p, ignoreCase = true) ||
                    (device.manufacturer?.contains(p, ignoreCase = true) == true) ||
                    (device.serviceHint?.contains(p, ignoreCase = true) == true)
        }
    }

    fun applyWifiRules(networks: List<WifiNetwork>, rules: List<SignalRule>): FilteredWifiResult {
        val visible = ArrayList<WifiNetwork>(networks.size)
        val alerts = mutableListOf<AlertTrigger>()
        var hidden = 0

        for (network in networks) {
            val matched = rules.filter { matchesWifi(it, network) }
            if (matched.any { it.action == RuleAction.HIDE }) {
                hidden++
                continue
            }
            val soundRule = matched.firstOrNull { it.action == RuleAction.ALERT_SOUND }
            if (soundRule != null) {
                visible.add(network.copy(isAlert = true))
                alerts.add(
                    AlertTrigger(
                        deviceKey = "wifi:${network.bssid}",
                        soundId = soundRule.soundId,
                        repeatMode = soundRule.repeatMode
                    )
                )
            } else {
                visible.add(network)
            }
        }
        return FilteredWifiResult(visible, hidden, alerts)
    }

    fun applyBleRules(devices: List<BleDevice>, rules: List<SignalRule>): FilteredBleResult {
        val visible = ArrayList<BleDevice>(devices.size)
        val alerts = mutableListOf<AlertTrigger>()
        var hidden = 0

        for (device in devices) {
            val matched = rules.filter { matchesBle(it, device) }
            if (matched.any { it.action == RuleAction.HIDE }) {
                hidden++
                continue
            }
            val soundRule = matched.firstOrNull { it.action == RuleAction.ALERT_SOUND }
            if (soundRule != null) {
                visible.add(device.copy(isAlert = true))
                alerts.add(
                    AlertTrigger(
                        deviceKey = "ble:${device.id}",
                        soundId = soundRule.soundId,
                        repeatMode = soundRule.repeatMode
                    )
                )
            } else {
                visible.add(device)
            }
        }
        return FilteredBleResult(visible, hidden, alerts)
    }
}

class RuleRepository(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("pigspotter_rules", Context.MODE_PRIVATE)

    fun loadRules(): List<SignalRule> {
        val raw = prefs.getString("rules_json", null)
        if (raw.isNullOrBlank()) {
            val defaults = defaultRules()
            saveRules(defaults)
            prefs.edit()
                .putBoolean(KEY_AXON_OUI_SEEDED, true)
                .putBoolean(KEY_ROUTER_OUI_SEEDED, true)
                .putBoolean(KEY_PUBLIC_SAFETY_OUI_SEEDED, true)
                .apply()
            return defaults
        }
        val loaded = try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                val obj = array.optJSONObject(i) ?: return@mapNotNull null
                val rawType = obj.optString("matchType", "CLASSIFICATION")
                val matchType = when (rawType) {
                    "NAME_OR_SSID" -> RuleMatchType.GENERAL_ID
                    else -> runCatching { RuleMatchType.valueOf(rawType) }
                        .getOrDefault(RuleMatchType.CLASSIFICATION)
                }
                val repeatMode = runCatching {
                    AlertRepeatMode.valueOf(obj.optString("repeatMode", "ONCE"))
                }.getOrDefault(AlertRepeatMode.ONCE)
                SignalRule(
                    id = obj.optString("id", UUID.randomUUID().toString()),
                    matchType = matchType,
                    pattern = obj.optString("pattern", ""),
                    action = RuleAction.valueOf(obj.optString("action", "ALERT_SOUND")),
                    soundId = obj.optString("soundId", "uniden_alert_1"),
                    soundLabel = obj.optString("soundLabel", "Alert 1"),
                    repeatMode = repeatMode,
                    enabled = obj.optBoolean("enabled", true)
                )
            }
        } catch (_: Exception) {
            defaultRules()
        }

        var current = loaded
        current = seedMissingUniqueIdRules(current, axonOuiDefaultRules(), KEY_AXON_OUI_SEEDED)
        current = seedMissingUniqueIdRules(current, routerOuiDefaultRules(), KEY_ROUTER_OUI_SEEDED)
        current = seedMissingUniqueIdRules(current, publicSafetyAndFleetOuiDefaultRules(), KEY_PUBLIC_SAFETY_OUI_SEEDED)
        return current
    }

    private fun seedMissingUniqueIdRules(
        currentRules: List<SignalRule>,
        rulesToSeed: List<SignalRule>,
        seededFlagKey: String
    ): List<SignalRule> {
        if (prefs.getBoolean(seededFlagKey, false)) return currentRules
        val existingPrefixes = currentRules
            .filter { it.matchType == RuleMatchType.UNIQUE_ID }
            .map { normalizeOui(it.pattern) }
            .toSet()
        val missing = rulesToSeed.filter { normalizeOui(it.pattern) !in existingPrefixes }
        val merged = if (missing.isNotEmpty()) {
            val updated = currentRules + missing
            saveRules(updated)
            updated
        } else {
            currentRules
        }
        prefs.edit().putBoolean(seededFlagKey, true).apply()
        return merged
    }

    fun saveRules(rules: List<SignalRule>) {
        val array = JSONArray()
        rules.forEach { rule ->
            array.put(
                JSONObject().apply {
                    put("id", rule.id)
                    put("matchType", rule.matchType.name)
                    put("pattern", rule.pattern)
                    put("action", rule.action.name)
                    put("soundId", rule.soundId)
                    put("soundLabel", rule.soundLabel)
                    put("repeatMode", rule.repeatMode.name)
                    put("enabled", rule.enabled)
                }
            )
        }
        prefs.edit().putString("rules_json", array.toString()).apply()
    }

    private fun normalizeOui(value: String): String =
        value.replace(":", "").replace("-", "").uppercase().trim()

    private fun axonOuiDefaultRules(): List<SignalRule> = listOf(
        "00:C0:D4",
        "00:58:28",
        "84:70:03"
    ).map { prefix ->
        SignalRule(
            matchType = RuleMatchType.UNIQUE_ID,
            pattern = prefix,
            action = RuleAction.ALERT_SOUND,
            soundId = "uniden_voice_ka_band",
            soundLabel = "Voice: Ka Band",
            repeatMode = AlertRepeatMode.ONCE
        )
    }

    private fun routerOuiDefaultRules(): List<SignalRule> = listOf(
        // Cradlepoint
        "00:30:44", "00:E0:1C",
        // Sierra Wireless / AirLink
        "00:A0:D5", "28:A3:31", "50:13:9D", "64:CE:6E", "84:DB:2F", "CC:93:4A", "00:14:3E",
        // Digi / Accelerated Concepts
        "00:40:9D", "00:04:F3", "00:27:04",
        // Advantech (Czech, TW, China)
        "C4:B1:6B", "00:D0:C9", "74:FE:48", "00:0B:AB", "28:87:AF", "C4:00:AD", "CC:82:7F",
        // Cisco Systems, Inc.
        "00:01:96", "00:01:97", "00:01:C7", "00:03:32", "00:03:6B", "00:04:28", "00:04:4D", "00:10:79",
        // Cisco Meraki
        "88:15:44", "AC:17:C8", "E0:55:3D", "E4:55:A8", "F8:9E:28", "34:56:FE",
        "68:3A:1E", "98:18:88", "00:84:1E", "2C:3F:0B", "6C:DE:A9", "CC:03:D9"
    ).map { prefix ->
        SignalRule(
            matchType = RuleMatchType.UNIQUE_ID,
            pattern = prefix,
            action = RuleAction.ALERT_SOUND,
            soundId = "uniden_alert_3",
            soundLabel = "Alert 3",
            repeatMode = AlertRepeatMode.ONCE
        )
    }

    private fun publicSafetyAndFleetOuiDefaultRules(): List<SignalRule> {
        val bodyCamPrefixes = listOf(
            "00:25:DF", // Axon Enterprise, Inc.
            "00:1D:96"  // WatchGuard Video (Motorola Solutions)
        ).map { prefix ->
            SignalRule(
                matchType = RuleMatchType.UNIQUE_ID,
                pattern = prefix,
                action = RuleAction.ALERT_SOUND,
                soundId = "uniden_voice_ka_band",
                soundLabel = "Voice: Ka Band",
                repeatMode = AlertRepeatMode.ONCE
            )
        }

        val motorolaAndFederalPrefixes = listOf(
            // Motorola Solutions Inc. (US)
            "00:04:7D", "00:18:85", "00:1F:92", "4C:CC:34",
            // MOTOROLA SOLUTIONS MALAYSIA SDN. BHD.
            "10:74:6F", "9C:86:2B", "B8:E2:8C",
            // Federal Signal SSG (28-bit MA-M: 08:3C:03:00:00:00 - 08:3C:03:0F:FF:FF)
            "08:3C:03:0"
        ).map { prefix ->
            SignalRule(
                matchType = RuleMatchType.UNIQUE_ID,
                pattern = prefix,
                action = RuleAction.ALERT_SOUND,
                soundId = "uniden_alert_4",
                soundLabel = "Alert 4",
                repeatMode = AlertRepeatMode.ONCE
            )
        }

        val peplinkPrefixes = listOf(
            "00:11:6E", "10:56:CA", "6C:A3:D3", "D4:13:F8"
        ).map { prefix ->
            SignalRule(
                matchType = RuleMatchType.UNIQUE_ID,
                pattern = prefix,
                action = RuleAction.ALERT_SOUND,
                soundId = "uniden_alert_3",
                soundLabel = "Alert 3",
                repeatMode = AlertRepeatMode.ONCE
            )
        }

        return bodyCamPrefixes + motorolaAndFederalPrefixes + peplinkPrefixes
    }

    private fun defaultRules(): List<SignalRule> = listOf(
        SignalRule(
            matchType = RuleMatchType.CLASSIFICATION,
            pattern = "ALPR / Flock Camera",
            action = RuleAction.ALERT_SOUND,
            soundId = "uniden_voice_laser",
            soundLabel = "Voice: Laser",
            repeatMode = AlertRepeatMode.ONCE
        ),
        SignalRule(
            matchType = RuleMatchType.CLASSIFICATION,
            pattern = "ALPR / Surveillance BLE",
            action = RuleAction.ALERT_SOUND,
            soundId = "uniden_alert_2",
            soundLabel = "Alert 2",
            repeatMode = AlertRepeatMode.ONCE
        ),
        SignalRule(
            matchType = RuleMatchType.CLASSIFICATION,
            pattern = "Body Camera",
            action = RuleAction.ALERT_SOUND,
            soundId = "uniden_voice_ka_band",
            soundLabel = "Voice: Ka Band",
            repeatMode = AlertRepeatMode.ONCE
        ),
        SignalRule(
            matchType = RuleMatchType.CLASSIFICATION,
            pattern = "Drone / Remote ID",
            action = RuleAction.ALERT_SOUND,
            soundId = "uniden_bogey_1",
            soundLabel = "Bogey 1",
            repeatMode = AlertRepeatMode.ONCE
        )
    ) + axonOuiDefaultRules() + routerOuiDefaultRules() + publicSafetyAndFleetOuiDefaultRules()

    companion object {
        private const val KEY_AXON_OUI_SEEDED = "axon_oui_defaults_seeded_v1"
        private const val KEY_ROUTER_OUI_SEEDED = "router_oui_defaults_seeded_v1"
        private const val KEY_PUBLIC_SAFETY_OUI_SEEDED = "public_safety_oui_defaults_seeded_v1"
    }
}
