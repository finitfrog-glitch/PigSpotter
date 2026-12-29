package com.wraith.pigspotter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI

class SignalAndRadarTest {

    @Test
    fun rssiToRadiusFraction_mapsStrongerSignalsCloserToCenter() {
        val strong = RadarMath.rssiToRadiusFraction(-30)
        val medium = RadarMath.rssiToRadiusFraction(-65)
        val weak = RadarMath.rssiToRadiusFraction(-95)

        assertTrue("Expected strong < medium", strong < medium)
        assertTrue("Expected medium < weak", medium < weak)
    }

    @Test
    fun rssiToRadiusFraction_clampsOutOfRangeValues() {
        assertEquals(0.08f, RadarMath.rssiToRadiusFraction(-10), 0.0001f)
        assertEquals(0.94f, RadarMath.rssiToRadiusFraction(-120), 0.0001f)
    }

    @Test
    fun rssiToRadiusFraction_alignsWithConcentricRings() {
        // Rings are drawn at 1/3 (~0.33), 2/3 (~0.67), and 3/3 (1.0)
        val ring45 = RadarMath.rssiToRadiusFraction(-45)
        val ring70 = RadarMath.rssiToRadiusFraction(-70)
        val ring95 = RadarMath.rssiToRadiusFraction(-95)

        assertTrue("Expected -45 dBm near inner ring (0.31), got $ring45", ring45 in 0.28f..0.35f)
        assertTrue("Expected -70 dBm near middle ring (0.60), got $ring70", ring70 in 0.57f..0.64f)
        assertTrue("Expected -95 dBm near outer ring (0.88), got $ring95", ring95 in 0.85f..0.92f)
    }

    @Test
    fun stableAngleRadians_isDeterministicAndCaseInsensitive() {
        val angle1 = RadarMath.stableAngleRadians("00:13:10:85:fe:01")
        val angle2 = RadarMath.stableAngleRadians("00:13:10:85:FE:01")
        val other = RadarMath.stableAngleRadians("AA:BB:CC:11:22:33")

        assertEquals(angle1, angle2, 0.0)
        assertTrue("Angle must be in [0, 2*PI)", angle1 >= 0.0 && angle1 < 2.0 * PI)
        assertTrue("Different MACs should produce different angles", angle1 != other)
    }

    @Test
    fun sweepPingIntensity_peaksAtSweepAndDecaysBehindTrail() {
        val targetAngleRad = Math.toRadians(90.0)
        assertEquals(1.0f, RadarMath.sweepPingIntensity(targetAngleRad, 90f, 50f), 0.001f)
        assertEquals(0.5f, RadarMath.sweepPingIntensity(targetAngleRad, 115f, 50f), 0.001f)
        assertEquals(0.0f, RadarMath.sweepPingIntensity(targetAngleRad, 150f, 50f), 0.001f)
    }

    @Test
    fun signalClassifier_classifiesSecurityBandsAndWatchRules() {
        val watchRules = listOf("WING_AC_RID", "jetbridge")

        assertTrue(SignalClassifier.isWatched("WING_AC_RID_01", watchRules))
        assertFalse(SignalClassifier.isWatched("AndroidWifi", watchRules))

        assertEquals(
            "Drone / Remote ID",
            SignalClassifier.wifiCategory("WING_AC_RID_01", "AA:BB:CC:DD:EE:FF", "[WPA2-PSK]", 2437, watchRules)
        )
        assertEquals(
            "Priority Signal",
            SignalClassifier.wifiCategory("jetbridge_ops", "AA:BB:CC:DD:EE:FF", "[WPA2-PSK]", 2437, watchRules)
        )
        assertEquals(
            "Open • 2.4 GHz",
            SignalClassifier.wifiCategory("AndroidWifi", "00:13:10:85:FE:01", "[ESS]", 2447, watchRules)
        )
        assertEquals(
            "WPA3 • 5 GHz",
            SignalClassifier.wifiCategory("Home5G", "11:22:33:44:55:66", "[WPA3-SAE]", 5180, watchRules)
        )
    }

    @Test
    fun publicRepoParsers_parseManufCompanyIdsAndServiceUuids() {
        val sampleManuf = """
            # Wireshark manuf sample
            00:13:10	Cisco-Li	Cisco-Linksys, LLC
            B4:1E:52	FlockSaf	Flock Safety
            70:B3:D5:12:30:00/36	AxonEnte	Axon Enterprise, Inc.
        """.trimIndent()
        val (oui24, ext) = PublicRepoParsers.parseWiresharkManuf(sampleManuf)
        assertEquals("Cisco-Linksys, LLC", oui24["001310"])
        assertEquals("Flock Safety", oui24["B41E52"])
        assertEquals("Axon Enterprise, Inc.", ext["70B3D5123"])

        val sampleCompanies = """
            [
              { "code": 76, "name": "Apple, Inc." },
              { "code": 2504, "name": "XUNTONG" }
            ]
        """.trimIndent()
        val companies = PublicRepoParsers.parseNordicCompanyIds(sampleCompanies)
        assertEquals("Apple, Inc.", companies[76])
        assertEquals("XUNTONG", companies[2504])

        val sampleServices = """
            [
              { "name": "Battery Service", "uuid": "180F" },
              { "name": "Exposure Notification Service", "uuid": "FD6F" }
            ]
        """.trimIndent()
        val services = PublicRepoParsers.parseNordicServiceUuids(sampleServices)
        assertEquals("Battery Service", services["180F"])
        assertEquals("Exposure Notification Service", services["FD6F"])
    }

    @Test
    fun signalClassifier_identifiesFlockBodyCamMobileRouterAndApple() {
        val watchRules = listOf("WING_AC_RID")

        val flock = SignalClassifier.classifyWifi("Flock-1234AB", "B4:1E:52:01:02:03", watchRules)
        assertEquals("ALPR / Flock Camera", flock.deviceType)
        assertTrue(flock.isAlert)

        val bodyCam = SignalClassifier.classifyWifi("AxonBody3-8812", "AA:BB:CC:11:22:33", watchRules)
        assertEquals("Body Camera", bodyCam.deviceType)
        assertTrue(bodyCam.isAlert)

        val mobileRouter = SignalClassifier.classifyWifi("Cradlepoint-IBR900", "11:22:33:44:55:66", watchRules)
        assertEquals("Mobile Router", mobileRouter.deviceType)
        assertFalse(mobileRouter.isAlert)

        val airTag = SignalClassifier.classifyBle(
            name = "<unnamed>",
            address = "AA:BB:CC:DD:EE:FF",
            companyId = 0x004C,
            manufacturerBytes = byteArrayOf(0x12, 0x19, 0x00),
            serviceUuids = emptyList()
        )
        assertEquals("Apple FindMy / AirTag", airTag.deviceType)
        assertEquals("Apple, Inc.", airTag.vendor)

        val flockBle = SignalClassifier.classifyBle(
            name = "Penguin-00012345",
            address = "DE:AD:BE:EF:00:01",
            companyId = 0x09C8,
            manufacturerBytes = null,
            serviceUuids = emptyList()
        )
        assertEquals("ALPR / Surveillance BLE", flockBle.deviceType)
        assertTrue(flockBle.isAlert)
    }

    @Test
    fun ruleEngine_hidesAndFlagsSignalsCorrectly() {
        val now = 10_000L
        val wifiList = listOf(
            WifiNetwork("AndroidWifi", "00:13:10:85:FE:01", "Open • 2.4 GHz", "Wi-Fi AP", "Cisco-Linksys", false, -50, 2447, "", now, now),
            WifiNetwork("Flock-9912", "B4:1E:52:00:00:01", "ALPR / Flock Camera", "ALPR / Flock Camera", "Flock Safety", false, -62, 2412, "", now, now),
            WifiNetwork("NeighborsApple", "11:22:33:44:55:66", "WPA2 • 5 GHz", "Apple Device", "Apple, Inc.", false, -75, 5180, "", now, now)
        )
        val bleList = listOf(
            BleDevice("AA:BB:CC:00:00:01", "AirTag", -55, "Apple FindMy / AirTag", "Apple, Inc.", null, false, null, now, now),
            BleDevice("AA:BB:CC:00:00:02", "AxonBody4", -60, "Body Camera", "Axon", null, false, null, now, now)
        )

        val rules = listOf(
            SignalRule(
                matchType = RuleMatchType.CLASSIFICATION,
                pattern = "Apple Device",
                action = RuleAction.HIDE
            ),
            SignalRule(
                matchType = RuleMatchType.UNIQUE_ID,
                pattern = "AA:BB:CC:00:00:01",
                action = RuleAction.HIDE
            ),
            SignalRule(
                matchType = RuleMatchType.GENERAL_ID,
                pattern = "Cisco",
                action = RuleAction.ALERT_SOUND,
                soundId = "uniden_bogey_2",
                soundLabel = "Bogey 2",
                repeatMode = AlertRepeatMode.ONCE
            ),
            SignalRule(
                matchType = RuleMatchType.CLASSIFICATION,
                pattern = "ALPR / Flock Camera",
                action = RuleAction.ALERT_SOUND,
                soundId = "uniden_voice_laser",
                soundLabel = "Voice: Laser",
                repeatMode = AlertRepeatMode.EVERY_SWEEP
            ),
            SignalRule(
                matchType = RuleMatchType.CLASSIFICATION,
                pattern = "Body Camera",
                action = RuleAction.ALERT_SOUND,
                soundId = "uniden_voice_ka_band",
                soundLabel = "Voice: Ka Band",
                repeatMode = AlertRepeatMode.EVERY_SWEEP
            )
        )

        val wifiRes = RuleEngine.applyWifiRules(wifiList, rules)
        assertEquals(2, wifiRes.visible.size)
        assertEquals(1, wifiRes.hiddenCount)
        assertTrue(wifiRes.visible.none { it.ssid == "NeighborsApple" })
        val flockVisible = wifiRes.visible.first { it.ssid == "Flock-9912" }
        assertTrue(flockVisible.isAlert)
        assertEquals(
            listOf(
                AlertTrigger("wifi:00:13:10:85:FE:01", "uniden_bogey_2", AlertRepeatMode.ONCE),
                AlertTrigger("wifi:B4:1E:52:00:00:01", "uniden_voice_laser", AlertRepeatMode.EVERY_SWEEP)
            ),
            wifiRes.triggeredAlerts
        )

        val bleRes = RuleEngine.applyBleRules(bleList, rules)
        assertEquals(1, bleRes.visible.size)
        assertEquals(1, bleRes.hiddenCount)
        assertEquals("AxonBody4", bleRes.visible.first().name)
        assertTrue(bleRes.visible.first().isAlert)
        assertEquals(
            listOf(AlertTrigger("ble:AA:BB:CC:00:00:02", "uniden_voice_ka_band", AlertRepeatMode.EVERY_SWEEP)),
            bleRes.triggeredAlerts
        )
    }

    @Test
    fun wigleResponseParser_parsesAndClassifiesWifiAndBleResults() {
        val watchRules = listOf("WING_AC_RID")
        val sampleWifiJson = """
            {
              "success": true,
              "results": [
                {
                  "netid": "B4:1E:52:AA:BB:CC",
                  "ssid": "Flock-4411",
                  "encryption": "wpa2",
                  "channel": 6,
                  "trilat": 37.7749,
                  "trilong": -122.4194,
                  "lasttime": "2026-12-16T10:00:00.000Z"
                },
                {
                  "netid": "11:22:33:44:55:66",
                  "ssid": "",
                  "encryption": "wpa3",
                  "channel": 36,
                  "trilat": 37.7750,
                  "trilong": -122.4195,
                  "lasttime": "2026-12-16T10:05:00.000Z"
                }
              ]
            }
        """.trimIndent()

        val wifiHits = WigleResponseParser.parseNetworkSearch(sampleWifiJson, watchRules)
        assertEquals(2, wifiHits.size)
        assertEquals("Flock-4411", wifiHits[0].name)
        assertEquals("ALPR / Flock Camera", wifiHits[0].deviceType)
        assertTrue(wifiHits[0].isAlert)
        assertEquals("<hidden>", wifiHits[1].name)
        assertFalse(wifiHits[1].isAlert)

        val sampleBleJson = """
            {
              "success": true,
              "results": [
                {
                  "netid": "DE:AD:BE:EF:11:22",
                  "name": "Penguin-009182",
                  "type": "BLE",
                  "trilat": 37.7749,
                  "trilong": -122.4194,
                  "lasttime": "2026-12-16T10:05:00.000Z"
                }
              ]
            }
        """.trimIndent()

        val bleHits = WigleResponseParser.parseBluetoothSearch(sampleBleJson)
        assertEquals(1, bleHits.size)
        assertEquals("ALPR / Surveillance BLE", bleHits[0].deviceType)
        assertTrue(bleHits[0].isAlert)
        assertTrue(bleHits[0].isBle)
    }

    @Test
    fun wigleCredentials_buildAuthHeaderSupportsEncodedAndPairFormats() {
        val rawEncoded = WigleCredentials(encodedToken = "QUlEZmE2MjkwOnRva2VuMTIz")
        assertEquals("Basic QUlEZmE2MjkwOnRva2VuMTIz", rawEncoded.buildAuthHeader())

        val withHeaderPrefix = WigleCredentials(encodedToken = "Authorization: Basic QUlEZmE2MjkwOnRva2VuMTIz")
        assertEquals("Basic QUlEZmE2MjkwOnRva2VuMTIz", withHeaderPrefix.buildAuthHeader())

        val nameAndToken = WigleCredentials(apiName = "AID123", apiToken = "secret456")
        assertEquals("Basic QUlEMTIzOnNlY3JldDQ1Ng==", nameAndToken.buildAuthHeader())
    }

    @Test
    fun radarMath_rotatesBearingsWithPhoneHeadingAndComputesGeoBearing() {
        // When facing North (0°), North target (0°) should be at top (-PI/2)
        val northWhenFacingNorth = RadarMath.relativeCanvasAngleRadians(0.0, 0f)
        assertEquals(-Math.PI / 2.0, northWhenFacingNorth, 0.0001)

        // When facing East (90°), East target (90°) should be at top (-PI/2)
        val eastWhenFacingEast = RadarMath.relativeCanvasAngleRadians(90.0, 90f)
        assertEquals(-Math.PI / 2.0, eastWhenFacingEast, 0.0001)

        // When facing East (90°), North target (0°) should be to the left (-PI)
        val northWhenFacingEast = RadarMath.relativeCanvasAngleRadians(0.0, 90f)
        assertEquals(-Math.PI, northWhenFacingEast, 0.0001)

        // Geographic bearing due East along equator (~90°) and due North (~0°)
        val bearingEast = RadarMath.geographicBearingDeg(0.0, 0.0, 0.0, 0.01)
        assertEquals(90.0, bearingEast, 0.1)
        val bearingNorth = RadarMath.geographicBearingDeg(37.0, -122.0, 37.01, -122.0)
        assertEquals(0.0, bearingNorth, 0.1)

        assertEquals("N", RadarMath.cardinalLabel(355f))
        assertEquals("E", RadarMath.cardinalLabel(90f))
        assertEquals("SW", RadarMath.cardinalLabel(225f))
    }

    @Test
    fun wigleResponseParser_serializesAndDeserializesCache() {
        val sampleHits = listOf(
            WigleHit(
                id = "B4:1E:52:AA:BB:CC",
                name = "Flock-4411",
                isBle = false,
                encryption = "wpa2",
                channel = 6,
                lat = 37.7749,
                lon = -122.4194,
                lastTime = "2026-12-16T10:00:00.000Z",
                deviceType = "ALPR / Flock Camera",
                vendor = "Flock Safety",
                isAlert = true
            )
        )
        val sampleAreas = listOf(
            WiglePulledArea(37.775, -122.419, 123456789L),
            WiglePulledArea(37.800, -122.400, 123459999L)
        )
        val json = WigleResponseParser.serializeCache(
            hits = sampleHits,
            lastLat = 37.775,
            lastLon = -122.419,
            lastSyncMs = 123456789L,
            pulledAreas = sampleAreas
        )
        val cached = WigleResponseParser.deserializeCache(json)

        assertEquals(1, cached.hits.size)
        assertEquals(sampleHits[0], cached.hits[0])
        assertEquals(2, cached.pulledAreas.size)
        assertEquals(sampleAreas, cached.pulledAreas)
        assertEquals(37.775, cached.lastLat!!, 0.0001)
        assertEquals(-122.419, cached.lastLon!!, 0.0001)
        assertEquals(123456789L, cached.lastSyncMs)
    }

    @Test
    fun axonNetworksOuis_classifyAndMatchRulesAcrossWifiAndBle() {
        val prefixes = listOf("00:C0:D4", "00:58:28", "84:70:03")
        val now = 20_000L

        prefixes.forEach { prefix ->
            val mac = "$prefix:1A:2B:3C"
            val wifiClass = SignalClassifier.classifyWifi(
                ssid = "Device-$prefix",
                bssid = mac,
                watchRules = emptyList()
            )
            assertEquals("Body Camera", wifiClass.deviceType)
            assertEquals("Axon Networks Inc.", wifiClass.vendor)
            assertTrue(wifiClass.isAlert)

            val bleClass = SignalClassifier.classifyBle(
                name = "<unnamed>",
                address = mac,
                companyId = null,
                manufacturerBytes = null,
                serviceUuids = emptyList()
            )
            assertEquals("Body Camera", bleClass.deviceType)
            assertEquals("Axon Networks Inc.", bleClass.vendor)
            assertTrue(bleClass.isAlert)
        }

        val rules = prefixes.map { prefix ->
            SignalRule(
                matchType = RuleMatchType.UNIQUE_ID,
                pattern = prefix,
                action = RuleAction.ALERT_SOUND,
                soundId = "uniden_voice_ka_band",
                soundLabel = "Voice: Ka Band",
                repeatMode = AlertRepeatMode.ONCE
            )
        }

        val wifiNetworks = prefixes.mapIndexed { idx, prefix ->
            WifiNetwork("HiddenNet$idx", "$prefix:AA:BB:0$idx", "WPA2 • 5 GHz", "Wi-Fi AP", null, false, -60, 5180, "", now, now)
        }
        val bleDevices = prefixes.mapIndexed { idx, prefix ->
            BleDevice("$prefix:CC:DD:0$idx", "<unnamed>", -65, "BLE Device", null, null, false, null, now, now)
        }

        val wifiResult = RuleEngine.applyWifiRules(wifiNetworks, rules)
        assertEquals(3, wifiResult.visible.count { it.isAlert })
        assertEquals(3, wifiResult.triggeredAlerts.size)

        val bleResult = RuleEngine.applyBleRules(bleDevices, rules)
        assertEquals(3, bleResult.visible.count { it.isAlert })
        assertEquals(3, bleResult.triggeredAlerts.size)
    }

    @Test
    fun routerAndGatewayOuis_classifyAndMatchRules() {
        val routerSamples = listOf(
            "00:30:44" to "CradlePoint, Inc.",
            "00:E0:1C" to "CradlePoint, Inc.",
            "00:A0:D5" to "Sierra Wireless, ULC",
            "28:A3:31" to "Sierra Wireless, ULC",
            "50:13:9D" to "Sierra Wireless, ULC",
            "64:CE:6E" to "Sierra Wireless, ULC",
            "84:DB:2F" to "Sierra Wireless, ULC",
            "CC:93:4A" to "Sierra Wireless, ULC",
            "00:14:3E" to "AirLink Communications, Inc.",
            "00:40:9D" to "Digi International",
            "00:04:F3" to "Digi International",
            "00:27:04" to "Accelerated Concepts, Inc.",
            "C4:B1:6B" to "Advantech Czech",
            "00:D0:C9" to "Advantech Co., Ltd.",
            "74:FE:48" to "Advantech Co., Ltd.",
            "00:0B:AB" to "Advantech Technology",
            "28:87:AF" to "Advantech Technology",
            "C4:00:AD" to "Advantech Technology",
            "CC:82:7F" to "Advantech Technology",
            "88:15:44" to "Cisco Meraki",
            "CC:03:D9" to "Cisco Meraki"
        )

        routerSamples.forEach { (prefix, expectedVendor) ->
            val wifiClass = SignalClassifier.classifyWifi(
                ssid = "Unit-$prefix",
                bssid = "$prefix:11:22:33",
                watchRules = emptyList()
            )
            assertEquals("Mobile Router", wifiClass.deviceType)
            assertEquals(expectedVendor, wifiClass.vendor)
        }

        val ciscoSample = SignalClassifier.classifyWifi(
            ssid = "CorpNet",
            bssid = "00:01:96:11:22:33",
            watchRules = emptyList()
        )
        assertEquals("Cisco Systems, Inc.", ciscoSample.vendor)

        val now = 30_000L
        val allPrefixes = routerSamples.map { it.first } + listOf(
            "00:01:96", "00:01:97", "00:01:C7", "00:03:32", "00:03:6B", "00:04:28", "00:04:4D", "00:10:79",
            "AC:17:C8", "E0:55:3D", "E4:55:A8", "F8:9E:28", "34:56:FE", "68:3A:1E", "98:18:88", "00:84:1E", "2C:3F:0B", "6C:DE:A9"
        )
        val rules = allPrefixes.map { prefix ->
            SignalRule(
                matchType = RuleMatchType.UNIQUE_ID,
                pattern = prefix,
                action = RuleAction.ALERT_SOUND,
                soundId = "uniden_alert_3",
                soundLabel = "Alert 3",
                repeatMode = AlertRepeatMode.ONCE
            )
        }
        val networks = allPrefixes.mapIndexed { idx, prefix ->
            WifiNetwork("Net$idx", "$prefix:AA:BB:CC", "WPA2 • 5 GHz", "Wi-Fi AP", null, false, -65, 5180, "", now, now)
        }
        val result = RuleEngine.applyWifiRules(networks, rules)
        assertEquals(allPrefixes.size, result.visible.count { it.isAlert })
        assertEquals(allPrefixes.size, result.triggeredAlerts.size)
    }

    @Test
    fun publicSafetyAndPeplinkOuis_classifyAndMatchWithMaMGranularity() {
        val axonClass = SignalClassifier.classifyWifi("AxonUnit", "00:25:DF:12:34:56", emptyList())
        assertEquals("Body Camera", axonClass.deviceType)
        assertEquals("Axon Enterprise, Inc.", axonClass.vendor)
        assertTrue(axonClass.isAlert)

        val watchGuardClass = SignalClassifier.classifyWifi("WGUnit", "00:1D:96:12:34:56", emptyList())
        assertEquals("Body Camera", watchGuardClass.deviceType)
        assertEquals("WatchGuard Video", watchGuardClass.vendor)
        assertTrue(watchGuardClass.isAlert)

        val peplinkClass = SignalClassifier.classifyWifi("PepFleet", "6C:A3:D3:12:34:56", emptyList())
        assertEquals("Mobile Router", peplinkClass.deviceType)
        assertEquals("Peplink International Ltd.", peplinkClass.vendor)

        val fedSignalMatch = SignalClassifier.classifyWifi("FSUnit", "08:3C:03:0F:AA:BB", emptyList())
        assertEquals("Federal Signal SSG", fedSignalMatch.vendor)

        val fedSignalOtherNibble = SignalClassifier.classifyWifi("OtherUnit", "08:3C:03:10:AA:BB", emptyList())
        assertEquals(null, fedSignalOtherNibble.vendor)

        val now = 40_000L
        val prefixes = listOf(
            "00:25:DF", "00:1D:96",
            "00:04:7D", "00:18:85", "00:1F:92", "4C:CC:34",
            "10:74:6F", "9C:86:2B", "B8:E2:8C",
            "08:3C:03:0",
            "00:11:6E", "10:56:CA", "6C:A3:D3", "D4:13:F8"
        )
        val rules = prefixes.map { prefix ->
            SignalRule(
                matchType = RuleMatchType.UNIQUE_ID,
                pattern = prefix,
                action = RuleAction.ALERT_SOUND,
                soundId = "uniden_alert_4",
                soundLabel = "Alert 4"
            )
        }
        val matchingNetworks = prefixes.mapIndexed { idx, prefix ->
            val mac = if (prefix == "08:3C:03:0") "08:3C:03:0A:BB:CC" else "$prefix:AA:BB:0$idx"
            WifiNetwork("Sig$idx", mac, "WPA2 • 5 GHz", "Wi-Fi AP", null, false, -60, 5180, "", now, now)
        } + WifiNetwork("Unrelated083C03", "08:3C:03:1A:BB:CC", "WPA2 • 5 GHz", "Wi-Fi AP", null, false, -60, 5180, "", now, now)

        val res = RuleEngine.applyWifiRules(matchingNetworks, rules)
        assertEquals(prefixes.size, res.visible.count { it.isAlert })
        assertEquals(prefixes.size, res.triggeredAlerts.size)
        assertEquals(false, res.visible.last().isAlert)
    }

    @Test
    fun rssiDirectionEstimator_estimatesBearingFromMovementAndPeak() {
        val estimator = RssiDirectionEstimator()
        val id = "AA:BB:CC:DD:EE:01"
        val baseLat = 37.7749
        val baseLon = -122.4194
        // ~10 meters per 0.00011 deg longitude at 37.77N, ~11.1m per 0.0001 deg latitude

        // Stationary samples should not produce a fake bearing
        estimator.recordSample(id, baseLat, baseLon, -70, 1000L)
        estimator.recordSample(id, baseLat + 0.000005, baseLon, -68, 2000L)
        assertEquals(null, estimator.estimateBearingDeg(id, baseLat, baseLon, 2000L))

        // Walking East with increasing RSSI -> bearing should point East (~90 deg)
        estimator.recordSample(id, baseLat, baseLon + 0.00010, -64, 3000L)
        estimator.recordSample(id, baseLat, baseLon + 0.00020, -56, 4000L)
        val eastBearing = estimator.estimateBearingDeg(id, baseLat, baseLon + 0.00020, 4000L)
        assertTrue(eastBearing != null && eastBearing in 75.0..105.0)

        // Walking past the peak further East (RSSI drops) -> bearing should point back West (~270 deg)
        estimator.recordSample(id, baseLat, baseLon + 0.00035, -66, 5000L)
        val backWestBearing = estimator.estimateBearingDeg(id, baseLat, baseLon + 0.00035, 5000L)
        assertTrue(backWestBearing != null && backWestBearing in 255.0..285.0)
    }

    @Test
    fun rssiDirectionEstimator_resolves2dCornerWalk() {
        val estimator = RssiDirectionEstimator()
        val id = "11:22:33:44:55:66"
        val baseLat = 37.7749
        val baseLon = -122.4194

        // Transmitter is roughly NE of origin: walking East increases RSSI, walking North increases RSSI more
        estimator.recordSample(id, baseLat, baseLon, -80, 1000L)
        estimator.recordSample(id, baseLat, baseLon + 0.00015, -72, 2000L)
        estimator.recordSample(id, baseLat + 0.00015, baseLon + 0.00015, -60, 3000L)

        val neBearing = estimator.estimateBearingDeg(id, baseLat + 0.00015, baseLon + 0.00015, 3000L)
        assertTrue(neBearing != null && neBearing in 15.0..75.0)
    }
}
