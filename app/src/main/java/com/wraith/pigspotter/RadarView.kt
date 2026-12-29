package com.wraith.pigspotter

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.time.Duration.Companion.milliseconds

enum class RadarTargetKind { WIFI, BLE, WIGLE }

data class RadarTarget(
    val key: String,
    val kind: RadarTargetKind,
    val title: String,
    val hardwareId: String,
    val deviceType: String,
    val vendor: String?,
    val detailLine: String,
    val isAlert: Boolean
) {
    /** Best pattern when creating a NAME_OR_SSID rule for this target. */
    val ruleNamePattern: String
        get() = when {
            title.isNotBlank() && title != "<hidden>" && title != "<unnamed>" -> title
            !vendor.isNullOrBlank() -> vendor
            else -> hardwareId
        }
}

private data class PlottedDot(
    val target: RadarTarget,
    val x: Float,
    val y: Float,
    val angleRad: Double
)

private fun computePlottedDots(
    width: Float,
    height: Float,
    wifiPoints: List<WifiNetwork>,
    blePoints: List<BleDevice>,
    wiglePoints: List<Triple<WigleHit, Double, Double>>,
    watchRules: List<String>,
    headingDeg: Float,
    estimatedBearings: Map<String, Double> = emptyMap()
): List<PlottedDot> {
    if (width <= 0f || height <= 0f) return emptyList()
    val cx = width / 2f
    val cy = height / 2f
    val maxR = (minOf(width, height) / 2f) - 18f
    val dots = ArrayList<PlottedDot>(wiglePoints.size + blePoints.size + wifiPoints.size)

    wiglePoints.forEach { (hit, distMeters, bearingDeg) ->
        val distFraction = (0.12f + (distMeters.toFloat() / 1000f) * 0.84f).coerceIn(0.12f, 0.96f)
        val angle = RadarMath.relativeCanvasAngleRadians(bearingDeg, headingDeg)
        val px = cx + maxR * distFraction * cos(angle).toFloat()
        val py = cy + maxR * distFraction * sin(angle).toFloat()
        dots.add(
            PlottedDot(
                target = RadarTarget(
                    key = "wigle:${hit.id}:${hit.isBle}",
                    kind = RadarTargetKind.WIGLE,
                    title = hit.name,
                    hardwareId = hit.id,
                    deviceType = hit.deviceType,
                    vendor = hit.vendor,
                    detailLine = "WiGLE • ${distMeters.roundToInt()}m away • ${hit.encryption}",
                    isAlert = hit.isAlert
                ),
                x = px,
                y = py,
                angleRad = angle
            )
        )
    }

    blePoints.forEach { device ->
        val dist = RadarMath.rssiToRadiusFraction(device.rssi)
        val worldDeg = estimatedBearings[device.id.uppercase()]
            ?: RadarMath.stableWorldBearingDeg(device.id)
        val angle = RadarMath.relativeCanvasAngleRadians(worldDeg, headingDeg)
        val px = cx + maxR * dist * cos(angle).toFloat()
        val py = cy + maxR * dist * sin(angle).toFloat()
        dots.add(
            PlottedDot(
                target = RadarTarget(
                    key = "ble:${device.id}",
                    kind = RadarTargetKind.BLE,
                    title = device.name,
                    hardwareId = device.id,
                    deviceType = device.deviceType,
                    vendor = device.manufacturer,
                    detailLine = "BLE • ${device.rssi} dBm",
                    isAlert = device.isAlert
                ),
                x = px,
                y = py,
                angleRad = angle
            )
        )
    }

    wifiPoints.forEach { network ->
        val isWatched = network.isAlert || SignalClassifier.isWatched(network.ssid, watchRules)
        val dist = RadarMath.rssiToRadiusFraction(network.rssi)
        val worldDeg = estimatedBearings[network.bssid.uppercase()]
            ?: RadarMath.stableWorldBearingDeg(network.bssid)
        val angle = RadarMath.relativeCanvasAngleRadians(worldDeg, headingDeg)
        val px = cx + maxR * dist * cos(angle).toFloat()
        val py = cy + maxR * dist * sin(angle).toFloat()
        dots.add(
            PlottedDot(
                target = RadarTarget(
                    key = "wifi:${network.bssid}",
                    kind = RadarTargetKind.WIFI,
                    title = network.ssid,
                    hardwareId = network.bssid,
                    deviceType = network.deviceType,
                    vendor = network.vendor,
                    detailLine = "Wi-Fi • ${network.rssi} dBm • ${network.frequency} MHz",
                    isAlert = isWatched
                ),
                x = px,
                y = py,
                angleRad = angle
            )
        )
    }

    return dots
}

@Composable
fun Radar(
    wifiPoints: List<WifiNetwork>,
    blePoints: List<BleDevice>,
    watchRules: List<String>,
    lastRefreshMs: Long,
    nowMs: Long,
    headingDeg: Float = 0f,
    isCompassAvailable: Boolean = true,
    wiglePoints: List<WigleHit> = emptyList(),
    estimatedBearings: Map<String, Double> = emptyMap(),
    userLat: Double? = null,
    userLon: Double? = null,
    selectedKey: String? = null,
    onSelectTarget: (RadarTarget?) -> Unit = {},
    onSweepPassAlert: (RadarTarget) -> Unit = {}
) {
    var sweepAngle by remember { mutableFloatStateOf(0f) }

    val refreshSeconds = if (lastRefreshMs > 0L) {
        ((nowMs - lastRefreshMs).coerceAtLeast(0L) / 1000L)
    } else {
        null
    }
    val refreshLabel = if (refreshSeconds != null) "${refreshSeconds}s" else "--"

    val headingLabel = if (isCompassAvailable) {
        "HDG %03d° %s".format(headingDeg.roundToInt() % 360, RadarMath.cardinalLabel(headingDeg))
    } else {
        "HDG: FIXED (NO COMPASS)"
    }

    val plottedWigle = remember(wiglePoints, userLat, userLon) {
        if (userLat == null || userLon == null) {
            emptyList()
        } else {
            wiglePoints.mapNotNull { hit ->
                if (hit.lat == 0.0 && hit.lon == 0.0) return@mapNotNull null
                val distMeters = RadarMath.geographicDistanceMeters(userLat, userLon, hit.lat, hit.lon)
                if (distMeters > 1000.0) return@mapNotNull null
                val bearingDeg = RadarMath.geographicBearingDeg(userLat, userLon, hit.lat, hit.lon)
                Triple(hit, distMeters, bearingDeg)
            }
        }
    }

    val tapRadiusPx = with(LocalDensity.current) { 30.dp.toPx() }
    val currentWifi by rememberUpdatedState(wifiPoints)
    val currentBle by rememberUpdatedState(blePoints)
    val currentWigle by rememberUpdatedState(plottedWigle)
    val currentHeading by rememberUpdatedState(headingDeg)
    val currentEstimatedBearings by rememberUpdatedState(estimatedBearings)
    val currentSelectedKey by rememberUpdatedState(selectedKey)
    val currentOnSweepPassAlert by rememberUpdatedState(onSweepPassAlert)

    LaunchedEffect(Unit) {
        while (true) {
            val prevSweep = sweepAngle
            val nextSweep = (prevSweep + 2.5f) % 360f
            sweepAngle = nextSweep

            val alertDots = computePlottedDots(
                width = 400f,
                height = 400f,
                wifiPoints = currentWifi.filter { it.isAlert },
                blePoints = currentBle.filter { it.isAlert },
                wiglePoints = emptyList(),
                watchRules = watchRules,
                headingDeg = currentHeading,
                estimatedBearings = currentEstimatedBearings
            )
            alertDots.forEach { dot ->
                val dotDeg = ((Math.toDegrees(dot.angleRad) % 360.0).toFloat() + 360f) % 360f
                val crossed = if (nextSweep >= prevSweep) {
                    dotDeg >= prevSweep && dotDeg < nextSweep
                } else {
                    dotDeg >= prevSweep || dotDeg < nextSweep
                }
                if (crossed) {
                    currentOnSweepPassAlert(dot.target)
                }
            }
            delay(16.milliseconds)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CARD_BG)
            .border(1.dp, CRIMSON)
            .padding(top = 6.dp, bottom = 8.dp)
    ) {
        // Heading bar at top of radar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "> $headingLabel",
                color = CRIMSON_BRIGHT,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
            Text(
                text = if (selectedKey != null) "[ISOLATED :: TAP TO CLEAR]" else "[TAP DOT TO ISOLATE]",
                color = if (selectedKey != null) MAGENTA_BRIGHT else DIM,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                fontFamily = FontFamily.Monospace
            )
        }

        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(225.dp)
                .pointerInput(Unit) {
                    detectTapGestures { tapOffset ->
                        val dots = computePlottedDots(
                            width = size.width.toFloat(),
                            height = size.height.toFloat(),
                            wifiPoints = currentWifi,
                            blePoints = currentBle,
                            wiglePoints = currentWigle,
                            watchRules = watchRules,
                            headingDeg = currentHeading,
                            estimatedBearings = currentEstimatedBearings
                        )
                        val nearest = dots
                            .map { dot -> dot to hypot(dot.x - tapOffset.x, dot.y - tapOffset.y) }
                            .filter { (_, dist) -> dist <= tapRadiusPx }
                            .minByOrNull { (_, dist) -> dist }
                            ?.first

                        if (nearest == null || nearest.target.key == currentSelectedKey) {
                            onSelectTarget(null)
                        } else {
                            onSelectTarget(nearest.target)
                        }
                    }
                }
        ) {
            val cx = size.width / 2f
            val cy = size.height / 2f
            val maxR = (minOf(size.width, size.height) / 2f) - 18f

            // Radar disc background
            drawCircle(BG, maxR + 4f, Offset(cx, cy))

            // Subtle sweeping sector trail behind sweep line
            val trailSpan = 50f
            drawArc(
                brush = Brush.sweepGradient(
                    0.0f to CRIMSON.copy(alpha = 0.0f),
                    0.85f to CRIMSON.copy(alpha = 0.0f),
                    1.0f to CRIMSON.copy(alpha = 0.24f),
                    center = Offset(cx, cy)
                ),
                startAngle = sweepAngle - 360f,
                sweepAngle = 360f,
                useCenter = true,
                topLeft = Offset(cx - maxR, cy - maxR),
                size = Size(maxR * 2f, maxR * 2f)
            )

            // Concentric RSSI rings (-45, -70, -95 dBm)
            val ringLabels = listOf("-45", "-70", "-95")
            val textPaint = Paint().apply {
                color = DIM.copy(alpha = 0.9f).toArgb()
                textSize = 22f
                typeface = Typeface.MONOSPACE
                isAntiAlias = true
            }
            for (i in 1..3) {
                val r = (maxR / 3f) * i.toFloat()
                drawCircle(
                    color = CRIMSON.copy(alpha = 0.34f),
                    radius = r,
                    center = Offset(cx, cy),
                    style = Stroke(1.2f)
                )
                drawContext.canvas.nativeCanvas.drawText(
                    ringLabels[i - 1],
                    cx + 6f,
                    cy - r + 18f,
                    textPaint
                )
            }

            // 8 radial spokes (rotated with compass)
            for (i in 0 until 8) {
                val worldDeg = i * 45.0
                val angle = RadarMath.relativeCanvasAngleRadians(worldDeg, headingDeg)
                val endX = cx + maxR * cos(angle).toFloat()
                val endY = cy + maxR * sin(angle).toFloat()
                drawLine(CRIMSON.copy(alpha = 0.20f), Offset(cx, cy), Offset(endX, endY), 1f)
            }

            // Fixed forward lubber line (12 o'clock = phone facing direction)
            drawLine(
                color = MAGENTA_BRIGHT.copy(alpha = 0.48f),
                start = Offset(cx, cy),
                end = Offset(cx, cy - maxR - 4f),
                strokeWidth = 1.5f
            )

            // Rotating N / E / S / W compass markers
            val cardinalPaint = Paint().apply {
                textSize = 26f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                textAlign = Paint.Align.CENTER
                isAntiAlias = true
            }
            listOf(0.0 to "N", 90.0 to "E", 180.0 to "S", 270.0 to "W").forEach { (worldDeg, label) ->
                val angle = RadarMath.relativeCanvasAngleRadians(worldDeg, headingDeg)
                val labelR = maxR + 14f
                val lx = cx + labelR * cos(angle).toFloat()
                val ly = cy + labelR * sin(angle).toFloat() + 9f
                cardinalPaint.color = if (label == "N") CRIMSON_BRIGHT.toArgb() else DIM.toArgb()
                drawContext.canvas.nativeCanvas.drawText(label, lx, ly, cardinalPaint)
            }

            // Animated sweep line
            val sweepRad = Math.toRadians(sweepAngle.toDouble())
            val sweepEndX = cx + maxR * cos(sweepRad).toFloat()
            val sweepEndY = cy + maxR * sin(sweepRad).toFloat()
            drawLine(CRIMSON_BRIGHT.copy(alpha = 0.88f), Offset(cx, cy), Offset(sweepEndX, sweepEndY), 2.4f)

            val dots = computePlottedDots(
                width = size.width,
                height = size.height,
                wifiPoints = wifiPoints,
                blePoints = blePoints,
                wiglePoints = plottedWigle,
                watchRules = watchRules,
                headingDeg = headingDeg,
                estimatedBearings = estimatedBearings
            )
            val hasIsolation = selectedKey != null && dots.any { it.target.key == selectedKey }

            dots.forEach { dot ->
                val isSelected = dot.target.key == selectedKey
                val dimFactor = if (hasIsolation && !isSelected) 0.16f else 1f
                val ping = RadarMath.sweepPingIntensity(dot.angleRad, sweepAngle, trailSpan)

                val baseColor = when {
                    dot.target.isAlert -> CRIMSON_BRIGHT
                    dot.target.kind == RadarTargetKind.WIFI -> MAGENTA_BRIGHT
                    dot.target.kind == RadarTargetKind.BLE -> VIOLET_BRIGHT
                    else -> WHITE
                }

                if (isSelected) {
                    // Dashed bearing vector from device center to isolated target
                    drawLine(
                        color = baseColor.copy(alpha = 0.7f),
                        start = Offset(cx, cy),
                        end = Offset(dot.x, dot.y),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                    )
                    // Outer targeting reticle around isolated dot
                    drawCircle(
                        color = WHITE.copy(alpha = 0.9f),
                        radius = 15f,
                        center = Offset(dot.x, dot.y),
                        style = Stroke(2f)
                    )
                    drawCircle(
                        color = baseColor.copy(alpha = 0.4f),
                        radius = 12f,
                        center = Offset(dot.x, dot.y)
                    )
                }

                if (dot.target.kind == RadarTargetKind.WIGLE) {
                    drawCircle(
                        color = baseColor.copy(alpha = 0.75f * dimFactor),
                        radius = if (isSelected) 7.5f else 5.5f,
                        center = Offset(dot.x, dot.y),
                        style = Stroke(2f)
                    )
                } else {
                    if ((ping > 0f || dot.target.isAlert) && (!hasIsolation || isSelected)) {
                        val haloAlpha = if (dot.target.isAlert) 0.35f else 0.35f * ping
                        drawCircle(
                            color = baseColor.copy(alpha = haloAlpha),
                            radius = 9f + 6f * ping,
                            center = Offset(dot.x, dot.y)
                        )
                    }
                    val radius = if (isSelected) {
                        7.5f
                    } else if (dot.target.kind == RadarTargetKind.WIFI) {
                        5.5f + 1.5f * ping
                    } else {
                        4.5f + 1.5f * ping
                    }
                    drawCircle(
                        color = baseColor.copy(alpha = 0.9f * dimFactor),
                        radius = radius,
                        center = Offset(dot.x, dot.y)
                    )
                    drawCircle(
                        color = WHITE.copy(alpha = dimFactor),
                        radius = if (isSelected) 3f else 2f,
                        center = Offset(dot.x, dot.y)
                    )
                }
            }

            // Local device center reticle
            drawCircle(WHITE, 3.5f, Offset(cx, cy))
            drawCircle(CRIMSON_BRIGHT, 6f, Offset(cx, cy), style = Stroke(1.2f))
        }

        Spacer(modifier = Modifier.height(6.dp))

        // Legend row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadarLegendItem(color = MAGENTA_BRIGHT, label = "WI-FI")
            Spacer(modifier = Modifier.width(12.dp))
            RadarLegendItem(color = VIOLET_BRIGHT, label = "BLE")
            Spacer(modifier = Modifier.width(12.dp))
            RadarLegendItem(color = CRIMSON_BRIGHT, label = "ALERT")
            if (plottedWigle.isNotEmpty()) {
                Spacer(modifier = Modifier.width(12.dp))
                RadarLegendItem(color = WHITE, label = "WIGLE")
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Live stats bar
        Text(
            text = "> wifi:${wifiPoints.size} | ble:${blePoints.size} | rate:$refreshLabel",
            color = WHITE,
            fontSize = 11.sp,
            fontFamily = FontFamily.Monospace,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

@Composable
private fun RadarLegendItem(color: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(modifier = Modifier.width(5.dp))
        Text(
            text = label,
            color = DIM,
            fontSize = 10.sp,
            fontFamily = FontFamily.Monospace
        )
    }
}
