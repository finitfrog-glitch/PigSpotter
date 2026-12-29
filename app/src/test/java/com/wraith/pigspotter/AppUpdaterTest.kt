package com.wraith.pigspotter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun isNewerVersion_comparesSemanticVersions() {
        assertTrue(AppUpdater.isNewerVersion("v2.2.2", "2.2.1"))
        assertTrue(AppUpdater.isNewerVersion("2.3.0", "2.2.9"))
        assertTrue(AppUpdater.isNewerVersion("2.10.0", "2.2.1"))
        assertTrue(AppUpdater.isNewerVersion("2.2.1.1", "2.2.1"))
        assertFalse(AppUpdater.isNewerVersion("v2.2.1", "2.2.1"))
        assertFalse(AppUpdater.isNewerVersion("2.2.0", "2.2.1"))
        assertFalse(AppUpdater.isNewerVersion("1.9.9", "2.2.1"))
    }

    @Test
    fun parseLatestReleaseJson_extractsVersionAndApkAsset() {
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
                  "browser_download_url": "https://github.com/finitfrog-glitch/PigSpotter/releases/download/v2.3.0/PigSpotter-v2.3.0.apk"
                }
              ]
            }
        """.trimIndent()

        val release = AppUpdater.parseLatestReleaseJson(json)
        assertNotNull(release)
        assertEquals("v2.3.0", release!!.version)
        assertEquals("PigSpotter-v2.3.0.apk", release.assetName)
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
}
