package com.vozmusica.app.engine

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class LocalModelsStatus(
    val hasHubertOnnx: Boolean,
    val hasRmvpeOnnx: Boolean,
    val hasSeparatorOnnx: Boolean,
    val installedVoiceModels: List<File>,
    val totalSizeMb: Double
) {
    val readyForOfflineAiConversion: Boolean
        get() = hasHubertOnnx && hasRmvpeOnnx && hasSeparatorOnnx && installedVoiceModels.isNotEmpty()
}

/**
 * Gerencia modelos neurais ONNX instalados diretamente no armazenamento do app (`filesDir/models`).
 * Permite importar e verificar pesos reais sem depender de servidor quando todos os modelos estiverem presentes.
 */
class LocalModelManager(private val context: Context) {

    private val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
    private val inference = LocalInferenceEngine(context)

    fun status(): LocalModelsStatus {
        val all = modelsDir.listFiles { f -> f.isFile && f.extension.equals("onnx", ignoreCase = true) }
            ?.toList()
            ?: emptyList()
        val hasHubert = all.any { it.name.contains("hubert", ignoreCase = true) || it.name.contains("contentvec", ignoreCase = true) }
        val hasRmvpe = all.any { it.name.contains("rmvpe", ignoreCase = true) || it.name.contains("crepe", ignoreCase = true) }
        val hasSep = all.any { it.name.contains("demucs", ignoreCase = true) || it.name.contains("mdx", ignoreCase = true) || it.name.contains("uvr", ignoreCase = true) }
        val voiceModels = all.filterNot {
            val n = it.name.lowercase()
            n.contains("hubert") || n.contains("contentvec") || n.contains("rmvpe") ||
                n.contains("crepe") || n.contains("demucs") || n.contains("mdx") || n.contains("uvr")
        }
        val totalBytes = all.sumOf { it.length() }
        return LocalModelsStatus(
            hasHubertOnnx = hasHubert,
            hasRmvpeOnnx = hasRmvpe,
            hasSeparatorOnnx = hasSep,
            installedVoiceModels = voiceModels,
            totalSizeMb = totalBytes / (1024.0 * 1024.0)
        )
    }

    suspend fun importAndVerifyOnnx(uri: Uri): Result<Pair<File, String>> = withContext(Dispatchers.IO) {
        runCatching {
            var displayName = "modelo.onnx"
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) displayName = cursor.getString(idx) ?: displayName
                }
            }
            require(displayName.lowercase().endsWith(".onnx")) {
                "Selecione um arquivo com extensão .onnx para execução local no celular."
            }
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val dst = File(modelsDir, safeName)
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(dst).use { out -> input.copyTo(out) }
            } ?: error("Não foi possível ler o arquivo selecionado.")

            val check = inference.verifySession(dst)
            if (check.isFailure) {
                dst.delete()
                throw check.exceptionOrNull()!!
            }
            dst to check.getOrThrow()
        }
    }

    fun deleteModel(file: File) {
        runCatching { file.delete() }
    }
}
