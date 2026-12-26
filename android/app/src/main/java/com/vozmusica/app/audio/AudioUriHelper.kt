package com.vozmusica.app.audio

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream

data class ImportedAudioInfo(
    val uri: Uri,
    val displayName: String,
    val sizeBytes: Long,
    val mimeType: String
)

object AudioUriHelper {

    fun inspect(context: Context, uri: Uri): ImportedAudioInfo {
        var name = "audio_importado.mp3"
        var size = 0L
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
                if (sizeIdx >= 0) size = cursor.getLong(sizeIdx)
            }
        }
        val mime = context.contentResolver.getType(uri) ?: "audio/*"
        return ImportedAudioInfo(uri, name, size, mime)
    }

    fun copyToCache(context: Context, uri: Uri, fallbackName: String): File {
        val safeName = fallbackName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val dir = File(context.cacheDir, "imports").apply { mkdirs() }
        val dst = File(dir, "${System.currentTimeMillis()}_$safeName")
        context.contentResolver.openInputStream(uri)?.use { input ->
            FileOutputStream(dst).use { out ->
                input.copyTo(out)
            }
        } ?: error("Não foi possível ler o arquivo selecionado.")
        return dst
    }

    fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val min = totalSec / 60L
        val sec = totalSec % 60L
        return "%d:%02d".format(min, sec)
    }

    fun formatSize(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) "%.1f MB".format(mb) else "${(bytes / 1024L).coerceAtLeast(1L)} KB"
    }
}
