package com.vozmusica.app.data.local

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.io.File
import java.util.UUID

data class LocalVoiceSample(
    val sampleId: String,
    val filePath: String,
    val filename: String,
    val durationSec: Double,
    val rmsDbfs: Double,
    val snrDb: Double,
    val medianF0Hz: Double,
    val vocalRangeLabel: String,
    val qualityOk: Boolean,
    val warnings: List<String> = emptyList()
)

data class LocalVoiceProfile(
    val voiceId: String,
    val name: String,
    val samples: List<LocalVoiceSample> = emptyList(),
    val localOnnxModelPath: String? = null,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    val totalDurationSec: Double get() = samples.sumOf { it.durationSec }
    val sampleCount: Int get() = samples.size
    val hasLocalModel: Boolean get() = localOnnxModelPath?.let { File(it).exists() } == true
}

/**
 * Armazenamento local 100% offline para perfis e gravações de voz no aparelho.
 * Funciona imediatamente sem servidor ou internet.
 */
class LocalVoiceStore(context: Context) {
    private val file = File(context.filesDir, "local_voices.json")
    private val gson = Gson()
    private val listType = object : TypeToken<List<LocalVoiceProfile>>() {}.type

    fun loadAll(): List<LocalVoiceProfile> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val parsed: List<LocalVoiceProfile>? = gson.fromJson(file.readText(), listType)
            parsed ?: emptyList()
        }.getOrDefault(emptyList())
    }

    fun saveAll(profiles: List<LocalVoiceProfile>) {
        file.parentFile?.mkdirs()
        file.writeText(gson.toJson(profiles))
    }

    fun create(name: String): LocalVoiceProfile {
        val current = loadAll()
        val created = LocalVoiceProfile(
            voiceId = UUID.randomUUID().toString(),
            name = name.trim()
        )
        saveAll(listOf(created) + current)
        return created
    }

    fun addSample(voiceId: String, sample: LocalVoiceSample): LocalVoiceProfile? {
        val current = loadAll()
        var updated: LocalVoiceProfile? = null
        val next = current.map { profile ->
            if (profile.voiceId == voiceId) {
                val u = profile.copy(samples = profile.samples + sample)
                updated = u
                u
            } else {
                profile
            }
        }
        saveAll(next)
        return updated
    }

    fun attachModel(voiceId: String, modelPath: String): LocalVoiceProfile? {
        val current = loadAll()
        var updated: LocalVoiceProfile? = null
        val next = current.map { profile ->
            if (profile.voiceId == voiceId) {
                val u = profile.copy(localOnnxModelPath = modelPath)
                updated = u
                u
            } else {
                profile
            }
        }
        saveAll(next)
        return updated
    }

    fun delete(voiceId: String): List<LocalVoiceProfile> {
        val current = loadAll()
        val target = current.firstOrNull { it.voiceId == voiceId }
        target?.samples?.forEach { runCatching { File(it.filePath).delete() } }
        val remaining = current.filterNot { it.voiceId == voiceId }
        saveAll(remaining)
        return remaining
    }
}
