package com.wraith.pigspotter

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow

/**
 * Estimates a transmitter's world bearing (0° = North, 90° = East) from RSSI samples
 * collected as the user moves across different GPS coordinates.
 *
 * When stationary or before enough spatial separation is observed, returns null so callers
 * can fall back to a deterministic placeholder bearing.
 */
class RssiDirectionEstimator(
    private val minSampleDistanceMeters: Double = 3.5,
    private val minBaselineMeters: Double = 6.0,
    private val maxSampleAgeMs: Long = 5 * 60 * 1000L,
    private val maxSamplesPerDevice: Int = 24
) {
    private data class Sample(
        val lat: Double,
        val lon: Double,
        val rssi: Int,
        val timestampMs: Long
    )

    private val samplesById = HashMap<String, ArrayDeque<Sample>>()

    fun recordSample(
        identifier: String,
        lat: Double,
        lon: Double,
        rssi: Int,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        val key = identifier.uppercase()
        val queue = samplesById.getOrPut(key) { ArrayDeque() }

        while (queue.isNotEmpty() && timestampMs - queue.first().timestampMs > maxSampleAgeMs) {
            queue.removeFirst()
        }

        val last = queue.lastOrNull()
        if (last != null) {
            val movedMeters = RadarMath.geographicDistanceMeters(last.lat, last.lon, lat, lon)
            if (movedMeters < minSampleDistanceMeters) {
                // Update in-place if RSSI is stronger at roughly the same spot
                if (rssi > last.rssi && movedMeters >= 1.0) {
                    queue.addLast(Sample(lat, lon, rssi, timestampMs))
                } else {
                    return
                }
            } else {
                queue.addLast(Sample(lat, lon, rssi, timestampMs))
            }
        } else {
            queue.addLast(Sample(lat, lon, rssi, timestampMs))
        }

        while (queue.size > maxSamplesPerDevice) {
            queue.removeFirst()
        }
    }

    /**
     * Returns an estimated True North world bearing in [0, 360) from [userLat], [userLon]
     * toward the transmitter, or null if there is not yet enough spatial/RSSI data.
     */
    fun estimateBearingDeg(
        identifier: String,
        userLat: Double,
        userLon: Double,
        nowMs: Long = System.currentTimeMillis()
    ): Double? {
        val queue = samplesById[identifier.uppercase()] ?: return null
        while (queue.isNotEmpty() && nowMs - queue.first().timestampMs > maxSampleAgeMs) {
            queue.removeFirst()
        }
        if (queue.size < 2) return null

        val cosLat = cos(Math.toRadians(userLat)).coerceAtLeast(0.01)
        val metersPerDegLat = 111_320.0
        val metersPerDegLon = 111_320.0 * cosLat

        val pts = queue.map { s ->
            val east = (s.lon - userLon) * metersPerDegLon
            val north = (s.lat - userLat) * metersPerDegLat
            Triple(east, north, s.rssi.toDouble())
        }

        // Check spatial baseline so GPS jitter while standing still doesn't produce fake bearings
        var maxSpan = 0.0
        for (i in pts.indices) {
            for (j in i + 1 until pts.size) {
                val d = hypot(pts[i].first - pts[j].first, pts[i].second - pts[j].second)
                if (d > maxSpan) maxSpan = d
            }
        }
        if (maxSpan < minBaselineMeters) return null

        val maxRssi = pts.maxOf { it.third }
        val minRssi = pts.minOf { it.third }
        val latestRssi = pts.last().third

        // If we already passed a stronger peak and moved away from it, point toward the weighted peak
        if (maxRssi - latestRssi >= 4.0) {
            var wSum = 0.0
            var wEast = 0.0
            var wNorth = 0.0
            for ((east, north, rssi) in pts) {
                val w = 10.0.pow((rssi - maxRssi) / 8.0)
                wSum += w
                wEast += east * w
                wNorth += north * w
            }
            if (wSum > 0.0) {
                val peakEast = wEast / wSum
                val peakNorth = wNorth / wSum
                if (hypot(peakEast, peakNorth) >= 3.0) {
                    val deg = Math.toDegrees(atan2(peakEast, peakNorth))
                    return (deg + 360.0) % 360.0
                }
            }
        }

        // Otherwise fit a regularized 2D linear RSSI gradient: rssi ~ a + gx*east + gy*north
        if (maxRssi - minRssi < 2.0) return null

        val n = pts.size.toDouble()
        val meanE = pts.sumOf { it.first } / n
        val meanN = pts.sumOf { it.second } / n
        val meanR = pts.sumOf { it.third } / n

        // Tikhonov regularization keeps collinear (straight-line) walks numerically stable
        val lambda = 4.0
        var sxx = lambda
        var syy = lambda
        var sxy = 0.0
        var sxr = 0.0
        var syr = 0.0
        for ((east, north, rssi) in pts) {
            val dx = east - meanE
            val dy = north - meanN
            val dr = rssi - meanR
            sxx += dx * dx
            syy += dy * dy
            sxy += dx * dy
            sxr += dx * dr
            syr += dy * dr
        }

        val det = sxx * syy - sxy * sxy
        if (det <= 1e-6) return null

        val gx = (syy * sxr - sxy * syr) / det
        val gy = (sxx * syr - sxy * sxr) / det
        if (hypot(gx, gy) < 0.05) return null

        val deg = Math.toDegrees(atan2(gx, gy))
        return (deg + 360.0) % 360.0
    }

    fun clear() {
        samplesById.clear()
    }
}
