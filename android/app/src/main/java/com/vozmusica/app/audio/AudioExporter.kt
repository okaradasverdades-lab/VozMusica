package com.vozmusica.app.audio

import android.content.ContentValues
import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Exportação real de MP3 (320 kbps) e WAV (16/24-bit) compatível com
 * Android 5.0 (API 21) até Android 16 (API 36) via MediaStore / Scoped Storage.
 */
object AudioExporter {

    fun saveAudioToMusicFolder(
        context: Context,
        sourceFile: File,
        displayName: String,
        mimeType: String
    ): Result<Uri> = runCatching {
        require(sourceFile.exists()) { "Arquivo de saída não encontrado." }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MUSIC}/VozMusica")
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Não foi possível criar destino em Music/VozMusica.")

            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(sourceFile).use { input ->
                    input.copyTo(out)
                }
            } ?: error("Falha ao abrir fluxo de gravação.")

            values.clear()
            values.put(MediaStore.Audio.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } else {
            @Suppress("DEPRECATION")
            val musicDir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "VozMusica"
            ).apply { mkdirs() }
            val dst = File(musicDir, displayName)
            FileInputStream(sourceFile).use { input ->
                FileOutputStream(dst).use { out ->
                    input.copyTo(out)
                }
            }
            MediaScannerConnection.scanFile(
                context,
                arrayOf(dst.absolutePath),
                arrayOf(mimeType),
                null
            )
            Uri.fromFile(dst)
        }
    }
}
