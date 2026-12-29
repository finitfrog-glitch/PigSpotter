package com.wraith.pigspotter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AppUpdaterTest {

    @Test
    fun isNewerVersion_comparesSemanticVersions() {
        assertTrue(AppUpdater.isNewerVersion("v2.2.2", "2.2.1"))
        assertTrue(AppUpdater.isNewerVersion("2.3.0", "2.2.9"))
        assertTrue(AppUpdater.isNewerVersion("2.10.0", "2.2.1"))
        assertTrue(AppUpdater.isNewerVersion("2.2.1.1", "2.2.1"))
        assertFalse(AppUpdater.isNewerVersion("v2.2.1", "2.2.1"))
        assertFalse(AppUpdater.isNewerVersion("2.5.1", "2.5.1"))
        assertFalse(AppUpdater.isNewerVersion("2.2.0", "2.2.1"))
        assertFalse(AppUpdater.isNewerVersion("1.9.9", "2.2.1"))
        assertFalse(AppUpdater.isNewerVersion("Release", "2.5.1"))
    }

    @Test
    fun parseLatestReleaseJson_extractsVersionApkAssetAndDigest() {
        val json = """
            {
              "tag_name": "v2.3.0",
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://github.com/finitfrog-glitch/PigSpotter/releases/download/v2.3.0/checksums.txt"
                },
                {
                  "name": "PigSpotter-v2.3.0.apk",
                  "digest": "sha256:ABCDEF0123456789",
                  "browser_download_url": "https://github.com/finitfrog-glitch/PigSpotter/releases/download/v2.3.0/PigSpotter-v2.3.0.apk"
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdater.parseLatestReleaseJson(json)
        assertNotNull(release)
        assertEquals("v2.3.0", release!!.version)
        assertEquals("PigSpotter-v2.3.0.apk", release.assetName)
        assertEquals("abcdef0123456789", release.sha256)
        assertEquals(
            "https://github.com/finitfrog-glitch/PigSpotter/releases/download/v2.3.0/PigSpotter-v2.3.0.apk",
            release.apkUrl
        )
    }

    @Test
    fun parseLatestReleaseJson_returnsNullWhenNoApkAsset() {
        val json = """
            {
              "tag_name": "v2.3.0",
              "assets": [
                {
                  "name": "source.zip",
                  "browser_download_url": "https://example.com/source.zip"
                }
              ]
            }
        """.trimIndent()

        assertNull(AppUpdater.parseLatestReleaseJson(json))
    }

    @Test
    fun sha256Hex_computesExpectedDigest() {
        val tempFile = File.createTempFile("pigspotter-test", ".bin")
        try {
            tempFile.writeText("abc")
            assertEquals(
                "ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                AppUpdater.sha256Hex(tempFile)
            )
        } finally {
            tempFile.delete()
        }
    }
}
