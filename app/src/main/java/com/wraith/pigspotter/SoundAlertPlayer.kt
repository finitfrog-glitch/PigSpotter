package com.wraith.pigspotter

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.util.UUID

class SoundAlertPlayer(context: Context) {
    private val appContext = context.applicationContext
    private val customDir = File(appContext.filesDir, "custom_sounds").apply { mkdirs() }
    private val alertedOnceKeys = mutableSetOf<String>()
    private var mediaPlayer: MediaPlayer? = null
    private var lastGlobalPlayMs = 0L

    fun importCustomSound(uri: Uri): Pair<String, String>? {
        return try {
            val displayName = queryDisplayName(uri) ?: "Custom Sound"
            val ext = displayName.substringAfterLast('.', "mp3").take(8)
            val fileName = "custom_${UUID.randomUUID().toString().take(8)}.$ext"
            val destFile = File(customDir, fileName)
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null
            "custom:$fileName" to displayName
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Clears ONCE-alert memory for devices that are no longer detected so they can alert again
     * if they reappear later.
     */
    fun syncActiveDevices(activeKeys: Set<String>) {
        alertedOnceKeys.retainAll(activeKeys)
    }

    fun playOnceIfNew(deviceKey: String, soundId: String) {
        if (!alertedOnceKeys.add(deviceKey)) return
        val now = System.currentTimeMillis()
        if (now - lastGlobalPlayMs < 400L) return
        lastGlobalPlayMs = now
        playSound(soundId)
    }

    fun playOnSweep(soundId: String) {
        val now = System.currentTimeMillis()
        if (now - lastGlobalPlayMs < 350L) return
        lastGlobalPlayMs = now
        playSound(soundId)
    }

    fun playPreview(soundId: String) {
        playSound(soundId)
    }

    private fun playSound(soundId: String) {
        release()
        try {
            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }

            if (soundId.startsWith("custom:")) {
                val fileName = soundId.removePrefix("custom:")
                val file = File(customDir, fileName)
                if (!file.exists()) {
                    player.release()
                    return
                }
                player.setDataSource(file.absolutePath)
                player.prepare()
            } else {
                val option = SoundCatalog.findBuiltin(soundId) ?: SoundCatalog.builtinSounds.first()
                val afd = appContext.resources.openRawResourceFd(option.rawResId) ?: run {
                    player.release()
                    return
                }
                afd.use {
                    player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
                }
                player.prepare()
            }

            player.setOnCompletionListener { mp ->
                mp.release()
                if (mediaPlayer === mp) mediaPlayer = null
            }
            player.setOnErrorListener { mp, _, _ ->
                mp.release()
                if (mediaPlayer === mp) mediaPlayer = null
                true
            }
            mediaPlayer = player
            player.start()
        } catch (_: Exception) {
            release()
        }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return appContext.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) cursor.getString(idx) else null
        }
    }

    fun release() {
        try {
            mediaPlayer?.stop()
        } catch (_: Exception) {
        }
        try {
            mediaPlayer?.release()
        } catch (_: Exception) {
        }
        mediaPlayer = null
    }
}
