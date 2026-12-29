package com.wraith.pigspotter

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class ReleaseInfo(
    val version: String,
    val apkUrl: String,
    val assetName: String,
    val sha256: String? = null
)

sealed interface UpdateCheckResult {
    data object UpToDate : UpdateCheckResult
    data class UpdateReady(val version: String, val apkFile: File) : UpdateCheckResult
    data object Failed : UpdateCheckResult
}

object AppUpdater {
    private const val LATEST_RELEASE_API =
        "https://api.github.com/repos/finitfrog-glitch/PigSpotter/releases/latest"
    private const val USER_AGENT = "PigSpotter-Updater"
    private const val CONNECT_TIMEOUT_MS = 10_000
    private const val READ_TIMEOUT_MS = 30_000
    private const val MAX_REDIRECTS = 5

    suspend fun checkAndDownloadUpdate(context: Context): UpdateCheckResult =
        withContext(Dispatchers.IO) {
            try {
                val releaseJson = fetchText(LATEST_RELEASE_API) ?: return@withContext UpdateCheckResult.Failed
                val release = parseLatestReleaseJson(releaseJson) ?: return@withContext UpdateCheckResult.UpToDate
                val currentVersion = currentVersionName(context) ?: return@withContext UpdateCheckResult.Failed

                if (!isNewerVersion(release.version, currentVersion)) {
                    return@withContext UpdateCheckResult.UpToDate
                }

                // If the exact APK from this GitHub release is already installed
                // (e.g. tag_name was bumped on GitHub without bumping versionName in Gradle),
                // treat it as up to date and avoid re-downloading or re-prompting.
                val installedSha256 = installedApkSha256(context)
                if (installedSha256 != null &&
                    release.sha256 != null &&
                    installedSha256.equals(release.sha256, ignoreCase = true)
                ) {
                    return@withContext UpdateCheckResult.UpToDate
                }

                val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
                val targetApk = File(updatesDir, "pigspotter-update.apk")
                val tempApk = File(updatesDir, "pigspotter-update.apk.tmp")

                if (!downloadFile(release.apkUrl, tempApk)) {
                    tempApk.delete()
                    return@withContext UpdateCheckResult.Failed
                }

                val downloadedSha256 = sha256Hex(tempApk)
                if (installedSha256 != null &&
                    downloadedSha256 != null &&
                    installedSha256.equals(downloadedSha256, ignoreCase = true)
                ) {
                    tempApk.delete()
                    return@withContext UpdateCheckResult.UpToDate
                }

                if (targetApk.exists()) targetApk.delete()
                if (!tempApk.renameTo(targetApk)) {
                    tempApk.copyTo(targetApk, overwrite = true)
                    tempApk.delete()
                }

                UpdateCheckResult.UpdateReady(version = release.version, apkFile = targetApk)
            } catch (_: Exception) {
                UpdateCheckResult.Failed
            }
        }

    fun currentVersionName(context: Context): String? {
        return try {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(0)
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0)
            }
            info.versionName
        } catch (_: Exception) {
            null
        }
    }

    fun canInstallPackages(context: Context): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }

    fun installApk(context: Context, apkFile: File): Boolean {
        if (!apkFile.exists() || !canInstallPackages(context)) return false
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        return true
    }

    fun unknownSourcesSettingsIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            "package:${context.packageName}".toUri()
        )
    }

    internal fun parseLatestReleaseJson(jsonText: String): ReleaseInfo? {
        val root = JSONObject(jsonText)
        val tagName = root.optString("tag_name").trim().ifEmpty {
            root.optString("name").trim()
        }
        if (tagName.isEmpty()) return null

        val assets = root.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name").trim()
            val url = asset.optString("browser_download_url").trim()
            if (name.endsWith(".apk", ignoreCase = true) && url.isNotEmpty()) {
                val digest = asset.optString("digest").trim()
                val sha256 = if (digest.startsWith("sha256:", ignoreCase = true)) {
                    digest.substringAfter(':').trim().lowercase().ifEmpty { null }
                } else {
                    null
                }
                return ReleaseInfo(
                    version = tagName,
                    apkUrl = url,
                    assetName = name,
                    sha256 = sha256
                )
            }
        }
        return null
    }

    internal fun isNewerVersion(remoteVersion: String, currentVersion: String): Boolean {
        val remoteParts = parseVersionParts(remoteVersion)
        val currentParts = parseVersionParts(currentVersion)
        if (remoteParts.isEmpty() || currentParts.isEmpty()) return false

        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    private fun parseVersionParts(raw: String): List<Int> {
        val cleaned = raw.trim()
            .removePrefix("v")
            .removePrefix("V")
            .substringBefore('-')
            .substringBefore('+')
            .trim()
        if (cleaned.isEmpty()) return emptyList()
        val parts = cleaned.split('.').map { segment ->
            segment.takeWhile { it.isDigit() }.toIntOrNull()
        }
        if (parts.all { it == null }) return emptyList()
        return parts.map { it ?: 0 }
    }

    private fun installedApkSha256(context: Context): String? {
        val sourceDir = context.applicationInfo?.sourceDir ?: return null
        return sha256Hex(File(sourceDir))
    }

    internal fun sha256Hex(file: File): String? {
        return try {
            if (!file.exists() || !file.isFile) return null
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            file.inputStream().use { input ->
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                }
            }
            digest.digest().joinToString("") { "%02x".format(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchText(urlStr: String): String? {
        val conn = openConnectionFollowingRedirects(urlStr, "application/vnd.github+json") ?: return null
        return try {
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.bufferedReader().use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFile(urlStr: String, destination: File): Boolean {
        val conn = openConnectionFollowingRedirects(urlStr, "application/octet-stream") ?: return false
        return try {
            if (conn.responseCode !in 200..299) return false
            conn.inputStream.use { input ->
                destination.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            destination.length() > 0L
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnectionFollowingRedirects(
        initialUrl: String,
        acceptHeader: String
    ): HttpURLConnection? {
        var currentUrl = initialUrl
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                setRequestProperty("Accept", acceptHeader)
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) return null
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        return null
    }
}
